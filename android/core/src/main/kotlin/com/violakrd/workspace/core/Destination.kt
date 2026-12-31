package com.violakrd.workspace.core

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

/** Where an alert, a link or a reminder card leads. */
public sealed interface Destination {
    public data class Open(val area: Area) : Destination
    public data class Story(val id: Int) : Destination
    public data class SupportThread(val id: String) : Destination
    /** People who signed up and wait for an administrator. */
    public data object Approvals : Destination
    /** Home, with this reminder in view when one is named. `r12` is a calendar reminder and `t5` a task's. */
    public data class Reminders(val reminder: String? = null) : Destination
    /** The calendar, on a day when one is named, with a task open when one is named. */
    public data class CalendarDay(val date: String?, val task: Int? = null) : Destination
    /** A conversation with Viola AI. */
    public data class Conversation(val id: String) : Destination
    /** A group of the chats, at one of its messages when one is named. */
    public data class ChatRoom(val id: String, val message: String? = null) : Destination
    public data class ProductionClient(val clientId: Int, val month: String?) : Destination
    public data class ClientAssets(val clientId: Int, val section: String? = null) : Destination
    /** A whiteboard, with one of its cards in the middle when one is named. */
    public data class Board(val space: Int, val card: Int? = null) : Destination
    /** Nothing in the app fits, so the notification centre opens, as on the website. */
    public data object Unknown : Destination

    public companion object {
        private val home = "https://workspace.violakrd.com/".toHttpUrl()
        private val tools = mapOf(
            "stories" to Area.Home, "inspiration" to Area.Inspiration, "logo-branding-brief" to Area.LogoBrief,
            "social-media-brief" to Area.SocialBrief, "feedback" to Area.Feedback,
            "attendance-requests" to Area.AttendanceRequests, "password-manager" to Area.Passwords,
        )
        private val card = Regex("""^viola://reminder/([rt]\d{1,18})$""")
        private val anchor = Regex("""reminder-(\d{1,18})""")

        /** Only our own addresses lead anywhere. Everything else is [Unknown], whatever it contains. */
        public fun parse(link: String?): Destination {
            if (link.isNullOrBlank()) return Unknown
            card.matchEntire(link)?.let { return Reminders(it.groupValues[1]) }
            val url = home.resolve(link)?.takeIf { it.isHttps && it.host == home.host } ?: return Unknown
            url.queryParameter("destination")?.takeIf { url.encodedPath == "/" }?.let { inner ->
                return if ("destination=" in inner) Unknown else parse(inner)
            }
            return if (url.encodedPath == "/") fromStart(url) else fromCalendarApp(url)
        }

        private fun fromStart(url: HttpUrl): Destination {
            url.queryParameter("story")?.toIntOrNull()?.let { return Story(it) }
            url.queryParameter("support")?.ifBlank { null }?.let { return SupportThread(it) }
            url.queryParameter("conversation")?.ifBlank { null }?.let { return Conversation(it) }
            url.queryParameter("chat")?.ifBlank { null }?.let { return ChatRoom(it, url.queryParameter("message")?.ifBlank { null }) }
            if (url.queryParameter("approvals") == "1") return Approvals
            if (url.queryParameter("notifications") == "1") return Open(Area.Inbox)
            val tool = url.queryParameter("tool") ?: return if (url.querySize == 0) Open(Area.Home) else Unknown
            return tools[tool]?.let(::Open) ?: Unknown
        }

        private fun fromCalendarApp(url: HttpUrl): Destination {
            val parts = url.pathSegments.filter { it.isNotEmpty() }
            if (parts.firstOrNull() != "clients-calendar") return Unknown
            val id = parts.getOrNull(2)?.toIntOrNull()
            return when (parts.getOrNull(1)) {
                null, "dashboard" -> if (url.fragment?.startsWith("reminder") == true) Reminders(anchor.matchEntire(url.fragment.orEmpty())?.let { "r${it.groupValues[1]}" }) else Open(Area.Home)
                "calendar" -> CalendarDay(url.queryParameter("date"), url.queryParameter("task")?.toIntOrNull())
                "tasks" -> CalendarDay(null)
                "production-team", "production" -> if (id != null) ProductionClient(id, url.queryParameter("month")) else Open(Area.Production)
                "reports" -> Open(if (parts.getOrNull(2) == "late-work") Area.LateWork else Area.Reports)
                "clients" -> if (id != null) ClientAssets(id, url.queryParameter("section")) else Open(Area.ClientAssets)
                "users" -> if (url.queryParameter("approvals") == "1") Approvals else Open(Area.Users)
                "roles" -> Open(Area.Roles)
                "spaces" -> if (id != null) Board(id, url.fragment?.removePrefix("node-")?.toIntOrNull()) else Open(Area.Spaces)
                "settings" -> Open(if (parts.getOrNull(2) == "telegram") Area.Telegram else Area.CalendarSettings)
                "telegram" -> Open(Area.Telegram)
                // An invitation under the same name belongs to somebody without an account.
                "social-brief" -> if (parts.getOrNull(2) in setOf("admin", "workspace")) Open(Area.SocialBrief) else Unknown
                "activity-logs", "activity" -> Open(Area.ActivityLog)
                else -> Unknown
            }
        }
    }
}
