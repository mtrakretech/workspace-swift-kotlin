package com.violakrd.workspace.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody

import okhttp3.RequestBody.Companion.toRequestBody
import java.io.InputStream
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID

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
public data class PlatformVersion(val oldest: Int = 0, val file: String? = null) {
    /** The file that a phone with this [build] must install before it goes on. Nothing when the build is new enough, or when no file is out. */
    public fun updateFor(build: Int): String? = file?.takeIf { it.isNotBlank() && build < oldest }
}

/** `/app-versions.json` at the site's root: the oldest build that may still be used. */
@Serializable
public data class AppVersions(val android: PlatformVersion = PlatformVersion(), val ios: PlatformVersion = PlatformVersion())

@Serializable
private data class CardOrder(val order: List<String> = emptyList())

@Serializable
private data class Available(val available: Boolean = false)

@Serializable
public data class Finding(
    val id: String = "",
    val title: String = "",
    val subtitle: String = "",
    val url: String = "",
    val category: String = "",
) {
    /** The server's link to a task leaves its day out, though the line under the title begins with it. */
    val link: String get() = parseWorkspaceDay(subtitle.take(10))?.takeIf { "calendar?task=" in url }?.let { "$url&date=$it" } ?: url
}

@Serializable
public data class Applicant(val id: Int, val name: String = "", val email: String = "", @SerialName("avatar_url") val avatarUrl: String? = null)

@Serializable
private data class Applicants(val users: List<Applicant> = emptyList())

@Serializable
private data class Findings(val items: List<Finding> = emptyList())

internal fun texts(vararg fields: Pair<String, String>): JsonObject = JsonObject(fields.associate { (name, value) -> name to JsonPrimitive(value) })

/** Every request the screens make, by the name of what a person does. */
public class Workspace(public val http: WorkspaceHttp) {
    public val chats: ChatService = ChatService(http)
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

    // The person's own account

    public suspend fun save(profile: ProfileDraft, email: String) { http.post("workspace/profile", profile.body(email)) }

    /** Whether nobody else has it. */
    public suspend fun isFree(username: String): Boolean =
        http.get("workspace/profile/username-availability", Available.serializer(), mapOf("username" to username)).available

    /** Mails six digits to the address the account has now, which is how the server knows that it is the same person. */
    public suspend fun askEmailCode(newEmail: String) { http.post("workspace/profile/email-code", texts("email" to newEmail.trim().lowercase())) }
    /** The server takes the address only together with the rest of the profile. */
    public suspend fun changeEmail(account: Account, newEmail: String, code: String) { http.post("workspace/profile", ProfileDraft(account).body(newEmail, code)) }

    public suspend fun change(password: PasswordDraft) {
        http.post("workspace/password", texts("current_password" to password.current, "password" to password.fresh, "password_confirmation" to password.again))
    }

    public suspend fun setPhoto(photo: ByteArray) {
        http.write("POST", "profile/avatar", MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("avatar", "profile-photo.jpg", photo.toRequestBody("image/jpeg".toMediaType())).build())
    }
    public suspend fun removePhoto() { http.delete("profile/avatar") }

    /** Everybody sees their own. An administrator can name [person]. */
    public suspend fun reminderHistory(person: Int? = null): ReminderHistory = http.get("workspace/reminders", ReminderHistory.serializer(), mapOf("user" to person?.toString()))
    public suspend fun finish(past: ReminderHistory.Past) { http.post("workspace/reminders/${past.finish ?: return}/done") }

    public suspend fun screenTime(): ScreenTime = http.get("workspace/activity/tracker", ScreenTime.serializer())
    /** [phone] is one start of the app, so two devices of a person are not counted twice. */
    public suspend fun pulse(phone: UUID, active: Boolean, flush: Boolean) {
        http.post("workspace/activity/heartbeat", JsonObject(mapOf("active" to JsonPrimitive(active), "flush" to JsonPrimitive(flush), "source" to JsonPrimitive("$phone"))))
    }
    public suspend fun storage(): StorageReport = http.get("workspace/storage", StorageReport.serializer())

    public suspend fun versions(): AppVersions = http.getFromSite("app-versions.json", AppVersions.serializer())
    public suspend fun liveMarks(): LiveMarks = http.getFromSite("workspace-live", LiveMarks.serializer())

