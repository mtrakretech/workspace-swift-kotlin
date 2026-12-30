import Foundation

public enum TaskStatus: String, Decodable, Sendable { case pending, completed }
public enum TaskPhase: String, Decodable, Sendable, CaseIterable {
    case prepare, post, production, cgi
    public var label: String {
        switch self {
        case .prepare: "Preparing Day"
        case .post: "Post date"
        case .production: "Production Day"
        case .cgi: "CGI Day"
        }
    }
}
public enum TaskMode: String, Decodable, Sendable { case prepare, post, both, production, cgi }

public struct Member: Decodable, Sendable, Hashable, Identifiable {
    public var id: Int
    @Fallback<Blank> public var name: String
    public var avatarUrl: String?
    enum CodingKeys: String, CodingKey { case id, name, avatarUrl = "avatar_url" }
    public static func == (left: Member, right: Member) -> Bool { left.id == right.id && left.name == right.name && left.avatarUrl == right.avatarUrl }
    public func hash(into hasher: inout Hasher) { hasher.combine(id) }
}

public struct ClientRef: Decodable, Sendable {
    /// Missing for work done for someone who is not a client; then only the name is known.
    public var id: Int?
    @Fallback<Blank> public var name: String
    public var mainLogoUrl: String?
    public var primaryColor: String?
    public var accentColor: String?
    public var reelColor: String?
    public var textColor: String?
    enum CodingKeys: String, CodingKey {
        case id, name, mainLogoUrl = "main_logo_url", primaryColor = "print_primary_color", accentColor = "print_accent_color", reelColor = "print_reel_color", textColor =
            "print_text_color"
    }
}

/// Designs are yellow and reels are red everywhere in the workspace.
public enum WorkKind: Sendable { case design, reel, other }

public struct WorkType: Decodable, Sendable, Identifiable {
    public var id: Int
    @Fallback<Blank> public var name: String
    @Fallback<Blank> public var slug: String
    public var color: String?

    public var kind: WorkKind {
        let text = "\(slug) \(name)".lowercased()
        if text.contains("reel") || text.contains("video") { return .reel }
        return ["design", "post", "stor"].contains(where: text.contains) ? .design : .other
    }

    /// Extra work on top of the client's package.
    public var isExtra: Bool { slug.hasPrefix("over-") }
}

public struct TaskReference: Decodable, Sendable, Identifiable {
    public var id: Int
    @Fallback<Blank> public var kind: String
    @Fallback<Blank> public var name: String
    @Fallback<Blank> public var url: String
    public var previewUrl: String?
    enum CodingKeys: String, CodingKey { case id, kind, name, url, previewUrl = "preview_url" }
}

/// A card on a Space that belongs to a task: an idea, a note, a file or a link.
public struct SpaceNode: Decodable, Sendable, Identifiable {
    public struct Asset: Decodable, Sendable, Identifiable {
        public var id: Int
        @Fallback<Blank> public var kind: String
        @Fallback<Blank> public var name: String
        @Fallback<Blank> public var url: String
    }

    public var id: Int
    @Fallback<Blank> public var kind: String
    public var title: String?
    public var content: String?
    public var url: String?
    public var fileName: String?
    @Fallback<Empty<Asset>> public var assets: [Asset]
    enum CodingKeys: String, CodingKey { case id, kind, title, content, url, fileName = "file_name", assets }
    public var isText: Bool { ["text", "note", "comment", "list"].contains(kind) }
}

public struct WorkspaceTask: Decodable, Sendable, Identifiable {
    public var id: Int
    public var userId: Int?
    public var clientId: Int?
    public var externalName: String?
    public var scheduledRaw: String?
    public var prepareRaw: String?
    public var productionRaw: String?
    public var publishedRaw: String?
    private var modeRaw: TaskMode?
    private var statusRaw: TaskStatus?
    private var phases: [String: String]?
    @Fallback<No> public var canEdit: Bool
    @Fallback<Empty<String>> private var canComplete: [String]
    public var notes: String?
    public var user: Member?
    @Fallback<Empty<Member>> public var assignees: [Member]
    public var client: ClientRef?
    public var workType: WorkType?
    @Fallback<Empty<TaskReference>> public var references: [TaskReference]
    @Fallback<Empty<SpaceNode>> public var spaceNodes: [SpaceNode]

    enum CodingKeys: String, CodingKey {
        case id, userId = "user_id", clientId = "client_id", externalName = "external_name", scheduledRaw = "scheduled_date"
        case prepareRaw = "prepare_date", productionRaw = "production_date", publishedRaw = "published_at", modeRaw = "task_mode"
        case statusRaw = "effective_status", phases = "phase_statuses", canEdit = "can_edit", canComplete = "can_complete_phases"
        case notes, user, assignees, client, workType = "work_type", references, spaceNodes = "space_nodes"
    }

