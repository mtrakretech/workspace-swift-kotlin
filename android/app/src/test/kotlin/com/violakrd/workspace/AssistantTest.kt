package com.violakrd.workspace

import android.content.Context
import android.net.Uri
import android.os.Looper
import com.violakrd.workspace.core.*
import com.violakrd.workspace.data.AppGraph
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.planning.Chosen
import java.time.Duration
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A server of invented answers for Viola AI, by method and path. What is not set is empty. */
internal class AiServer : Dispatcher() {
    val server = MockWebServer().also { it.dispatcher = this; it.start() }
    val answers = mutableMapOf<String, MockResponse>()
    val asked = ConcurrentLinkedQueue<Pair<String, String>>()
    /** For an address that answers by what stands behind its question mark. */
    val byQuery = mutableMapOf<String, (okhttp3.HttpUrl) -> String?>()

    /** For what no fixed answer can do. */
    @Volatile var first: (RecordedRequest) -> MockResponse? = { null }

    fun answer(call: String, body: String, code: Int = 200) { answers[call] = MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build() }
    fun stream(vararg events: String, slowly: Boolean = false) {
        answers["POST /api/chat"] = MockResponse.Builder().addHeader("Content-Type", "text/event-stream").body(events.joinToString("") { "data: $it\n\n" })
            .apply { if (slowly) throttleBody(60, 200, TimeUnit.MILLISECONDS) }.build()
    }
    fun sent(call: String): List<JsonObject> = asked.filter { it.first == call }.map { WorkspaceJson.parseToJsonElement(it.second).jsonObject }

    override fun dispatch(request: RecordedRequest): MockResponse {
        val call = "${request.method} ${request.url.encodedPath}"
        asked += call to request.body?.utf8().orEmpty()
        first(request)?.let { return it }
        byQuery[call]?.invoke(request.url)?.let { return MockResponse.Builder().code(200).addHeader("Content-Type", "application/json").body(it).build() }
        return answers["$call?${request.url.encodedQuery}"] ?: answers[call] ?: MockResponse.Builder().code(404).addHeader("Content-Type", "application/json").body("""{"error":"Nothing here"}""").build()
    }

    fun person(account: Account) = SignedIn(AppGraph(RuntimeEnvironment.getApplication(), server.url("/")), account)
}

/** Lets the main thread and the network work until something is true. */
internal fun until(what: String, isTrue: () -> Boolean) {
    val end = System.nanoTime() + 10_000_000_000
    while (!isTrue()) {
        check(System.nanoTime() < end) { "Waited too long: $what" }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
        Thread.sleep(5)
    }
}