    public suspend fun dashboard(): DashboardPage = http.page("dashboard", DashboardPage.serializer())
    public suspend fun attendanceToday(): Attendance = http.get("workspace/attendance/today", Attendance.serializer())
    public suspend fun teamDay(): TeamDay = http.get("workspace/attendance/team-today", TeamDay.serializer())
    public suspend fun managedDay(day: LocalDate): ManagedDay = http.get("workspace/attendance/manage", ManagedDay.serializer(), mapOf("date" to "$day"))
    public suspend fun save(draft: CorrectionDraft) { http.post("workspace/attendance/manage/correction", draft.body()) }
    public suspend fun save(edit: CorrectionEdit) { http.post("workspace/attendance/manage/correction", edit.body()) }

    public suspend fun cancel(correction: ManagedDay.Correction, reason: String) {
        http.post("workspace/attendance/manage/correction", JsonObject(mapOf("action" to JsonPrimitive("cancel"), "id" to JsonPrimitive(correction.id), "reason" to JsonPrimitive(reason.trim()))))
    }

    public suspend fun save(leave: LeaveDraft) { http.post("workspace/attendance/manage/status", leave.body()) }

    /** Records of the clock from a table. Returns how many were new. */
    public suspend fun importScans(file: Upload): Int {
        val form = MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("file", file.name, file.body()).build()
        return ((http.write("POST", "workspace/attendance/manage/import", form) as? JsonObject)?.get("added") as? JsonPrimitive)?.intOrNull ?: 0
    }

    public suspend fun syncClock() { http.post("workspace/attendance/manage/sync") }

    public suspend fun requests(page: Int = 1): RequestPage = http.get("workspace/attendance/requests", RequestPage.serializer(), mapOf("page" to "$page"))
    public suspend fun thread(request: String): RequestThread = http.get("workspace/attendance/requests/$request/messages", RequestThread.serializer())
    public suspend fun staffChat(before: Int? = null): StaffChat = http.get("workspace/attendance/requests/chat", StaffChat.serializer(), mapOf("before" to before?.toString()))
    public suspend fun send(request: RequestDraft) { http.write("POST", "workspace/attendance/requests", request.body()) }

    /** The clock itself answers an approval, so it can also end in a conflict. */
    public suspend fun decide(request: AttendanceRequest, isYes: Boolean): RequestStatus {
        val answer = http.post("workspace/attendance/requests/${request.id}/decision", texts("decision" to if (isYes) "approved" else "declined"))
        return WorkspaceJson.decodeFromJsonElement(RequestStatus.serializer(), (answer as? JsonObject)?.get("status") ?: throw WorkspaceError.Unreadable())
    }

    public suspend fun notes(): Notes = http.get("workspace/notes", Notes.serializer())

    /** The server keeps all notes as one list, so the newest list is read right before a change goes into it. */
    public suspend fun save(note: Note, base: Note?): Notes.Merged {
        note.problem?.let { throw WorkspaceError.Invalid(it, emptyMap()) }
        val merged = notes().with(note, base)
        if (merged.notes.notes.size > Note.MOST) throw WorkspaceError.Invalid("You have ${Note.MOST} notes. Delete one first.", emptyMap())
        write(merged.notes)
        return merged
    }

    public suspend fun delete(note: Note): Notes = Notes(notes().notes.filter { it.id != note.id }).also { write(it) }

    private suspend fun write(notes: Notes) { http.post("workspace/notes", WorkspaceJson.encodeToJsonElement(Notes.serializer(), notes) as JsonObject) }

    public suspend fun attach(file: Upload): NoteFile {
        if (file.size !in 1..(10L shl 20)) throw WorkspaceError.Invalid("Choose a file of 10 MB at most.", emptyMap())
        return WorkspaceJson.decodeFromJsonElement(NoteFile.serializer(), http.write("POST", "workspace/note-attachments", noteForm(file)))
    }

    // Inspiration

    public suspend fun inspiration(): InspirationBoard = http.get("workspace/inspiration", BoardAnswer.serializer(), team).board ?: InspirationBoard()

