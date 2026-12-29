public enum AccountType: String, Decodable, Sendable {
    case superAdmin = "super-admin", client, production, employee

    public init(from decoder: any Decoder) throws {
        // A kind of account this app does not know yet gets the fewest rights a colleague has.
        self = try AccountType(rawValue: decoder.singleValueContainer().decode(String.self)) ?? .employee
    }
}

public struct Account: Decodable, Sendable, Equatable, Identifiable {
    public var id: Int
    @Fallback<Blank> public var email: String
    @Fallback<Blank> public var name: String
    public var avatarUrl: String?
    public var username: String?
    public var phone: String?
    public var jobTitle: String?
    public var attendanceEmployeeId: String?
    @Fallback<Empty<Int>> public var businessIds: [Int]
    @Fallback<Empty<String>> public var roles: [String]
    @Fallback<Empty<String>> public var permissions: [String]
    public var accountType: AccountType

    enum CodingKeys: String, CodingKey {
        case id, email, name, avatarUrl = "avatar_url", username, phone, jobTitle, attendanceEmployeeId, businessIds, roles, permissions, accountType
    }

    public init(id: Int, name: String = "", accountType: AccountType, roles: [String] = [], permissions: [String] = [], attendanceEmployeeId: String? = nil) {
        self.id = id
        self.accountType = accountType
        self.attendanceEmployeeId = attendanceEmployeeId
        self.name = name
        self.roles = roles
        self.permissions = permissions
    }

    public static func == (left: Account, right: Account) -> Bool {
        left.id == right.id && left.name == right.name && left.avatarUrl == right.avatarUrl && left.accountType == right.accountType
            && left.roles == right.roles && left.permissions == right.permissions && left.jobTitle == right.jobTitle
            && left.attendanceEmployeeId == right.attendanceEmployeeId && left.businessIds == right.businessIds
    }
}

public struct PersonCard: Decodable, Sendable {
    @Fallback<Blank> public var name: String
    public var avatarUrl: String?
    enum CodingKeys: String, CodingKey { case name, avatarUrl = "avatar_url" }
}

/// `GET /workspace/session`. No user and `pending` means the account waits for an administrator.
public struct Session: Decodable, Sendable {
    public var user: Account?
    @Fallback<No> public var pending: Bool
    public var pendingUser: PersonCard?
    public var administrator: PersonCard?
}

/// Everything a person can open. What each one shows and hides is decided in ``Access``, never in a screen.
public enum Area: String, CaseIterable, Sendable {
    case home, calendar, production, spaces, reports, lateWork, tools, profile, search, inbox, assistant
    case workTimer, inspiration, passwords, clientAssets, notes, services, packages, support
    case monthlyReport, logoBrief, socialBrief, feedback, liveSponsor
    case brandingPresentation, fontStudio, bioLink
    case teamAttendance, attendanceRequests, screenTime, storyArchive
    case users, roles, activityLog, telegram, calendarSettings, announcements, storySettings, seo, storage
}

/// The same rules as the website (`workspace-access.ts`) and the server (`User.php`), in one place.
/// The server checks every request again, so a mistake here hides or shows a button and opens nothing.
public struct Access: Sendable, Equatable {
    public let account: Account
    public init(_ account: Account) { self.account = account }

    public var isAdmin: Bool { account.accountType == .superAdmin }
    public var isClient: Bool { account.accountType == .client }
    public var isProductionOnly: Bool { account.accountType == .production }
    var isStaff: Bool { !isClient && has("viola-staff") }
    private var isManager: Bool { !isClient && has("manager") }
    private func has(_ role: String) -> Bool { account.roles.contains(role) }

    private static let everyone: Set = ["workspace-ai", "workspace-notes", "workspace-profile", "workspace-search"]
    private static let staffExtras: Set = [
        "workspace-spaces", "workspace-inspiration", "workspace-assets-download", "workspace-assets-upload",
        "workspace-reports-view", "view-production-team"
    ]
    private static let productionExtras: Set = ["view-production-team", "fill-production-team"]
    private static let adminOnlyPermissions: Set = ["workspace-memory", "workspace-developer"]
    private static let spaceRoles: Set = ["viola-staff", "manager", "content-writer"]

    public func can(_ permission: String) -> Bool {
        if isAdmin || Self.everyone.contains(permission) { return true }
        if isStaff, Self.staffExtras.contains(permission) { return true }
        if !isClient, has("production-team"), Self.productionExtras.contains(permission) { return true }
        return !Self.adminOnlyPermissions.contains(permission) && account.permissions.contains(permission)
    }

    public func canOpen(_ area: Area) -> Bool {
        if isAdmin { return true }
        return switch area {
        case .home, .calendar, .tools, .profile, .search, .inbox, .reports, .services, .packages, .support, .feedback,
            .logoBrief, .socialBrief, .activityLog, .screenTime:
            true
        case .assistant: can("workspace-ai")
        case .notes: can("workspace-notes")
        case .monthlyReport: can("workspace-reports-view")
        case .clientAssets: isClient || can("workspace-assets-download")
        case .production: !isClient && can("view-production-team")
        case .spaces: !isClient && can("workspace-spaces") && !Self.spaceRoles.isDisjoint(with: account.roles)
        case .liveSponsor: isClient || isStaff || isManager
        case .workTimer: isStaff || isManager
        case .inspiration, .passwords, .attendanceRequests: isStaff
        case .teamAttendance, .bioLink: isManager
        case .storyArchive: !isClient
        case .calendarSettings: !isClient && can("edit-settings")
        case .lateWork, .brandingPresentation, .fontStudio, .users, .roles, .telegram, .announcements, .storySettings,
            .seo, .storage:
            false
        }
    }

