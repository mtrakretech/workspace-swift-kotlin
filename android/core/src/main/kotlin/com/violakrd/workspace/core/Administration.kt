package com.violakrd.workspace.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.MultipartBody

/** The pages for the people who run the workspace. The server lets only them in. */
public class Administration internal constructor(private val http: WorkspaceHttp) {
    // People

    public suspend fun users(): UsersPage = http.page("users", UsersPage.serializer())
    public suspend fun fingerprintPeople(): List<FingerprintPerson> = http.get("workspace/attendance/employees", FingerprintPeople.serializer()).employees

    /** Saves an account. A new picture goes after it by itself, so that a refused picture does not cost the rest. */
    public suspend fun save(user: UserDraft) {
        if (user.id == null) {
            http.write("POST", "users", user.form())
            return
        }
        http.put("users/${user.id}", user.body())
        user.photo?.let { http.write("POST", "users/${user.id}", MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("_method", "PUT").addFormDataPart("avatar", it.name, it.body()).build()) }
    }

    /** The server answers a refusal the same way as a success here, so the list says which one it was. */
    public suspend fun delete(user: WorkspaceUser): UsersPage {
        http.delete("users/${user.id}")
        return users().also { page -> if (page.users.any { it.id == user.id }) throw WorkspaceError.NotAllowed("This account could not be deleted.") }
    }

    public suspend fun adPages(user: Int): AdPages = http.get("workspace/meta-ads/users/$user", AdPages.serializer())
    public suspend fun saveAdPages(user: Int, pages: Set<String>) { http.post("workspace/meta-ads/users/$user", list("page_ids", pages.map(::JsonPrimitive))) }

    // Roles

    public suspend fun roles(): RolesPage = http.page("roles", RolesPage.serializer())
    public suspend fun save(role: RoleDraft) { if (role.id == null) http.post("roles", role.body()) else http.put("roles/${role.id}", role.body()) }
    public suspend fun delete(role: WorkspaceRole): RolesPage {
        http.delete("roles/${role.id}")
        return roles().also { page -> if (page.roles.any { it.id == role.id }) throw WorkspaceError.NotAllowed("This role could not be deleted.") }
    }

    // What happened

    public suspend fun activity(): ActivityPage = http.page("activity-logs", ActivityPage.serializer())
    public suspend fun activity(filter: ActivityFilter, before: Int? = null): ActivityFeed =
        http.get("activity-logs/feed", ActivityFeed.serializer(), filter.query() + ("before_id" to before?.toString()))

    // The words and colours of the calendar

    public suspend fun calendarLook(): CalendarLook = http.page("settings", CalendarLook.serializer())
    /** Only what was changed is sent, so that two people can work here. */
    public suspend fun saveCalendarLook(changes: Map<String, String>) { http.put("settings", JsonObject(changes.mapValues { JsonPrimitive(it.value) })) }

    // Mail

    public suspend fun mail(): MailPage = http.get("workspace/mail-settings", MailPage.serializer())
    public suspend fun save(mail: MailSettings, password: String): MailPage {
        http.post("workspace/mail-settings", mail.body(password))
        return mail()
    }
    public suspend fun testMail(email: String) { http.post("workspace/mail-settings/test", texts("email" to email.trim())) }

    // The browser tab and link previews

    public suspend fun seo(): SeoSettings = http.get("workspace/seo", SeoSettings.serializer())
    public suspend fun save(seo: SeoSettings, icon: Upload?, image: Upload?): SeoSettings =
        WorkspaceJson.decodeFromJsonElement(SeoSettings.serializer(), http.write("POST", "workspace/seo", seo.form(icon, image)))

    // Branding and the look of each section

    public suspend fun branding(): WorkspaceBrand = http.get("workspace/branding", WorkspaceBrand.serializer())
    public suspend fun save(brand: WorkspaceBrand): WorkspaceBrand = brand(http.post("workspace/branding", brand.body()))
    public suspend fun saveLogo(logo: Upload): WorkspaceBrand =
        brand(http.write("POST", "workspace/branding/logo", MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("logo", logo.name, logo.body()).build()))
    private fun brand(answer: kotlinx.serialization.json.JsonElement) = WorkspaceJson.decodeFromJsonElement(WorkspaceBrand.serializer(), answer)

