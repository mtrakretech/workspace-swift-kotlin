package com.violakrd.workspace.core

import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl
import okhttp3.MultipartBody

@Serializable
public data class AiChat(val id: String, val title: String = "", val workspaceClientId: String? = null, val updatedAt: String? = null)

/** A file somebody added, or one that Viola AI made. */
@Serializable
public data class AiFile(
    val id: String, val originalName: String = "", val mimeType: String = "", val width: Int? = null, val height: Int? = null,
    val processing: Boolean = false, val processingError: Boolean = false,
) {
    val isPicture: Boolean get() = mimeType.startsWith("image/")
    /** Its text is still being read, or could not be. A picture can go along even so. */
    val holdsBack: Boolean get() = processing || processingError && !isPicture
}

@Serializable
public data class AiMessage(
    val id: String? = null, val role: String = "assistant", val content: String = "", val attachments: List<AiFile> = emptyList(), val durationMs: Long? = null,
    /** Names it on the screen, from before the server has given it a number. */
    val key: String = id ?: UUID.randomUUID().toString(),
) {
    val isMine: Boolean get() = role == "user"
}

/** The newest messages of a chat. [before] asks for the ones above them. */
@Serializable
public data class AiHistory(val chat: AiChat, val messages: List<AiMessage> = emptyList(), val before: String? = null) {
    /**
     * What the server just sent, on top of what this phone [had]: the older messages that were loaded, the names on the
     * screen, and the piece of an answer that broke off, which the server never keeps.
     */
    public fun onto(had: AiHistory?): AiHistory {
        if (had == null || messages.isEmpty()) return this
        val known = had.messages.filter { it.id != null }.associateBy { it.id }
        val fresh = messages.map { one -> known[one.id]?.let { one.copy(key = it.key, durationMs = one.durationMs ?: it.durationMs) } ?: one }
        val start = had.messages.indexOfFirst { it.id == messages.first().id }
        val last = had.messages.indexOfLast { it.id == messages.last().id }
        val piece = if (last < 0 || !messages.last().isMine) emptyList() else had.messages.drop(last + 1).filter { !it.isMine && it.id == null && it.content.isNotBlank() }
        return copy(messages = (if (start > 0) had.messages.take(start) else emptyList()) + fresh + piece, before = if (start > 0) had.before else before)
    }
}

/** How the chat was before a question was changed. */
@Serializable public data class AiVersion(val id: String, val label: String = "", val createdAt: String? = null)
@Serializable public data class AiModel(val modelId: String, val displayName: String = "")
@Serializable public data class AiClient(val id: String, val name: String = "", val logo: String? = null)
/** A document Viola AI wrote in a chat. */
@Serializable public data class AiDocument(val name: String)
@Serializable public data class AiBranch(val conversationId: String, val draftAttachments: List<AiFile> = emptyList())

public enum class AiMaking { Pdf, Picture }
public enum class AiActivity(public val words: String) { Thinking("Thinking…"), Picture("Creating image"), File("Creating file"), Memory("Working with memory") }

public data class AiQuestion(
    val words: String, val chat: String? = null, val files: List<String> = emptyList(), val making: AiMaking? = null,
    val client: AiClient? = null, val isWork: Boolean = false, val edits: String? = null, val model: String? = null,
) {
    internal fun body() = buildJsonObject {
        put("message", JsonPrimitive(words)); put("workMode", JsonPrimitive(isWork)); put("generateImage", JsonPrimitive(making == AiMaking.Picture))
        if (making == AiMaking.Pdf) put("generateFile", JsonPrimitive("pdf"))
        if (chat != null) put("conversationId", JsonPrimitive(chat))
        if (model != null) put("modelId", JsonPrimitive(model))
        if (edits != null) put("editMessageId", JsonPrimitive(edits))
        if (client != null) put("workspaceContext", JsonObject(mapOf("id" to JsonPrimitive(client.id), "name" to JsonPrimitive(client.name))))
        put("attachmentIds", JsonArray(if (edits != null) emptyList() else files.map(::JsonPrimitive)))
    }

    public companion object {
        public const val MOST: Int = 20_000
        public const val MOST_FILES: Int = 5
        private val pdf = Regex(
            """\b(?:create|make|generate|export|download|render|save|give me|send me)\b[^.!?]{0,90}\bpdf\b|\bas (?:an? )?(?:a4 )?pdf\b|^(?:a4 )?pdf(?: file)?[.!]?$|(?:بە|بەشێوەی|بصيغة|ملف)\s*(?:A4\s+)?PDF\b""",
            RegexOption.IGNORE_CASE,
        )
        /** Somebody asks for a PDF in words instead of pressing the button. */
        public fun wantsPdf(words: String): Boolean = pdf.containsMatchIn(words)
    }
}

