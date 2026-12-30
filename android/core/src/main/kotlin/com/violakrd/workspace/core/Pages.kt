package com.violakrd.workspace.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.LocalDate

/** What every page carries besides its own data. */
@Serializable
public data class PageAuth(
    val permissions: List<String> = emptyList(),
    val isSuperAdmin: Boolean = false,
    val isClient: Boolean = false,
    val isProductionOnly: Boolean = false,
    val postOnly: Boolean = false,
)

@Serializable
public data class Flash(val success: String? = null, val error: String? = null)

@Serializable
public data class DashboardStats(
    @SerialName("posts_today") val designsToday: Int = 0,
    @SerialName("reels_today") val reelsToday: Int = 0,
    @SerialName("posts_completed_today") val designsDone: Int = 0,
    @SerialName("reels_completed_today") val reelsDone: Int = 0,
    @SerialName("total_yesterday") val totalYesterday: Int = 0,
    @SerialName("total_today") val totalToday: Int = 0,
    @SerialName("total_tomorrow") val totalTomorrow: Int = 0,
)

@Serializable
public data class ReminderDates(val yesterday: String = "", val today: String = "", val tomorrow: String = "")

@Serializable
public data class DashboardPage(
    val dashboardDate: String = "",
    val stats: DashboardStats = DashboardStats(),
    val yesterdayTasks: List<WorkspaceTask> = emptyList(),
    val todayTasks: List<WorkspaceTask> = emptyList(),
    val tomorrowTasks: List<WorkspaceTask> = emptyList(),
    val calendarReminders: List<Reminder> = emptyList(),
    val reminderDates: ReminderDates = ReminderDates(),
    val stories: StoryFeed? = null,
) {
    val today: LocalDate? get() = parseWorkspaceDay(dashboardDate)
}

@Serializable
public data class CalendarEntry(
    @SerialName("occurrence_key") val key: String,
    @SerialName("task_id") val taskId: Int,
    val client: ClientRef? = null,
    @SerialName("work_type") val workType: WorkType? = null,
    @SerialName("calendar_date") val dayRaw: String,
    @SerialName("calendar_phase") val phase: TaskPhase,
    @SerialName("phase_status") val status: TaskStatus = TaskStatus.Pending,
    @SerialName("client_logo_url") val logoUrl: String? = null,
)

@Serializable
public data class CalendarDay(
    val prepare: List<WorkspaceTask> = emptyList(),
    val post: List<WorkspaceTask> = emptyList(),
    val production: List<WorkspaceTask> = emptyList(),
) {
    val isEmpty: Boolean get() = prepare.isEmpty() && post.isEmpty() && production.isEmpty()
}

internal object EntriesByDay : PhpMapSerializer<List<CalendarEntry>>(kotlinx.serialization.builtins.ListSerializer(CalendarEntry.serializer()))
internal object TasksByDay : PhpMapSerializer<CalendarDay>(CalendarDay.serializer())

@Serializable
public data class RoleRef(val id: Int, val name: String = "")

