import Foundation

// MARK: Reminders and what became of them

public struct ReminderRecord: Decodable, Sendable, Identifiable {
    public enum Status: String, Decodable, Sendable {
        case upcoming, waiting, done, removed, sent
        public init(from decoder: any Decoder) throws { self = try Status(rawValue: decoder.singleValueContainer().decode(String.self)) ?? .sent }
    }
    public struct Person: Decodable, Sendable, Equatable {
        public var id: Int
        @Fallback<Blank> public var name: String
        public var avatar: String?
        public static func == (left: Person, right: Person) -> Bool { left.id == right.id }
    }

    public var id: String
    /// The number to finish it by, for the ones this person may finish.
    public var finish: Int?
    public var status: Status
    @Fallback<Blank> public var title: String
    public var logo: String?
    @Fallback<Blank> public var note: String
    @Fallback<Blank> var remindAt: String
    var setAt: String?
    var closedAt: String?
    public var person: Person?
    public var setBy: Person?
    public var closedBy: Person?

    enum CodingKeys: String, CodingKey {
        case id = "key", finish, status, title, logo, note, remindAt = "remind_at", setAt = "set_at", closedAt = "closed_at", person = "for", setBy = "set_by", closedBy =
            "closed_by"
    }

    public var time: Date { ErbilTime.moment(remindAt) ?? .distantPast }
    public var set: Date? { ErbilTime.moment(setAt) }
    public var closed: Date? { ErbilTime.moment(closedAt) }

    /// How long after its time it was finished.
    public var delay: String? {
        guard status == .done, let closed else { return nil }
        let minutes = Int((closed.timeIntervalSince(time) / 60).rounded())
        if minutes < 5 { return "on time" }
        if minutes < 60 { return "\(minutes) min late" }
        let hours = Int((Double(minutes) / 60).rounded())
        return hours < 48 ? "\(hours) \(hours == 1 ? "hour" : "hours") late" : "\(Int((Double(hours) / 24).rounded())) days late"
    }
}

public struct ReminderHistory: Decodable, Sendable {
    public struct Colleague: Decodable, Sendable, Identifiable {
        public var id: Int
        @Fallback<Blank> public var name: String
    }
    public enum Side: String, CaseIterable, Sendable { case own, set }
    public enum Filter: String, CaseIterable, Sendable { case all = "All", open = "Open", done = "Done", removed = "Removed" }

    public var user: Int
    @Fallback<Empty<ReminderRecord>> public var reminders: [ReminderRecord]
    /// Only a super admin gets the team, to look at somebody else's.
    @Fallback<Empty<Colleague>> public var team: [Colleague]

    public func list(_ side: Side, _ filter: Filter = .all) -> [ReminderRecord] {
        reminders.filter { one in
            guard side == .own ? one.person?.id == user : one.setBy?.id == user && one.person?.id != user else { return false }
            return switch filter {
            case .all: true
            case .open: one.status == .upcoming || one.status == .waiting
            case .done: one.status == .done || one.status == .sent
            case .removed: one.status == .removed
            }
        }
    }
}

// MARK: Time in the app

public struct ScreenTime: Decodable, Sendable {
    public struct Person: Decodable, Sendable, Identifiable {
        public var id: Int
        @Fallback<Blank> public var name: String
        public var avatar: String?
        @Fallback<Blank> public var role: String
        @Fallback<Zero> public var daySeconds: Int
        @Fallback<Zero> public var weekSeconds: Int
        @Fallback<Zero> public var monthSeconds: Int
        @Fallback<No> public var online: Bool
        public var lastActiveAt: String?
        public var lastActive: Date? { ErbilTime.moment(lastActiveAt) }
    }
    @Fallback<Empty<Person>> public var items: [Person]
}

// MARK: Activity log

public struct ActivityEntry: Decodable, Sendable, Identifiable {
    public struct Event: Decodable, Sendable {
        @Fallback<Blank> public var type: String
        @Fallback<Blank> public var resource: String
        public var id: JSON?
        public var name: String?
        public var before: JSON?
        public var after: JSON?
    }
    public struct File: Decodable, Sendable, Identifiable {
        public var id: String
        @Fallback<Blank> public var name: String
        @Fallback<Zero> public var size: Int
        public var mime: String?
    }
    public struct Context: Decodable, Sendable {
        public struct Client: Decodable, Sendable {
            @Fallback<Blank> public var name: String
            public var logoUrl: String?
            enum CodingKeys: String, CodingKey { case name, logoUrl = "logo_url" }
        }
        public struct Work: Decodable, Sendable {
            public var id: Int?
            @Fallback<Blank> public var name: String
            public var date: String?
            @Fallback<Empty<String>> public var assignees: [String]
        }
        public var client: Client?
        public var task: Work?
    }
    public struct Details: Decodable, Sendable {
        public var method: String?
        public var path: String?
        public var outcome: String?
        public var clientName: String?
        public var context: Context?
        @Fallback<Empty<Event>> public var events: [Event]
        @Fallback<Empty<File>> public var files: [File]
        public var submitted: JSON?
        public var resources: JSON?
        public var changes: JSON?
        enum CodingKeys: String, CodingKey { case method, path, outcome, clientName = "client_name", context, events, files, submitted, resources, changes }
    }
    /// One value that is another one now.
    public struct Change: Sendable, Equatable, Identifiable {
        public var field: String
        public var before: String
        public var after: String
        public var id: String { field }
    }