    public suspend fun looks(): Map<String, SectionLook> = http.get("workspace/appearance", SectionLooks.serializer()).sections
    public suspend fun save(section: String, look: SectionLook): Map<String, SectionLook> = looks(JsonObject(texts("section" to section) + ("values" to look.body())))
    public suspend fun resetLook(section: String): Map<String, SectionLook> = looks(JsonObject(texts("section" to section) + ("reset" to JsonPrimitive(true))))
    private suspend fun looks(body: JsonObject) = WorkspaceJson.decodeFromJsonElement(SectionLooks.serializer(), http.post("workspace/appearance", body)).sections

    // Announcements

    public suspend fun announcements(before: Int? = null): AnnouncementList = http.get("workspace/notifications/campaigns", AnnouncementList.serializer(), mapOf("before" to before?.toString()))
    public suspend fun announcement(id: Int): AnnouncementDetails = http.get("workspace/notifications/campaigns", AnnouncementDetails.serializer(), mapOf("id" to "$id"))
    /** [attempt] stays the same when the same words are sent again after a lost answer, so nobody gets them twice. */
    public suspend fun announce(notice: AnnouncementDraft, attempt: String): Announced =
        WorkspaceJson.decodeFromJsonElement(Announced.serializer(), http.post("workspace/notifications/send", notice.body(attempt)))

    public suspend fun reminderWords(): ReminderWords = http.get("workspace/notifications/reminder-settings", ReminderWords.serializer())
    public suspend fun save(words: ReminderWords): ReminderWords =
        WorkspaceJson.decodeFromJsonElement(ReminderWords.serializer(), http.post("workspace/notifications/reminder-settings", encoded(ReminderWords.serializer(), words)))
    public suspend fun dailyMessages(): DailyMessages = http.get("workspace/notifications/daily-settings", DailyMessages.serializer())
    public suspend fun save(messages: List<DailyMessage>): DailyMessages =
        WorkspaceJson.decodeFromJsonElement(DailyMessages.serializer(), http.post("workspace/notifications/daily-settings", list("templates", messages.map { encoded(DailyMessage.serializer(), it) })))
    public suspend fun deliveryHealth(): DeliveryHealth = http.get("workspace/notifications/delivery-health", DeliveryHealth.serializer())

    // Alert sounds. Number 0 is the sound inside the apps.

    public suspend fun sounds(): List<TeamSound> = http.get("workspace/notification-sounds/list", TeamSounds.serializer()).sounds
    public suspend fun addSound(name: String, wave: Upload) {
        http.write("POST", "workspace/notification-sounds", MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("name", name.trim().ifEmpty { "Sound" }.take(80)).addFormDataPart("sound", "sound.wav", wave.body()).build())
    }
    public suspend fun useSound(id: Int) { http.post("workspace/notification-sounds/$id/activate") }
    public suspend fun testSound(id: Int): SoundTest = WorkspaceJson.decodeFromJsonElement(SoundTest.serializer(), http.post("workspace/notification-sounds/$id/test"))
    public suspend fun deleteSound(id: Int) { http.delete("workspace/notification-sounds/$id") }

    public val telegram: Telegram = Telegram(http)
}

internal fun <T> encoded(type: kotlinx.serialization.KSerializer<T>, value: T): JsonObject = AllFields.encodeToJsonElement(type, value).jsonObject
/** Also writes what still has its first value: the server asks for every field. */
private val AllFields = kotlinx.serialization.json.Json(WorkspaceJson) { encodeDefaults = true }
private fun list(name: String, items: List<kotlinx.serialization.json.JsonElement>) = JsonObject(mapOf(name to JsonArray(items)))

// People

private val systemRoles = setOf("super-admin", "employee", "designer", "production-team", "client")

@Serializable
public data class WorkspaceRole(val id: Int, val name: String = "", val slug: String = "", val description: String? = null, val permissions: List<Permission> = emptyList()) {
    /** Nobody changes what a super admin may do. */
    val canEdit: Boolean get() = slug != "super-admin"
    /** The server needs these and keeps them. */
    val canDelete: Boolean get() = slug !in systemRoles
    /** The base role that everybody has. The website does not show it. */
    val isHidden: Boolean get() = slug == "employee"
}

