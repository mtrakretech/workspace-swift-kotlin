import Foundation

// What only an administrator sees: people, roles, announcements and the settings of the whole workspace.

// MARK: People

public struct WorkspaceRole: Decodable, Identifiable, Sendable, Equatable {
    public struct Permission: Decodable, Identifiable, Sendable, Hashable { public var id: Int; public var name: String }
    public var id: Int, name: String
    @Fallback<Blank> public private(set) var slug: String
    public var description: String?
    @Fallback<Empty<Permission>> public private(set) var permissions: [Permission]
    public var isAdmin: Bool { slug == "super-admin" }
    public var isClient: Bool { slug == "client" }
    /// Everybody who works here has it, so nobody chooses it.
    public var isPlain: Bool { slug == "employee" }
    public var canChange: Bool { !isAdmin }
    public var canDelete: Bool { !["super-admin", "employee", "designer", "production-team", "client"].contains(slug) }
}

public struct AccountMember: Decodable, Identifiable, Sendable, Equatable {
    public struct Business: Decodable, Identifiable, Sendable, Equatable { public var id: Int; public var name: String }
    public var id: Int, name: String
    @Fallback<Blank> public private(set) var email: String
    @Fallback<LooseNo> private var is_active: LooseBool
    private var signup_pending: LooseBool?
    public var avatarUrl: String?
    @Fallback<Empty<WorkspaceRole>> public private(set) var roles: [WorkspaceRole]
    public var clientId: Int?
    public var client: Business?
    @Fallback<Empty<Business>> public private(set) var businesses: [Business]
    @Fallback<Empty<String>> public private(set) var telegram: [String]
    public var employeeId: String?
    private enum CodingKeys: String, CodingKey {
        case id, name, email, is_active, signup_pending, avatarUrl = "avatar_url", roles, clientId = "client_id", client, businesses = "workspace_client_assignments", telegram =
            "telegram_usernames", employeeId = "attendance_employee_id"
    }
    public var isActive: Bool { is_active.isTrue }
    /// Signed up and waits for a yes.
    public var isWaiting: Bool { signup_pending?.isTrue == true && !isActive }
    public var isClient: Bool { roles.contains(where: \.isClient) }
    public var isAdmin: Bool { roles.contains(where: \.isAdmin) }
    /// What the roles are called here, without the one that everybody has.
    public var roleWords: String { let shown = roles.filter { !$0.isPlain || roles.count == 1 }; return shown.isEmpty ? "No role yet" : shown.map(\.name).joined(separator: ", ") }
}

public struct MembersPage: Decodable, Sendable, Equatable {
    public struct Business: Decodable, Identifiable, Sendable, Equatable {
        public var id: Int, name: String
        public var logo: String?
        private enum CodingKeys: String, CodingKey { case id, name, logo = "main_logo_url" }
    }
    @Fallback<Empty<AccountMember>> public private(set) var users: [AccountMember]
    @Fallback<Empty<WorkspaceRole>> public private(set) var roles: [WorkspaceRole]
    @Fallback<Empty<Business>> public private(set) var clients: [Business]
    public var waiting: [AccountMember] { users.filter(\.isWaiting) }
}

/// Somebody from the clock, to join with an account.
public struct ClockPerson: Decodable, Identifiable, Sendable, Equatable {
    public var id: String, name: String
    private enum CodingKeys: String, CodingKey { case id = "employee_id", name }
}

/// An account as it is being written.
public struct MemberWish: Sendable, Equatable {
    public var name = "", email = "", password = "", isActive = true, roles: Set<Int> = [], clientId: Int?, businesses: Set<Int> = [], telegram = "", employeeId: String?
    public init() {}
    public init(_ member: AccountMember) {
        (name, email, isActive, roles) = (member.name, member.email, member.isActive, Set(member.roles.map(\.id)))
        (clientId, businesses, telegram, employeeId) = (member.clientId, Set(member.businesses.map(\.id)), member.telegram.joined(separator: ", "), member.employeeId)
    }

    /// A client's account has no other role, and a staff role takes the client's away.
    public mutating func turn(_ role: WorkspaceRole, _ all: [WorkspaceRole]) {
        let client = all.first(where: \.isClient)?.id
        if roles.contains(role.id) { roles.remove(role.id) } else if role.isClient { roles = [role.id] } else { roles.insert(role.id); if let client { roles.remove(client) } }
        if client.map(roles.contains) != true { (clientId, businesses) = (nil, []) } else { employeeId = nil }
    }
    public func isClient(_ all: [WorkspaceRole]) -> Bool { all.contains { $0.isClient && roles.contains($0.id) } }

    public var usernames: [String] {
        var known: Set<String> = []
        return telegram.split { $0 == "," || $0.isWhitespace }.map { $0.hasPrefix("@") ? String($0) : "@" + $0 }.filter { known.insert($0).inserted }
    }