    public var mode: TaskMode { modeRaw ?? .post }
    public var isDone: Bool { statusRaw == .completed }
    public var isPublished: Bool { publishedRaw != nil }
    public var scheduledDay: Day? { Day(scheduledRaw) }
    public var prepareDay: Day? { Day(prepareRaw) }
    public var productionDay: Day? { Day(productionRaw) }
    public var clientName: String {
        if let name = client?.name, !name.isEmpty { return name }
        return externalName ?? "Unknown"
    }

    /// Older tasks have one person in `user` and nobody in `assignees`.
    public var people: [Member] { assignees.isEmpty ? [user].compactMap(\.self) : assignees }
    public func isFor(_ personId: Int) -> Bool { userId == personId || assignees.contains { $0.id == personId } }
    public func status(_ phase: TaskPhase) -> TaskStatus { phases?[phase.rawValue].flatMap(TaskStatus.init) ?? .pending }

    func mayFinish(_ phase: TaskPhase) -> Bool { canComplete.contains(phase.rawValue) }

    /// The steps this person can finish now, in the order the work happens.
    public var openSteps: [TaskPhase] {
        let steps: [TaskPhase] =
            switch mode {
            case .prepare: [.prepare]
            case .post: [.post]
            case .both: [.prepare, .post]
            case .production: [.production]
            // The server has no way to finish a CGI day any more; old tasks still show it.
            case .cgi: []
            }
        return steps.filter { mayFinish($0) && status($0) == .pending }
    }
}

public extension [WorkspaceTask] {
    /// A person's own work first, then the kind of work their role does (designs for designers, reels for production),
    /// then the rest. Work of equal weight keeps its order.
    func inOrder(for account: Account) -> [WorkspaceTask] {
        func weight(_ task: WorkspaceTask) -> Int {
            if task.isFor(account.id) { return 0 }
            switch task.workType?.kind {
            case .reel where account.roles.contains("production-team"): return 1
            case .design where !Set(["designer", "design-team", "graphic-designer"]).isDisjoint(with: account.roles): return 1
            default: return 2
            }
        }
        return enumerated().sorted { (weight($0.element), $0.offset) < (weight($1.element), $1.offset) }.map(\.element)
    }
}

public struct ReminderPerson: Decodable, Sendable, Identifiable {
    public var id: Int
    @Fallback<Blank> public var name: String
    public var avatar: String?
}

public struct Reminder: Decodable, Sendable, Identifiable {
    public var id: Int
    @Fallback<Blank> public var note: String
    public var remindAtRaw: String
    public var client: String?
    public var clientLogo: String?
    public var clientColor: String?
    @Fallback<Blank> public var employee: String
    @Fallback<Empty<ReminderPerson>> public var employees: [ReminderPerson]
    @Fallback<No> public var canComplete: Bool
    @Fallback<No> public var canEdit: Bool

    enum CodingKeys: String, CodingKey {
        case id, note, remindAtRaw = "remind_at", client, clientLogo = "client_logo", clientColor = "client_primary_color"
        case employee, employees, canComplete = "can_complete", canEdit = "can_edit"
    }

    public var at: Date { ErbilTime.moment(remindAtRaw) ?? .distantPast }
    public var day: Day { Day(at: at) }
    public func isOverdue(at now: Date) -> Bool { at <= now }
    /// The server accepts Done only after the reminder's time.
    public func canFinish(at now: Date) -> Bool { canComplete && isOverdue(at: now) }
}

public struct DashboardStats: Decodable, Sendable {
    @Fallback<Zero> public var designsToday: Int
    @Fallback<Zero> public var reelsToday: Int
    @Fallback<Zero> public var designsDone: Int
    @Fallback<Zero> public var reelsDone: Int
    @Fallback<Zero> public var totalYesterday: Int
    @Fallback<Zero> public var totalToday: Int
    @Fallback<Zero> public var totalTomorrow: Int
    enum CodingKeys: String, CodingKey {
        case designsToday = "posts_today", reelsToday = "reels_today", designsDone = "posts_completed_today", reelsDone = "reels_completed_today"
        case totalYesterday = "total_yesterday", totalToday = "total_today", totalTomorrow = "total_tomorrow"
    }
}