@Serializable
public data class Permission(val id: Int, val name: String = "", val group: String = "")

@Serializable
public data class WorkspaceUser(
    val id: Int, val name: String = "", val email: String = "",
    @Serializable(with = LooseBoolean::class) @SerialName("is_active") val isActive: Boolean = false,
    @Serializable(with = LooseBoolean::class) @SerialName("signup_pending") val isWaiting: Boolean = false,
    @SerialName("avatar_url") val avatarUrl: String? = null,
    @SerialName("client_id") val clientId: Int? = null,
    val client: ClientRef? = null,
    val roles: List<WorkspaceRole> = emptyList(),
    @SerialName("attendance_employee_id") val fingerprintId: String? = null,
) {
    val isClient: Boolean get() = roles.any { it.slug == "client" }
    val isSuperAdmin: Boolean get() = roles.any { it.slug == "super-admin" }
    /** Signed up, proved the email, and waits for a yes. */
    val needsApproval: Boolean get() = isWaiting && !isActive
}

@Serializable
public data class UsersPage(val users: List<WorkspaceUser> = emptyList(), val roles: List<WorkspaceRole> = emptyList(), val clients: List<ClientRef> = emptyList()) {
    val waiting: List<WorkspaceUser> get() = users.filter { it.needsApproval }
    val members: List<WorkspaceUser> get() = users.filter { !it.needsApproval }
    public fun shown(clients: Boolean, active: Boolean?, words: String): List<WorkspaceUser> =
        members.filter { it.isClient == clients && (active == null || it.isActive == active) && "${it.name} ${it.email}".contains(words.trim(), ignoreCase = true) }
}

@Serializable
public data class FingerprintPerson(@SerialName("employee_id") val id: String, val name: String = "")
@Serializable
internal data class FingerprintPeople(val employees: List<FingerprintPerson> = emptyList())

@Serializable
public data class AdPage(@Serializable(with = LooseText::class) @SerialName("page_id") val id: String = "", val page: String? = null, val instagram: String? = null)
@Serializable
public data class AdPages(val pages: List<AdPage> = emptyList(), val selected: List<@Serializable(with = LooseText::class) String> = emptyList())

/** A number that may come with or without quotes. */
internal object LooseText : kotlinx.serialization.json.JsonTransformingSerializer<String>(String.serializer()) {
    override fun transformDeserialize(element: kotlinx.serialization.json.JsonElement): kotlinx.serialization.json.JsonElement =
        if (element is JsonPrimitive) JsonPrimitive(element.contentOrNull.orEmpty()) else element
}

public data class UserDraft(
    val id: Int? = null, val name: String = "", val email: String = "", val password: String = "", val isActive: Boolean = true,
    val roles: Set<Int> = emptySet(), val clientId: Int? = null, val fingerprintId: String? = null, val photo: Upload? = null,
) {
    public constructor(user: WorkspaceUser) : this(user.id, user.name, user.email, "", user.isActive, user.roles.map { it.id }.toSet(), user.clientId, user.fingerprintId)

    /** A client's account has no other role, and any other role ends it being a client's account. */
    public fun toggled(role: Int, clientRole: Int?): UserDraft = when {
        role in roles -> copy(roles = roles - role, clientId = clientId.takeIf { role != clientRole })
        role == clientRole -> copy(roles = setOf(role))
        else -> copy(roles = roles - setOfNotNull(clientRole) + role, clientId = clientId.takeIf { clientRole !in roles })
    }

    public fun problem(clientRole: Int?): String? {
        val isClient = clientRole != null && clientRole in roles
        return when {
            name.isBlank() -> "Write a name."
            !looksLikeEmail(email) -> "Write a full email address."
            id == null && password.length < 6 -> "The password needs at least 6 characters."
            isClient && fingerprintId != null -> "Client accounts cannot be linked to attendance. Choose a staff role or select Not linked."
            id == null && isClient && clientId == null && isActive -> "Choose the client of this account."
            else -> null
        }
    }

    internal fun body(): JsonObject = buildJsonObject {
        put("name", JsonPrimitive(name.trim()))
        put("email", JsonPrimitive(email.trim()))
        put("is_active", JsonPrimitive(isActive))
        put("roles", JsonArray(roles.map(::JsonPrimitive)))
        put("client_id", clientId?.let(::JsonPrimitive) ?: JsonNull)
        put("attendance_employee_id", fingerprintId?.let(::JsonPrimitive) ?: JsonNull)
    }

    internal fun form(): MultipartBody = MultipartBody.Builder().setType(MultipartBody.FORM).apply {
        addFormDataPart("name", name.trim()); addFormDataPart("email", email.trim()); addFormDataPart("password", password)
        addFormDataPart("is_active", if (isActive) "1" else "0")
        for (role in roles) addFormDataPart("roles[]", "$role")
        clientId?.let { addFormDataPart("client_id", "$it") }
        fingerprintId?.let { addFormDataPart("attendance_employee_id", it) }
        photo?.let { addFormDataPart("avatar", it.name, it.body()) }
    }.build()
}