    public var id: Int
    public var userName: String?
    public var userAvatar: String?
    @Fallback<Blank> public var action: String
    @Fallback<Blank> public var category: String
    @Fallback<Blank> public var description: String
    public var routeName: String?
    public var statusCode: Int?
    public var ipAddress: String?
    public var userAgent: String?
    /// An entry without details comes with an empty list here.
    public var metadata: Details?
    @Fallback<Blank> var createdAt: String

    enum CodingKeys: String, CodingKey {
        case id, userName = "user_name", userAvatar = "user_avatar", action, category, description, routeName = "route_name", statusCode = "status_code", ipAddress = "ip_address",
            userAgent = "user_agent", metadata, createdAt = "created_at"
    }

    public init(from decoder: any Decoder) throws {
        let box = try decoder.container(keyedBy: CodingKeys.self)
        id = try box.decode(Int.self, forKey: .id)
        (userName, userAvatar) = (try? box.decode(String.self, forKey: .userName), try? box.decode(String.self, forKey: .userAvatar))
        _action = try box.decode(Fallback<Blank>.self, forKey: .action)
        _category = try box.decode(Fallback<Blank>.self, forKey: .category)
        _description = try box.decode(Fallback<Blank>.self, forKey: .description)
        (routeName, statusCode) = (try? box.decode(String.self, forKey: .routeName), try? box.decode(Int.self, forKey: .statusCode))
        (ipAddress, userAgent) = (try? box.decode(String.self, forKey: .ipAddress), try? box.decode(String.self, forKey: .userAgent))
        metadata = try? box.decode(Details.self, forKey: .metadata)
        _createdAt = try box.decode(Fallback<Blank>.self, forKey: .createdAt)
    }

    public var at: Date { ErbilTime.moment(createdAt) ?? .distantPast }
    public var hasFailed: Bool { metadata?.outcome == "unsuccessful" }

    /// What happened, in words, with the same rules as the website.
    public var title: String {
        if metadata?.context?.task != nil { return description }
        if let events = metadata?.events, !events.isEmpty {
            return events.map { event in
                let verb =
                    event.type == "deleted"
                    ? "Deleted"
                    : event.type == "created"
                        ? "Added" : has(action, "complete", "done") ? "Completed" : has(action, "prepare") ? "Prepared" : has(action, "read", "check") ? "Checked" : "Updated"
                return "\(verb) \(Self.words(event.resource)) · \(event.name ?? "Record #\(event.id.map(Self.text) ?? "")")"
            }.joined(separator: ", ")
        }
        let both = description + action
        if both.contains("notifications"), both.contains("read"), both.contains("all") { return "Marked all notifications as read" }
        if has(both, "tasks.prepare", "tasks prepare") { return "Marked task as prepared" }
        if has(both, "tasks.revert", "tasks revert") { return "Reopened task" }
        if both.contains("notifications"), both.contains("push") { return "Updated push notifications" }
        guard ["Created or submitted ", "Updated ", "Deleted "].contains(where: description.hasPrefix), metadata?.clientName == nil else { return description }
        let source = routeName ?? (["post", "put", "patch", "delete"].contains(action.lowercased()) || action.isEmpty ? description : action)
        let name = source.replacingOccurrences(of: "Created or submitted ", with: "").replacingOccurrences(of: "clients-calendar/", with: "").replacingOccurrences(
            of: "workspace.", with: ""
        ).replacingOccurrences(of: "workspace/", with: "")
        let verb = metadata?.method == "DELETE" ? "Deleted" : ["PUT", "PATCH"].contains(metadata?.method) ? "Updated" : "Submitted"
        return "\(verb) · \(name.split { "./_-".contains($0) }.filter { $0 != "store" && $0 != "index" }.joined(separator: " "))"
    }

    private func has(_ text: String, _ words: String...) -> Bool { words.contains(where: text.contains) }

