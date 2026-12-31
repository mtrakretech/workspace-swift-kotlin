package com.violakrd.workspace

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.ui.assistant.*
import com.violakrd.workspace.ui.planning.FormBody
import com.violakrd.workspace.ui.shell.Tab
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Viola AI with invented people, chats and numbers. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h914dp-normal-long-notround-any-420dpi-keyshidden-nonav", application = android.app.Application::class)
class AssistantPictures : Pictures() {
    private val ai = AiServer()
    private val people = mutableListOf<SignedIn>()
    private fun signed(account: Account) = ai.person(account).also { people += it }
    @After fun stop() { people.forEach { it.scope.cancel() }; ai.server.close() }

    private val clients = listOf(AiClient("4", "Cedar Test Cafe"), AiClient("5", "Blue Test Gym"), AiClient("6", "White Test Shop"))
    private val question = AiMessage("m1", "user", "Write three captions for the winter menu, and a small plan for the week.")
    private val answer = AiMessage("m2", content = """
        ## Three captions

        1. **Warm cups, cold days.** The winter menu is here.
        2. *One table, many stories.* Come before the snow does.
        3. Cinnamon, orange, and a little time for yourself.

        | Day | Post | Time |
        |---|---|---|
        | Monday | Photo of the new cake | 18:00 |
        | Thursday | Reel from the kitchen | 20:00 |

        > Keep the first line short.

        ```
        #winter #menu
        ```

        See [the guide](https://www.example.com/guide).
    """.trimIndent(), durationMs = 8200)

    private fun chat(name: String, account: Account, vararg messages: AiMessage, isWork: Boolean = false, client: AiClient? = null, id: String? = "c1", prepare: Talk.() -> Unit = {}) {
        val person = signed(account)
        val talk = Talk(person, person.assistant, isWork)
        if (id != null) talk.take(AiHistory(AiChat(id, "Winter menu", client?.id), messages.toList()))
        talk.client = client
        talk.prepare()
        picture(name) { AssistantContent(talk, person.access, isWork, clients, null, ChatActions()) }
    }

    @Test fun welcome() = chat("d13-welcome", designer, id = null)
    @Test fun writingKurdish() = chat("d13-writing-kurdish", designer, id = null) { words = "سڵاو، سێ بیرۆکەم بۆ پۆستی ئەم هەفتەیە پێ بڵێ" }
    @Test fun welcomeOfClient() = chat("d13-welcome-client", client, id = null)
    @Test @Config(fontScale = 1.5f) fun welcomeLarge() = chat("d13-welcome-large", designer, id = null)
    @Test fun work() = chat("d13-work", admin, id = null, isWork = true)
    @Test fun workChosen() = chat("d13-work-chosen", designer, id = null, isWork = true, client = clients[0]) { words = "A caption for Friday"; making = AiMaking.Picture }
    @Test fun answered() = chat("d13-answer", designer, question, answer)
    @Test @Config(fontScale = 1.5f) fun answeredLarge() = chat("d13-answer-large", client, question, answer)
    @Test fun answeredKurdish() = chat("d13-answer-kurdish", admin, AiMessage("m1", "user", "سێ دەقی کورت بنووسە بۆ لیستی زستان"), AiMessage("m2", content = "### دەقەکان\n\n- **گەرمی زستان** لەگەڵ ئێمە\n- قاوەیەک و چیرۆکێک\n- کاتێک بۆ خۆت\n\n1. دووشەممە: وێنە\n2. پێنجشەممە: ڤیدیۆ", durationMs = 3100), isWork = true, client = clients[0])
    @Test fun `the kind of a talk is chosen before it begins`() {
        chat("d13-work-begun", designer, question, answer, isWork = true, client = clients[0])
        rule.onNodeWithText("Client").assertDoesNotExist()
        rule.onNodeWithText("Chat").assertDoesNotExist()
        rule.onNodeWithContentDescription("New talk").assertExists()
    }
    @Test fun answering() = picture("d13-answering", wait = 3_000) { androidx.compose.foundation.layout.Box(Modifier) { AnswerGlow(isAnswering = true, isCalm = false) } }
    @Test fun alertsQuestion() { val person = signed(designer); picture("d13-alerts-question") { com.violakrd.workspace.ui.profile.AlertsQuestion(person.account.name, {}) {} }; rule.onNodeWithText("Enable Notifications").assertExists() }
    @Test fun stopped() = chat("d13-stopped", designer, question, answer.copy(id = null, content = "Warm cups, cold")) { problem = "Response stopped." }
    @Test fun files() = chat("d13-files", designer, question.copy(attachments = listOf(AiFile("f1", "menu of the winter.pdf", "application/pdf"))), AiMessage("m2", content = "Your file is ready.")) {
        files += Added("photo.jpg", true, null)
        files += Added("prices.xlsx", false, null, AiFile("f3", "prices.xlsx", "application/octet-stream", processingError = true))
    }

