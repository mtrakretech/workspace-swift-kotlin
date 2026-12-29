package com.violakrd.workspace.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate

@Serializable
public enum class TaskStatus {
    @SerialName("pending") Pending,
    @SerialName("completed") Completed,
}

@Serializable
public enum class TaskPhase(public val label: String) {
    @SerialName("prepare") Prepare("Preparing Day"),
    @SerialName("post") Post("Post date"),
    @SerialName("production") Production("Production Day"),
    @SerialName("cgi") Cgi("CGI Day"),
}

@Serializable
public enum class TaskMode(public val label: String) {
    @SerialName("prepare") Prepare("Preparing Day"),
    @SerialName("post") Post("Post date"),
    @SerialName("both") Both("Both"),
    @SerialName("production") Production("Production Day"),
    @SerialName("cgi") Cgi("CGI Day"),
}

@Serializable
public data class Member(
    val id: Int,
    val name: String = "",
    @SerialName("avatar_url") val avatarUrl: String? = null,
)

@Serializable
public data class ClientRef(
    /** Missing for work done for someone who is not a client; then only the name is known. */
    val id: Int? = null,
    val name: String = "",
    @SerialName("main_logo_url") val mainLogoUrl: String? = null,
    @SerialName("prepare_logo_url") val prepareLogoUrl: String? = null,
    @SerialName("post_logo_url") val postLogoUrl: String? = null,
    @SerialName("production_logo_url") val productionLogoUrl: String? = null,
    @SerialName("cgi_logo_url") val cgiLogoUrl: String? = null,
    @SerialName("print_primary_color") val primaryColor: String? = null,
    @SerialName("print_accent_color") val accentColor: String? = null,
    @SerialName("print_reel_color") val reelColor: String? = null,
    @SerialName("print_text_color") val textColor: String? = null,
)

/** Designs are yellow and reels are red everywhere in the workspace. */
public enum class WorkKind { Design, Reel, Other }

@Serializable
public data class WorkType(
    val id: Int,
    val name: String = "",
    val slug: String = "",
    val color: String? = null,
) {
    val kind: WorkKind
        get() {
            val text = "$slug $name".lowercase()
            return when {
                "reel" in text || "video" in text -> WorkKind.Reel
                "design" in text || "post" in text || "stor" in text -> WorkKind.Design
                else -> WorkKind.Other
            }
        }

    /** Extra work on top of the client's package. */
    val isExtra: Boolean get() = slug.startsWith("over-")
}

@Serializable
public data class TaskReference(
    val id: Int,
    val kind: String = "link",
    val name: String = "",
    val url: String = "",
    @SerialName("preview_url") val previewUrl: String? = null,
)

@Serializable
public data class PhaseStatuses(
    val prepare: TaskStatus = TaskStatus.Pending,
    val post: TaskStatus = TaskStatus.Pending,
    val production: TaskStatus = TaskStatus.Pending,
    val cgi: TaskStatus = TaskStatus.Pending,
)

/** A card on a Space that belongs to a task: an idea, a note, a file or a link. */
@Serializable
public data class SpaceNode(
    val id: Int,
    @SerialName("space_id") val spaceId: Int? = null,
    val kind: String = "",
    val title: String? = null,
    val content: String? = null,
    val url: String? = null,
    @SerialName("file_name") val fileName: String? = null,
    val assets: List<Asset> = emptyList(),
) {
    @Serializable
    public data class Asset(val id: Int, val kind: String = "", val name: String = "", val url: String = "")

    val isText: Boolean get() = kind in setOf("text", "note", "comment", "list")
}