/** What arrives while Viola AI answers. */
public sealed interface AiEvent {
    public data class Began(val chat: String, val question: String?) : AiEvent
    public data class Doing(val what: AiActivity?) : AiEvent
    public data class Words(val more: String) : AiEvent
    public data class Picture(val file: AiFile) : AiEvent
    /** Only now the answer is saved. */
    public data class Finished(val message: String?, val milliseconds: Long?) : AiEvent
    public data class Failed(val words: String) : AiEvent

    public companion object {
        /** One line of the stream. Null for one that says nothing to a reader. */
        public fun read(line: String): AiEvent? {
            if (!line.startsWith("data:")) return null
            val event = try { WorkspaceJson.parseToJsonElement(line.drop(5).trim()) as? JsonObject } catch (_: SerializationException) { null } ?: return null
            fun text(name: String) = (event[name] as? JsonPrimitive)?.contentOrNull
            return when (text("type")) {
                "init" -> text("conversationId")?.let { Began(it, text("userMessageId")) }
                "status" -> Doing(when (text("kind")) { "image" -> AiActivity.Picture; "file" -> AiActivity.File; else -> AiActivity.Thinking })
                "tool_start" -> Doing(text("name").orEmpty().let { if (it == "image_generate") AiActivity.Picture else if (it == "artifact_save") AiActivity.File else if (it.startsWith("memory_")) AiActivity.Memory else AiActivity.Thinking })
                "tool_end" -> Doing(null)
                "content" -> text("delta")?.let(::Words)
                "image" -> (event["attachment"] as? JsonObject)?.let { runCatching { WorkspaceJson.decodeFromJsonElement(AiFile.serializer(), it) }.getOrNull() }?.let(::Picture)
                "done" -> Finished(text("messageId"), (event["durationMs"] as? JsonPrimitive)?.longOrNull?.takeIf { it >= 0 })
                "error" -> Failed(text("error") ?: "The AI provider returned an error.")
                else -> null
            }
        }
    }
}

// Memory and keys

@Serializable public data class AiMemory(val path: String, val version: String = "new", val content: String = "", val sizeBytes: Long = 0, val isShared: Boolean = false, val id: String = "", val revisions: List<AiRevision> = emptyList())
@Serializable public data class AiRevision(val id: String, val version: String = "", val createdAt: String? = null)
@Serializable public data class AiAudit(val id: String, val path: String = "", val action: String = "", val actor: String = "", val createdAt: String? = null)
/** Notes about a client that belong to Viola AI and not to the workspace. */
@Serializable public data class AiFolder(val id: String, val name: String = "", val slug: String = "", val isShared: Boolean = false, val files: List<AiMemory> = emptyList())
@Serializable public data class AiSummary(val summary: String = "", val path: String = "", val approval: String = "")
@Serializable
public data class AiKey(val id: String, val name: String = "", val prefix: String = "", val scopes: List<String> = emptyList(), val expiresAt: String? = null, val revokedAt: String? = null) {
    public companion object { public val scopes: List<String> = listOf("chat:read", "chat:write", "memory:read", "memory:write", "mcp:use", "admin:read", "admin:write") }
}

/** Whose memory is open: one's own, a workspace client's, or a folder's. */
public sealed interface AiShelf {
    public data object Mine : AiShelf
    public data class Client(val id: String) : AiShelf
    public data class Folder(val id: String) : AiShelf

    /** The whole path for a new file, or null when the name cannot be used. */
    public fun path(name: String): String? {
        val file = name.trim().trimStart('/').let { if (it.endsWith(".md")) it else "$it.md" }
        if (file == ".md" || ".." in file) return null
        if (this is Client) return if (Regex("[a-zA-Z0-9_.-]+").matches(file)) "/clients/$id/$file" else null
        return "/$file"
    }
}

// Administration

@Serializable
public data class AiPerson(val id: String, val email: String = "", val displayName: String = "", val role: String = "STAFF", val status: String = "PENDING", @SerialName("_count") val counts: Counts = Counts()) {
    @Serializable public data class Counts(val conversations: Int = 0, val memoryFiles: Int = 0)
    val isAdmin: Boolean get() = role == "SUPER_ADMIN"
}