    /**
     * Changes the board as it is on the server at this moment. When somebody else is faster the server refuses with 409
     * and nothing is written, so the same change goes into their newer board.
     */
    public suspend fun change(what: (InspirationBoard) -> InspirationBoard): InspirationBoard {
        repeat(3) { turn ->
            val now = inspiration()
            val next = what(now)
            if (next == now) return now
            if (next.items.size > 2000) throw WorkspaceError.Invalid("The board is full with 2,000 ideas.", emptyMap())
            try {
                val answer = http.write("POST", "workspace/inspiration", WorkspaceJson.encodeToString(InspirationBoard.serializer(), next).toRequestBody("application/json".toMediaType()), team)
                return WorkspaceJson.decodeFromJsonElement(BoardAnswer.serializer(), answer).board ?: next
            } catch (problem: WorkspaceError.Server) {
                if (problem.status != 409 || turn == 2) throw problem
            }
        }
        throw WorkspaceError.Unreadable()
    }

    /** Returns the picture's address on the server. */
    public suspend fun addPicture(file: Upload): String {
        val form = MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("image", file.name, file.body()).build()
        return ((http.write("POST", "workspace/inspiration/images", form, team) as? JsonObject)?.get("url") as? JsonPrimitive)?.contentOrNull ?: throw WorkspaceError.Unreadable()
    }

    /** The cover of a post on Instagram and such. Null when the page keeps it to itself. */
    public suspend fun linkCover(link: String): String? {
        val body = texts("url" to link).toString().toRequestBody("application/json".toMediaType())
        return ((http.write("POST", "workspace/inspiration/preview", body, team) as? JsonObject)?.get("image") as? JsonPrimitive)?.contentOrNull
    }

    /** Only the team and an administrator get this tool, and they share one board. */
    private val team = mapOf("team" to "1")

    // Password Manager

    public suspend fun logins(): List<SavedLogin> = http.get("workspace/passwords", SavedLogins.serializer()).items
    public suspend fun save(login: SavedLogin) { http.post("workspace/passwords", login.body()) }
    public suspend fun delete(login: SavedLogin) { http.post("workspace/passwords", JsonObject(mapOf("id" to JsonPrimitive(login.id), "delete" to JsonPrimitive(true)))) }

    // Support

    public suspend fun support(): SupportHome = http.get("workspace/support", SupportHome.serializer())
    public suspend fun supportTalk(id: String): SupportTalk = http.get("workspace/support/$id", SupportTalk.serializer())
    public suspend fun supportDirectory(): SupportDirectory = http.get("workspace/support/directory", SupportDirectory.serializer())

    /** A client writes about a [topic]; a manager writes to [to] with the topic `direct`. Returns the conversation. */
    public suspend fun startSupport(topic: String, language: SupportLanguage, words: String, to: Recipients = Recipients()): String {
        val answer = http.post("workspace/support", JsonObject(texts("topic" to topic, "language" to language.code, "body" to words.trim()) + to.parts()))
        return ((answer as? JsonObject)?.get("id") as? JsonPrimitive)?.contentOrNull ?: throw WorkspaceError.Unreadable()
    }

    /** Null leaves it to the topic who gets the conversation. */
    public suspend fun acceptSupport(id: String, to: Recipients?) { http.post("workspace/support/$id/approve", JsonObject(to?.parts().orEmpty())) }
    public suspend fun replySupport(id: String, words: String) { http.post("workspace/support/$id/reply", texts("body" to words.trim())) }

    // Feedback

    public suspend fun feedback(): FeedbackPage = http.get("workspace/feedback", FeedbackPage.serializer())

    public suspend fun sendFeedback(rating: Int, words: String) {
        http.post("workspace/feedback", JsonObject(mapOf("rating" to JsonPrimitive(rating), "message" to JsonPrimitive(words.trim()), "share_publicly" to JsonPrimitive(true))))
    }

    public suspend fun deleteFeedback() { http.post("workspace/feedback/delete") }

    // Live Sponsor

