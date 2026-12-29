import Foundation

/// Who may post, watch and answer stories. A person's own rule wins, then the highest of their roles, then the default.
public struct StoryRules: Decodable, Sendable {
    public struct Role: Decodable, Identifiable, Sendable, Equatable { public var id: Int, name: String; @Fallback<Blank> public private(set) var slug: String }
    public struct Person: Decodable, Identifiable, Sendable, Equatable {
        public var id: Int, name: String; public var avatar: String?; @Fallback<No> public private(set) var client: Bool
    }
    var general: [String: JSON]
    var base: [String: JSON]
    public var rules: [StoryRule]
    public var roles: [Role]
    public var users: [Person]

    private enum CodingKeys: String, CodingKey { case general, base, rules, roles, users }
    public init(from decoder: any Decoder) throws {
        let box = try decoder.container(keyedBy: CodingKeys.self)
        (general, base) = (try box.decode([String: JSON].self, forKey: .general), try box.decode([String: JSON].self, forKey: .base))
        (rules, roles, users) = (try box.decode([StoryRule].self, forKey: .rules), try box.decode([Role].self, forKey: .roles), try box.decode([Person].self, forKey: .users))
    }

    public var settings: StorySettings { StorySettings(general) }
    /// What counts when no rule says anything.
    public var standard: StoryRule { StoryRule(scope: .team, subject: 0, raw: base) }
    public func rule(_ scope: StoryRule.Scope, _ subject: Int = 0) -> StoryRule {
        rules.first { $0.scope == scope && $0.subject == subject } ?? StoryRule(scope: scope, subject: subject, raw: [:])
    }
    /// The roles with a rule, the one that wins first.
    public var ruledRoles: [Role] { rules.filter { $0.scope == .role }.compactMap { rule in roles.first { $0.id == rule.subject } } }
    public var freeRoles: [Role] { roles.filter { role in role.slug != "super-admin" && !rules.contains { $0.scope == .role && $0.subject == role.id } } }
    public var ruledPeople: [Person] { rules.filter { $0.scope == .user }.compactMap { rule in users.first { $0.id == rule.subject } } }
    public var freePeople: [Person] { users.filter { user in !rules.contains { $0.scope == .user && $0.subject == user.id } } }

    public static let setups: [(id: String, title: String, words: String)] = [
        ("admin", "Only super admin", "Nobody else has stories"), ("team", "Team only", "Staff post and watch"),
        ("team-clients", "Team posts, clients watch", "Clients see only what is shared with them"), ("everyone", "Everyone", "Clients can post to the team too")
    ]

    /// A value in words, for what a rule leaves open.
    public func words(_ key: String, _ value: JSON?) -> String {
        switch key {
        case "hours": return value.items.compactMap { Optional($0).number }.map(Self.hours).joined(separator: ", ")
        case "share", "share_default":
            let all = value.items.compactMap { StoryRule.Share(rawValue: $0.words)?.title.lowercased() }
            return all.isEmpty ? "nobody" : all.joined(separator: ", ")
        case "watch_from":
            let from = StoryRule.From(value)
            let all =
                (from.team ? ["team"] : []) + (from.clients ? ["clients"] : []) + from.roles.compactMap { id in roles.first { $0.id == id }?.name }
                + from.users.compactMap { id in users.first { $0.id == id }?.name }
            return all.isEmpty ? "nobody" : all.joined(separator: ", ")
        case "ring": return value.items.isEmpty ? "the usual colours" : "its own colours"
        default:
            if let isOn = value.isOn { return isOn ? "yes" : "no" }
            return value.words.isEmpty ? "not set" : value.words
        }
    }
    public static func hours(_ hours: Int) -> String { hours % 24 == 0 ? hours == 24 ? "1 day" : "\(hours / 24) days" : hours == 1 ? "1 hour" : "\(hours) hours" }
}