@Serializable
public data class AiTeamModel(val id: String, val name: String? = null, val contextSize: Int? = null, val isActive: Boolean = false, val used: Int = 0) {
    val title: String get() = name?.ifBlank { null } ?: id
    val provider: String get() = if ('/' in id) id.substringBefore('/') else "other"
}

private object Picks : PhpMapSerializer<String>(kotlinx.serialization.serializer<String>())

/** Which model answers whom. A person's own counts first, then the role, then everyone's. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
public data class AiDefaults(
    @EncodeDefault val global: String = "",
    @EncodeDefault @Serializable(with = Picks::class) val roles: Map<String, String> = emptyMap(),
    @EncodeDefault @Serializable(with = Picks::class) val users: Map<String, String> = emptyMap(),
    @EncodeDefault val work: Work = Work(),
    val backup: String? = null,
) {
    @Serializable
    public data class Work(
        val global: String? = null,
        @EncodeDefault @Serializable(with = Picks::class) val roles: Map<String, String> = emptyMap(),
        @EncodeDefault @Serializable(with = Picks::class) val users: Map<String, String> = emptyMap(),
    )

    val inUse: Set<String> get() = (listOfNotNull(global, backup, work.global) + roles.values + users.values + work.roles.values + work.users.values).filter { it.isNotEmpty() }.toSet()

    /** [model] null takes the choice away. */
    public fun withRole(role: String, isWork: Boolean, model: String?): AiDefaults =
        if (isWork) copy(work = work.copy(roles = work.roles.set(role, model))) else copy(roles = roles.set(role, model))
    public fun withPerson(person: String, isWork: Boolean, model: String?): AiDefaults =
        if (isWork) copy(work = work.copy(users = work.users.set(person, model))) else copy(users = users.set(person, model))

    private fun Map<String, String>.set(name: String, value: String?) = if (value == null) this - name else this + (name to value)

    public companion object {
        /** With several roles, the one that stands higher counts. */
        public val roleOrder: List<String> = listOf("super-admin", "manager", "content-writer", "designer", "production-team", "viola-staff", "employee", "client")
    }
}

@Serializable public data class AiSettings(val modelDefaults: AiDefaults = AiDefaults(), @SerialName("ninerouterBaseUrl") val address: String = "", @SerialName("maskedKey") val keyHint: String = "")
@Serializable
public data class AiDirectory(val roles: List<Role> = emptyList(), val users: List<Face> = emptyList()) {
    @Serializable public data class Role(val slug: String, val name: String = "")
    @Serializable public data class Face(val email: String = "", val name: String = "", @SerialName("avatar_url") val photo: String? = null)
}

@Serializable
public data class AiUsage(val summary: Summary = Summary(), val byUser: List<Share> = emptyList(), val byModel: List<Share> = emptyList()) {
    @Serializable public data class Summary(val totalRequests: Long = 0, val totalPromptTokens: Long = 0, val totalCompletionTokens: Long = 0, val totalCost: Double = 0.0)
    @Serializable public data class Who(val displayName: String = "", val email: String = "")
    @Serializable
    public data class Share(
        val modelId: String? = null, val user: Who? = null, val promptTokens: Long = 0, val completionTokens: Long = 0, val totalTokens: Long = 0,
        val costEstimate: Double = 0.0, val requestCount: Long = 0,
    )

    /** For a computer. The website's own button for this leads nowhere. */
    public fun table(): String {
        fun cell(text: String) = "\"" + (if (text.firstOrNull() in listOf('=', '+', '-', '@')) "'$text" else text).replace("\"", "\"\"") + "\""
        fun row(kind: String, name: String, one: Share) = listOf(cell(kind), cell(name), "${one.requestCount}", "${one.promptTokens}", "${one.completionTokens}", "${one.totalTokens}", "%.4f".format(java.util.Locale.ENGLISH, one.costEstimate)).joinToString(",")
        return (listOf("Kind,Name,Requests,Prompt tokens,Completion tokens,Total tokens,Estimated cost (USD)") + byModel.map { row("Model", it.modelId.orEmpty(), it) } + byUser.map { row("User", it.user?.displayName.orEmpty(), it) }).joinToString("\r\n", postfix = "\r\n")
    }
}