private val emailForm = Regex("""[^\s@]+@[^\s@]+\.[^\s@]+""")
public fun looksLikeEmail(text: String): Boolean = emailForm.matches(text.trim())

// Roles

internal object PermissionGroups : PhpMapSerializer<List<Permission>>(kotlinx.serialization.builtins.ListSerializer(Permission.serializer()))

@Serializable
public data class RolesPage(val roles: List<WorkspaceRole> = emptyList(), @Serializable(with = PermissionGroups::class) val permissions: Map<String, List<Permission>> = emptyMap())

public data class RoleDraft(val id: Int? = null, val name: String = "", val slug: String = "", val description: String = "", val permissions: Set<Int> = emptySet()) {
    public constructor(role: WorkspaceRole) : this(role.id, role.name, role.slug, role.description.orEmpty(), role.permissions.map { it.id }.toSet())

    public fun named(text: String): RoleDraft = copy(name = text, slug = if (id == null) slugOf(text) else slug)
    val problem: String? get() = when {
        name.isBlank() -> "Write the role's name."
        slug.isBlank() -> "Write a short name in small English letters."
        else -> null
    }
    internal fun body() = buildJsonObject {
        put("name", JsonPrimitive(name.trim()))
        if (id == null) put("slug", JsonPrimitive(slug.trim()))
        put("description", description.trim().ifEmpty { null }?.let(::JsonPrimitive) ?: JsonNull)
        put("permissions", JsonArray(permissions.map(::JsonPrimitive)))
    }
    public companion object {
        public fun slugOf(name: String): String = name.lowercase().replace(Regex("\\s+"), "-").replace(Regex("[^a-z0-9-]"), "")
    }
}

// The calendar's words and colours

@Serializable
public data class LookSetting(val value: String? = null)
internal object LookSettings : PhpMapSerializer<LookSetting>(LookSetting.serializer())
internal object LookDefaults : PhpMapSerializer<String>(LooseText)

@Serializable
public data class LookField(val key: String, val label: String = "", val description: String = "", val placeholder: String? = null)
@Serializable
public data class LookGroup(val title: String = "", val fields: List<LookField> = emptyList())
@Serializable
public data class LookSchema(@Serializable(with = LookDefaults::class) val defaults: Map<String, String> = emptyMap(), val textFields: List<LookField> = emptyList(), val colorGroups: List<LookGroup> = emptyList())

@Serializable
public data class CalendarLook(@Serializable(with = LookSettings::class) val settings: Map<String, LookSetting> = emptyMap(), @SerialName("calendarSettingsSchema") val schema: LookSchema = LookSchema()) {
    val values: Map<String, String> get() = schema.defaults.mapValues { (key, first) -> settings[key]?.value?.ifEmpty { null } ?: first }
    public fun with(key: String, value: String): CalendarLook = copy(settings = settings + (key to LookSetting(value)))
    public fun changesFrom(old: CalendarLook): Map<String, String> = values.filter { (key, value) -> value != old.values[key] }
    val problem: String? get() = schema.colorGroups.flatMap { it.fields }.firstOrNull { it.key != OPACITY && !isColor(values[it.key].orEmpty()) }?.let { "${it.label}: a colour looks like #F4E8BE." }
    public companion object { public const val OPACITY: String = "calendar_weekday_opacity" }
}

private val colorForm = Regex("#[0-9a-fA-F]{6}")
public fun isColor(text: String): Boolean = colorForm.matches(text)