    /** [isFresh] asks Meta now. Otherwise an answer can be ten minutes old. */
    public suspend fun campaigns(from: LocalDate, until: LocalDate, isFresh: Boolean = false): Campaigns =
        http.get("workspace/meta-ads/campaigns", Campaigns.serializer(), mapOf("since" to "$from", "until" to "$until", "fresh" to "1".takeIf { isFresh }))
    public suspend fun campaign(id: String, from: LocalDate, until: LocalDate, isFresh: Boolean = false): CampaignReport =
        http.get("workspace/meta-ads/report", CampaignReport.serializer(), mapOf("campaign_id" to id, "since" to "$from", "until" to "$until", "fresh" to "1".takeIf { isFresh }))
    public suspend fun sponsorSettings(): SponsorSettings = http.get("workspace/meta-ads/settings", SponsorSettings.serializer())
    /** An empty [key] keeps the one the server has. */
    public suspend fun saveSponsor(address: String, key: String) { http.post("workspace/meta-ads/settings", texts("base_url" to address.trim(), "api_key" to key)) }
    public suspend fun testSponsor(): SponsorTest = WorkspaceJson.decodeFromJsonElement(SponsorTest.serializer(), http.post("workspace/meta-ads/test"))
    public suspend fun sponsorClients(): List<SponsorClient> = http.get("workspace/meta-ads/clients", SponsorClients.serializer()).users
    public suspend fun sponsorPages(client: Int): SponsorPages = http.get("workspace/meta-ads/users/$client", SponsorPages.serializer())
    public suspend fun saveSponsorPages(client: Int, pages: Set<String>) { http.post("workspace/meta-ads/users/$client", JsonObject(mapOf("page_ids" to JsonArray(pages.map(::JsonPrimitive))))) }

    // Spaces

    public suspend fun spaces(): SpacesPage = http.page("spaces", SpacesPage.serializer())

    /** The server only says where the new board is by sending the reader there, so the list tells its number. */
    public suspend fun addSpace(name: String): Space {
        http.post("spaces", texts("name" to name.trim()))
        return spaces().spaces.filter { it.name == name.trim() }.maxByOrNull { it.id } ?: throw WorkspaceError.Unreadable()
    }

    public suspend fun rename(space: Space, name: String) { http.put("spaces/${space.id}", texts("name" to name.trim())) }
    public suspend fun delete(space: Space) { http.delete("spaces/${space.id}") }

    public suspend fun board(space: Int): BoardPage = http.page("spaces/$space", BoardPage.serializer()).trimmed()

    /** Only the cards and lines, without the lists of tasks and people that come with a whole board. */
    public suspend fun boardCards(space: Int): BoardCards = http.page("spaces/$space", BoardCards.serializer(), component = "Spaces/Show", only = listOf("nodes", "connections"))

    /** Puts a card on a board and returns the board's cards with it. */
    public suspend fun addCard(space: Int, kind: String, spot: Spot, content: String? = null): BoardCards {
        http.post("spaces/$space/nodes", JsonObject(place(spot) + mapOf("kind" to JsonPrimitive(kind), "content" to JsonPrimitive(content))))
        return boardCards(space)
    }

    private fun place(spot: Spot) = mapOf("x" to JsonPrimitive(spot.x), "y" to JsonPrimitive(spot.y))

    /** The server takes no change to a link's card without its address, not even a new place. */
    private suspend fun change(space: Int, card: BoardCard, values: Map<String, JsonPrimitive>) {
        http.put("spaces/$space/nodes/${card.id}", JsonObject(if (card.kind == CardKind.Link) values + ("content" to JsonPrimitive(card.content)) else values))
    }

    public suspend fun move(space: Int, card: BoardCard, to: Spot): Unit = change(space, card, place(to))
    public suspend fun name(space: Int, card: BoardCard, title: String): Unit = change(space, card, mapOf("title" to JsonPrimitive(title.trim().ifEmpty { null })))
    public suspend fun paint(space: Int, card: BoardCard, color: String): Unit = change(space, card, mapOf("wire_color" to JsonPrimitive(color)))

    /**
     * Does a step, or takes one back, only when the board is still as the step expects it. The server answers "saved" also
     * when it refused, so the board itself is asked afterwards. Returns the board's cards.
     */
    public suspend fun replay(space: Int, step: BoardStep): BoardCards {
        send(space, step)
        val now = boardCards(space)
        if (!now.shows(step)) throw WorkspaceError.Invalid("Someone changed this in the meantime.", emptyMap())
        return now
    }

