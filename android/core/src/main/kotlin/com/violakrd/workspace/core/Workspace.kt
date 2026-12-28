package com.violakrd.workspace.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.LocalDate
import java.time.YearMonth

@Serializable
public data class BootPart<T>(val status: Int = 0, val body: T? = null)

@Serializable
public data class CsrfToken(val token: String = "")

@Serializable
public data class Branding(
    @SerialName("app_name") val appName: String = "Viola Workspace",
    @SerialName("primary_color") val primaryColor: String? = null,
    val logo: String? = null,
)

/** One answer at start instead of four. A part the server could not make is missing. */
@Serializable
public data class Boot(
    val session: BootPart<Session>? = null,
    val csrf: BootPart<CsrfToken>? = null,
    val branding: BootPart<Branding>? = null,
)

@Serializable
public data class PlatformVersion(val oldest: Int = 0, val file: String? = null)

/** `/app-versions.json` at the site's root: the oldest build that may still be used. */
@Serializable
public data class AppVersions(val android: PlatformVersion = PlatformVersion(), val ios: PlatformVersion = PlatformVersion())

@Serializable
private data class CardOrder(val order: List<String> = emptyList())

@Serializable
public data class Finding(
    val id: String = "",
    val title: String = "",
    val subtitle: String = "",
    val url: String = "",
    val category: String = "",
)

@Serializable
private data class Findings(val items: List<Finding> = emptyList())

private fun texts(vararg fields: Pair<String, String>): JsonObject = JsonObject(fields.associate { (name, value) -> name to JsonPrimitive(value) })

/** Every request the screens make, by the name of what a person does. */
public class Workspace(public val http: WorkspaceHttp) {
    public suspend fun boot(): Boot = http.get("workspace/boot", Boot.serializer()).also { boot ->
        boot.csrf?.body?.token?.ifBlank { null }?.let { http.useToken(it) }
    }

    public suspend fun session(): Session = http.get("workspace/session", Session.serializer())

    /** True when the account still waits for an administrator. */
    public suspend fun signIn(email: String, password: String): Boolean =
        http.signIn(email, password)["pending"]?.jsonPrimitive?.booleanOrNull == true

    /** Sends a four digit code to the address. The account is made in [confirmSignUp]. */
    public suspend fun signUp(name: String, email: String, password: String) {
        http.post("workspace/signup", texts("name" to name.trim(), "email" to email.trim().lowercase(), "password" to password, "password_confirmation" to password))
    }

    /** The photo is required. The new account then waits for an administrator. */
    public suspend fun confirmSignUp(code: String, photo: ByteArray) {
        http.write("POST", "workspace/signup/verify", MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("code", code)
            .addFormDataPart("avatar", "profile-photo.jpg", photo.toRequestBody("image/jpeg".toMediaType()))
            .build())
    }

    /** Mails a four digit code when the address belongs to an active account. The answer never says whether it does. */
    public suspend fun startRecovery(email: String) {
        http.post("workspace/recovery", texts("email" to email.trim().lowercase()))
    }

    public suspend fun resetPassword(code: String, password: String) {
        http.post("workspace/recovery/reset", texts("code" to code, "password" to password, "password_confirmation" to password))
    }

    public suspend fun signOut(pushEndpoint: String?): Unit = http.signOut(pushEndpoint)

    public suspend fun versions(): AppVersions = http.getFromSite("app-versions.json", AppVersions.serializer())
    public suspend fun liveMarks(): LiveMarks = http.getFromSite("workspace-live", LiveMarks.serializer())

    public suspend fun dashboard(): DashboardPage = http.page("dashboard", DashboardPage.serializer())
    public suspend fun attendanceToday(): Attendance = http.get("workspace/attendance/today", Attendance.serializer())
    public suspend fun weather(city: City): Weather = http.get("weather/${city.name}", Weather.serializer())

    public suspend fun calendar(month: YearMonth, clientId: Int? = null, personId: Int? = null): CalendarPage = http.page(
        "calendar", CalendarPage.serializer(),
        mapOf("month" to "${month.monthValue}", "year" to "${month.year}", "client_id" to clientId?.toString(), "user_id" to personId?.toString()),
    )

    /** [tellTeam] sends the team a notification that the post is done. It exists for the post day only. */
    public suspend fun finish(task: WorkspaceTask, phase: TaskPhase, notes: String?, tellTeam: Boolean = false) {
        val body = buildJsonObject {
            put("notes", JsonPrimitive(notes?.trim().orEmpty()))
            if (phase == TaskPhase.Post) put("notify_roles", JsonPrimitive(tellTeam))
        }
        when (phase) {
            TaskPhase.Prepare -> http.post("tasks/${task.id}/prepare", body)
            TaskPhase.Production -> http.post("tasks/${task.id}/produce", body)
            TaskPhase.Cgi -> throw WorkspaceError.NotAllowed("A CGI day can no longer be finished.")
            TaskPhase.Post -> http.put("tasks/${task.id}/complete", body)
        }
    }