    public func problem(isNew: Bool, _ all: [WorkspaceRole]) -> String? {
        if name.trimmingCharacters(in: .whitespaces).isEmpty { return "Write the name." }
        if email.wholeMatch(of: /[^\s@]+@[^\s@]+\.[^\s@]+/) == nil { return "Write a whole email address." }
        if isNew, password.count < 6 { return "The password needs 6 signs or more." }
        if isClient(all), isActive, clientId == nil, businesses.isEmpty { return "Choose the client that this account belongs to." }
        if usernames.count > 10 || usernames.contains(where: { $0.wholeMatch(of: /@[A-Za-z][A-Za-z0-9_]{4,31}/) == nil }) {
            return "A Telegram name has 5 letters or more, like @cedarcafe. Ten names fit."
        }
        return nil
    }

    func fields(isNew: Bool, _ all: [WorkspaceRole]) -> [String: JSON] {
        let isClient = isClient(all)
        var body: [String: JSON] = [
            "name": .string(name.trimmingCharacters(in: .whitespaces)), "email": .string(email.trimmingCharacters(in: .whitespaces)), "is_active": .bool(isActive),
            "roles": .list(roles.sorted().map(JSON.int)),
            "client_id": isClient ? clientId.map(JSON.int) ?? .null : .null, "assigned_client_ids": .list(isClient ? businesses.sorted().map(JSON.int) : []),
            "telegram_usernames": .list(usernames.map(JSON.string)),
            "attendance_employee_id": isClient ? .null : employeeId.map(JSON.string) ?? .null
        ]
        if isNew { body["password"] = .string(password) }
        return body
    }
}

public struct RolesPage: Decodable, Sendable {
    public struct Group: Identifiable, Sendable { public var id: String; public var permissions: [WorkspaceRole.Permission] }
    public var roles: [WorkspaceRole]
    public var groups: [Group]
    private enum CodingKeys: String, CodingKey { case roles, permissions }
    public init(from decoder: any Decoder) throws {
        let box = try decoder.container(keyedBy: CodingKeys.self)
        roles = try box.decode([WorkspaceRole].self, forKey: .roles)
        groups = ((try? box.decode([String: [WorkspaceRole.Permission]].self, forKey: .permissions)) ?? [:]).sorted { $0.key < $1.key }.map {
            Group(id: $0.key, permissions: $0.value)
        }
    }
    /// A short name for the server, made from the role's own.
    public static func slug(_ name: String) -> String {
        String(name.lowercased().map { $0.isWhitespace ? "-" : $0 }.filter { $0 == "-" || ($0.isASCII && ($0.isLetter || $0.isNumber)) })
    }
}

/// Somebody who signed up and waits.
public struct WaitingPerson: Decodable, Identifiable, Sendable, Equatable { public var id: Int, name: String; public var email: String? }

public extension Workspace {
    func waitingPeople() async throws -> [WaitingPerson] {
        struct Answer: Decodable, Sendable { var users: [WaitingPerson] }
        let answer: Answer = try await http.get("workspace/approval-requests")
        return answer.users
    }
    func members() async throws -> MembersPage { try await http.page("users") }
    func clockPeople() async throws -> [ClockPerson] {
        struct Answer: Decodable, Sendable { var employees: [ClockPerson] }
        let answer: Answer = try await http.get("workspace/attendance/employees")
        return answer.employees
    }

    func addMember(_ wish: MemberWish, _ roles: [WorkspaceRole], photo: Upload?) async throws {
        let fields = wish.fields(isNew: true, roles)
        guard let photo else { try await http.post("users", fields); return }
        var form = FormBody()
        for (name, value) in fields.sorted(by: { $0.key < $1.key }) {
            switch value {
            case .list(let all): for one in all { form.add("\(name)[]", one.words) }
            case .bool(let isOn): form.add(name, isOn ? "1" : "0")
            default: form.add(name, value.words)
            }
        }
        form.add("avatar", file: photo.data, named: photo.name, type: photo.type)
        _ = try await http.post("users", form: form)
    }

    func saveMember(_ id: Int, _ wish: MemberWish, _ roles: [WorkspaceRole], photo: Upload?) async throws {
        try await http.put("users/\(id)", wish.fields(isNew: false, roles))
        guard let photo else { return }
        var form = FormBody()
        form.add("_method", "PUT")
        form.add("avatar", file: photo.data, named: photo.name, type: photo.type)
        _ = try await http.post("users/\(id)", form: form)
    }
    func deleteMember(_ id: Int) async throws { try await http.delete("users/\(id)") }