    private suspend fun send(space: Int, step: BoardStep) {
        when (step) {
            is BoardStep.Move -> http.put("spaces/$space/nodes/${step.card}/history-position", JsonObject(place(step.to) + mapOf("expected_x" to JsonPrimitive(step.from.x), "expected_y" to JsonPrimitive(step.from.y))))
            is BoardStep.Write -> http.put("spaces/$space/nodes/${step.card}/history-content", texts("expected" to step.before, "content" to step.after))
            is BoardStep.Line -> http.put("spaces/$space/connections/history", JsonObject(mapOf("source_id" to JsonPrimitive(step.source), "target_id" to JsonPrimitive(step.target), "present" to JsonPrimitive(step.present))))
            is BoardStep.TaskLine -> http.put("spaces/$space/nodes/${step.card}/history-task", JsonObject(mapOf("expected" to JsonPrimitive(step.before), "task_id" to JsonPrimitive(step.after))))
            is BoardStep.Several -> step.steps.forEach { send(space, it) }
            is BoardStep.MoveTask -> Unit
        }
    }

    public suspend fun duplicate(space: Int, card: BoardCard) { http.post("spaces/$space/nodes/${card.id}/duplicate") }
    public suspend fun keep(space: Int, card: BoardCard, title: String) { http.post("spaces/$space/nodes/${card.id}/library", texts("title" to title.trim())) }
    public suspend fun insert(space: Int, piece: BoardPage.Saved, spot: Spot) { http.post("spaces/$space/library/${piece.id}", JsonObject(place(spot))) }
    public suspend fun delete(space: Int, card: BoardCard) { http.delete("spaces/$space/nodes/${card.id}") }

    public suspend fun attach(space: Int, card: Int, file: Upload) {
        http.write("POST", "spaces/$space/nodes/$card/assets", MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("files[]", file.name.take(255), file.body()).build())
    }
    public suspend fun attach(space: Int, card: Int, link: String) { http.post("spaces/$space/nodes/$card/assets", texts("link" to link.trim())) }

    public suspend fun connect(space: Int, source: Int, target: Int): BoardLine =
        WorkspaceJson.decodeFromJsonElement(BoardLine.serializer(), http.post("spaces/$space/connections", JsonObject(mapOf("source_id" to JsonPrimitive(source), "target_id" to JsonPrimitive(target)))))
    public suspend fun cut(space: Int, line: BoardLine) { http.delete("spaces/$space/connections/${line.id}") }

    private fun BoardTask.body() = mapOf("client_id" to JsonPrimitive(clientId), "user_id" to JsonPrimitive(personId), "work_type_id" to JsonPrimitive(workTypeId), "date" to JsonPrimitive("$day"))
    public suspend fun addTask(space: Int, task: BoardTask) { http.post("spaces/$space/tasks", JsonObject(task.body() + ("phase" to JsonPrimitive("post")))) }
    public suspend fun saveTask(space: Int, card: BoardCard, task: BoardTask) { http.put("spaces/$space/tasks/${card.id}", JsonObject(task.body())) }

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

    public suspend fun add(schedule: ScheduleImport) {
        http.post("calendar/import-schedule", schedule.body())
    }

    /** Removes exactly the tasks that one import made. */
    public suspend fun remove(past: PastImport) {
        http.delete("calendar/import-schedule/${past.id}")
    }

    /** People who made an account and wait for an administrator. */
    public suspend fun approvals(): List<Applicant> = http.get("workspace/approval-requests", Applicants.serializer()).users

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

    // Stories

    public suspend fun stories(): StoryFeed? = http.get("workspace/stories", StoryFeedAnswer.serializer()).stories

    /** [again] is the rest of the same viewing, after the app was in the background. */
    public suspend fun watched(story: Int, milliseconds: Long, finished: Boolean, again: Boolean) {
        http.post("workspace/stories/$story/view", buildJsonObject {
            put("watched_ms", JsonPrimitive(milliseconds)); put("finished", JsonPrimitive(finished)); put("again", JsonPrimitive(again))
        })
    }

    /** Null takes the reaction back. */
    public suspend fun react(story: Int, emoji: String?) { http.post("workspace/stories/$story/react", JsonObject(mapOf("emoji" to JsonPrimitive(emoji)))) }
    public suspend fun reply(story: Int, words: String) { http.post("workspace/stories/$story/reply", texts("body" to words.trim())) }

    public suspend fun answer(story: Int, sticker: String, choice: Int? = null, words: String? = null) {
        http.post("workspace/stories/$story/answer", buildJsonObject {
            put("sticker", JsonPrimitive(sticker)); if (choice != null) put("choice", JsonPrimitive(choice)); if (words != null) put("body", JsonPrimitive(words.trim()))
        })
    }