    public var icon: String {
        let text = [category, action, routeName ?? "", description].joined(separator: " ").lowercased(), method = metadata?.method
        if hasFailed { return "exclamationmark.shield" }
        if has(text, "delete", "destroy", "remove") || method == "DELETE" { return "trash" }
        if has(text, "logout") { return "rectangle.portrait.and.arrow.right" }
        if has(text, "complete", "done", "check", "read") { return "checkmark" }
        if has(text, "login", "auth") { return "person.badge.key" }
        if has(text, "store", "create", "upload", "add") { return "plus" }
        if has(text, "update", "edit", "save") || method == "PUT" || method == "PATCH" { return "pencil" }
        if has(text, "notification") { return "bell" }
        return "waveform.path.ecg"
    }

    /// Browser and system from the long line that every browser sends.
    public var device: String {
        guard let agent = userAgent, !agent.isEmpty else { return "Unknown device" }
        let system =
            has(agent, "Windows NT")
            ? "Windows" : has(agent, "iPhone", "iPad") ? "iOS" : has(agent, "Android") ? "Android" : has(agent, "Mac OS X") ? "macOS" : has(agent, "Linux") ? "Linux" : "a device"
        let browser =
            has(agent, "Viola")
            ? "Viola" : has(agent, "Edg/") ? "Edge" : has(agent, "Firefox/") ? "Firefox" : has(agent, "Chrome/") ? "Chrome" : has(agent, "Safari/") ? "Safari" : "Browser"
        return "\(browser) on \(system)"
    }

    /// Every value that changed, from all the places an entry can keep them.
    public var changes: [(title: String, changes: [Change])] {
        var found: [(String, [Change])] = (metadata?.events ?? []).map {
            ("\(Self.words($0.resource)) · \($0.name ?? "Record #\($0.id.map(Self.text) ?? "")")", Self.compare($0.before, $0.after))
        }
        if case .object(let all)? = metadata?.resources {
            for (name, value) in all.sorted(by: { $0.key < $1.key }) where found.isEmpty || has(name, "roles", "permissions", "references", "notes") {
                if case .object(let pair) = value { found.append((Self.label(name), Self.compare(pair["before"], pair["after"]))) }
            }
        }
        if case .object(let all)? = metadata?.changes {
            found.append(
                (
                    "Recorded changes",
                    all.sorted { $0.key < $1.key }.compactMap { field, value in
                        guard case .object(let pair) = value else { return nil }
                        return Change(field: Self.label(field), before: Self.text(pair["before"] ?? .null), after: Self.text(pair["after"] ?? .null))
                    }
                ))
        }
        if case .object(let all)? = metadata?.submitted, !all.isEmpty {
            found.append(("Submitted information", all.sorted { $0.key < $1.key }.map { Change(field: Self.label($0.key), before: "", after: Self.text($0.value)) }))
        }
        return found.filter { !$0.1.isEmpty }
    }

    private static func compare(_ before: JSON?, _ after: JSON?) -> [Change] {
        func fields(_ value: JSON?) -> [String: JSON] {
            switch value {
            case .object(let all)?: all
            case nil, .null?: [:]
            case let value?: ["value": value]
            }
        }
        let (old, new) = (fields(before), fields(after))
        return Set(old.keys).union(new.keys).sorted().filter { old[$0] != new[$0] }.map { Change(field: label($0), before: text(old[$0] ?? .null), after: text(new[$0] ?? .null)) }
    }

    static func label(_ field: String) -> String {
        let known = [
            "status": "Posting status", "prepare_status": "Preparation status", "production_status": "Production status", "scheduled_date": "Scheduled for",
            "completed_at": "Completed at", "user_id": "Assigned user", "client_id": "Client", "work_type_id": "Work type", "created_by": "Created by"
        ]
        return known[field] ?? field.replacingOccurrences(of: "_", with: " ")
    }

    /// "ProductionEntry" is written "Production Entry".
    static func words(_ name: String) -> String {
        name.reduce(into: "") { text, letter in text += letter.isUppercase && text.last?.isLowercase == true ? " \(letter)" : String(letter) }
    }

    static func text(_ value: JSON) -> String {
        switch value {
        case .string(let text): text
        case .int(let number): "\(number)"
        case .number(let number): "\(number)"
        case .bool(let isTrue): isTrue ? "Yes" : "No"
        case .null: "Not set"
        case .list(let all): all.map(text).joined(separator: ", ")
        case .object(let all): all.sorted { $0.key < $1.key }.map { "\(label($0.key)): \(text($0.value))" }.joined(separator: "\n")
        }
    }
}

public struct ActivityFilter: Sendable, Equatable {
    public var personId: Int?
    public var category: String?
    public var search = ""
    public init(personId: Int? = nil, category: String? = nil, search: String = "") { (self.personId, self.category, self.search) = (personId, category, search) }
}

public struct ActivityPage: Decodable, Sendable {
    @Fallback<Empty<ActivityEntry>> public var items: [ActivityEntry]
    @Fallback<No> public var hasMore: Bool
}

/// The first look at the log also says whose entries this person may see.
public struct ActivityBook: Decodable, Sendable {
    @Fallback<Empty<ReminderHistory.Colleague>> public var users: [ReminderHistory.Colleague]
    @Fallback<Empty<String>> public var categories: [String]
    public var logs: ActivityPage
}

// MARK: Requests

extension Workspace {
    public func reminderHistory(of person: Int? = nil) async throws -> ReminderHistory { try await http.get("workspace/reminders", query: ["user": person.map(String.init)]) }
    public func finishReminder(_ id: Int) async throws { try await http.post("workspace/reminders/\(id)/done") }
    public func screenTime() async throws -> ScreenTime { try await http.get("workspace/activity/tracker") }
    /// Counts the time in the app. Sent every minute while it is on screen, and once more when it leaves.
    public func stillHere(_ isActive: Bool, device: String, isLast: Bool = false) async throws {
        try await http.post("workspace/activity/heartbeat", ["active": .bool(isActive), "flush": .bool(isLast), "source": .string(device)])
    }