/** A conversation from the first word to the last, against a server of invented answers. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class AssistantTest {
    private val ai = AiServer()
    private lateinit var person: SignedIn
    private val model get() = person.assistant

    private fun account(type: AccountType, vararg roles: String) = Account(7, "rona@example.com", "Rona Test", roles = roles.toList(), accountType = type)

    @Before fun start() {
        person = ai.person(account(AccountType.SuperAdmin, "super-admin"))
        ai.answer("GET /api/conversations", """{"conversations":[{"id":"c1","title":"Post ideas"}]}""")
        ai.answer("GET /api/conversations/c1/artifacts", """{"files":[]}""")
        ai.answer("GET /api/conversations/c1/alternatives", """{"alternatives":[]}""")
    }
    @After fun stop() { person.scope.cancel(); ai.server.close() }

    private fun history(vararg messages: String, client: String? = null) = ai.answer("GET /api/conversations/c1", """{"conversation":{"id":"c1","title":"Post ideas","workspaceClientId":${client?.let { "\"$it\"" }},"messages":[${messages.joinToString(",")}]}}""")

    @Test fun `a question and its answer`() {
        ai.stream("""{"type":"init","conversationId":"c1","userMessageId":"m1"}""", """{"type":"content","delta":"Hello "}""", """{"type":"content","delta":"Rona"}""", """{"type":"done","durationMs":4200,"messageId":"m2"}""")
        val talk = model.talk
        talk.words = " Hi "
        talk.send()
        assertTrue(talk.isAnswering && model.isAnswering)
        assertFalse(talk.canSend)
        until("the answer") { !talk.isAnswering }
        assertEquals(listOf("m1" to "Hi", "m2" to "Hello Rona"), talk.messages.map { it.id to it.content })
        assertNull(talk.problem)
        assertFalse(model.isAnswering || talk.canAskAgain)
        assertEquals("c1", talk.id)
        until("the title") { model.title(talk) == "Post ideas" }
    }

    @Test fun `words stay when nothing left the phone`() {
        val talk = model.talk
        ai.server.close()
        talk.words = "Hi"
        talk.send()
        until("the failure") { !talk.isAnswering }
        assertEquals("Hi", talk.words)
        assertTrue(talk.messages.isEmpty())
        assertTrue(talk.problem != null)
    }

    @Test fun `half an answer stays, and it can be asked again`() {
        ai.stream("""{"type":"init","conversationId":"c1","userMessageId":"m1"}""", """{"type":"content","delta":"Half"}""", """{"type":"error","error":"The model is busy."}""")
        val talk = model.talk
        talk.words = "Hi"
        talk.send()
        until("the failure") { !talk.isAnswering }
        assertEquals(listOf("Hi", "Half"), talk.messages.map { it.content })
        assertEquals("The model is busy.", talk.problem)
        assertTrue(talk.canAskAgain)
        ai.stream("""{"type":"init","conversationId":"c1","userMessageId":"m3"}""", """{"type":"content","delta":"Whole"}""", """{"type":"done","messageId":"m4"}""")
        talk.askAgain()
        until("the answer") { !talk.isAnswering }
        assertEquals(listOf("m3" to "Hi", "m4" to "Whole"), talk.messages.map { it.id to it.content })
        assertEquals("m1", ai.sent("POST /api/chat").last()["editMessageId"]?.jsonPrimitive?.content ?: ai.sent("POST /api/chat").last().toString())
    }

    @Test fun `stop keeps what is there`() {
        ai.stream("""{"type":"init","conversationId":"c1","userMessageId":"m1"}""", *Array(200) { """{"type":"content","delta":"word "}""" }, slowly = true)
        val talk = model.talk
        talk.words = "Hi"
        talk.send()
        until("the first words") { talk.messages.last().content.startsWith("word") }
        talk.stop()
        until("the end") { !talk.isAnswering }
        assertEquals("Response stopped.", talk.problem)
        assertTrue(talk.messages.last().content.startsWith("word"))
        assertTrue(talk.canAskAgain)
    }

    @Test fun `Work needs a client, and a chat of a client opens in Work`() {
        model.isWork = true
        model.talk.words = "A caption"
        model.talk.send()
        assertEquals("Choose a client before sending.", model.talk.problem)
        assertTrue(ai.sent("POST /api/chat").isEmpty())
        model.isWork = false
        ai.answer("GET /workspace/clients", "{}")
        ai.answer("GET /clients-calendar/workspace/clients?for=ai", """{"clients":[{"id":"4","name":"Cedar Test"}]}""")
        history("""{"id":"m1","role":"user","content":"Hi"}""", client = "4")
        model.open("c1")
        until("the client") { model.isWork && model.talk.client?.name == "Cedar Test" }
        assertEquals("Hi", model.talk.messages.single().content)
        assertTrue(model.talk.isClientFixed)
    }

    @Test fun `a chat that was read opens without internet`() {
        history("""{"id":"m1","role":"user","content":"Hi"}""", """{"id":"m2","role":"assistant","content":"Hello"}""")
        model.open("c1")
        until("the chat") { model.talk.messages.size == 2 && !model.talk.loading }
        // The same phone later, with a server that is gone.
        until("the copy") { person.graph.pages.read("ai-chat-c1", AiHistory.serializer()) != null }
        ai.server.close()
        model.startNew()
        assertTrue(model.talk.messages.isEmpty())
        model.open("c1")
        assertEquals(2, model.talk.messages.size)
        until("the error") { model.talk.error != null }
        assertEquals(2, model.talk.messages.size)
    }

    @Test fun `a file makes the chat it belongs to`() {
        ai.answer("POST /api/conversations", """{"conversation":{"id":"c1","title":"Attachment workspace"}}""")
        ai.answer("POST /api/uploads", """{"attachment":{"id":"f1","originalName":"plan.pdf","mimeType":"application/pdf","processing":true}}""")
        ai.answer("GET /api/uploads/f1", """{"attachment":{"id":"f1","originalName":"plan.pdf","mimeType":"application/pdf"}}""")
        val file = Chosen(Uri.parse("content://media/1"), Upload("plan.pdf", "application/pdf", 3) { "pdf".byteInputStream() })
        model.talk.add(List(7) { file })
        assertEquals(AiQuestion.MOST_FILES, model.talk.files.size)
        assertFalse(model.talk.canSend)
        until("the files") { model.talk.canSend }
        assertEquals(1, ai.asked.count { it.first == "POST /api/conversations" })
    }

    @Test fun `a deleted chat leaves the phone as well`() {
        history("""{"id":"m1","role":"user","content":"Hi"}""")
        ai.answer("DELETE /api/conversations/c1", "{}")
        model.open("c1")
        until("the copy") { person.graph.pages.read("ai-chat-c1", AiHistory.serializer()) != null && !model.talk.loading }
        ai.answer("GET /api/conversations", """{"conversations":[]}""")
        model.delete(AiChat("c1"))
        until("the end") { model.talk.id == null && model.chats.value?.isEmpty() == true }
        assertNull(person.graph.pages.read("ai-chat-c1", AiHistory.serializer()))
    }
}
