package com.violakrd.workspace.core

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/** Everything that can go wrong, in the words a screen needs. */
public sealed class WorkspaceError(message: String) : IOException(message) {
    public class SignedOut : WorkspaceError("Please sign in again.")
    public class Offline : WorkspaceError("You're offline.")
    /** The host answered with its "Checking your browser" page. The person is still signed in. */
    public class BrowserCheck : WorkspaceError("The connection is being checked. Try again.")
    public class NotAllowed(message: String) : WorkspaceError(message)
    public class Invalid(message: String, public val fields: Map<String, String>) : WorkspaceError(message)
    public class TooMany : WorkspaceError("Too many tries. Wait a minute and try again.")
    public class Server(public val status: Int, message: String) : WorkspaceError(message)
    public class Unreadable : WorkspaceError("The answer could not be read. Update the app or try again.")
}

/** Gets the app past the host's browser check, by opening the site once in a small hidden web view. */
public fun interface BrowserCheckSolver {
    /** True when the check has passed and its cookies are in the shared jar. */
    public suspend fun solve(url: HttpUrl): Boolean
}

/**
 * Talks to the workspace server the way its own website does: a cookie session, a CSRF token on every write,
 * and pages read as data. Nothing on the server has to change for it.
 */
public class WorkspaceHttp(
    baseUrl: HttpUrl,
    cookies: CookieJar,
    private val userAgent: String,
    private val browserCheck: BrowserCheckSolver = BrowserCheckSolver { false },
    client: OkHttpClient = OkHttpClient(),
) {
    /** The site's address, for pictures and files. */
    public val site: HttpUrl = baseUrl
    private val app = baseUrl.newBuilder().addPathSegment("clients-calendar").addPathSegment("").build()
    private val chats = app.encodedPath + "workspace/chats"

    /** Shared with the picture loader and the video player, so they carry the same session. */
    public val client: OkHttpClient = client.newBuilder()
        .cookieJar(cookies)
        .callTimeout(45, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val request = chain.request()
            // The session goes to our own site only, never to an address inside someone's text.
            val ours = request.url.host == baseUrl.host
            if (!ours) return@addInterceptor chain.proceed(request)
            val said = request.newBuilder().header("User-Agent", userAgent)
            // This app knows files that are still on their way, and sends big ones in parts of any order.
            if (request.url.encodedPath.startsWith(chats)) said.header("X-Viola-Files", "2")
            chain.proceed(said.build())
        }
        .build()

    /** Writes and pages answer with a redirect that says nothing new, so it is not followed. */
    private val direct = this.client.newBuilder().followRedirects(false).followSslRedirects(false).build()

    /** A file on a slow connection takes its time, so only a standstill ends it. */
    private val patient = direct.newBuilder().callTimeout(0, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS).readTimeout(90, TimeUnit.SECONDS).build()

    /** Viola AI thinks before it writes, and a picture takes minutes. */
    private val slow = patient.newBuilder().readTimeout(5, TimeUnit.MINUTES).build()

    private val tokenLock = Mutex()
    private var token: String? = null
    @Volatile private var pageVersion: String? = null

    /** A full address for a path or address from the server. Null when it leaves our site or is not https. */
    public fun resolve(link: String?): HttpUrl? =
        link?.ifBlank { null }?.let(site::resolve)?.takeIf { it.isHttps || it.host == site.host }

    // Reading

    /** Reads `/clients-calendar/{path}` as JSON. */
    public suspend fun <T> get(path: String, type: DeserializationStrategy<T>, query: Map<String, String?> = emptyMap()): T =
        read(json(path, query), type)

    /** Reads an address from the site's root, such as the live marks and the app versions. */
    public suspend fun <T> getFromSite(path: String, type: DeserializationStrategy<T>): T =
        read(Request.Builder().url(site.newBuilder().addPathSegments(path).build()).header("Accept", "application/json").build(), type)

    /**
     * Reads a page's data. [only] asks for some parts, which is how a screen refreshes without loading everything.
     * The page component's name is needed for that, for example `Dashboard`.
     */
    public suspend fun <T> page(
        path: String,
        type: DeserializationStrategy<T>,
        query: Map<String, String?> = emptyMap(),
        component: String? = null,
        only: List<String> = emptyList(),
    ): T {
        // Without it some pages send a browser back to the website's shell.
        val url = address(path, query + ("workspace_embed" to "1"))
        val (onward, value) = pageAt(url, type, component, only)
        if (onward == null) return value!!
        return pageAt(onward, type, component, only).second ?: throw WorkspaceError.Unreadable()
    }

    /** The page's data, or the address that the server sent the reader on to. Production does that for a month without rows. */
    private suspend fun <T> pageAt(url: HttpUrl, type: DeserializationStrategy<T>, component: String?, only: List<String>): Pair<HttpUrl?, T?> {
        pageVersion?.let { version ->
            val request = Request.Builder().url(url)
                .header("Accept", "application/json").header("X-Requested-With", "XMLHttpRequest")
                .header("X-Inertia", "true").header("X-Inertia-Version", version)
            if (component != null && only.isNotEmpty()) {
                request.header("X-Inertia-Partial-Component", component).header("X-Inertia-Partial-Data", only.joinToString(","))
            }
            val answer = send(request.build())
            // The website was published again: its page version is new, so read the page once in full.
            onward(answer, url)?.let { return it to null }
            if (answer.status != 409) return null to decode(type, pageData(parse(checked(answer, html = true).body)))
            pageVersion = null
        }
        val answer = send(Request.Builder().url(url).header("Accept", "text/html").build())
        onward(answer, url)?.let { return it to null }
        val data = embeddedPage(checked(answer, html = true).body) ?: throw WorkspaceError.BrowserCheck()
        return null to decode(type, pageData(data))
    }

    private fun onward(answer: Answer, from: HttpUrl): HttpUrl? {
        if (answer.status !in 300..399 || answer.leadsToSignIn()) return null
        val place = answer.location?.let(from::resolve) ?: return null
        if (place.host != site.host || "/clients-calendar/" !in place.encodedPath) return null
        return place.newBuilder().fragment(null).setQueryParameter("workspace_embed", "1").build()
    }

    private fun pageData(page: JsonElement): JsonObject {
        val body = page as? JsonObject ?: throw WorkspaceError.Unreadable()
        if (body["component"]?.jsonPrimitive?.contentOrNull?.startsWith("Auth/") == true) throw WorkspaceError.SignedOut()
        pageVersion = body["version"]?.jsonPrimitive?.contentOrNull
        return body["props"]?.jsonObject ?: throw WorkspaceError.Unreadable()
    }

    // Writing

    public suspend fun post(path: String, body: JsonObject = EmptyObject): JsonElement = write("POST", path, body.asBody())
    public suspend fun put(path: String, body: JsonObject = EmptyObject): JsonElement = write("PUT", path, body.asBody())
    public suspend fun delete(path: String): JsonElement = write("DELETE", path, EmptyObject.asBody())

    /**
     * Sends a change. A 419 means the server refused the token before doing anything, so it is sent once more with a
     * fresh one. No other failure is repeated: the change may already have been saved.
     */
    public suspend fun write(method: String, path: String, body: RequestBody, query: Map<String, String?> = emptyMap()): JsonElement {
        fun request(csrf: String) = json(path, query).newBuilder().header("X-CSRF-TOKEN", csrf).method(method, body).build()
        var answer = send(request(csrf()))
        if (answer.status == 419) answer = send(request(csrf(refresh = true)))
        // "Back to where you were" is how the calendar says a change was saved.
        if (answer.status in 300..399) return if (answer.leadsToSignIn()) throw WorkspaceError.SignedOut() else EmptyObject
        val done = checked(answer)
        return if (done.body.isBlank()) EmptyObject else parse(done.body)
    }

    public suspend fun signIn(email: String, password: String): JsonObject {
        val answer = post("workspace/login", buildJsonObject {
            put("email", JsonPrimitive(email.trim()))
            put("password", JsonPrimitive(password))
            put("remember", JsonPrimitive(true))
        })
        // Signing in starts a new session, and with it a new token.
        forgetSession()
        return answer as? JsonObject ?: EmptyObject
    }

    public suspend fun signOut(pushEndpoint: String?) {
        post("workspace/logout", buildJsonObject { if (pushEndpoint != null) put("pushEndpoint", JsonPrimitive(pushEndpoint)) })
        forgetSession()
    }

    public suspend fun useToken(value: String): Unit = tokenLock.withLock { token = value }

    private suspend fun forgetSession() {
        tokenLock.withLock { token = null }
        pageVersion = null
    }

    private suspend fun csrf(refresh: Boolean = false): String = tokenLock.withLock {
        if (refresh) token = null
        token ?: read(json("workspace/csrf"), JsonObject.serializer())["token"]?.jsonPrimitive?.contentOrNull
            ?.also { token = it } ?: throw WorkspaceError.Unreadable()
    }

    // The smaller services beside the calendar: Logo Brief, Bio Link, Monthly Report and Branding Presentation

    /** Where one of them starts, such as `bio-link/uploads/a.png`. */
    public fun beside(path: String, query: Map<String, String?> = emptyMap()): HttpUrl =
        site.newBuilder().addPathSegments(path).apply { query.forEach { (name, value) -> if (value != null) addQueryParameter(name, value) } }.build()

    /**
     * One call to a smaller service. They know the person by the workspace cookie, and take a change only from the
     * site's own address. A 401 from them can also mean that they could not ask the workspace, so the workspace decides.
     */
    public suspend fun service(method: String, path: String, body: RequestBody? = null, pictures: PictureSieve? = null, query: Map<String, String?> = emptyMap(), isLong: Boolean = pictures != null, headers: Map<String, String> = emptyMap()): JsonElement {
        val request = Request.Builder().url(beside(path, query)).header("Accept", "application/json").method(method, body)
        for ((name, value) in headers) request.header(name, value)
        if (method != "GET") request.header("Origin", site.toString().trimEnd('/'))
        val answer = send(request.build(), pictures = pictures, isLong = isLong)
        if (answer.status == 401) {
            read(json("workspace/session"), JsonObject.serializer())
            throw WorkspaceError.Server(401, "The service could not check your sign-in. Try again.")
        }
        val done = checked(answer)
        return if (done.body.isBlank()) EmptyObject else parse(done.body)
    }

    // Viola AI, a service of its own under /api with a sign-in of its own

    private val aiLock = Mutex()
    private var aiSignIns = 0

    /** The address of something of Viola AI, such as a made file. */
    public fun aiAddress(path: String, query: Map<String, String?> = emptyMap()): HttpUrl =
        site.newBuilder().addPathSegment("api").addPathSegments(path).apply { query.forEach { (name, value) -> if (value != null) addQueryParameter(name, value) } }.build()

    /**
     * One call to Viola AI. A 401 means that it knew nobody and did nothing, so the app signs in there with the
     * workspace session and asks once more. Nothing else is repeated.
     */
    public suspend fun ai(method: String, path: String, body: JsonObject? = null, query: Map<String, String?> = emptyMap(), form: RequestBody? = null): JsonElement {
        val request = Request.Builder().url(aiAddress(path, query)).header("Accept", "application/json").method(method, form ?: body?.asBody()).build()
        val seen = aiSignIns
        var answer = send(request)
        if (answer.status == 401) {
            signInToAi(seen)
            answer = send(request)
        }
        if (answer.status == 401) throw WorkspaceError.NotAllowed("Viola AI could not reconnect. Try again.")
        val done = checked(answer)
        return if (done.body.isBlank()) EmptyObject else parse(done.body)
    }

    /** The answer of a chat, line by line as it is written. To stop collecting is to stop the answer. */
    public fun aiLines(path: String, body: JsonObject): Flow<String> = callbackFlow {
        val request = Request.Builder().url(aiAddress(path)).header("Accept", "text/event-stream").post(body.asBody()).build()
        val running = AtomicReference<Call?>()
        val work = launch(Dispatchers.IO) {
            suspend fun open(): Response = slow.newCall(request).also(running::set).await()
            var started = false
            try {
                val seen = aiSignIns
                var response = open()
                if (response.code == 401) {
                    response.close()
                    signInToAi(seen)
                    response = open()
                }
                response.use { answer ->
                    if (answer.code == 401) throw WorkspaceError.NotAllowed("Viola AI could not reconnect. Try again.")
                    if (answer.code !in 200..299) checked(Answer(answer.code, answer.body.string(), answer.header("Location")))
                    if (answer.header("Content-Type").orEmpty().startsWith("text/html")) throw WorkspaceError.BrowserCheck()
                    started = true
                    val source = answer.body.source()
                    while (true) this@callbackFlow.send(source.readUtf8Line() ?: break)
                }
                close()
            } catch (stopped: CancellationException) {
                throw stopped
            } catch (problem: WorkspaceError) {
                close(problem)
            } catch (_: IOException) {
                close(if (started) WorkspaceError.Server(0, "The response was interrupted before completion.") else WorkspaceError.Offline())
            }
        }
        awaitClose { running.get()?.cancel(); work.cancel() }
    }

    /** Several calls can find the sign-in gone in the same moment. One signs in for all. */
    private suspend fun signInToAi(seen: Int): Unit = aiLock.withLock {
        if (aiSignIns != seen) return
        // When the workspace session itself has ended, this says so.
        read(json("workspace/session"), JsonObject.serializer())
        fun get(path: String) = Request.Builder().url(aiAddress(path)).header("Accept", "application/json").build()
        val token = read(get("auth/csrf"), JsonObject.serializer())["csrfToken"]?.jsonPrimitive?.contentOrNull ?: throw WorkspaceError.Unreadable()
        val form = FormBody.Builder().add("csrfToken", token).add("callbackUrl", site.toString().trimEnd('/')).add("json", "true").build()
        val answer = parse(checked(send(get("auth/callback/workspace").newBuilder().header("X-Auth-Return-Redirect", "1").post(form).build())).body) as? JsonObject
        if (answer?.get("url")?.jsonPrimitive?.contentOrNull.orEmpty().contains("error=")) {
            throw WorkspaceError.NotAllowed("Your Workspace account has no active Viola AI account. Ask your administrator.")
        }
        aiSignIns++
    }

    // The plumbing

    private class Answer(val status: Int, val body: String, val location: String?) {
        val isHtml: Boolean get() = body.trimStart().startsWith("<")
        fun leadsToSignIn(): Boolean = location?.substringBefore('?')?.trimEnd('/')?.endsWith("/login") == true
    }

    /** The address of something inside the calendar, for pictures, films and files. */
    public fun address(path: String, query: Map<String, String?> = emptyMap()): HttpUrl =
        app.newBuilder().addPathSegments(path).apply {
            query.forEach { (name, value) -> if (value != null) addQueryParameter(name, value) }
        }.build()

    private fun json(path: String, query: Map<String, String?> = emptyMap()): Request =
        Request.Builder().url(address(path, query)).header("Accept", "application/json").build()

    private suspend fun <T> read(request: Request, type: DeserializationStrategy<T>): T =
        decode(type, parse(checked(send(request)).body))

    private suspend fun send(request: Request, afterCheck: Boolean = false, pictures: PictureSieve? = null, isLong: Boolean = false): Answer {
        val answer = try {
            (if (isLong || request.body is MultipartBody) patient else direct).newCall(request).await().use {
                // Whoever asks is mostly the thread that draws, and the rest of the answer may still be on its way.
                val body = withContext(Dispatchers.IO) { if (pictures == null) it.body.string() else pictures.read(it.body.source()) }
                Answer(it.code, body, it.header("Location"))
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: WorkspaceError) {
            throw error
        } catch (_: IOException) {
            throw WorkspaceError.Offline()
        }
        val wantsHtml = request.header("Accept") == "text/html"
        val check = answer.isHtml && (!wantsHtml || embeddedPage(answer.body) == null)
        // A web page in place of data is the host's browser check, or its error page when it is overloaded.
        if (!check || answer.status in 300..399 || answer.status == 419) return answer
        // A change is not sent twice, even when the check page seems to say that the first one never arrived.
        if (!afterCheck && request.method == "GET" && browserCheck.solve(site)) return send(request, afterCheck = true, pictures, isLong)
        throw if (answer.status >= 500) WorkspaceError.Server(answer.status, "The server is busy. Try again.") else WorkspaceError.BrowserCheck()
    }

    private fun checked(answer: Answer, html: Boolean = false): Answer {
        if (answer.status in 200..299) return answer
        if (answer.status == 401 || answer.status in 300..399 && answer.leadsToSignIn()) throw WorkspaceError.SignedOut()
        // Sent somewhere that is no page of the calendar. The person is still signed in.
        if (html && answer.status in 300..399) throw WorkspaceError.Unreadable()
        val body = runCatching { WorkspaceJson.parseToJsonElement(answer.body) as? JsonObject }.getOrNull()
        val fields = (body?.get("errors") as? JsonObject).orEmpty().mapNotNull { (name, value) ->
            val text = (value as? JsonArray)?.firstOrNull() ?: value
            (text as? JsonPrimitive)?.contentOrNull?.let { name to it }
        }.toMap()
        val message = fields.values.firstOrNull()
            ?: (body?.get("message") as? JsonPrimitive)?.contentOrNull?.ifBlank { null }
            // Viola AI writes it like this.
            ?: (body?.get("error") as? JsonPrimitive)?.contentOrNull?.ifBlank { null }
            ?: "Unable to complete the request."
        throw when (answer.status) {
            403 -> WorkspaceError.NotAllowed(message)
            422 -> WorkspaceError.Invalid(message, fields)
            429 -> WorkspaceError.TooMany()
            else -> WorkspaceError.Server(answer.status, message)
        }
    }

    private suspend fun parse(text: String): JsonElement = withContext(Dispatchers.Default) {
        try {
            WorkspaceJson.parseToJsonElement(text)
        } catch (_: SerializationException) {
            throw WorkspaceError.Unreadable()
        }
    }

    private suspend fun <T> decode(type: DeserializationStrategy<T>, element: JsonElement): T = withContext(Dispatchers.Default) {
        try {
            WorkspaceJson.decodeFromJsonElement(type, element)
        } catch (_: SerializationException) {
            throw WorkspaceError.Unreadable()
        } catch (_: IllegalArgumentException) {
            throw WorkspaceError.Unreadable()
        }
    }


    public companion object {
        private val dataPage = Regex("""data-page="([^"]*)"""")

        /** The data a page carries for its first drawing: JSON inside one attribute. */
        internal fun embeddedPage(html: String): JsonElement? {
            val text = dataPage.find(html)?.groupValues?.get(1) ?: return null
            val plain = text.replace("&quot;", "\"").replace("&#039;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
            return runCatching { WorkspaceJson.parseToJsonElement(plain) }.getOrNull()
        }
    }
}

private suspend fun Call.await(): Response = suspendCancellableCoroutine { waiting ->
    waiting.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) = waiting.resumeWithException(e)
        override fun onResponse(call: Call, response: Response) = waiting.resume(response) { _, late, _ -> late.close() }
    })
}

internal val EmptyObject: JsonObject = JsonObject(emptyMap())
internal fun JsonObject.asBody(): RequestBody = toString().toRequestBody("application/json".toMediaType())