    func roles() async throws -> RolesPage { try await http.page("roles") }
    func saveRole(_ id: Int?, name: String, about: String, permissions: Set<Int>) async throws {
        var body: [String: JSON] = ["name": .string(name), "description": about.isEmpty ? .null : .string(about), "permissions": .list(permissions.sorted().map(JSON.int))]
        if let id {
            try await http.put("roles/\(id)", body)
        } else {
            body["slug"] = .string(RolesPage.slug(name))
            try await http.post("roles", body)
        }
    }
    func deleteRole(_ id: Int) async throws { try await http.delete("roles/\(id)") }
}

// MARK: The mail server

public struct MailSettings: Sendable, Equatable {
    public struct Template: Sendable, Equatable {
        public var name: String, subject: String, body: String;
        public init(name: String, subject: String, body: String) { (self.name, self.subject, self.body) = (name, subject, body) }
    }
    public var host = "", port = 587, username = "", from = "", notify = "", selected = 0, templates: [Template] = [], hasPassword = false
    /// A new one. The saved one is never sent to a phone.
    public var password = ""
    init(_ raw: [String: JSON]) {
        (host, port, username, from, notify, selected) = (
            raw["host"].words, raw["port"].number ?? 587, raw["username"].words, raw["from"].words, raw["notify"].words, raw["selected"].number ?? 0
        )
        templates = raw["templates"].items.map { Template(name: $0.object?["name"].words ?? "", subject: $0.object?["subject"].words ?? "", body: $0.object?["body"].words ?? "") }
        hasPassword = raw["password_set"].isOn ?? false
    }
    public var problem: String? {
        if [host, username, from].contains(where: { $0.trimmingCharacters(in: .whitespaces).isEmpty }) { return "Fill in the server, the user name and the sender." }
        if templates.contains(where: { !$0.body.contains("{{code}}") }) { return "Every email text needs {{code}} where the code goes." }
        return nil
    }
    var fields: [String: JSON] {
        [
            "host": .string(host), "port": .int(port), "username": .string(username), "from": .string(from), "notify": .string(notify), "selected": .int(selected),
            "password": .string(password),
            "templates": .list(templates.map { .object(["name": .string($0.name), "subject": .string($0.subject), "body": .string($0.body)]) })
        ]
    }
}

public extension Workspace {
    func mailSettings() async throws -> MailSettings {
        struct Answer: Decodable, Sendable { var settings: [String: JSON] }
        let answer: Answer = try await http.get("workspace/mail-settings")
        return MailSettings(answer.settings)
    }
    func saveMailSettings(_ settings: MailSettings) async throws { try await http.post("workspace/mail-settings", settings.fields) }
    func testMail(to email: String) async throws { try await http.post("workspace/mail-settings/test", ["email": .string(email)]) }
}

// MARK: Announcements

public struct Announcement: Decodable, Identifiable, Sendable, Equatable {
    var raw: [String: JSON]
    public init(from decoder: any Decoder) throws { raw = try [String: JSON](from: decoder) }
    public var id: Int { raw["id"].number ?? 0 }
    public var title: String { raw["title"].words }
    public var body: String { raw["body"].words }
    public var people: Int { raw["recipient_count"].number ?? 0 }
    public var date: Date? { ErbilTime.moment(raw["created_at"].words) }
    /// Who it went to, in words.
    public var audience: String {
        switch raw["audience"].words {
        case "everyone": "Everyone";
        case "employees": "Team";
        case "clients": "Clients";
        case "attendance-request": "Attendance request";
        default: "Automatic"
        }
    }
}

public enum Audience: String, CaseIterable, Identifiable, Sendable {
    case everyone, employees, clients
    public var id: String { rawValue }
    public var title: String {
        switch self {
        case .everyone: "Everyone";
        case .employees: "Team";
        case .clients: "Clients"
        }
    }
}

public struct AnnouncementPage: Decodable, Sendable { public var items: [Announcement]; public var nextBefore: Int? }

/// Who got an announcement, and who read it.
public struct AnnouncementReach: Decodable, Sendable, Equatable {
    public struct Person: Decodable, Identifiable, Sendable, Equatable {
        public var id: Int, name: String
        public var readAt: String?
    }
    public struct Delivery: Decodable, Sendable, Hashable { public var platform: String, status: String; public var total: Int }
    @Fallback<Empty<Person>> public private(set) var recipients: [Person]
    @Fallback<Empty<Delivery>> public private(set) var deliveries: [Delivery]
}

/// A message that goes out by itself every day, or one that comes with a reminder.
public struct DailyMessage: Codable, Identifiable, Sendable, Equatable {
    public var id: String, enabled: Bool, time: String, role: String, title: String, description: String
    public static let groups: [(id: String, title: String)] = [
        ("viola-staff", "Viola's staff"), ("designer", "Designers"), ("production-team", "Production team"), ("manager", "Managers")
    ]
}
public struct DailyMessages: Decodable, Sendable { public var templates: [DailyMessage]; public var automationEnabled: Bool? }
public struct ReminderMessage: Codable, Sendable, Equatable { public var title: String, message: String, sound: String, push: Bool }