// Mail

@Serializable
public data class MailTemplate(val name: String = "", val subject: String = "", val body: String = "")

@Serializable
public data class MailSettings(
    val host: String = "", val port: Int = 587, val username: String = "", val from: String = "", val notify: String? = null,
    val selected: Int = 0, val templates: List<MailTemplate> = emptyList(), @SerialName("password_set") val hasPassword: Boolean = false,
) {
    val problem: String? get() = when {
        host.isBlank() || username.isBlank() -> "Write the SMTP host and username."
        !looksLikeEmail(from) -> "Write the sender's full email address."
        notify.orEmpty().split(',').any { it.isNotBlank() && !looksLikeEmail(it) } -> "One of the administrators' emails is not complete."
        templates.any { it.name.isBlank() || it.subject.isBlank() } -> "Every template needs a name and a subject."
        templates.any { "{{code}}" !in it.body } -> "Templates must contain {{code}}."
        else -> null
    }
    internal fun body(password: String): JsonObject = JsonObject(encoded(serializer(), copy(notify = notify.orEmpty())) - "password_set" + ("password" to JsonPrimitive(password)))
}

@Serializable
public data class MailPage(val settings: MailSettings = MailSettings())

// The browser tab

@Serializable
public data class SeoSettings(
    val title: String = "Viola Workspace", val description: String? = "", val favicon: String? = "", val image: String? = "",
    @SerialName("image_alt") val imageAlt: String? = "", val canonical: String? = "", @SerialName("theme_color") val themeColor: String = "#080808", val robots: String = "noindex",
) {
    val problem: String? get() = when {
        title.isBlank() -> "Write the page title."
        listOf(favicon, image).any { !it.isNullOrBlank() && !it.startsWith("https://") && !it.startsWith("/clients-calendar/workspace/seo-image/") } -> "Use an HTTPS image URL."
        !canonical.isNullOrBlank() && !canonical.startsWith("https://") -> "The canonical URL has to start with https://"
        else -> null
    }
    internal fun form(icon: Upload?, picture: Upload?): MultipartBody = MultipartBody.Builder().setType(MultipartBody.FORM).apply {
        for ((name, value) in listOf("title" to title, "description" to description, "favicon" to favicon, "image" to image, "image_alt" to imageAlt, "canonical" to canonical, "theme_color" to themeColor, "robots" to robots)) addFormDataPart(name, value.orEmpty().trim())
        icon?.let { addFormDataPart("favicon_file", it.name, it.body()) }
        picture?.let { addFormDataPart("image_file", it.name, it.body()) }
    }.build()
}

// Branding

@Serializable
public data class WorkspaceBrand(
    @SerialName("app_name") val name: String = "Viola Workspace",
    @SerialName("app_tagline") val tagline: String? = "Marketing and Technology Agency",
    @SerialName("footer_text") val footer: String? = "",
    @SerialName("primary_color") val primary: String = "#f4e8be", @SerialName("secondary_color") val secondary: String = "#c2c2c2",
    @SerialName("background_color") val background: String = "#0e0e0e", @SerialName("surface_color") val surface: String = "#181818",
    @SerialName("text_color") val text: String = "#f5f5f5", @SerialName("border_color") val border: String = "#373737",
    @SerialName("dashboard_title") val welcome: String? = "{greeting}, {name}!", @SerialName("dashboard_subtitle") val welcomeUnder: String? = "Here's your work overview.",
    @SerialName("dashboard_title_color") val welcomeColor: String = "#f4e8be", @SerialName("dashboard_subtitle_color") val welcomeUnderColor: String = "#a6a6a6",
    @SerialName("dashboard_use_primary") val welcomeUsesPrimary: String = "1",
    @SerialName("header_logo_size") val logoSize: String = "40", @SerialName("header_text_size") val nameSize: String = "13", @SerialName("header_gap") val gap: String = "12",
    @SerialName("header_show_name") val showsName: String = "1", val logo: String? = null,
) {
    val problem: String? get() = when {
        name.isBlank() -> "Write the workspace name."
        logoSize.toIntOrNull() !in 20..52 -> "The logo size goes from 20 to 52."
        nameSize.toIntOrNull() !in 10..22 -> "The name size goes from 10 to 22."
        gap.toIntOrNull() !in 0..24 -> "The spacing goes from 0 to 24."
        listOf(primary, secondary, background, surface, text, border, welcomeColor, welcomeUnderColor).any { !isColor(it) } -> "A colour looks like #F4E8BE."
        else -> null
    }
    internal fun body(): JsonObject = JsonObject(encoded(serializer(), this) - "logo")
    public fun welcome(greeting: String, person: String): String = welcome.orEmpty().replace("{greeting}", greeting).replace("{name}", person)
}

