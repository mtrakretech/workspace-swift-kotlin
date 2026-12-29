package com.violakrd.workspace.core

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

public data class ActivityFilter(val from: LocalDateTime? = null, val to: LocalDateTime? = null, val person: Int? = null, val category: String? = null, val words: String = "") {
    val isEmpty: Boolean get() = this == ActivityFilter()
    internal fun query(): Map<String, String?> = mapOf("from" to from?.format(minute), "to" to to?.format(minute), "user_id" to person?.toString(), "category" to category, "search" to words.trim().ifEmpty { null })
    private companion object { val minute: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm") }
}

@Serializable
public data class ActivityPerson(val id: Int, val name: String = "")
@Serializable
public data class ActivityPage(val logs: ActivityList = ActivityList(), val users: List<ActivityPerson> = emptyList(), val categories: List<String> = emptyList())
@Serializable
public data class ActivityList(val items: List<ActivityLog> = emptyList(), val hasMore: Boolean = false)
@Serializable
public data class ActivityFeed(val logs: ActivityList = ActivityList(), val retainedAfter: String? = null)

/** One field that a change touched. */
public data class FieldChange(val field: String, val before: String, val after: String)
public data class ActivityRecord(val title: String, val kind: String, val changes: List<FieldChange>, val values: List<Pair<String, String>>, val client: ActivityClient?, val task: ActivityTask?)
public data class ActivityClient(val id: Int?, val name: String, val logo: String?)
public data class ActivityTask(val id: Int?, val name: String, val day: String?, val people: List<String>, val days: List<Pair<String, String>>, val notes: String?)
public data class ActivityFile(val id: String, val name: String, val size: Long, val isPicture: Boolean)
public enum class ActivityKind { Refused, Deleted, LeftWork, Checked, Added, Changed, Alert, SignIn, Task, Client, Person, Role, Setting, Design, Other }

@Serializable
public data class ActivityLog(
    val id: Int, @SerialName("user_avatar") val avatar: String? = null, @SerialName("user_name") val person: String? = null, val action: String = "", val category: String = "other", val description: String = "",
    @SerialName("route_name") val route: String? = null, @SerialName("status_code") val status: Int? = null, @SerialName("ip_address") val address: String? = null, @SerialName("user_agent") val agent: String? = null,
    @SerialName("created_at") val at: String = "", val metadata: JsonElement? = null,
) {
    // Every action writes other things here, and old ones wrote less. PHP makes an empty one a list.
    private val more: JsonObject get() = metadata as? JsonObject ?: JsonObject(emptyMap())
    val method: String? get() = more.text("method")
    val request: String get() = "${method ?: "—"} · ${route ?: more.text("path") ?: action}"
    val failed: Boolean get() = more.text("outcome") == "unsuccessful"
    val shownCategory: String get() = if (category == "other" && "notification" in description) "notifications" else category
    val client: ActivityClient? get() = client(more.part("context"))
    val task: ActivityTask? get() = task(more.part("context"))

    private val events: List<JsonObject> get() = (more["events"] as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()

    val records: List<ActivityRecord> get() = buildList {
        for (event in events) {
            val before = event.part("before"); val after = event.part("after")
            add(ActivityRecord("${spaced(event.text("resource").orEmpty())} · ${event.text("name") ?: "Record #${event.text("id")}"}", event.text("type").orEmpty(), changes(before, after), values(after ?: before), client(event.part("context")), task(event.part("context"))))
        }
        for ((name, part) in more.part("resources").orEmpty()) {
            if (events.isNotEmpty() && !Regex("roles|permissions|references|notes").containsMatchIn(name)) continue
            val one = part as? JsonObject ?: continue
            add(ActivityRecord(name.replace('_', ' '), "", changes(one["before"], one["after"]), emptyList(), null, null))
        }
        val changed = more.part("changes").orEmpty().mapNotNull { (field, change) -> (change as? JsonObject)?.let { FieldChange(label(field), show(it["before"]), show(it["after"])) } }
        if (changed.isNotEmpty()) add(ActivityRecord("Recorded changes", "", changed, emptyList(), null, null))
        val sent = more.part("submitted").orEmpty()
        if (sent.isNotEmpty()) add(ActivityRecord("Submitted information", "", emptyList(), sent.map { (field, value) -> field.replace('_', ' ') to show(value) }, null, null))
    }
    /** What an early event still tells, which kept no contents. */
    val fields: List<String> get() = (more["fields"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
    val files: List<ActivityFile> get() = (more["files"] as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty().map { ActivityFile(it.text("id").orEmpty(), it.text("name").orEmpty(), it.text("size")?.toLongOrNull() ?: 0, it.text("mime").orEmpty().startsWith("image/")) }

    /** What happened, in words. */
    val title: String get() {
        if (task != null) return description
        if (events.isNotEmpty()) return events.joinToString(" / ") { event ->
            val verb = when {
                event.text("type") == "deleted" -> "Deleted"
                event.text("type") == "created" -> "Added"
                Regex("complete|done").containsMatchIn(action) -> "Completed"
                "prepare" in action -> "Prepared"
                Regex("read|check").containsMatchIn(action) -> "Checked"
                else -> "Updated"
            }
            "$verb ${spaced(event.text("resource").orEmpty())} · ${event.text("name")?.ifEmpty { null } ?: "#${event.text("id")}"}"
        }
        val both = description + action
        for ((form, words) in known) if (form.containsMatchIn(both)) return words
        for ((form, words) in described) if (form.containsMatchIn(description)) return words
        if (!Regex("^Created or submitted |^Updated |^Deleted ").containsMatchIn(description) || more.text("client_name") != null) return description
        val name = (route ?: action.takeIf { !Regex("(?i)post|put|patch|delete").matches(it) }?.ifEmpty { null } ?: description)
            .removePrefix("Created or submitted ").replace(Regex("clients[- ]calendar/"), "").replace(Regex("workspace[./]"), "")
        val verb = when (method) { "DELETE" -> "Deleted"; "PUT", "PATCH" -> "Updated"; else -> "Submitted" }
        return "$verb · " + name.replace(Regex("[./_-]+"), " ").replace(Regex("\\b(store|index)\\b"), "").trim()
    }

    val kind: ActivityKind get() {
        val text = listOf(category, action, route, description).joinToString(" ")
        fun has(form: String) = Regex(form).containsMatchIn(text)
        return when {
            failed -> ActivityKind.Refused
            has("delete|destroy|remove") || method == "DELETE" -> ActivityKind.Deleted
            has("logout") -> ActivityKind.LeftWork
            has("complete|done|check|read.all") -> ActivityKind.Checked
            has("store|create|upload|add") -> ActivityKind.Added
            has("update|edit|save") || method == "PUT" || method == "PATCH" -> ActivityKind.Changed
            has("notification") -> ActivityKind.Alert
            has("auth|login") -> ActivityKind.SignIn
            has("task") -> ActivityKind.Task
            has("client") && !has("heartbeat") -> ActivityKind.Client
            has("profile|user") -> ActivityKind.Person
            has("role|permission") -> ActivityKind.Role
            has("setting") -> ActivityKind.Setting
            has("production|design|plan") -> ActivityKind.Design
            else -> ActivityKind.Other
        }
    }

    val isPhone: Boolean get() = Regex("iPhone|iPad|Android").containsMatchIn(agent.orEmpty())
    val device: String get() {
        val text = agent?.ifBlank { null } ?: return "Unknown browser/device"
        fun has(word: String) = text.contains(word, ignoreCase = true)
        val system = when { has("Windows NT") -> "Windows"; has("iPhone") || has("iPad") -> "iOS"; has("Android") -> "Android"; has("Mac OS X") -> "macOS"; has("Linux") -> "Linux"; else -> "Device" }
        val browser = when { has("ViolaWorkspace") -> "Viola app"; has("Edg/") -> "Edge"; has("Firefox/") -> "Firefox"; has("Chrome/") -> "Chrome"; has("Safari/") -> "Safari"; else -> "Browser" }
        return "$browser on $system"
    }

    private fun client(context: JsonObject?): ActivityClient? = context?.part("client")?.let { one ->
        ActivityClient(one.text("id")?.toIntOrNull(), one.text("name").orEmpty(), one.text("logo_file")?.let { "/clients-calendar/activity-logs/$id/files/$it?preview=1" } ?: one.text("logo_url"))
    }
    private fun task(context: JsonObject?): ActivityTask? = context?.part("task")?.let { one ->
        ActivityTask(
            one.text("id")?.toIntOrNull(), one.text("name").orEmpty(), one.text("date"), (one["assignees"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty(),
            listOf("Preparation" to "prepare_date", "Production" to "production_date", "CGI" to "cgi_date").mapNotNull { (words, key) -> one.text(key)?.let { words to it } }, one.text("notes")?.ifBlank { null },
        )
    }
}

private val known = listOf(
    Regex("notifications.*read.all") to "Marked all notifications as read", Regex("tasks[. ]complete") to "Task completed · earlier record has no task identity",
    Regex("tasks[. ]prepare") to "Marked task as prepared", Regex("tasks[. ]revert") to "Reopened task",
)
private val described = listOf(Regex("heartbeat") to "Workspace presence checked", Regex("notifications.*status") to "Checked notification status", Regex("notifications.*push") to "Updated push notifications")
private val names = mapOf(
    "status" to "Posting status", "prepare_status" to "Preparation status", "production_status" to "Production status", "cgi_status" to "CGI status", "scheduled_date" to "Scheduled for", "user_id" to "Assigned user ID",
    "client_id" to "Client ID", "work_type_id" to "Work type ID", "completed_at" to "Completed at", "created_by" to "Created by user ID", "id" to "Record ID",
)
private val pretty = Json { prettyPrint = true; prettyPrintIndent = "  " }
private fun label(field: String) = names[field] ?: field.replace('_', ' ')
private fun spaced(name: String) = name.replace(Regex("([a-z])([A-Z])"), "$1 $2")
private fun show(value: JsonElement?): String = when (value) {
    null, JsonNull -> "Not set"
    is JsonPrimitive -> value.booleanOrNull?.takeIf { !value.isString }?.let { if (it) "Yes" else "No" } ?: value.content
    else -> pretty.encodeToString(JsonElement.serializer(), value)
}
private fun values(record: JsonObject?) = record.orEmpty().map { (field, value) -> label(field) to show(value) }
private fun changes(before: JsonElement?, after: JsonElement?): List<FieldChange> {
    fun parts(value: JsonElement?) = value as? JsonObject ?: if (value == null || value is JsonNull) emptyMap() else mapOf("value" to value)
    val old = parts(before); val new = parts(after)
    return (old.keys + new.keys).filter { old[it] != new[it] }.map { FieldChange(label(it), show(old[it]), show(new[it])) }
}
private fun JsonObject.part(name: String) = this[name] as? JsonObject
private fun JsonObject.text(name: String) = (this[name] as? JsonPrimitive)?.contentOrNull