@Serializable
public data class CalendarPage(
    val year: Int,
    val month: Int,
    @Serializable(with = EntriesByDay::class) @SerialName("calendarOccurrencesByDate") val entries: Map<String, List<CalendarEntry>> = emptyMap(),
    @Serializable(with = TasksByDay::class) @SerialName("dayTasksByDate") val days: Map<String, CalendarDay> = emptyMap(),
    val calendarReminders: List<Reminder> = emptyList(),
    val selectedUserId: Int? = null,
    val selectedClientId: Int? = null,
    val employees: List<Member> = emptyList(),
    val clientPreviewClients: List<ClientRef> = emptyList(),
    val clients: List<ClientRef> = emptyList(),
    val workTypes: List<WorkType> = emptyList(),
    val assignmentRoles: List<RoleRef> = emptyList(),
    val canCreateTasks: Boolean = false,
    val canFilterOverview: Boolean = false,
    val previewClient: ClientRef? = null,
    val calendarClientSummary: ClientMonth? = null,
    val recentScheduleImports: List<PastImport> = emptyList(),
) {
    /** The boxes under the month, in the website's order. One client has their own, counted by the server. */
    public fun figures(isClient: Boolean): List<CalendarFigure> {
        calendarClientSummary?.let { one ->
            return listOf(
                CalendarFigure("Designs", one.posts ?: 0, CalendarFocus.Designs), CalendarFigure("Reels", one.reels ?: 0, CalendarFocus.Reels), CalendarFigure("Stories", one.stories ?: 0, CalendarFocus.Stories),
                CalendarFigure("Posts done", one.postsDone ?: 0), CalendarFigure("XAM", one.xams ?: 0), CalendarFigure("Reels editing", one.editing ?: 0),
                CalendarFigure("Reels posted", one.posted ?: 0),
            )
        }
        val all = summary()
        return listOfNotNull(
            CalendarFigure("Clients scheduled", all.clients, CalendarFocus.Clients).takeIf { !isClient },
            CalendarFigure("Total scheduled", all.total, CalendarFocus.Total), CalendarFigure("Designs", all.designs, CalendarFocus.Designs), CalendarFigure("Reels", all.reels, CalendarFocus.Reels),
            CalendarFigure("Stories", all.stories, CalendarFocus.Stories).takeIf { !isClient },
            CalendarFigure("Extra Design", all.extraDesigns, CalendarFocus.ExtraDesigns), CalendarFigure("Extra Reel", all.extraReels, CalendarFocus.ExtraReels),
            CalendarFigure("Completed", all.completed, CalendarFocus.Completed), CalendarFigure("Pending", all.pending, CalendarFocus.Pending),
        )
    }

    public fun entriesOn(day: LocalDate): List<CalendarEntry> = entries[day.toString()].orEmpty()
    public fun tasksOn(day: LocalDate): CalendarDay = days[day.toString()] ?: CalendarDay()

    /**
     * The figures under the month. Work counts once, on the day it is posted, and only days of this month count.
     * Extra work is inside Designs and Reels as well as on its own line, as on the website.
     */
    public fun summary(): CalendarSummary {
        val prefix = "%04d-%02d-".format(year, month)
        val posts = entries.filterKeys { it.startsWith(prefix) }.values.flatten()
            .filter { it.phase == TaskPhase.Post }.associateBy { it.taskId }.values
        fun count(vararg slugs: String) = posts.count { it.workType?.slug in slugs }
        return CalendarSummary(
            clients = posts.mapNotNull { it.client?.id }.distinct().size,
            total = posts.size,
            designs = count("post", "over-post"),
            reels = count("reel", "over-reel"),
            stories = count("story", "over-story"),
            extraDesigns = count("over-post"),
            extraReels = count("over-reel"),
            completed = posts.count { it.status == TaskStatus.Completed },
            pending = posts.count { it.status == TaskStatus.Pending },
        )
    }
}

/** One box under the month. With a [focus] a touch leaves only the work it counts on the days. */
public data class CalendarFigure(val title: String, val count: Int, val focus: CalendarFocus? = null)

/** What was planned and done for one client in a month. */
@Serializable
public data class ClientMonth(
    val posts: Int? = null, val reels: Int? = null, val stories: Int? = null, val xams: Int? = null,
    val posted: Int? = null, val editing: Int? = null, @SerialName("posts_done") val postsDone: Int? = null,
)

/** How many logos stand side by side on a day, so that all of them fit into a square. */
public fun logoColumns(count: Int): Int = generateSequence(1) { it + 1 }.first { it * it >= count }

public data class CalendarSummary(
    val clients: Int, val total: Int, val designs: Int, val reels: Int, val stories: Int,
    val extraDesigns: Int, val extraReels: Int, val completed: Int, val pending: Int,
)