    public suspend fun activity(story: Int): StoryActivity = http.get("workspace/stories/$story/seen", StoryActivity.serializer())
    public suspend fun deleteStory(story: Int) { http.post("workspace/stories/$story/delete") }
    /** A story that mentions you, copied to your own. */
    public suspend fun shareStory(story: Int) { http.post("workspace/stories/$story/share") }
    public suspend fun repostStory(story: Int) { http.post("workspace/stories/$story/repost") }
    /** The newest ones, those older than [before], or a whole [month]. */
    public suspend fun storyArchive(before: Int? = null, month: YearMonth? = null): StoryArchivePage =
        http.get("workspace/stories/archive", StoryArchivePage.serializer(), mapOf("before" to before?.toString(), "month" to month?.toString()))

    /** A file goes up in parts. A part that arrived twice does no harm, so a lost connection only costs that part. */
    public suspend fun uploadForStory(file: java.io.File, kind: String, retryAfter: Long = 1_500, progress: (Long) -> Unit = {}): String {
        val upload = UUID.randomUUID().toString()
        val size = file.length()
        var offset = 0L
        while (offset < size) {
            val length = minOf(STORY_PART, size - offset)
            val form = MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("upload", upload).addFormDataPart("kind", kind).addFormDataPart("offset", "$offset").addFormDataPart("size", "$size")
                .addFormDataPart("file", "part", FilePart(file, offset, length)).build()
            var attempt = 0
            while (true) try {
                http.write("POST", "workspace/stories/upload", form)
                break
            } catch (problem: WorkspaceError) {
                val mayPass = problem is WorkspaceError.Offline || problem is WorkspaceError.BrowserCheck || problem is WorkspaceError.Server && problem.status >= 500
                if (!mayPass || attempt >= 3) throw problem
                delay(retryAfter * ++attempt)
            }
            offset += length
            progress(offset)
        }
        return upload
    }

    public suspend fun postStory(story: NewStory, upload: String?) { http.post("workspace/stories", story.body(upload)) }

    /** The people who can be mentioned. */
    public suspend fun storyPeople(): List<StoryMember> = http.get("workspace/stories/people", StoryMembers.serializer()).users

    /** Only asked when the person presses Search: the words go to a map service. */
    public suspend fun storyPlaces(words: String): List<StoryPlace> = http.get("workspace/stories/places", StoryPlaces.serializer(), mapOf("q" to words.trim())).places
    public suspend fun storyPlaces(lat: Double, lng: Double): List<StoryPlace> = http.get(
        "workspace/stories/places", StoryPlaces.serializer(), listOf("lat" to lat, "lng" to lng).associate { (name, value) -> name to "%.5f".format(java.util.Locale.ROOT, value) },
    ).places

    /** Songs for a word or a mood, or with null the person's own collection. */
    public suspend fun storySongs(words: String?): StorySongs =
        http.get("workspace/stories/music", StorySongs.serializer(), if (words == null) mapOf("saved" to "1") else mapOf("online" to "1", "q" to words))
    public suspend fun keepSong(song: Int, saved: Boolean) { http.post("workspace/stories/music/$song/favorite", JsonObject(mapOf("saved" to JsonPrimitive(saved)))) }
    /** Brings the song to our server, so posting does not wait for it. The answer is how loud each half second is. */
    public suspend fun prepareSong(song: Int): List<Int> =
        WorkspaceJson.decodeFromJsonElement(StoryWave.serializer(), http.post("workspace/stories/music/$song/prepare")).wave.map { it.toInt() }

    /** The server lays the words and stickers, a picture of 1080 by 1920, over the film. */
    public suspend fun makeStoryFilm(story: Int, overlay: ByteArray) {
        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("overlay", "overlay.png", overlay.toRequestBody("image/png".toMediaType())).build()
        http.write("POST", "workspace/stories/$story/film", form)
    }

