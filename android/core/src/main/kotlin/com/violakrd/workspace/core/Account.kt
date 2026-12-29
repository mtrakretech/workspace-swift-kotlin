package com.violakrd.workspace.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
public enum class AccountType {
    @SerialName("super-admin") SuperAdmin,
    @SerialName("client") Client,
    @SerialName("production") Production,
    @SerialName("employee") Employee,
}

@Serializable
public data class Account(
    val id: Int,
    val email: String = "",
    val name: String = "",
    @SerialName("avatar_url") val avatarUrl: String? = null,
    val username: String? = null,
    val phone: String? = null,
    val jobTitle: String? = null,
    val attendanceEmployeeId: String? = null,
    val businessIds: List<Int> = emptyList(),
    val roles: List<String> = emptyList(),
    val permissions: List<String> = emptyList(),
    val accountType: AccountType = AccountType.Employee,
)

@Serializable
public data class PersonCard(
    val name: String = "",
    @SerialName("avatar_url") val avatarUrl: String? = null,
)

/** `GET /workspace/session`. No user and `pending` means the account waits for an administrator. */
@Serializable
public data class Session(
    val user: Account? = null,
    val pending: Boolean = false,
    val pendingUser: PersonCard? = null,
    val administrator: PersonCard? = null,
)

/** Everything a person can open. What each one shows and hides is decided in [Access], never in a screen. */
public enum class Area {
    Home, Calendar, Production, Spaces, Reports, LateWork, Tools, Profile, Search, Inbox, Assistant,
    WorkTimer, Inspiration, Passwords, ClientAssets, Notes, Services, Packages, Support,
    MonthlyReport, LogoBrief, SocialBrief, Feedback, LiveSponsor,
    BrandingPresentation, FontStudio, BioLink,
    TeamAttendance, AttendanceRequests, ScreenTime, StoryArchive,
    Users, Roles, ActivityLog, Telegram, CalendarSettings, Announcements, StorySettings, Seo, Storage, Mail, Branding, Appearance,
}

/**
 * The same rules as the website (`workspace-access.ts`) and the server (`User.php`), in one place.
 * The server checks every request again, so a mistake here hides or shows a button and opens nothing.
 */
public class Access(public val account: Account) {
    public val isAdmin: Boolean = account.accountType == AccountType.SuperAdmin
    public val isClient: Boolean = account.accountType == AccountType.Client
    public val isProductionOnly: Boolean = account.accountType == AccountType.Production
    private val isStaff = !isClient && has("viola-staff")
    private val isManager = !isClient && has("manager")

    /** Screen Time shows them the whole team. */
    public val leadsTeam: Boolean = isAdmin || isManager

    /** The builder of the Monthly Report, which changes one document for the whole agency. */
    public val buildsReports: Boolean get() = isAdmin
    /** The report service gives them the whole document and has no shorter answer for them. */
    internal val readsWholeReport: Boolean get() = isAdmin || isStaff

    /** The list of filmed videos as a table for a computer. */
    public val canExportProduction: Boolean get() = !isClient && !isProductionOnly

    private fun has(role: String) = role in account.roles

    public fun can(permission: String): Boolean = when {
        isAdmin -> true
        permission in everyone -> true
        isStaff && permission in staffExtras -> true
        !isClient && has("production-team") && permission in productionExtras -> true
        permission in adminOnlyPermissions -> false
        else -> permission in account.permissions
    }

    public fun canOpen(area: Area): Boolean = isAdmin || when (area) {
        Area.Home, Area.Calendar, Area.Tools, Area.Profile, Area.Search, Area.Inbox, Area.Reports,
        Area.Services, Area.Packages, Area.Support, Area.Feedback, Area.LogoBrief, Area.SocialBrief,
        Area.ActivityLog, Area.ScreenTime -> true

        Area.Assistant -> can("workspace-ai")
        Area.Notes -> can("workspace-notes")
        Area.MonthlyReport -> can("workspace-reports-view")
        Area.ClientAssets -> isClient || can("workspace-assets-download")
        Area.Production -> !isClient && can("view-production-team")
        Area.Spaces -> !isClient && can("workspace-spaces") && account.roles.any { it in spaceRoles }
        Area.LiveSponsor -> isClient || isStaff || isManager
        Area.WorkTimer -> isStaff || isManager
        Area.Inspiration, Area.Passwords, Area.AttendanceRequests -> isStaff
        Area.TeamAttendance, Area.BioLink -> isManager
        Area.StoryArchive -> !isClient
        Area.CalendarSettings -> !isClient && can("edit-settings")

        Area.LateWork, Area.BrandingPresentation, Area.FontStudio, Area.Users, Area.Roles, Area.Telegram,
        Area.Announcements, Area.StorySettings, Area.Seo, Area.Storage, Area.Mail, Area.Branding, Area.Appearance -> false
    }

    /** Adding work to the calendar. The page's own `canCreateTasks` wins when it has loaded. */
    public val canCreateTasks: Boolean =
        isAdmin || !isClient && account.roles.any { it in taskCreators }

    /** Notes, colleagues and files on a task are for the team only. */
    public val seesTeamDetails: Boolean = !isClient

    private val managesAllTasks = isAdmin || isStaff

    /** The task's own `canEdit` says whether it can be changed at all. */
    public val canReassignTasks: Boolean = managesAllTasks

    public fun canDelete(task: WorkspaceTask): Boolean =
        managesAllTasks || !isClient && can("delete-tasks") && task.isFor(account.id)

    /** The website offers reminders to the team only. */
    public val canAddReminders: Boolean = !isClient

    /** The server drops the note of a designer or of someone who is only in production, so they are not asked for one. */
    public val canNoteWhenFinishing: Boolean = isAdmin || !(isProductionOnly || has("designer") || account.roles == listOf("production-team"))

    /** Changing a task on a Space. Designers and people who are only in production may not, whatever rights they have. */
    public val canEditBoardTasks: Boolean = isAdmin || !isClient && !isProductionOnly && !has("designer") && can("edit-tasks")

    /** Notes that belong to a Space are the content writer's. */
    public val canEditSpaceNotes: Boolean = isAdmin || has("content-writer")

    /** Viola AI's Work, which answers with what is known about a client. */
    public val canWorkWithAi: Boolean = isAdmin || !isClient && !has("ai-no-client-info")
    /** Viola AI's memory. */
    public val hasAiMemory: Boolean = can("workspace-memory")
    /** Viola AI's keys for other programs. */
    public val hasAiKeys: Boolean = can("workspace-developer")
    /** Who may use Viola AI, its models, settings and costs. */
    public val runsAi: Boolean = isAdmin

    /** An account linked to the fingerprint clock sees its own day on Home. */
    public val hasAttendance: Boolean = account.attendanceEmployeeId != null

    private companion object {
        val everyone = setOf("workspace-ai", "workspace-notes", "workspace-profile", "workspace-search")
        val staffExtras = setOf(
            "workspace-spaces", "workspace-inspiration", "workspace-assets-download", "workspace-assets-upload",
            "workspace-reports-view", "view-production-team",
        )
        val productionExtras = setOf("view-production-team", "fill-production-team")
        val adminOnlyPermissions = setOf("workspace-memory", "workspace-developer")
        val spaceRoles = setOf("viola-staff", "manager", "content-writer")
        val taskCreators = setOf("viola-staff", "manager", "content-writer")
    }
}