// The look of each section

@Serializable
public data class SectionLook(
    val background: String = "#0e0e0e", val surface: String = "#181818", val text: String = "#f5f5f5", val muted: String = "#a6a6a6", val border: String = "#373737",
    val accent: String = "#f4e8be", @SerialName("accent_text") val accentText: String = "#191919", val opacity: Int = 100,
    val title: String? = "", val description: String? = "", @SerialName("use_palette") val usesPalette: Boolean = false,
    @Serializable(with = LookDefaults::class) val tokens: Map<String, String> = emptyMap(), @Serializable(with = LookDefaults::class) val copy: Map<String, String> = emptyMap(),
) {
    val colors: List<Pair<String, String>> get() = listOf("background" to background, "surface" to surface, "text" to text, "muted" to muted, "border" to border, "accent" to accent, "accent text" to accentText)
    public fun with(name: String, color: String): SectionLook = when (name) {
        "background" -> copy(background = color); "surface" -> copy(surface = color); "text" -> copy(text = color); "muted" -> copy(muted = color)
        "border" -> copy(border = color); "accent" -> copy(accent = color); else -> copy(accentText = color)
    }
    /** Below 4.5 to 1 words are hard to read. */
    val isHardToRead: Boolean get() = contrast(text, background) < 4.5 || contrast(accentText, accent) < 4.5
    internal fun body(): JsonObject = JsonObject(encoded(serializer(), this) + ("tokens" to texts(*tokens.filterValues { it.isNotBlank() }.toList().toTypedArray())) + ("copy" to texts(*copy.toList().toTypedArray())))

    public companion object {
        public val sections: List<Pair<String, List<Pair<String, String>>>> = listOf(
            "Workspace & account" to listOf("workspace" to "Workspace", "dashboard" to "Dashboard", "profile" to "Profile", "assets" to "Client Assets", "inspiration" to "Inspiration", "font-studio" to "Font Studio"),
            "Planning & operations" to listOf("calendar" to "Calendar", "tasks" to "Tasks", "production" to "Production", "reports" to "Reports", "clients" to "Clients"),
            "AI & client tools" to listOf("ai" to "Viola AI", "logo-brief" to "Logo Brief", "social-brief" to "Social Brief", "reviews" to "Google Reviews", "branding" to "Branding Presentation", "monthly-report" to "Monthly Reports", "bio-link" to "Bio Link"),
            "Administration" to listOf("users" to "Users", "roles" to "Roles", "telegram" to "Telegram", "activity" to "Activity Log"),
        )
        public fun contrast(one: String, other: String): Double {
            fun light(color: String): Double {
                if (!isColor(color)) return 0.0
                val (red, green, blue) = color.drop(1).chunked(2).map { (it.toInt(16) / 255.0).let { part -> if (part <= 0.04045) part / 12.92 else Math.pow((part + 0.055) / 1.055, 2.4) } }
                return red * 0.2126 + green * 0.7152 + blue * 0.0722
            }
            val first = light(one); val second = light(other)
            return (maxOf(first, second) + 0.05) / (minOf(first, second) + 0.05)
        }
    }
}
internal object SectionLookMap : PhpMapSerializer<SectionLook>(SectionLook.serializer())
@Serializable
internal data class SectionLooks(@Serializable(with = SectionLookMap::class) val sections: Map<String, SectionLook> = emptyMap())

// Announcements

public enum class Audience(public val key: String, public val words: String) {
    Everyone("everyone", "All workspace users"), Employees("employees", "Employees"), Clients("clients", "Clients");
    public companion object {
        /** Older and automatic messages have other groups too. */
        public fun words(key: String): String = entries.firstOrNull { it.key == key }?.words
            ?: when (key) { "task-update" -> "Automatic / task / reminder"; "attendance-request" -> "Attendance request"; else -> key }
    }
}