    public suspend fun storySettings(): StorySettingsPage = http.get("workspace/stories/settings", StorySettingsPage.serializer())
    public suspend fun saveStorySettings(general: StoryGeneral): StorySettingsPage = settings("", WorkspaceJson.encodeToJsonElement(StoryGeneral.serializer(), general).jsonObject)
    public suspend fun saveStoryRule(rule: StoryRule, remove: Boolean = false): StorySettingsPage = settings("/rule", rule.body(remove))
    public suspend fun orderStoryRoles(roles: List<Int>): StorySettingsPage = settings("/order", JsonObject(mapOf("roles" to JsonArray(roles.map(::JsonPrimitive)))))
    public suspend fun storyPreset(name: String): StorySettingsPage = settings("/preset", texts("preset" to name))
    public suspend fun checkStoryPerson(id: Int): StoryCheck = http.get("workspace/stories/settings/check/$id", StoryCheck.serializer())
    private suspend fun settings(path: String, body: JsonObject): StorySettingsPage = WorkspaceJson.decodeFromJsonElement(StorySettingsPage.serializer(), http.post("workspace/stories/settings$path", body))

    // Reports

    public suspend fun report(from: LocalDate, through: LocalDate, client: Int?): ReportPage = http.page(
        "reports", ReportPage.serializer(),
        mapOf("start_date" to "$from", "end_date" to "$through", "month" to "$from".take(7), "client_id" to client?.toString(), "status" to "all"),
    )

    public suspend fun lateWork(): LateWorkPage = http.page("reports/late-work", LateWorkPage.serializer())

    /** They count as finished for the people on them. Nobody is notified. */
    public suspend fun finishLate(tasks: List<Int>) { http.post("reports/late-work/complete", numbers(tasks)) }

    /** The new person takes the place of [from], or of each task's owner. The others on a task stay. Nobody is notified. */
    public suspend fun giveLate(tasks: List<Int>, to: Int, from: Int?) {
        http.post("reports/late-work/handover", JsonObject(numbers(tasks) + ("to" to JsonPrimitive(to)) + listOfNotNull(from?.let { "from" to JsonPrimitive(it) })))
    }

    private fun numbers(tasks: List<Int>) = JsonObject(mapOf("tasks" to JsonArray(tasks.map(::JsonPrimitive))))

    // Production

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

    public suspend fun clients(): ClientsPage = http.page("clients", ClientsPage.serializer())

    /** Reading a client's page also takes its red number off. */
    public suspend fun client(id: Int): ClientPage = http.page("clients/$id", ClientPage.serializer())

    /**
     * Sends a file in parts of one megabyte. The server knows each part by its place, so a part whose answer got lost is
     * sent again without harm, and a weak connection does not cost the whole file.
     */
    public suspend fun upload(file: Upload, client: Int, section: ClientSection, relativePath: String? = null, onProgress: (Float) -> Unit = {}): Int {
        if (file.size <= 0) throw WorkspaceError.Invalid("This file is empty.", emptyMap())
        val transfer = UUID.randomUUID().toString()
        val bytes = ByteArray(1 shl 20)
        var asset: Int? = null
        withContext(Dispatchers.IO) { file.open() }.use { stream ->
            var sent = 0L
            while (sent < file.size) {
                val count = withContext(Dispatchers.IO) { stream.fill(bytes, minOf(bytes.size.toLong(), file.size - sent).toInt()) }
                if (count <= 0) throw WorkspaceError.Invalid("This file changed while it was sent.", emptyMap())
                val part = MultipartBody.Builder().setType(MultipartBody.FORM)
                    .addFormDataPart("transfer", transfer).addFormDataPart("category", section.title).addFormDataPart("name", file.name.take(255))
                    .addFormDataPart("size", "${file.size}").addFormDataPart("offset", "$sent")
                    .apply { if (relativePath != null) addFormDataPart("relative_path", relativePath) }
                    .addFormDataPart("file", "part.bin", bytes.toRequestBody("application/octet-stream".toMediaType(), 0, count)).build()
                val answer = again { http.write("POST", "clients/$client/assets", part) } as? JsonObject
                sent += count
                if (answer?.get("received")?.jsonPrimitive?.longOrNull != sent) throw WorkspaceError.Unreadable()
                asset = (answer["asset"] as? JsonObject)?.get("id")?.jsonPrimitive?.intOrNull
                onProgress(sent.toFloat() / file.size)
            }
        }
        return asset ?: throw WorkspaceError.Unreadable()
    }