    public suspend fun reopen(task: WorkspaceTask, phase: TaskPhase) {
        http.put("tasks/${task.id}/revert", buildJsonObject { put("phase", JsonPrimitive(phase.name.lowercase())) })
    }

    public suspend fun setPublished(task: WorkspaceTask, published: Boolean) {
        http.put("tasks/${task.id}/published", buildJsonObject { put("published", JsonPrimitive(published)) })
    }

    public suspend fun add(plan: WorkPlan) {
        http.write("POST", "tasks/batch", plan.body())
    }

    public suspend fun save(edit: WorkEdit) {
        http.write("POST", "tasks/${edit.task.id}", edit.body())
    }

    public suspend fun delete(task: WorkspaceTask) {
        http.delete("tasks/${task.id}")
    }

    public suspend fun add(extra: ExtraWork) {
        http.write("POST", "workspace/over-tasks", extra.body())
    }

    public suspend fun reminderDraft(reminder: Reminder): ReminderDraft = http.get("calendar/reminders/${reminder.id}", ReminderDraft.serializer())

    public suspend fun save(plan: ReminderPlan, canAssign: Boolean) {
        val body = plan.body(canAssign)
        if (plan.id != null) http.put("calendar/reminders/${plan.id}", body) else http.post("calendar/reminders", body)
    }

    public suspend fun finish(reminder: Reminder) {
        http.post("workspace/reminders/${reminder.id}/done")
    }

    public suspend fun deleteReminder(reminder: Reminder) {
        http.delete("calendar/reminders/${reminder.id}")
    }

    public suspend fun production(from: LocalDate, to: LocalDate): ProductionBoard =
        http.page("production-team", ProductionBoard.serializer(), mapOf("start_date" to "$from", "end_date" to "$to"))

    public suspend fun production(client: Int, month: String, page: Int = 1): ProductionMonth =
        http.page("production-team/$client", ProductionMonth.serializer(), mapOf("month" to month, "page" to "$page"))

    /**
     * Saves what was typed into the row that looked like [from], and answers the month as it is now. When somebody else
     * saved that row first, their change stays and this one goes on top of it.
     */
    public suspend fun save(draft: RowDraft, from: RowDraft, position: Int, month: ProductionMonth): ProductionMonth {
        suspend fun read() = production(month.client.id, month.month, month.page)
        suspend fun write(draft: RowDraft) = http.put("production-team/${month.client.id}/entries/$position", draft.body(month.month))
        try {
            write(draft)
        } catch (refused: WorkspaceError.Invalid) {
            val theirs = if ("version" in refused.fields) read().rows.firstOrNull { it.position == position } else null
            write(draft.rebased(from, RowDraft(theirs ?: throw refused)))
        }
        return read()
    }

    public suspend fun addExtraVideo(client: Int, month: String) {
        http.post("production-team/$client/extra", texts("month" to month))
    }

    /** Takes the red number off a section. [through] is the last update the person has seen. */
    public suspend fun markSeen(section: String, through: Int, clientId: Int? = null) {
        http.post("workspace/section-updates", buildJsonObject {
            put("section", JsonPrimitive(section))
            put("through", JsonPrimitive(through))
            if (clientId != null) put("clientId", JsonPrimitive(clientId))
        })
    }

    /** Pass the last [version] to be told `unchanged` instead of getting the whole list again. */
    public suspend fun inbox(version: String? = null): Inbox =
        http.get("workspace/notifications/inbox", Inbox.serializer(), mapOf("version" to version))

    /** Clients, tasks, files and inspiration this person may see. The server wants at least two letters. */
    public suspend fun search(text: String): List<Finding> =
        http.get("workspace/search", Findings.serializer(), mapOf("q" to text.trim())).items

    public suspend fun markRead(item: InboxItem) {
        http.post("workspace/notifications/read", buildJsonObject { put("id", JsonPrimitive(item.id)) })
    }

    public suspend fun markAllRead() {
        http.post("workspace/notifications/read-all")
    }

    public suspend fun sectionUpdates(): SectionUpdates = http.get("workspace/section-updates", SectionUpdates.serializer())

    public suspend fun toolOrder(): List<String> = http.get("workspace/card-order", CardOrder.serializer()).order

    public suspend fun saveToolOrder(order: List<String>) {
        http.post("workspace/card-order", JsonObject(mapOf("order" to JsonArray(order.map(::JsonPrimitive)))))
    }

    public fun file(link: String?): HttpUrl? = http.resolve(link)
}