@Serializable
public data class WorkspaceTask(
    val id: Int,
    @SerialName("user_id") val userId: Int? = null,
    @SerialName("client_id") val clientId: Int? = null,
    @SerialName("work_type_id") val workTypeId: Int? = null,
    @SerialName("external_name") val externalName: String? = null,
    @SerialName("scheduled_date") val scheduledRaw: String? = null,
    @SerialName("prepare_date") val prepareRaw: String? = null,
    @SerialName("production_date") val productionRaw: String? = null,
    @SerialName("cgi_date") val cgiRaw: String? = null,
    @SerialName("published_at") val publishedRaw: String? = null,
    @SerialName("task_mode") val mode: TaskMode = TaskMode.Post,
    @SerialName("effective_status") val status: TaskStatus = TaskStatus.Pending,
    @SerialName("phase_statuses") val phases: PhaseStatuses = PhaseStatuses(),
    @SerialName("can_edit") val canEdit: Boolean = false,
    @SerialName("can_complete_phases") val canComplete: List<TaskPhase> = emptyList(),
    val notes: String? = null,
    val user: Member? = null,
    val assignees: List<Member> = emptyList(),
    val client: ClientRef? = null,
    @SerialName("work_type") val workType: WorkType? = null,
    val references: List<TaskReference> = emptyList(),
    @SerialName("space_nodes") val spaceNodes: List<SpaceNode> = emptyList(),
) {
    val scheduledDay: LocalDate? get() = parseWorkspaceDay(scheduledRaw)
    val prepareDay: LocalDate? get() = parseWorkspaceDay(prepareRaw)
    val productionDay: LocalDate? get() = parseWorkspaceDay(productionRaw)
    val isDone: Boolean get() = status == TaskStatus.Completed
    val isPublished: Boolean get() = publishedRaw != null
    val clientName: String get() = client?.name?.ifBlank { null } ?: externalName ?: "Unknown"

    /** Older tasks have one person in `user` and nobody in `assignees`. */
    val people: List<Member> get() = assignees.ifEmpty { listOfNotNull(user) }

    public fun isFor(personId: Int): Boolean = userId == personId || assignees.any { it.id == personId }

    public fun status(phase: TaskPhase): TaskStatus = when (phase) {
        TaskPhase.Prepare -> phases.prepare
        TaskPhase.Post -> phases.post
        TaskPhase.Production -> phases.production
        TaskPhase.Cgi -> phases.cgi
    }

    /** The steps this person can finish now, in the order the work happens. */
    val openSteps: List<TaskPhase>
        get() {
            val phasesInMode = when (mode) {
                TaskMode.Prepare -> listOf(TaskPhase.Prepare)
                TaskMode.Post -> listOf(TaskPhase.Post)
                TaskMode.Both -> listOf(TaskPhase.Prepare, TaskPhase.Post)
                TaskMode.Production -> listOf(TaskPhase.Production)
                // The server has no way to finish a CGI day any more; old tasks still show it.
                TaskMode.Cgi -> emptyList()
            }
            return phasesInMode.filter { it in canComplete && status(it) == TaskStatus.Pending }
        }
}

/**
 * A person's own work first, then the kind of work their role does (designs for designers, reels for production),
 * then the rest. Work of equal weight keeps its order.
 */
public fun List<WorkspaceTask>.inOrderFor(account: Account): List<WorkspaceTask> {
    val preferred = buildSet {
        if ("production-team" in account.roles) add(WorkKind.Reel)
        if (account.roles.any { it in setOf("designer", "design-team", "graphic-designer") }) add(WorkKind.Design)
    }
    return sortedBy { task ->
        when {
            task.isFor(account.id) -> 0
            task.workType?.kind in preferred -> 1
            else -> 2
        }
    }
}

@Serializable
public data class ReminderPerson(val id: Int, val name: String = "", val avatar: String? = null)

@Serializable
public data class Reminder(
    val id: Int,
    val note: String = "",
    @SerialName("remind_at") val remindAtRaw: String,
    val client: String? = null,
    @SerialName("client_logo") val clientLogo: String? = null,
    @SerialName("client_primary_color") val clientColor: String? = null,
    @SerialName("user_id") val userId: Int? = null,
    val employee: String = "",
    val employees: List<ReminderPerson> = emptyList(),
    @SerialName("can_complete") val canComplete: Boolean = false,
    @SerialName("can_edit") val canEdit: Boolean = false,
) {
    val at: Instant get() = parseWorkspaceTime(remindAtRaw) ?: Instant.EPOCH
    val day: LocalDate get() = at.atZone(WorkspaceZone).toLocalDate()

    public fun isOverdue(now: Instant): Boolean = !at.isAfter(now)

    /** The server accepts Done only after the reminder's time. */
    public fun canFinish(now: Instant): Boolean = canComplete && isOverdue(now)
}