    private fun InputStream.fill(bytes: ByteArray, wanted: Int): Int {
        var filled = 0
        while (filled < wanted) {
            val count = read(bytes, filled, wanted - filled)
            if (count < 0) break
            filled += count
        }
        return filled
    }

    /** Three tries for something that may be sent twice. */
    private suspend fun <T> again(work: suspend () -> T): T {
        for (wait in listOf(500L, 1500L)) {
            try {
                return work()
            } catch (problem: WorkspaceError) {
                val passes = problem is WorkspaceError.Offline || problem is WorkspaceError.BrowserCheck || problem is WorkspaceError.TooMany ||
                    problem is WorkspaceError.Server && problem.status in setOf(408, 500, 502, 503, 504)
                if (!passes) throw problem
                delay(wait)
                // Only a read gets past the host's check, so one goes ahead of the next try.
                if (problem is WorkspaceError.BrowserCheck) try { liveMarks() } catch (_: WorkspaceError) {}
            }
        }
        return work()
    }

    /** A note with a title, or a link whose title is optional. */
    public suspend fun addEntry(client: Int, section: ClientSection, name: String, content: String) {
        http.post("clients/$client/assets/entries", texts("category" to section.title, "name" to name.trim(), "content" to content.trim()))
    }

    public suspend fun delete(asset: ClientAsset, client: Int) {
        http.delete("clients/$client/assets/${asset.id}")
    }

    public suspend fun save(client: ClientDraft) {
        http.write("POST", if (client.id == null) "clients" else "clients/${client.id}", client.body())
    }

    /** The server answers a refusal the same way as a success here, so the list says which one it was. */
    public suspend fun delete(client: Client): ClientsPage {
        http.delete("clients/${client.id}")
        val page = clients()
        if (page.clients.any { it.id == client.id }) throw WorkspaceError.NotAllowed("This client still has sign-in accounts. Take those away first.")
        return page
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

    // Alerts on this phone

    public suspend fun getsAlerts(endpoint: String): Boolean =
        ((http.post("workspace/notifications/push/status", texts("endpoint" to endpoint)) as? JsonObject)?.get("subscribed") as? JsonPrimitive)?.content == "true"

    /** From now on alerts for the person who is signed in come to this phone, also when it was somebody else's before. */
    public suspend fun startAlerts(phone: PhoneAddress) {
        http.post("workspace/notifications/push/subscribe", buildJsonObject {
            put("endpoint", JsonPrimitive(phone.endpoint))
            put("keys", texts("p256dh" to phone.key, "auth" to phone.secret))
            put("replace_device", JsonPrimitive(true))
        })
    }

    public suspend fun stopAlerts(endpoint: String) { http.post("workspace/notifications/push/unsubscribe", texts("endpoint" to endpoint)) }

    public suspend fun testAlert(endpoint: String) { http.post("workspace/notifications/push/test", texts("endpoint" to endpoint)) }

    /** Tells the server that this phone shows the day's reminders, and gets all that it should show now. */
    public suspend fun reminderCards(token: String): ReminderCardList =
        WorkspaceJson.decodeFromJsonElement(ReminderCardList.serializer(), http.post("workspace/live-activities/android", texts("token" to token)))

    /** The sound of everyone's alerts. It can be asked for without being signed in. */
    public suspend fun alertSound(): AlertSound = http.get("workspace/notification-sounds/active", AlertSound.serializer())

    public suspend fun sectionUpdates(): SectionUpdates = http.get("workspace/section-updates", SectionUpdates.serializer())

    public suspend fun toolOrder(): List<String> = http.get("workspace/card-order", CardOrder.serializer()).order

    public suspend fun saveToolOrder(order: List<String>) {
        http.post("workspace/card-order", JsonObject(mapOf("order" to JsonArray(order.map(::JsonPrimitive)))))
    }

    public fun file(link: String?): HttpUrl? = http.resolve(link)

    public val assistant: Assistant = Assistant(http)
    public val admin: Administration = Administration(http)
    public val fonts: FontLibrary = FontLibrary(http)
    public val monthly: MonthlyReports = MonthlyReports(http)
    public val bio: BioLinks = BioLinks(http)
    public val socialBriefs: SocialBriefs = SocialBriefs(http)
    public val presentations: Presentations = Presentations(http)
}

@kotlinx.serialization.Serializable private data class BoardAnswer(val board: InspirationBoard? = null)