public struct DashboardPage: Decodable, Sendable {
    public var dashboardDate: String
    public var stats: DashboardStats
    @Fallback<Empty<WorkspaceTask>> public var yesterdayTasks: [WorkspaceTask]
    @Fallback<Empty<WorkspaceTask>> public var todayTasks: [WorkspaceTask]
    @Fallback<Empty<WorkspaceTask>> public var tomorrowTasks: [WorkspaceTask]
    @Fallback<Empty<Reminder>> public var calendarReminders: [Reminder]
    public var stories: StoryFeed?
    public var today: Day? { Day(dashboardDate) }
}

public struct CalendarEntry: Decodable, Sendable, Identifiable {
    public var id: String
    public var taskId: Int
    public var client: ClientRef?
    public var workType: WorkType?
    public var phase: TaskPhase
    public var status: TaskStatus
    public var logoUrl: String?
    enum CodingKeys: String, CodingKey {
        case id = "occurrence_key", taskId = "task_id", client, workType = "work_type", phase = "calendar_phase", status = "phase_status", logoUrl = "client_logo_url"
    }
}

public struct CalendarDay: Decodable, Sendable {
    @Fallback<Empty<WorkspaceTask>> public var prepare: [WorkspaceTask]
    @Fallback<Empty<WorkspaceTask>> public var post: [WorkspaceTask]
    @Fallback<Empty<WorkspaceTask>> public var production: [WorkspaceTask]
    public init() {}
    public var isEmpty: Bool { prepare.isEmpty && post.isEmpty && production.isEmpty }
}

public struct RoleRef: Decodable, Sendable, Identifiable {
    public var id: Int
    @Fallback<Blank> public var name: String
}

public struct CalendarSummary: Equatable, Sendable {
    public var clients = 0, total = 0, designs = 0, reels = 0, stories = 0, extraDesigns = 0, extraReels = 0, completed = 0, pending = 0
}

public struct CalendarPage: Decodable, Sendable {
    public var year: Int
    public var month: Int
    @PhpMap public var entries: [String: [CalendarEntry]]
    @PhpMap public var days: [String: CalendarDay]
    @Fallback<Empty<Reminder>> public var calendarReminders: [Reminder]
    public var selectedUserId: Int?
    public var selectedClientId: Int?
    @Fallback<Empty<Member>> public var employees: [Member]
    @Fallback<Empty<ClientRef>> public var clientPreviewClients: [ClientRef]
    @Fallback<Empty<ClientRef>> public var clients: [ClientRef]
    @Fallback<Empty<WorkType>> public var workTypes: [WorkType]
    @Fallback<Empty<RoleRef>> public var assignmentRoles: [RoleRef]
    @Fallback<No> public var canCreateTasks: Bool
    @Fallback<No> public var canFilterOverview: Bool
    /// The one client this month is about, with the colours for printing.
    public var previewClient: ClientRef?
    @Fallback<Empty<PastImport>> public var recentScheduleImports: [PastImport]
    @PhpMap private var settings: [String: JSON]
    /// The colour an administrator chose for the day of posting.
    public var postColor: String? { settings["day_color_post"]?.words }

    enum CodingKeys: String, CodingKey {
        case settings, year, month, entries = "calendarOccurrencesByDate", days = "dayTasksByDate", calendarReminders, selectedUserId, selectedClientId
        case employees, clientPreviewClients, clients, workTypes, assignmentRoles, canCreateTasks, canFilterOverview, previewClient, recentScheduleImports
    }

    public func entries(on day: Day) -> [CalendarEntry] { entries[day.description] ?? [] }
    public func tasks(on day: Day) -> CalendarDay { days[day.description] ?? CalendarDay() }

    /// The figures under the month. Work counts once, on the day it is posted, and only days of this month count.
    /// Extra work is inside Designs and Reels as well as on its own line, as on the website.
    public var summary: CalendarSummary {
        let prefix = "\(year)-\(Day.two(month))-"
        var posts: [Int: CalendarEntry] = [:]
        for (day, list) in entries where day.hasPrefix(prefix) {
            for entry in list where entry.phase == .post { posts[entry.taskId] = entry }
        }
        func count(_ slugs: String...) -> Int { posts.values.count { slugs.contains($0.workType?.slug ?? "") } }
        return CalendarSummary(
            clients: Set(posts.values.compactMap { $0.client?.id }).count, total: posts.count,
            designs: count("post", "over-post"), reels: count("reel", "over-reel"), stories: count("story", "over-story"),
            extraDesigns: count("over-post"), extraReels: count("over-reel"),
            completed: posts.values.count { $0.status == .completed }, pending: posts.values.count { $0.status == .pending }
        )
    }
}
