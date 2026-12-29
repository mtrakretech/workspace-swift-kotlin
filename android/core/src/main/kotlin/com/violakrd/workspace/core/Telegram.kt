package com.violakrd.workspace.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/** Messages about production in Telegram. Only super admins come here. */
public class Telegram internal constructor(private val http: WorkspaceHttp) {
    public suspend fun page(deliveries: Int = 1): TelegramPage = http.page("settings/telegram", TelegramPage.serializer(), mapOf("page" to "$deliveries"))

    /** The page that comes after a change carries the server's words about it, and the chats that it found. */
    private suspend fun then(change: suspend () -> Unit): TelegramPage {
        change()
        return page().also { page -> page.flash?.error?.let { throw WorkspaceError.NotAllowed(it) } }
    }

    public suspend fun save(setup: TelegramSetup): TelegramPage = then { http.put("settings/telegram", setup.body()) }
    public suspend fun verify(): TelegramPage = then { http.post("settings/telegram/verify") }
    public suspend fun discover(): TelegramPage = then { http.post("settings/telegram/discover") }

    public suspend fun save(place: TelegramPlace): TelegramPage = then {
        if (place.id == 0) http.post("settings/telegram/destinations", place.body()) else http.put("settings/telegram/destinations/${place.id}", place.body())
    }
    public suspend fun remove(place: TelegramPlace): TelegramPage = then { http.delete("settings/telegram/destinations/${place.id}") }
    public suspend fun test(place: TelegramPlace): TelegramPage = then { http.post("settings/telegram/destinations/${place.id}/test") }

    public suspend fun save(layout: TelegramLayout): TelegramPage = then {
        if (layout.id == 0) http.post("settings/telegram/templates", layout.body()) else http.put("settings/telegram/templates/${layout.id}", layout.body())
    }
    public suspend fun preview(layout: TelegramLayout): TelegramPreview =
        WorkspaceJson.decodeFromJsonElement(TelegramPreview.serializer(), http.post("settings/telegram/preview", layout.sample()))
    public suspend fun test(layout: TelegramLayout, place: Int): TelegramPage = then { http.post("settings/telegram/destinations/$place/template-test", layout.sample()) }

    public suspend fun saveNames(user: Int, names: List<String>): TelegramPage = then { http.put("settings/telegram/users/$user/usernames", names(names)) }
    public suspend fun addNames(users: Set<Int>, names: List<String>): TelegramPage =
        then { http.post("settings/telegram/users/bulk-usernames", JsonObject(names(names) + ("user_ids" to JsonArray(users.map(::JsonPrimitive))))) }
    public suspend fun clearNames(): TelegramPage = then { http.post("settings/telegram/users/clear-assignments", JsonObject(mapOf("confirmed" to JsonPrimitive(true)))) }
    public suspend fun retry(delivery: Int): TelegramPage = then { http.post("settings/telegram/deliveries/$delivery/retry") }

    private fun names(names: List<String>) = JsonObject(mapOf("telegram_usernames" to JsonArray(names.map(::JsonPrimitive))))

    public companion object {
        private val form = Regex("@[A-Za-z][A-Za-z0-9_]{4,31}")
        /** Names as they were typed, each with its @. */
        public fun names(text: String): List<String> = text.split(Regex("[\\s,]+")).filter { it.isNotEmpty() }.map { if (it.startsWith("@")) it else "@$it" }.distinct()
        public fun problem(names: List<String>): String? = when {
            names.size > 10 -> "One person can have 10 names."
            else -> names.firstOrNull { !form.matches(it) }?.let { "$it is not a Telegram name. They have 5 to 32 letters, numbers or _." }
        }
    }
}

@Serializable
public data class TelegramRules(val editing: String = "both", val posted: String = "both", val cancelled: String = "both")
@Serializable
public data class TelegramConfig(
    @Serializable(with = LooseBoolean::class) val enabled: Boolean = false, @Serializable(with = LooseBoolean::class) @SerialName("has_token") val hasToken: Boolean = false, @SerialName("bot_username") val bot: String? = null, val rules: TelegramRules = TelegramRules(),
    @SerialName("max_attempts") val attempts: Int = 5, @SerialName("delay_seconds") val delay: Int = 60, @SerialName("date_condition") val dates: String = "any",
    @SerialName("worker_heartbeat") val lastBeat: String? = null, @SerialName("notification_method") val method: String = "existing", @SerialName("production_destination_ids") val teamPlaces: List<Int> = emptyList(),
)
@Serializable
public data class TelegramChanges(@SerialName("combine_changes") val combine: Boolean = false, @SerialName("notify_date") val dates: Boolean = false, @SerialName("notify_xam") val xam: Boolean = false)
@Serializable
public data class TelegramText(val text: String = "", val direction: String = "ltr")
internal object TelegramTexts : PhpMapSerializer<TelegramText>(TelegramText.serializer())
@Serializable
public data class TelegramMessages(@Serializable(with = TelegramTexts::class) val templates: Map<String, TelegramText> = emptyMap(), @Serializable(with = LooseBoolean::class) val silent: Boolean = false, @Serializable(with = LooseBoolean::class) @SerialName("disable_link_preview") val hidesLinks: Boolean = true)