    private fun until(isTrue: () -> Boolean) = until("the answers", isTrue)

    private val chats = """{"conversations":[
        {"id":"c1","title":"Winter menu captions","updatedAt":"2026-12-28T10:00:00Z"},{"id":"c2","title":"ڕیکلامی نوێ بۆ کافێ","workspaceClientId":"4","updatedAt":"2026-12-27T10:00:00Z"},
        {"id":"c3","title":"A long question about the opening day, the photos, the reel and what to write under all of them","updatedAt":"2026-12-21T10:00:00Z"},
        {"id":"c4","title":"Names for a gym","workspaceClientId":"5","updatedAt":"2026-12-20T10:00:00Z"},{"id":"c5","title":"Email to a supplier","updatedAt":"2026-12-19T10:00:00Z"},{"id":"c6","title":"Ideas","updatedAt":"2026-12-18T10:00:00Z"}]}"""

    private fun recent(name: String, answer: String?, code: Int = 200) {
        if (answer != null) ai.answer("GET /api/conversations", answer, code)
        val model = signed(designer).assistant
        model.chats.refresh()
        until { !model.chats.loading && (model.chats.value != null || model.chats.error != null) }
        picture(name) { RecentChatsContent(model.chats, clients, {}, {}, {}, {}, {}) }
    }
    @Test fun recentChats() = recent("d13-recent", chats)
    @Test @Config(fontScale = 1.5f) fun recentLarge() = recent("d13-recent-large", chats)
    @Test fun recentEmpty() = recent("d13-recent-empty", """{"conversations":[]}""")
    @Test fun recentProblem() = recent("d13-recent-problem", """{"error":"Viola AI is resting. Try again soon."}""", 500)

    private val memories = listOf(AiMemory("/style.md", "3", isShared = true), AiMemory("/clients/4/brand.md", "1"), AiMemory("/work/تێبینی.md", "2"))
    @Test fun memory() = picture("d13-memory") { AiList("Memory", {}) { item { MemoryList(memories, null, {}, {}, {}) } } }
    @Test fun memoryEmpty() = picture("d13-memory-empty") { AiList("Memory", {}) { item { MemoryList(emptyList(), null, {}, {}, {}) } } }

    private fun developer(name: String, account: Account) {
        ai.answer("GET /api/api-keys", """{"keys":[{"id":"k1","name":"My agent","prefix":"test_ab12","scopes":["chat:read","chat:write"],"expiresAt":"2027-03-20T10:00:00Z"},{"id":"k2","name":"Old tool","prefix":"test_cd34","scopes":["memory:read"],"revokedAt":"2026-12-01T10:00:00Z"}]}""")
        val person = signed(account)
        val keys = com.violakrd.workspace.session.Remote(person) { person.workspace.assistant.keys() }
        keys.refresh()
        until { keys.value != null }
        picture(name) { DeveloperContent(keys, person.access, listOf("MCP address" to "https://workspace.example/mcp", "API description" to "https://workspace.example/api/openapi"), {}, {}, {}, { ProviderSettings(person); Manners(person) }, {}) }
    }
    @Test fun developerOfStaff() = developer("d13-developer", designer)
    @Test fun developerOfAdmin() = developer("d13-developer-admin", admin)