public data class AnnouncementDraft(val audience: Audience = Audience.Everyone, val title: String = "", val message: String = "") {
    val isReady: Boolean get() = title.isNotBlank() && message.isNotBlank()
    internal fun body(attempt: String) = texts("title" to title.trim(), "message" to message.trim(), "audience" to audience.key, "sound" to "chime", "requestId" to attempt)
}

@Serializable
public data class Announced(val id: Int = 0, val recipientCount: Int = 0, val queuedDevices: Int? = null)
@Serializable
public data class SentAnnouncement(val id: Int, val title: String = "", val body: String = "", val audience: String = "", @SerialName("recipient_count") val people: Int? = null, @SerialName("created_at") val sentAt: String = "")
@Serializable
public data class AnnouncementList(val items: List<SentAnnouncement> = emptyList(), val nextBefore: Int? = null)
@Serializable
public data class AnnouncementDetails(val recipients: List<Reader> = emptyList(), val deliveries: List<Delivery> = emptyList()) {
    @Serializable public data class Reader(val id: Int, val name: String = "", val readAt: String? = null, val message: String = "")
    @Serializable public data class Delivery(val platform: String = "", val status: String = "", val total: Int = 0)
}

@Serializable
public data class ReminderWords(val title: String = "", val message: String = "", val sound: String = "chime", val push: Boolean = true)
@Serializable
public data class DailyMessage(val id: String, val enabled: Boolean = false, val time: String = "", val role: String = "", val title: String = "", val description: String = "") {
    val isRight: Boolean get() = title.isNotBlank() && description.isNotBlank()
    public companion object {
        public val roles: List<Pair<String, String>> = listOf("viola-staff" to "Viola staff", "designer" to "Designers", "production-team" to "Production team", "manager" to "Managers")
    }
}
@Serializable
public data class DailyMessages(val templates: List<DailyMessage> = emptyList(), val automationEnabled: Boolean = true)
internal object DeviceCounts : PhpMapSerializer<Int>(Int.serializer())
@Serializable
public data class DeliveryHealth(@Serializable(with = DeviceCounts::class) val devices: Map<String, Int> = emptyMap(), val queued: Int = 0, val failed: Int = 0, val recent: List<AnnouncementDetails.Delivery> = emptyList())

@Serializable
public data class TeamSound(val id: Int, val name: String = "", val active: Boolean = false, val durationMs: Int = 0, val size: Long = 0, val url: String? = null)
@Serializable
internal data class TeamSounds(val sounds: List<TeamSound> = emptyList())
@Serializable
public data class SoundTest(val sent: Int = 0, val devices: Int = 0)

/** Makes one quiet or loud recording into the form that both kinds of phone play: one channel, 44 100 points a second. */
public object SoundWave {
    public const val RATE: Int = 44_100
    public const val MOST_SECONDS: Int = 29

    /** [points] holds the channels side by side, as a decoder gives them. */
    public fun wav(points: ShortArray, channels: Int, rate: Int): ByteArray {
        val frames = points.size / channels
        val mono = FloatArray(frames) { frame -> (0 until channels).sumOf { points[frame * channels + it].toInt() }.toFloat() / channels }
        val count = minOf(frames.toLong() * RATE / rate, MOST_SECONDS.toLong() * RATE).toInt()
        val made = FloatArray(count) { place ->
            val at = place.toDouble() * rate / RATE
            val left = at.toInt().coerceAtMost(frames - 1); val right = (left + 1).coerceAtMost(frames - 1)
            (mono[left] + (mono[right] - mono[left]) * (at - left)).toFloat()
        }
        // A quiet file is made louder, so that it can be heard as an alert.
        val peak = made.maxOfOrNull { kotlin.math.abs(it) } ?: 0f
        val gain = if (peak > 0f && peak < 0.89f * 32767) 0.89f * 32767 / peak else 1f
        val out = java.nio.ByteBuffer.allocate(44 + count * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        out.put("RIFF".toByteArray()).putInt(36 + count * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            .putInt(RATE).putInt(RATE * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(count * 2)
        for (point in made) out.putShort((point * gain).toInt().coerceIn(-32768, 32767).toShort())
        return out.array()
    }
}