private val chatForm = Regex("-?[1-9]\\d*|@[A-Za-z][A-Za-z0-9_]{4,}")

@Serializable
public data class TelegramPlace(
    val id: Int = 0, val name: String = "", val type: String = "group", @Serializable(with = LooseText::class) @SerialName("chat_id") val chat: String = "", @SerialName("thread_id") val topic: Int = 0,
    @Serializable(with = LooseBoolean::class) val enabled: Boolean = true, @SerialName("telegram_saved_template_id") val layout: Int? = null,
) {
    val problem: String? get() = when {
        name.isBlank() -> "Write a name."
        !chatForm.matches(chat.trim()) -> "Write the chat's number, or a public channel's @name."
        type == "private" && chat.trim().toLongOrNull()?.let { it > 0 } != true -> "Private messages need a numeric user chat ID. The user must first start the bot."
        else -> null
    }
    internal fun body() = buildJsonObject {
        put("name", JsonPrimitive(name.trim())); put("type", JsonPrimitive(type)); put("chat_id", JsonPrimitive(chat.trim()))
        put("thread_id", if (topic > 0) JsonPrimitive(topic) else JsonNull); put("enabled", JsonPrimitive(enabled))
        put("telegram_saved_template_id", layout?.let(::JsonPrimitive) ?: JsonNull)
    }
}

@Serializable
public data class TelegramLayout(val id: Int = 0, val name: String = "", val template: String = NEW, val direction: String = "ltr", val type: String = "text") {
    val problem: String? get() = when {
        name.isBlank() -> "Write the layout's name."
        template.isBlank() -> "The message is empty."
        template.split("```").size % 2 == 0 -> "Close each table block with three backticks."
        else -> null
    }
    internal fun body() = texts("name" to name.trim(), "template" to template, "direction" to direction, "type" to type)
    internal fun sample() = texts("message_template" to template, "language" to "en", "direction" to direction, "type" to type)

    public companion object {
        public const val NEW: String = "🎬 *Production Team update*\n\n*Client:* {{client}}\n*User:* {{user}}\n*Telegram user:* {{telegram_users}}\n*Date:* {{date_display}}\n*XAM:* {{xam_icon}}\n*XAM Note:* {{xam_note}}\n\n*Edited:* {{edited_row}}\n*Posted:* {{posted_row}}\n*Canceled:* {{canceled_row}}\n\n{{url}}"
        public const val STATUS: String = "Client: {{client}}\nDate: {{date_display}}\nXAM: {{xam_icon}}\nEdited: {{edited_icon}}\nPosted: {{posted_icon}}\nCanceled: {{canceled_icon}}"
        public const val TABLE: String = "🎬 *Production update*\n*Client:* {{client}}\n*Date:* {{date}}\n*User:* {{user}}\n*Time:* {{time}}\n\n```\nSTATUS   | CURRENT\nEdited   | {{edited}}\nPosted   | {{posted}}\nCanceled | {{canceled}}\n```\n\n{{changes}}\n{{url}}"
        public const val SHORT: String = "🔔 *{{client}}* · {{date}}\n{{changes}}\n👤 {{user}} · {{time}}\n{{url}}"
        public const val TABLE_BLOCK: String = "STATUS   | CURRENT\nEdited   | {{edited}}\nPosted   | {{posted}}\nCanceled | {{canceled}}"
        public val words: List<String> = listOf(
            "client", "month", "row", "recording", "date", "date_display", "xam", "xam_icon", "xam_note", "user", "telegram_users", "time", "timezone", "changes", "edited", "posted", "canceled",
            "edited_icon", "posted_icon", "canceled_icon", "edited_row", "posted_row", "canceled_row", "edited_time", "posted_time", "canceled_time", "url",
        )
    }
}