    private fun administration(name: String, part: AiAdminPart) {
        ai.answer("GET /api/admin/users", """{"users":[
            {"id":"1","email":"rona@example.com","displayName":"Rona Test","role":"SUPER_ADMIN","status":"APPROVED","_count":{"conversations":21,"memoryFiles":4}},
            {"id":"2","email":"lana@example.com","displayName":"Lana Test","role":"STAFF","status":"PENDING","_count":{"conversations":0,"memoryFiles":0}},
            {"id":"3","email":"karo@example.com","displayName":"کارۆ تێست","role":"STAFF","status":"SUSPENDED","_count":{"conversations":3,"memoryFiles":1}}]}""")
        ai.answer("GET /clients-calendar/workspace/ai-directory", """{"roles":[{"slug":"designer","name":"Designer"},{"slug":"super-admin","name":"Super Admin"},{"slug":"client","name":"Client"},{"slug":"ai-no-client-info","name":"Hidden"}],"users":[]}""")
        ai.answer("GET /api/admin/settings", """{"modelDefaults":{"global":"test/large","roles":{"client":"test/small"},"users":{"2":"test/small"},"work":{"roles":{},"users":{}},"backup":"other/plain"},"ninerouterBaseUrl":"https://ai.example.com/v1","maskedKey":"te...st"}""")
        ai.answer("GET /api/admin/models", """{"models":[{"id":"test/large","name":"Test Large","contextSize":200000,"isActive":true,"used":120},{"id":"test/small","name":"Test Small","contextSize":128000,"isActive":true,"used":14},{"id":"other/plain","isActive":true},{"id":"other/old","name":"Old one","isActive":false}]}""")
        ai.answer("GET /api/admin/plugins", """{"enabled":true,"roles":["designer"],"keys":[{"id":"main"},{"id":"second"}]}""")
        ai.answer("GET /api/admin/usage", """{"summary":{"totalRequests":1240,"totalPromptTokens":3400000,"totalCompletionTokens":210000,"totalCost":12.5},
            "byModel":[{"modelId":"test/large","promptTokens":3000000,"completionTokens":180000,"totalTokens":3180000,"costEstimate":11.2,"requestCount":900},{"modelId":"test/small","promptTokens":400000,"completionTokens":30000,"totalTokens":430000,"costEstimate":1.3,"requestCount":340}],
            "byUser":[{"user":{"displayName":"Rona Test","email":"rona@example.com"},"promptTokens":3400000,"completionTokens":210000,"totalTokens":3610000,"costEstimate":12.5,"requestCount":1240}]}""")
        ai.answer("GET /api/clients", """{"clients":[{"id":"1","name":"Cedar Test Cafe","slug":"cedar-test","isShared":true},{"id":"2","name":"Blue Test Gym","slug":"blue-test"}]}""")
        val person = signed(admin)
        val model = AiAdminModel(person)
        model.load(part)
        until {
            when (part) {
                AiAdminPart.Users, AiAdminPart.Memory -> model.people.value != null && model.directory.value != null
                AiAdminPart.Models -> model.models.value != null && model.settings.value != null && model.people.value != null && model.directory.value != null
                AiAdminPart.Clients -> person.assistant.folders.value != null
                AiAdminPart.Usage -> model.usage.value != null
                AiAdminPart.Plugins -> model.plugin.value != null && model.directory.value != null
                AiAdminPart.Settings -> model.settings.value != null && model.models.value != null
            }
        }
        picture(name) { AiAdminContent(person, model, part, {}, {}) }
    }
    @Test fun users() = administration("d13-admin-users", AiAdminPart.Users)
    @Test @Config(fontScale = 1.5f) fun usersLarge() = administration("d13-admin-users-large", AiAdminPart.Users)
    @Test @Config(qualifiers = "w411dp-h2100dp-normal-long-notround-any-420dpi-keyshidden-nonav") fun models() = administration("d13-admin-models", AiAdminPart.Models)
    @Test fun folders() = administration("d13-admin-clients", AiAdminPart.Clients)
    @Test fun usage() = administration("d13-admin-usage", AiAdminPart.Usage)
    @Test fun plugins() = administration("d13-admin-plugins", AiAdminPart.Plugins)
    @Test fun settings() = administration("d13-admin-settings", AiAdminPart.Settings)

    @Test fun boardText() = picture("d13-board-text") {
        FormBody("Write with Viola AI", "Add to the board", null, false, {}, {}) {
            WriteFields(listOf(AiModel("test/large", "Test Large"), AiModel("test/small", "Test Small")), AiModel("test/large", "Test Large"), {}, "A short welcome for the opening day", {}, "Come in. The first coffee is on us.", {}, false, null) {}
        }
    }
}