/** The Instagram look-up. A key's secret is only ever sent, never read. */
@Serializable
public data class AiPlugin(val enabled: Boolean = false, val roles: List<String> = emptyList(), val keys: List<Key> = emptyList()) {
    @Serializable public data class Key(val id: String, val token: String? = null)
    val problem: String? get() = when {
        keys.any { !Regex("[a-zA-Z0-9_-]{1,64}").matches(it.id) } -> "A key label can have letters, numbers, - and _."
        keys.distinctBy { it.id }.size < keys.size -> "Each key needs its own label."
        else -> null
    }
}

@Serializable public data class AiManner(val behavior: String = "", val custom: String = "")
@Serializable
public data class AiManners(val instructions: AiManner = AiManner(), val users: List<Who> = emptyList()) {
    @Serializable public data class Who(val id: String, val displayName: String = "", val email: String = "")
}

/** Everything Viola AI can be asked. */
public class Assistant internal constructor(private val http: WorkspaceHttp) {
    private fun body(vararg parts: Pair<String, Any?>) = JsonObject(parts.mapNotNull { (name, value) ->
        when (value) {
            null -> null
            is JsonElement -> name to value
            is Boolean -> name to JsonPrimitive(value)
            is Number -> name to JsonPrimitive(value)
            is Collection<*> -> name to JsonArray(value.map { JsonPrimitive("$it") })
            else -> name to JsonPrimitive("$value")
        }
    }.toMap())

    private fun <T> JsonElement.part(name: String, type: DeserializationStrategy<T>): T = try {
        WorkspaceJson.decodeFromJsonElement(type, (this as? JsonObject)?.get(name) ?: throw WorkspaceError.Unreadable())
    } catch (_: SerializationException) { throw WorkspaceError.Unreadable() }
    private fun <T> JsonElement.whole(type: DeserializationStrategy<T>): T = try { WorkspaceJson.decodeFromJsonElement(type, this) } catch (_: SerializationException) { throw WorkspaceError.Unreadable() }
    private suspend fun <T> list(path: String, name: String, type: KSerializer<T>, query: Map<String, String?> = emptyMap()): List<T> = http.ai("GET", path, query = query).part(name, ListSerializer(type))
    private fun said(answer: JsonElement): String = ((answer as? JsonObject)?.get("message") as? JsonPrimitive)?.contentOrNull ?: "Saved."

    // Chats

    public suspend fun chats(): List<AiChat> = list("conversations", "conversations", AiChat.serializer())
    public suspend fun models(): List<AiModel> = list("models", "models", AiModel.serializer())
    public suspend fun clients(): List<AiClient> = http.get("workspace/clients", Clients.serializer(), mapOf("for" to "ai")).clients
    @Serializable private data class Clients(val clients: List<AiClient> = emptyList())

    public suspend fun open(chat: String, before: String? = null): AiHistory {
        val answer = http.ai("GET", "conversations/$chat", query = mapOf("history" to "recent", "before" to before))
        val inside = (answer as? JsonObject)?.get("conversation") ?: throw WorkspaceError.Unreadable()
        return AiHistory(inside.whole(AiChat.serializer()), inside.part("messages", ListSerializer(AiMessage.serializer())), (answer["before"] as? JsonPrimitive)?.contentOrNull)
    }

    /** A chat with nothing in it yet. A file needs one to belong to. */
    public suspend fun start(client: AiClient?): AiChat =
        http.ai("POST", "conversations", body("title" to "Attachment workspace", "workspaceClientId" to client?.id)).part("conversation", AiChat.serializer())
    public suspend fun rename(chat: String, title: String) { http.ai("PATCH", "conversations/$chat", body("title" to title.trim())) }
    public suspend fun delete(chat: String) { http.ai("DELETE", "conversations/$chat") }

    public fun ask(question: AiQuestion): Flow<AiEvent> = http.aiLines("chat", question.body()).mapNotNull(AiEvent::read)

    public suspend fun versions(chat: String): List<AiVersion> = list("conversations/$chat/alternatives", "alternatives", AiVersion.serializer())
    public suspend fun goBack(chat: String, version: AiVersion) { http.ai("POST", "conversations/$chat/alternatives", body("snapshotId" to version.id)) }
    public suspend fun branch(chat: String, message: String): AiBranch = http.ai("POST", "conversations/$chat/fork", body("messageId" to message, "edit" to false)).whole(AiBranch.serializer())