@Serializable
public data class TelegramPerson(val id: Int, val name: String = "", val email: String = "", @Serializable(with = LooseBoolean::class) @SerialName("is_active") val isActive: Boolean = false, @SerialName("telegram_usernames") val names: List<String>? = null)
@Serializable
public data class TelegramChat(@Serializable(with = LooseText::class) @SerialName("chat_id") val id: String = "", val name: String = "", val type: String = "group")

@Serializable
public data class TelegramDelivery(
    val id: Int, @SerialName("destination_name") val place: String = "", val status: String = "", val attempts: Int = 0, @SerialName("created_at") val madeAt: String = "",
    @SerialName("sent_at") val sentAt: String? = null, @SerialName("last_error") val error: String? = null, val event: Event? = null,
) {
    @Serializable public data class Event(val kind: String = "", @Serializable(with = LoosePayload::class) val payload: Payload = Payload())
    @Serializable public data class Payload(val client: String? = null, val actor: String? = null, @SerialName("recorded_at") val day: String? = null)
}
/** PHP writes an empty one as a list. */
internal object LoosePayload : kotlinx.serialization.json.JsonTransformingSerializer<TelegramDelivery.Payload>(TelegramDelivery.Payload.serializer()) {
    override fun transformDeserialize(element: kotlinx.serialization.json.JsonElement): kotlinx.serialization.json.JsonElement = element as? JsonObject ?: JsonObject(emptyMap())
}
@Serializable
public data class TelegramDeliveries(val data: List<TelegramDelivery> = emptyList(), @SerialName("current_page") val page: Int = 1, @SerialName("next_page_url") val next: String? = null)
internal object TelegramCounts : PhpMapSerializer<Int>(Int.serializer())

@Serializable
public data class TelegramPage(
    val config: TelegramConfig = TelegramConfig(), val changeConfig: TelegramChanges = TelegramChanges(), val messageConfig: TelegramMessages = TelegramMessages(),
    @SerialName("destinations") val places: List<TelegramPlace> = emptyList(), @SerialName("savedTemplates") val layouts: List<TelegramLayout> = emptyList(), val users: List<TelegramPerson> = emptyList(),
    val productionTemplateDefault: String = TelegramLayout.NEW, @SerialName("discoveredChats") val chats: List<TelegramChat> = emptyList(),
    @Serializable(with = TelegramCounts::class) val counts: Map<String, Int> = emptyMap(), val deliveries: TelegramDeliveries = TelegramDeliveries(), val flash: Flash? = null,
)

@Serializable
public data class TelegramPreview(val html: String? = null, val image: String? = null)

/** What the Setup page changes, all saved together. A token goes one way: it is never shown again. */
public data class TelegramSetup(val config: TelegramConfig, val changes: TelegramChanges, val silent: Boolean, val hidesLinks: Boolean, val token: String = "", val removesToken: Boolean = false) {
    public constructor(page: TelegramPage) : this(page.config, page.changeConfig, page.messageConfig.silent, page.messageConfig.hidesLinks)

    val problem: String? get() = when {
        token.isNotBlank() && !tokenForm.matches(token.trim()) -> "This is not a bot token from BotFather."
        config.delay !in 0..86_400 -> "The longest delay is 24 hours."
        config.attempts !in 1..10 -> "From 1 to 10 attempts."
        config.enabled && (removesToken || token.isBlank() && !config.hasToken) -> "Save a bot token before turning the messages on."
        else -> null
    }
    internal fun body() = buildJsonObject {
        put("enabled", JsonPrimitive(config.enabled)); if (token.isNotBlank()) put("bot_token", JsonPrimitive(token.trim())); put("clear_token", JsonPrimitive(removesToken))
        put("rules", encoded(TelegramRules.serializer(), config.rules)); put("max_attempts", JsonPrimitive(config.attempts)); put("delay_seconds", JsonPrimitive(config.delay))
        put("date_condition", JsonPrimitive(config.dates)); put("notification_method", JsonPrimitive(config.method)); put("production_destination_ids", JsonArray(config.teamPlaces.map(::JsonPrimitive)))
        encoded(TelegramChanges.serializer(), changes).forEach { (name, value) -> put(name, value) }
        put("silent", JsonPrimitive(silent)); put("disable_link_preview", JsonPrimitive(hidesLinks))
    }
    private companion object { val tokenForm = Regex("\\d{5,}:[A-Za-z0-9_-]{20,}") }
}