public struct StoryRule: Decodable, Sendable, Equatable {
    public enum Scope: String, Decodable, Sendable { case team, clients, role, user }
    public enum Share: String, CaseIterable, Identifiable, Sendable {
        case team, clients, roles, users
        public var id: String { rawValue }
        public var title: String {
            switch self {
            case .team: "Team";
            case .clients: "Clients";
            case .roles: "Chosen roles";
            case .users: "Chosen people"
            }
        }
    }
    /// Whose stories somebody sees.
    public struct From: Sendable, Equatable {
        public var team: Bool, clients: Bool, roles: Set<Int>, users: Set<Int>
        init(_ json: JSON?) {
            let raw = json.fields
            (team, clients) = (raw["team"].isOn ?? false, raw["clients"].isOn ?? false)
            (roles, users) = (Set(raw["roles"].items.compactMap { Optional($0).number }), Set(raw["users"].items.compactMap { Optional($0).number }))
        }
        var json: JSON { .object(["team": .bool(team), "clients": .bool(clients), "roles": .list(roles.sorted().map(JSON.int)), "users": .list(users.sorted().map(JSON.int))]) }
    }
    public static let switches: [(key: String, title: String)] = [
        ("watch", "Can watch"), ("post", "Can post"), ("photo", "Photos"), ("video", "Videos"), ("text", "Text stories"), ("custom_hours", "Can choose a time of their own"),
        ("react", "Can react with an emoji"), ("reply", "Can reply"),
        ("seen", "Sees who watched their stories"), ("manage", "Can edit, hide and delete others' stories")
    ]
    public static let amounts: [(key: String, title: String, range: ClosedRange<Int>)] = [
        ("per_day", "Stories a day", 1 ... 200), ("video_seconds", "Longest video, in seconds", 3 ... 300), ("video_mb", "Largest video, in MB", 1 ... 500)
    ]
    public static let lists: [(key: String, title: String)] = [
        ("watch_from", "Whose stories they see"), ("share", "Can share with"), ("share_default", "Chosen at first"), ("hours", "Times they can choose"), ("ring", "Ring colour")
    ]
    public static func title(_ key: String) -> String {
        switches.first { $0.key == key }?.title ?? amounts.first { $0.key == key }?.title ?? lists.first { $0.key == key }?.title ?? key
    }

    public var scope: Scope, subject: Int
    public private(set) var raw: [String: JSON]
    init(scope: Scope, subject: Int, raw: [String: JSON]) { (self.scope, self.subject, self.raw) = (scope, subject, raw) }
    private enum CodingKeys: String, CodingKey { case scope, subject = "subject_id", permissions }
    public init(from decoder: any Decoder) throws {
        let box = try decoder.container(keyedBy: CodingKeys.self)
        (scope, subject) = (try box.decode(Scope.self, forKey: .scope), try box.decode(Int.self, forKey: .subject))
        // An empty rule comes as a list from the server's language.
        raw = (try? box.decode([String: JSON].self, forKey: .permissions)) ?? [:]
    }

    /// Nil leaves it to the next rule.
    public subscript(isOn key: String) -> Bool? {
        get { raw[key].isOn }
        set { raw[key] = newValue.map(JSON.bool) }
    }
    public subscript(amount key: String) -> Int? {
        get { raw[key].number }
        set { raw[key] = newValue.map(JSON.int) }
    }
    public var from: From? {
        get { raw["watch_from"].map { From($0) } }
        set { raw["watch_from"] = newValue?.json }
    }
    public subscript(shares key: String) -> Set<Share>? {
        get { raw[key].map { value in Set(Optional(value).items.compactMap { Share(rawValue: $0.words) }) } }
        set { raw[key] = newValue.map { chosen in .list(Share.allCases.filter(chosen.contains).map { .string($0.rawValue) }) } }
    }
    public var hours: [Int]? {
        get { raw["hours"].map { Optional($0).items.compactMap { Optional($0).number } } }
        set { raw["hours"] = newValue.map { .list($0.map(JSON.int)) } }
    }
    public var ring: [String]? {
        get { raw["ring"].map { Optional($0).items.map(\.words) } }
        set { raw["ring"] = newValue.map { .list($0.map(JSON.string)) } }
    }
    public subscript(value key: String) -> JSON? { raw[key] }
    /// Starts with what the standard says, or gives the choice back to the next rule.
    public mutating func own(_ key: String, _ start: JSON?) { raw[key] = start }