    public func activityBook() async throws -> ActivityBook { try await http.page("activity-logs") }
    public func activity(_ filter: ActivityFilter, before id: Int? = nil) async throws -> ActivityPage {
        struct Feed: Decodable, Sendable { var logs: ActivityPage }
        let search = filter.search.trimmingCharacters(in: .whitespaces)
        return try await http.get(
            "activity-logs/feed",
            query: [
                "user_id": filter.personId.map(String.init), "category": filter.category, "search": search.isEmpty ? nil : String(search.prefix(100)),
                "before_id": id.map(String.init)
            ], as: Feed.self
        ).logs
    }

    /// A new address needs the code that ``mailCode(for:)`` sent to the old one.
    public func saveProfile(name: String, email: String, username: String, phone: String, job: String, code: String? = nil) async throws {
        func clean(_ text: String) -> JSON { .string(text.trimmingCharacters(in: .whitespacesAndNewlines)) }
        try await http.post(
            "workspace/profile",
            [
                "name": clean(name), "email": clean(email.lowercased()), "username": clean(username), "phone": clean(phone), "job_title": clean(job),
                "email_code": code.map(clean) ?? .null
            ])
    }
    public func mailCode(for email: String) async throws {
        try await http.post("workspace/profile/email-code", ["email": .string(email.trimmingCharacters(in: .whitespacesAndNewlines).lowercased())])
    }
    public func isFree(username: String) async throws -> Bool {
        struct Answer: Decodable, Sendable { @Fallback<No> var available: Bool }
        return try await http.get("workspace/profile/username-availability", query: ["username": username], as: Answer.self).available
    }
    public func changePassword(from old: String, to new: String) async throws {
        try await http.post("workspace/password", ["current_password": .string(old), "password": .string(new), "password_confirmation": .string(new)])
    }
    public func savePhoto(_ jpeg: Data) async throws {
        var form = FormBody()
        form.add("avatar", file: jpeg, named: "profile-photo.jpg", type: "image/jpeg")
        try await http.post("profile/avatar", form: form)
    }
    public func removePhoto() async throws { try await http.delete("profile/avatar") }
}

// MARK: Alerts of this phone

/// What the server calls a subscription. For an iPhone the address holds Apple's token, and the keys only prove that it
/// is still the same phone.
public struct PushAddress: Codable, Sendable, Equatable {
    public var p256dh: String
    public var auth: String

    /// 65 bytes that start with a 4, and 16 bytes, as every browser makes them.
    public init(random: (Int) -> [UInt8] = { count in (0 ..< count).map { _ in UInt8.random(in: .min ... .max) } }) {
        func text(_ bytes: [UInt8]) -> String {
            Data(bytes).base64EncodedString().replacingOccurrences(of: "+", with: "-").replacingOccurrences(of: "/", with: "_").replacingOccurrences(of: "=", with: "")
        }
        (p256dh, auth) = (text([4] + random(64)), text(random(16)))
    }

    public static func endpoint(_ token: Data) -> String { "https://apns.violakrd.app/" + token.map { ($0 < 16 ? "0" : "") + String($0, radix: 16) }.joined() }
}

extension Workspace {
    public func turnOnAlerts(at endpoint: String, _ keys: PushAddress) async throws {
        try await http.post(
            "workspace/notifications/push/subscribe",
            ["endpoint": .string(endpoint), "keys": .object(["p256dh": .string(keys.p256dh), "auth": .string(keys.auth)]), "replace_device": .bool(true)])
    }
    public func turnOffAlerts(at endpoint: String) async throws { try await http.post("workspace/notifications/push/unsubscribe", ["endpoint": .string(endpoint)]) }
    public func testAlert(at endpoint: String) async throws { try await http.post("workspace/notifications/push/test", ["endpoint": .string(endpoint)]) }
}