    public suspend fun attach(chat: String, file: Upload): AiFile {
        val form = MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("file", file.name, file.body()).addFormDataPart("conversationId", chat).build()
        return http.ai("POST", "uploads", form = form).part("attachment", AiFile.serializer())
    }
    public suspend fun look(file: AiFile): AiFile = http.ai("GET", "uploads/${file.id}", query = mapOf("meta" to "true")).part("attachment", AiFile.serializer())
    public suspend fun remove(file: AiFile) { http.ai("DELETE", "uploads/${file.id}") }
    public fun address(file: AiFile, saves: Boolean = false): HttpUrl = http.aiAddress("uploads/${file.id}", mapOf("download" to if (saves) "1" else null))

    public suspend fun documents(chat: String): List<AiDocument> = list("conversations/$chat/artifacts", "files", AiDocument.serializer())
    public fun address(chat: String, document: String): HttpUrl = http.aiAddress("conversations/$chat/artifacts", mapOf("download" to "1", "name" to document))

    /** Notes for a client out of one answer. They are shown first; only what was shown can be saved. */
    public suspend fun summary(client: String, message: String): AiSummary =
        http.ai("POST", "clients/workspace:$client/save-response", body("messageId" to message, "shareWork" to true, "preview" to true)).whole(AiSummary.serializer())
    public suspend fun save(client: String, message: String, summary: AiSummary) {
        http.ai("POST", "clients/workspace:$client/save-response", body("messageId" to message, "shareWork" to true, "approval" to summary.approval))
    }

    // Memory

    public suspend fun memories(shelf: AiShelf): List<AiMemory> = when (shelf) {
        is AiShelf.Folder -> folder(shelf.id).files
        AiShelf.Mine -> list("memory", "files", AiMemory.serializer())
        is AiShelf.Client -> list("memory", "files", AiMemory.serializer()).filter { it.path.startsWith("/clients/${shelf.id}/") }
    }
    public suspend fun memory(shelf: AiShelf, path: String): AiMemory = if (shelf is AiShelf.Folder) memories(shelf).firstOrNull { it.path == path } ?: throw WorkspaceError.Server(404, "Memory not found.")
        else http.ai("GET", "memory", query = mapOf("path" to path)).part("file", AiMemory.serializer())
            .copy(revisions = list("memory", "revisions", AiRevision.serializer(), mapOf("path" to path, "revisions" to "true")))
    /** The server refuses it when somebody else changed the file since it was read. */
    public suspend fun save(shelf: AiShelf, memory: AiMemory) {
        val body = body("path" to memory.path, "content" to memory.content, "if_version" to memory.version)
        if (shelf is AiShelf.Folder) http.ai("PUT", "clients/${shelf.id}", body) else http.ai("POST", "memory", body)
    }
    public suspend fun restore(shelf: AiShelf, memory: AiMemory, revision: AiRevision) {
        if (shelf is AiShelf.Folder) http.ai("POST", "clients/${shelf.id}/revisions", body("fileId" to memory.id, "revisionId" to revision.id))
        else http.ai("POST", "memory", body("action" to "restore_revision", "path" to memory.path, "revisionId" to revision.id))
    }
    public suspend fun delete(memory: AiMemory) { http.ai("DELETE", "memory", query = mapOf("path" to memory.path, "if_version" to memory.version)) }

    public suspend fun folders(): List<AiFolder> = list("clients", "clients", AiFolder.serializer())
    private suspend fun folder(id: String): AiFolder = http.ai("GET", "clients/$id").part("client", AiFolder.serializer())
    public suspend fun addFolder(name: String) { http.ai("POST", "clients", body("name" to name.trim())) }
    public suspend fun share(folder: AiFolder, isShared: Boolean) { http.ai("PATCH", "clients/${folder.id}", body("isShared" to isShared)) }

    // Keys

    public suspend fun keys(): List<AiKey> = list("api-keys", "keys", AiKey.serializer())
    /** The key itself. The server shows it this once. */
    public suspend fun addKey(name: String, scopes: Set<String>, neverEnds: Boolean): String =
        http.ai("POST", "api-keys", body("name" to name.trim(), "scopes" to scopes, "neverExpires" to neverEnds)).part("key", NewKey.serializer()).value
    @Serializable private data class NewKey(val value: String)
    public suspend fun revoke(key: AiKey) { http.ai("DELETE", "api-keys", query = mapOf("id" to key.id)) }

    public suspend fun manners(person: String? = null): AiManners = http.get("workspace/ai-instructions", AiManners.serializer(), mapOf("userId" to person))
    public suspend fun save(manner: AiManner, person: String?) { http.post("workspace/ai-instructions", body("userId" to person.orEmpty(), "behavior" to manner.behavior, "custom" to manner.custom)) }

    // Administration