    public func summary(_ standard: StoryRule? = nil) -> String {
        func now(_ key: String) -> Bool? { raw[key].isOn ?? standard?.raw[key].isOn }
        var parts: [String] = []
        if let watch = now("watch") { parts.append(watch ? "Watches" : "Cannot watch") }
        if let post = now("post") { parts.append(post ? "posts" : "cannot post") }
        if raw["manage"].isOn == true { parts.append("manages others") }
        let more = raw.keys.filter { !["watch", "post", "manage"].contains($0) }.count
        if more > 0 { parts.append("\(more) \(parts.isEmpty ? "" : "more ")\(more == 1 ? "setting" : "settings")") }
        return parts.isEmpty ? "Nothing set yet." : parts.joined(separator: ", ") + "."
    }
    public var problem: String? {
        if raw["share"].map({ Optional($0).items.isEmpty }) == true { return "Choose who they can share with, or leave it to the next rule." }
        if raw["hours"].map({ Optional($0).items.isEmpty }) == true { return "Write at least one time in hours." }
        return nil
    }
    /// "12, 24 48" as numbers, each once.
    public static func hours(_ text: String) -> [Int] {
        var known: Set<Int> = []
        return text.split { $0 == "," || $0.isWhitespace }.compactMap { Int($0) }.filter { $0 > 0 && known.insert($0).inserted }
    }
}

public struct StorySettings: Sendable, Equatable {
    public var isOn: Bool, seesClients: Bool, seconds: Int, mostHours: Int, hours: [Int], emoji: [String], ringNew: [String], ringClients: [String]
    init(_ raw: [String: JSON]) {
        (isOn, seesClients, seconds, mostHours) = (
            raw["enabled"].isOn ?? true, raw["clients_see_clients"].isOn ?? false, raw["photo_seconds"].number ?? 5, raw["max_hours"].number ?? 168
        )
        (hours, emoji) = (raw["hours"].items.compactMap { Optional($0).number }, raw["emojis"].items.map(\.words))
        (ringNew, ringClients) = (raw["ring_new"].items.map(\.words), raw["ring_clients"].items.map(\.words))
    }
    public var problem: String? {
        if hours.isEmpty || emoji.isEmpty { return "Keep at least one time and one emoji." }
        if (hours.max() ?? 0) > mostHours { return "One of the times is longer than the longest time." }
        return hours.count > 8 || emoji.count > 8 ? "Eight times and eight emoji fit." : nil
    }
    var fields: [String: JSON] {
        [
            "enabled": .bool(isOn), "clients_see_clients": .bool(seesClients), "photo_seconds": .int(seconds), "max_hours": .int(mostHours), "hours": .list(hours.map(JSON.int)),
            "emojis": .list(emoji.map(JSON.string)),
            "ring_new": .list(ringNew.map(JSON.string)), "ring_clients": .list(ringClients.map(JSON.string))
        ]
    }
}

/// What somebody can really do, and which rule says so.
public struct StoryCheck: Decodable, Sendable { public var values: [String: JSON]; public var sources: [String: String] }

public extension Workspace {
    func storyRules() async throws -> StoryRules { try await http.get("workspace/stories/settings") }
    private func storyRules(_ path: String, _ body: [String: JSON]) async throws -> StoryRules {
        try JSONDecoder().decode(StoryRules.self, from: await http.post("workspace/stories/settings\(path)", body))
    }
    func saveStorySettings(_ settings: StorySettings) async throws -> StoryRules { try await storyRules("", settings.fields) }
    func saveStoryRule(_ rule: StoryRule) async throws -> StoryRules {
        try await storyRules("/rule", ["scope": .string(rule.scope.rawValue), "subject_id": .int(rule.subject), "permissions": .object(rule.raw)])
    }
    func removeStoryRule(_ rule: StoryRule) async throws -> StoryRules {
        try await storyRules("/rule", ["scope": .string(rule.scope.rawValue), "subject_id": .int(rule.subject), "permissions": .object([:]), "remove": true])
    }
    func orderStoryRoles(_ roles: [Int]) async throws -> StoryRules { try await storyRules("/order", ["roles": .list(roles.map(JSON.int))]) }
    func setUpStories(_ setup: String) async throws -> StoryRules { try await storyRules("/preset", ["preset": .string(setup)]) }
    func checkStories(of person: Int) async throws -> StoryCheck { try await http.get("workspace/stories/settings/check/\(person)") }
}
