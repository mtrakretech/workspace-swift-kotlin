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

    /// Whether an app must be updated before it can be used. A build without a number is never stopped.
    public static func stops(build: String?, oldest: Int?) -> Bool {
        guard let build = build.flatMap(Int.init), let oldest else { return false }
        return build < oldest
    }

    /// Whether the phone should tell of it while the app is closed: once for every version that must be put on.
    public static func tells(build: String?, oldest: Int?, told: Int?) -> Bool {
        guard stops(build: build, oldest: oldest), let oldest else { return false }
        return (told ?? 0) < oldest
    }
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

public struct Finding: Decodable, Sendable, Identifiable, Equatable {
    public var id: String
    @Fallback<Blank> public var title: String
    @Fallback<Blank> public var subtitle: String
    @Fallback<Blank> public var url: String
    @Fallback<Blank> public var category: String
    public static func == (left: Finding, right: Finding) -> Bool { left.id == right.id && left.title == right.title }
}

private struct Findings: Decodable, Sendable { @Fallback<Empty<Finding>> var items: [Finding] }

/// Every request the screens make, by the name of what a person does.
public struct Workspace: Sendable {
    public let http: WorkspaceHTTP
    public init(_ http: WorkspaceHTTP) { self.http = http }

    public func boot() async throws -> Boot {
        let boot: Boot = try await http.get("workspace/boot")
        if let token = boot.csrf?.body?.token, !token.isEmpty { await http.use(token: token) }
        return boot
    }

    public func session() async throws -> Session { try await http.get("workspace/session", keep: "session") }
    /// True when the account still waits for an administrator.
    public func signIn(email: String, password: String) async throws -> Bool { try await http.signIn(email: email, password: password) }
    /// Sends a four digit code to the address. The account is made in ``confirmSignUp(code:photo:)``.
    public func signUp(name: String, email: String, password: String) async throws {
        try await http.post(
            "workspace/signup",
            [
                "name": .string(name.trimmingCharacters(in: .whitespacesAndNewlines)), "email": .string(Self.address(email)),
                "password": .string(password), "password_confirmation": .string(password)
            ])
    }

    /// The photo is required. The new account then waits for an administrator.
    public func confirmSignUp(code: String, photo: Data) async throws {
        var form = FormBody()
        form.add("code", code)
        form.add("avatar", file: photo, named: "profile-photo.jpg", type: "image/jpeg")
        try await http.post("workspace/signup/verify", form: form)
    }

    /// Mails a four digit code when the address belongs to an active account. The answer never says whether it does.
    public func startRecovery(email: String) async throws { try await http.post("workspace/recovery", ["email": .string(Self.address(email))]) }
    public func resetPassword(code: String, password: String) async throws {
        try await http.post("workspace/recovery/reset", ["code": .string(code), "password": .string(password), "password_confirmation": .string(password)])
    }

    private static func address(_ email: String) -> String { email.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() }

    public func signOut(pushEndpoint: String?) async throws { try await http.signOut(pushEndpoint: pushEndpoint) }
    public func versions() async throws -> AppVersions { try await http.getFromSite("app-versions.json") }
    public func liveMarks() async throws -> LiveMarks { try await http.getFromSite("workspace-live") }

    public func dashboard() async throws -> DashboardPage { try await http.page("dashboard", keep: "home") }
    public func attendanceToday() async throws -> Attendance { try await http.get("workspace/attendance/today", keep: "attendance") }
    public func weather(in city: City) async throws -> Weather { try await http.get("weather/\(city.rawValue)", keep: "weather") }

    public func calendar(year: Int, month: Int, clientId: Int? = nil, personId: Int? = nil) async throws -> CalendarPage {
        try await http.page(
            "calendar", query: ["month": "\(month)", "year": "\(year)", "client_id": clientId.map(String.init), "user_id": personId.map(String.init)])
    }

    /// `tellTeam` sends the team a notification that the post is done. It exists for the post day only.
    public func finish(_ task: WorkspaceTask, _ phase: TaskPhase, notes: String?, tellTeam: Bool = false) async throws {
        var body: [String: JSON] = ["notes": .string(notes?.trimmingCharacters(in: .whitespacesAndNewlines) ?? "")]
        if phase == .post { body["notify_roles"] = .bool(tellTeam) }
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
    public func inbox(version: String? = nil) async throws -> Inbox { try await http.get("workspace/notifications/inbox", query: ["version": version], keep: version == nil ? "inbox" : nil) }
    public func markRead(_ item: InboxItem) async throws { try await http.post("workspace/notifications/read", ["id": .int(item.id)]) }
    public func markAllRead() async throws { try await http.post("workspace/notifications/read-all") }
    public func sectionUpdates() async throws -> SectionUpdates { try await http.get("workspace/section-updates", keep: "updates") }

    /// Clients, tasks, files and inspiration this person may see. The server wants at least two letters.
    public func search(_ text: String) async throws -> [Finding] {
        try await http.get("workspace/search", query: ["q": text.trimmingCharacters(in: .whitespacesAndNewlines)], as: Findings.self).items
    }

    private struct CardOrder: Decodable, Sendable { @Fallback<Empty<String>> var order: [String] }
    public func toolOrder() async throws -> [String] { try await http.get("workspace/card-order", keep: "order", as: CardOrder.self).order }

    /// What the last start left behind for Home and what stands around it. It is read beside the start of the app, so that
    /// Home stands there with the first picture.
    public struct Start: Sendable {
        public var session: Session?
        public var home: DashboardPage?
        public var attendance: Attendance?
        public var weather: Weather?
        public var updates: SectionUpdates?
        public var inbox: Inbox?
        public var order: [String]?
        public init() {}
    }

    public func keptStart() async -> Start {
        let http = http
        async let home: DashboardPage? = http.keptPage("home")
        async let inbox: Inbox? = http.kept("inbox")
        async let rest = {
            var start = Start()
            (start.session, start.attendance, start.weather) = (http.kept("session"), http.kept("attendance"), http.kept("weather"))
            (start.updates, start.order) = (http.kept("updates"), http.kept("order", as: CardOrder.self)?.order)
            return start
        }()
        var start = await rest
        (start.home, start.inbox) = (await home, await inbox)
        return start
    }
    public func saveToolOrder(_ order: [String]) async throws { try await http.post("workspace/card-order", ["order": .list(order.map(JSON.string))]) }
}
