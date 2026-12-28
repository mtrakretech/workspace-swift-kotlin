import Foundation

/// One answer at start instead of four. A part the server could not make is missing.
public struct Boot: Decodable, Sendable {
    public struct Part<Body: Decodable & Sendable>: Decodable, Sendable {
        public var status: Int
        public var body: Body?
    }
    public struct Token: Decodable, Sendable { public var token: String }
    public struct Branding: Decodable, Sendable {
        public var appName: String?
        public var primaryColor: String?
        enum CodingKeys: String, CodingKey { case appName = "app_name", primaryColor = "primary_color" }
    }
    public var session: Part<Session>?
    public var csrf: Part<Token>?
    public var branding: Part<Branding>?
}

/// `/app-versions.json` at the site's root: the oldest build that may still be used.
public struct AppVersions: Decodable, Sendable {
    public struct Platform: Decodable, Sendable { public var oldest: Int }
    public var ios: Platform?
}

/// The numbers behind the live updates. They are only compared, never read.
public struct LiveMarks: Decodable, Sendable, Equatable {
    public var areas: [String: Double]
    private enum CodingKeys: CodingKey { case areas }

    public init(areas: [String: Double]) { self.areas = areas }
    public init(from decoder: any Decoder) throws {
        areas = try decoder.container(keyedBy: CodingKeys.self).decode(PhpMap<Double>.self, forKey: .areas).wrappedValue
    }

    /// The areas whose number moved since `before`. Nothing has changed when there is no earlier answer.
    public func changed(since before: LiveMarks?) -> Set<String> {
        guard let before else { return [] }
        return Set(areas.keys.filter { areas[$0] != before.areas[$0] })
    }
}

/// Every request the screens make, by the name of what a person does.
public struct Workspace: Sendable {
    public let http: WorkspaceHTTP
    public init(_ http: WorkspaceHTTP) { self.http = http }

    public func boot() async throws -> Boot {
        let boot: Boot = try await http.get("workspace/boot")
        if let token = boot.csrf?.body?.token, !token.isEmpty { await http.use(token: token) }
        return boot
    }

    public func session() async throws -> Session { try await http.get("workspace/session") }
    /// True when the account still waits for an administrator.
    public func signIn(email: String, password: String) async throws -> Bool { try await http.signIn(email: email, password: password) }
    public func signOut(pushEndpoint: String?) async throws { try await http.signOut(pushEndpoint: pushEndpoint) }
    public func versions() async throws -> AppVersions { try await http.getFromSite("app-versions.json") }
    public func liveMarks() async throws -> LiveMarks { try await http.getFromSite("workspace-live") }

    public func dashboard() async throws -> DashboardPage { try await http.page("dashboard") }
    public func attendanceToday() async throws -> Attendance { try await http.get("workspace/attendance/today") }
    public func weather(in city: City) async throws -> Weather { try await http.get("weather/\(city.rawValue)") }

    public func calendar(year: Int, month: Int, clientId: Int? = nil, personId: Int? = nil) async throws -> CalendarPage {
        try await http.page("calendar", query: ["month": "\(month)", "year": "\(year)", "client_id": clientId.map(String.init), "user_id": personId.map(String.init)])
    }

    public func finish(_ task: WorkspaceTask, _ phase: TaskPhase, notes: String?) async throws {
        let body: [String: JSON] = ["notes": .string(notes?.trimmingCharacters(in: .whitespacesAndNewlines) ?? "")]
        switch phase {
        case .prepare: try await http.post("tasks/\(task.id)/prepare", body)
        case .production: try await http.post("tasks/\(task.id)/produce", body)
        case .post: try await http.put("tasks/\(task.id)/complete", body)
        case .cgi: throw WorkspaceError.notAllowed("A CGI day can no longer be finished.")
        }
    }

    public func reopen(_ task: WorkspaceTask, _ phase: TaskPhase) async throws { try await http.put("tasks/\(task.id)/revert", ["phase": .string(phase.rawValue)]) }
    public func setPublished(_ task: WorkspaceTask, _ published: Bool) async throws { try await http.put("tasks/\(task.id)/published", ["published": .bool(published)]) }
    public func finish(_ reminder: Reminder) async throws { try await http.post("workspace/reminders/\(reminder.id)/done") }
    public func delete(_ reminder: Reminder) async throws { try await http.delete("calendar/reminders/\(reminder.id)") }

    /// Pass the last version to be told `unchanged` instead of getting the whole list again.
    public func inbox(version: String? = nil) async throws -> Inbox { try await http.get("workspace/notifications/inbox", query: ["version": version]) }
    public func markRead(_ item: InboxItem) async throws { try await http.post("workspace/notifications/read", ["id": .int(item.id)]) }
    public func markAllRead() async throws { try await http.post("workspace/notifications/read-all") }
    public func sectionUpdates() async throws -> SectionUpdates { try await http.get("workspace/section-updates") }

    private struct CardOrder: Decodable, Sendable { @Fallback<Empty<String>> var order: [String] }
    public func toolOrder() async throws -> [String] { try await http.get("workspace/card-order", as: CardOrder.self).order }
    public func saveToolOrder(_ order: [String]) async throws { try await http.post("workspace/card-order", ["order": .list(order.map(JSON.string))]) }
}