public struct DeliveryHealth: Decodable, Sendable, Equatable {
    @Fallback<None> private var devices: [String: Int]
    @Fallback<Zero> public private(set) var queued: Int
    @Fallback<Zero> public private(set) var failed: Int
    public enum None: FallbackSource { public static var value: [String: Int] { [:] } }
    public var iphones: Int { devices["apple"] ?? 0 }
    public var androids: Int { devices["android"] ?? 0 }
    public var browsers: Int { devices["web"] ?? 0 }
}

public extension Workspace {
    func announcements(before: Int? = nil) async throws -> AnnouncementPage { try await http.get("workspace/notifications/campaigns", query: ["before": before.map(String.init)]) }
    func reach(of announcement: Int) async throws -> AnnouncementReach { try await http.get("workspace/notifications/campaigns", query: ["id": "\(announcement)"]) }
    /// `request` stays the same when the same words are sent again, so nobody gets them twice.
    func announce(_ title: String, _ message: String, to audience: Audience, request: UUID) async throws -> Int {
        let answer = try await http.post(
            "workspace/notifications/send",
            ["title": .string(title), "message": .string(message), "audience": .string(audience.rawValue), "sound": "chime", "requestId": .string(request.uuidString.lowercased())])
        return (try? JSONDecoder().decode([String: JSON].self, from: answer))?["recipientCount"].number ?? 0
    }
    func dailyMessages() async throws -> DailyMessages { try await http.get("workspace/notifications/daily-settings") }
    func saveDailyMessages(_ all: [DailyMessage]) async throws {
        try await http.post(
            "workspace/notifications/daily-settings",
            [
                "templates": .list(
                    all.map {
                        .object([
                            "id": .string($0.id), "enabled": .bool($0.enabled), "time": .string($0.time), "role": .string($0.role), "title": .string($0.title),
                            "description": .string($0.description)
                        ])
                    })
            ])
    }
    func reminderMessage() async throws -> ReminderMessage { try await http.get("workspace/notifications/reminder-settings") }
    func saveReminderMessage(_ message: ReminderMessage) async throws {
        try await http.post(
            "workspace/notifications/reminder-settings",
            ["title": .string(message.title), "message": .string(message.message), "sound": .string(message.sound), "push": .bool(message.push)])
    }
    func deliveryHealth() async throws -> DeliveryHealth { try await http.get("workspace/notifications/delivery-health") }
}

// MARK: Search engines, sharing and storage

public struct SiteWords: Sendable, Equatable {
    public var title = "Viola Workspace", about = "", icon = "", image = "", imageWords = "", address = "", colour = "#080808", isFound = false
    private var robots = "noindex"
    public init() {}
    init(_ raw: [String: JSON]) {
        func text(_ key: String, _ usual: String) -> String { let now = raw[key].words; return now.isEmpty ? usual : now }
        (title, about, icon, image) = (text("title", title), raw["description"].words, raw["favicon"].words, raw["image"].words)
        (imageWords, address, colour, robots) = (raw["image_alt"].words, raw["canonical"].words, text("theme_color", colour), text("robots", robots))
        isFound = ["index", "follow"].contains(robots)
    }
    var fields: [(String, String)] {
        [
            ("title", title), ("description", about), ("favicon", icon), ("image", image), ("image_alt", imageWords), ("canonical", address), ("theme_color", colour),
            ("robots", isFound ? "index" : "noindex")
        ]
    }
}

public struct StorageReport: Decodable, Sendable, Equatable {
    public struct Row: Decodable, Identifiable, Sendable, Equatable {
        public var label: String; public var bytes: Int?; @Fallback<Blank> public private(set) var guidance: String; public var id: String { label }
    }
    @Fallback<Empty<Row>> public private(set) var rows: [Row]
    public var measuredAt: String?
}

public extension Workspace {
    func siteWords() async throws -> SiteWords {
        // An empty answer comes as a list from the server's language.
        let answer: JSON = try await http.get("workspace/seo")
        return SiteWords(answer.object ?? [:])
    }
    func saveSiteWords(_ words: SiteWords, icon: Upload?, image: Upload?) async throws -> SiteWords {
        var form = FormBody()
        for (name, value) in words.fields { form.add(name, value) }
        for (name, file) in [("favicon_file", icon), ("image_file", image)] { if let file { form.add(name, file: file.data, named: file.name, type: file.type) } }
        return SiteWords(try JSONDecoder().decode([String: JSON].self, from: await http.post("workspace/seo", form: form)))
    }
    func storage() async throws -> StorageReport { try await http.get("workspace/storage") }
}