    public suspend fun people(): List<AiPerson> = list("admin/users", "users", AiPerson.serializer())
    public suspend fun change(person: AiPerson, role: String? = null, status: String? = null) { http.ai("PATCH", "admin/users", body("userId" to person.id, "role" to role, "status" to status)) }
    /** The server leaves out the one who asks. The number that changed. */
    public suspend fun change(people: Set<String>, role: String? = null, status: String? = null): Int =
        http.ai("PATCH", "admin/users", body("userIds" to people, "role" to role, "status" to status)).part("count", kotlinx.serialization.serializer<Int>())

    public suspend fun directory(): AiDirectory = http.get("workspace/ai-directory", AiDirectory.serializer())
    public suspend fun settings(): AiSettings = http.ai("GET", "admin/settings").whole(AiSettings.serializer())
    public suspend fun save(defaults: AiDefaults) { http.ai("POST", "admin/settings", body("modelDefaults" to WorkspaceJson.encodeToJsonElement(AiDefaults.serializer(), defaults))) }
    public suspend fun saveProvider(address: String, key: String) { http.ai("POST", "admin/settings", body("ninerouterBaseUrl" to address.trim(), "ninerouterApiKey" to key.trim().ifEmpty { null })) }

    public suspend fun teamModels(): List<AiTeamModel> = list("admin/models", "models", AiTeamModel.serializer())
    public suspend fun change(model: AiTeamModel, name: String? = null, isActive: Boolean? = null) { http.ai("PATCH", "admin/models", body("modelId" to model.id, "name" to name?.trim(), "isActive" to isActive)) }
    public suspend fun switchModels(ids: List<String>, isActive: Boolean): String = said(http.ai("POST", "admin/models", body("action" to "bulk", "modelIds" to ids, "isActive" to isActive)))
    public suspend fun addModel(id: String, name: String) { http.ai("POST", "admin/models", body("action" to "add", "modelId" to id.trim(), "name" to name.trim())) }
    public suspend fun fetchModels(): String = said(http.ai("POST", "admin/models", body("action" to "sync")))

    public suspend fun usage(days: Int): AiUsage = http.ai("GET", "admin/usage", query = mapOf("days" to "$days")).whole(AiUsage.serializer())
    public suspend fun plugin(): AiPlugin = http.ai("GET", "admin/plugins").whole(AiPlugin.serializer())
    public suspend fun save(plugin: AiPlugin) {
        http.ai("PUT", "admin/plugins", body("enabled" to plugin.enabled, "roles" to plugin.roles, "keys" to JsonArray(plugin.keys.map { body("id" to it.id, "token" to it.token?.ifBlank { null }) })))
    }

    /** Somebody else's memory. */
    public suspend fun memoriesOf(person: String): List<AiMemory> = list("admin/memory", "files", AiMemory.serializer(), mapOf("userId" to person))
    public suspend fun memoryOf(person: String, path: String): AiMemory = http.ai("GET", "admin/memory", query = mapOf("userId" to person, "path" to path)).part("file", AiMemory.serializer())
        .copy(revisions = list("admin/memory", "revisions", AiRevision.serializer(), mapOf("userId" to person, "path" to path, "revisions" to "true")))
    public suspend fun auditsOf(person: String): List<AiAudit> = list("admin/memory", "audits", AiAudit.serializer(), mapOf("userId" to person, "audits" to "true"))
    public suspend fun saveFor(person: String, memory: AiMemory) { http.ai("PUT", "admin/memory", body("userId" to person, "path" to memory.path, "content" to memory.content, "if_version" to memory.version)) }
    public suspend fun restoreFor(person: String, memory: AiMemory, revision: AiRevision) { http.ai("PUT", "admin/memory", body("userId" to person, "path" to memory.path, "action" to "restore_revision", "revisionId" to revision.id)) }
    public suspend fun shareFor(person: String, memory: AiMemory, isShared: Boolean) { http.ai("PUT", "admin/memory", body("userId" to person, "path" to memory.path, "action" to "set_shared", "isShared" to isShared)) }
    public suspend fun copyFor(person: String, memory: AiMemory, to: Set<String>): Int =
        http.ai("PUT", "admin/memory", body("userId" to person, "path" to memory.path, "action" to "bulk_copy", "targetUserIds" to to)).part("copied", kotlinx.serialization.serializer<Int>())
    public suspend fun tidyFor(person: String) { http.ai("PUT", "admin/memory", body("userId" to person, "action" to "consolidate")) }
}