    /// Adding work to the calendar. The page's own `canCreateTasks` wins when it has loaded.
    public var canCreateTasks: Bool { isAdmin || (!isClient && !Self.spaceRoles.isDisjoint(with: account.roles)) }
    /// Notes, colleagues and files on a task are for the team only.
    public var seesTeamDetails: Bool { !isClient }
    /// An account linked to the fingerprint clock sees its own day on Home.
    public var hasAttendance: Bool { account.attendanceEmployeeId != nil }
}

public enum ToolGroup: Int, CaseIterable, Comparable, Sendable {
    case workspace, clients, admin, comingSoon
    public static func < (left: ToolGroup, right: ToolGroup) -> Bool { left.rawValue < right.rawValue }
}

/// The cards on the Tools screen. The raw value is the server's name for the card, used for the shared order and for badges.
public enum Tool: String, CaseIterable, Sendable, Identifiable {
    case workTimer = "Work Timer", inspiration = "Inspiration", passwords = "tool:password-manager"
    case monthlyReport = "tool:monthly-report", clientAssets = "Client Assets", notes = "Notes"
    case logoBrief = "tool:logo-branding-brief", socialBrief = "tool:social-media-brief"
    case services = "shortcut:services", packages = "shortcut:packages", support = "shortcut:support"
    case feedback = "shortcut:feedback", liveSponsor = "shortcut:sponsor"
    case brandingPresentation = "tool:brand-presentation", fontStudio = "tool:font-name", bioLink = "Bio Link"
    case portfolio = "shortcut:portfolio", team = "shortcut:team", jobs = "shortcut:jobs"

    public var id: String { rawValue }

    public var title: String {
        switch self {
        case .workTimer: "Work Timer"
        case .inspiration: "Inspiration"
        case .passwords: "Password Manager"
        case .monthlyReport: "Monthly Report"
        case .clientAssets: "Client Assets"
        case .notes: "Notes"
        case .logoBrief: "Logo Branding Brief"
        case .socialBrief: "Social Media Brief"
        case .services: "Viola Services"
        case .packages: "Viola Packages"
        case .support: "Support"
        case .feedback: "Feedback"
        case .liveSponsor: "Live Sponsor"
        case .brandingPresentation: "Branding Presentation"
        case .fontStudio: "Font"
        case .bioLink: "Create Bio Link"
        case .portfolio: "Portfolio"
        case .team: "Meet the Team"
        case .jobs: "Jobs"
        }
    }

    public var group: ToolGroup {
        switch self {
        case .monthlyReport, .logoBrief, .socialBrief, .feedback, .liveSponsor: .clients
        case .brandingPresentation, .fontStudio, .bioLink: .admin
        case .portfolio, .team, .jobs: .comingSoon
        default: .workspace
        }
    }

    public var area: Area? {
        switch self {
        case .workTimer: .workTimer
        case .inspiration: .inspiration
        case .passwords: .passwords
        case .monthlyReport: .monthlyReport
        case .clientAssets: .clientAssets
        case .notes: .notes
        case .logoBrief: .logoBrief
        case .socialBrief: .socialBrief
        case .services: .services
        case .packages: .packages
        case .support: .support
        case .feedback: .feedback
        case .liveSponsor: .liveSponsor
        case .brandingPresentation: .brandingPresentation
        case .fontStudio: .fontStudio
        case .bioLink: .bioLink
        case .portfolio, .team, .jobs: nil
        }
    }

    private static func full(_ sharedOrder: [String]) -> [String] {
        var seen = Set<String>()
        return ([workTimer.id, inspiration.id] + sharedOrder + allCases.map(\.id)).filter { seen.insert($0).inserted }
    }

    /// What one person sees on the Tools screen, in the order an administrator chose for everyone.
    public static func visible(to access: Access, sharedOrder: [String] = []) -> [(group: ToolGroup, tools: [Tool])] {
        let positions = Dictionary(uniqueKeysWithValues: full(sharedOrder).enumerated().map { ($1, $0) })
        let allowed = allCases.filter { tool in tool.area.map(access.canOpen) ?? true }
        // For a manager, Bio Link is an ordinary card and not an administrator's one.
        let groups = Dictionary(grouping: allowed) { $0 == .bioLink && !access.isAdmin ? ToolGroup.workspace : $0.group }
        return groups.keys.sorted().map { group in
            let tools = groups[group] ?? []
            guard group == .workspace || group == .clients else { return (group, tools) }
            return (group, tools.sorted { positions[$0.id, default: .max] < positions[$1.id, default: .max] })
        }
    }

    /// The order to save after an administrator moved a card. Cards they cannot see now keep their place.
    public static func order(_ sharedOrder: [String], moving moved: Tool, to target: Tool) -> [String] {
        var order = full(sharedOrder)
        guard let place = order.firstIndex(of: target.id) else { return order }
        order.removeAll { $0 == moved.id }
        order.insert(moved.id, at: min(place, order.count))
        return order
    }
}
