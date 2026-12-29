import Foundation

// Telegram: the messages the workspace sends to groups when Production changes.

public struct TelegramSettings: Sendable, Equatable {
    public enum Rule: String, CaseIterable, Identifiable, Sendable {
        case off, both, checked, unchecked
        public var id: String { rawValue }
        public var title: String {
            switch self {
            case .off: "Never";
            case .both: "Ticked or unticked";
            case .checked: "Ticked";
            case .unchecked: "Unticked"
            }
        }
    }
    public static let changes: [(key: String, title: String)] = [("editing", "Edited"), ("posted", "Posted"), ("cancelled", "Canceled")]
    public static let dates: [(key: String, title: String)] = [("any", "With or without a date"), ("set", "Only with a date"), ("blank", "Only without a date")]
    public static let waits = [0, 15, 30, 60, 300]
    public static func wait(_ seconds: Int) -> String {
        if seconds == 0 { return "Immediately" }
        let minutes = seconds / 60, rest = seconds % 60
        return [minutes == 0 ? "" : minutes == 1 ? "1 minute" : "\(minutes) minutes", rest == 0 ? "" : "\(rest) seconds"].filter { !$0.isEmpty }.joined(separator: " ")
    }

    public var isOn: Bool, rules: [String: Rule], attempts: Int, wait: Int, date: String, isTeam: Bool, teams: Set<Int>, combines: Bool, onDate: Bool, onXam: Bool, isSilent: Bool,
        hidesLinks: Bool
    /// A new one. The saved one never comes to a phone.
    public var token = "", forgetsToken = false
    public private(set) var hasToken: Bool, bot: String?, heartbeat: Date?
    var templates: JSON?, active: String

    init(_ config: [String: JSON], _ message: [String: JSON], _ change: [String: JSON]) {
        (isOn, hasToken, bot) = (config["enabled"].isOn ?? false, config["has_token"].isOn ?? false, config["bot_username"].words.isEmpty ? nil : config["bot_username"].words)
        rules = Dictionary(uniqueKeysWithValues: Self.changes.map { ($0.key, Rule(rawValue: config["rules"].fields[$0.key].words) ?? .off) })
        (attempts, wait, date) = (
            config["max_attempts"].number ?? 5, config["delay_seconds"].number ?? 60, config["date_condition"].words.isEmpty ? "any" : config["date_condition"].words
        )
        (isTeam, teams) = (config["notification_method"].words == "production_team", Set(config["production_destination_ids"].items.compactMap { Optional($0).number }))
        (combines, onDate, onXam) = (change["combine_changes"].isOn ?? false, change["notify_date"].isOn ?? false, change["notify_xam"].isOn ?? false)
        (isSilent, hidesLinks) = (message["silent"].isOn ?? false, message["disable_link_preview"].isOn ?? true)
        (templates, active) = (message["templates"], message["active"].words.isEmpty ? "en" : message["active"].words)
        heartbeat = ErbilTime.moment(config["worker_heartbeat"].words)
    }

    /// The server's own worker wrote a sign of life in the last three minutes.
    public func isAlive(at now: Date) -> Bool { heartbeat.map { now.timeIntervalSince($0) < 180 } ?? false }

    var fields: [String: JSON] {
        var all: [String: JSON] = [
            "enabled": .bool(isOn && !forgetsToken), "clear_token": .bool(forgetsToken), "rules": .object(rules.mapValues { .string($0.rawValue) }), "max_attempts": .int(attempts),
            "delay_seconds": .int(wait),
            "date_condition": .string(date), "notification_method": .string(isTeam ? "production_team" : "existing"),
            "production_destination_ids": .list(teams.sorted().map(JSON.int)), "combine_changes": .bool(combines),
            "notify_date": .bool(onDate), "notify_xam": .bool(onXam), "active_template": .string(active), "silent": .bool(isSilent), "disable_link_preview": .bool(hidesLinks)
        ]
        let new = token.trimmingCharacters(in: .whitespacesAndNewlines)
        if !new.isEmpty { all["bot_token"] = .string(new) }
        if let templates, !templates.isNothing { all["message_templates"] = templates }
        return all
    }
    public static func isToken(_ text: String) -> Bool { text.trimmingCharacters(in: .whitespacesAndNewlines).wholeMatch(of: /\d{5,}:[A-Za-z0-9_-]{20,}/) != nil }
}

/// A group, channel or person that gets messages.
public struct TelegramPlace: Decodable, Identifiable, Sendable, Equatable {
    public enum Kind: String, CaseIterable, Identifiable, Sendable {
        case group, channel, person = "private"; public var id: String { rawValue };
        public var title: String {
            switch self {
            case .group: "Group";
            case .channel: "Channel";
            case .person: "Person"
            }
        }
    }
    public var id = 0, name = "", kind = Kind.group, chat = "", topic: Int?, isOn = true, layout: Int?
    public init() {}
    public init(from decoder: any Decoder) throws {
        let raw = try [String: JSON](from: decoder)
        (id, name, kind, chat, isOn) = (raw["id"].number ?? 0, raw["name"].words, Kind(rawValue: raw["type"].words) ?? .group, raw["chat_id"].words, raw["enabled"].isOn ?? false)
        topic = raw["thread_id"].number.flatMap { $0 > 0 ? $0 : nil }
        layout = raw["telegram_saved_template_id"].number
    }
    public init(found: TelegramPage.Found) { self.init(); (name, kind, chat) = (found.name, Kind(rawValue: found.type) ?? .group, found.chat) }
    public var problem: String? {
        if name.trimmingCharacters(in: .whitespaces).isEmpty { return "Give it a name." }
        let id = chat.trimmingCharacters(in: .whitespaces)
        if kind == .person { return id.wholeMatch(of: /[1-9]\d*/) == nil ? "A person needs their own chat number. They have to write to the bot first." : nil }
        return id.wholeMatch(of: /-?[1-9]\d*|@[A-Za-z][A-Za-z0-9_]{4,}/) == nil ? "Write the chat number, or a channel's name with @." : nil
    }
    var fields: [String: JSON] {
        [
            "name": .string(name.trimmingCharacters(in: .whitespaces)), "type": .string(kind.rawValue), "chat_id": .string(chat.trimmingCharacters(in: .whitespaces)),
            "thread_id": topic.map(JSON.int) ?? .null, "enabled": .bool(isOn),
            "telegram_saved_template_id": layout.map(JSON.int) ?? .null
        ]
    }
}

public struct TelegramLayout: Decodable, Identifiable, Sendable, Equatable {
    public enum Kind: String, CaseIterable, Identifiable, Sendable {
        case text, graphic, banner = "text_logo"; public var id: String { rawValue };
        public var title: String {
            switch self {
            case .text: "Text";
            case .graphic: "Picture with the client's logo";
            case .banner: "Text, then a logo banner"
            }
        }
    }
    public var id = 0, name = "", text = "", isRightToLeft = false, kind = Kind.text
    public init(text: String = "") { self.text = text }
    public init(from decoder: any Decoder) throws {
        let raw = try [String: JSON](from: decoder)
        (id, name, text, isRightToLeft, kind) = (
            raw["id"].number ?? 0, raw["name"].words, raw["template"].words, raw["direction"].words == "rtl", Kind(rawValue: raw["type"].words) ?? .text
        )
    }
    public static let marks: [(title: String, icon: String, before: String, after: String, sample: String)] = [
        ("Bold", "bold", "*", "*", "bold"), ("Italic", "italic", "_", "_", "italic"), ("Underline", "underline", "__", "__", "underlined"),
        ("Strike", "strikethrough", "~~", "~~", "struck"),
        ("Hidden", "eye.slash", "||", "||", "hidden"), ("Code", "chevron.left.forwardslash.chevron.right", "`", "`", "code"),
        ("Table", "tablecells", "\n```\n", "\n```\n", "STATUS   | CURRENT\nEdited   | {{edited}}\nPosted   | {{posted}}\nCanceled | {{canceled}}")
    ]
    public static let icons = ["🎬", "✅", "⬜", "❌", "📅", "👤", "⏰", "🔔", "📌", "🚀"]
    public static let words = [
        "client", "month", "row", "recording", "date", "date_display", "xam", "xam_icon", "xam_note", "user", "telegram_users", "time", "timezone", "changes", "edited", "posted",
        "canceled", "edited_icon", "posted_icon", "canceled_icon", "edited_row", "posted_row", "canceled_row", "edited_time", "posted_time", "canceled_time", "url"
    ]
    public static let short = "Client: {{client}}\nDate: {{date_display}}\nXAM: {{xam_icon}}\nEdited: {{edited_icon}}\nPosted: {{posted_icon}}\nCanceled: {{canceled_icon}}"
    public var problem: String? {
        if name.trimmingCharacters(in: .whitespaces).isEmpty { return "Give the layout a name." }
        if text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return "Write the message." }
        if text.components(separatedBy: "```").count.isMultiple(of: 2) { return "A table starts and ends with three ` signs. One of them is missing." }
        return nil
    }
}

public struct TelegramPerson: Decodable, Identifiable, Sendable, Equatable {
    public var id: Int, name: String, email: String, names: [String], isActive: Bool
    public init(from decoder: any Decoder) throws {
        let raw = try [String: JSON](from: decoder)
        (id, name, email, isActive) = (raw["id"].number ?? 0, raw["name"].words, raw["email"].words, raw["is_active"].isOn ?? false)
        names = raw["telegram_usernames"].items.map { Optional($0).words }
    }

    /// Names as somebody types them, with the @ that Telegram wants. Nil when one of them can't be a name there.
    public static func names(_ text: String) -> [String]? {
        var all: [String] = []
        for one in text.split(whereSeparator: { $0.isWhitespace || $0 == "," }) {
            let name = one.hasPrefix("@") ? String(one) : "@\(one)"
            guard name.wholeMatch(of: /@[A-Za-z][A-Za-z0-9_]{4,31}/) != nil else { return nil }
            if !all.contains(name) { all.append(name) }
        }
        return all.count > 10 ? nil : all
    }
}

public struct TelegramDelivery: Decodable, Identifiable, Sendable, Equatable {
    public var id: Int, to: String, status: String, attempts: Int, made: Date?, sent: Date?, error: String?, client: String?, by: String?
    public init(from decoder: any Decoder) throws {
        let raw = try [String: JSON](from: decoder), event = raw["event"].fields, about = event["payload"].fields
        (id, to, status, attempts) = (raw["id"].number ?? 0, raw["destination_name"].words, raw["status"].words, raw["attempts"].number ?? 0)
        (made, sent) = (ErbilTime.moment(raw["created_at"].words), ErbilTime.moment(raw["sent_at"].words))
        func some(_ text: String) -> String? { text.isEmpty ? nil : text }
        (error, client, by) = (some(raw["last_error"].words), event["kind"].words == "test" ? nil : some(about["client"].words), some(about["actor"].words))
    }
    public var statusWords: String { ["pending": "Waiting", "sent": "Sent", "failed": "Failed", "cancelled": "Canceled"][status] ?? status }
}

public struct TelegramPage: Decodable, Sendable {
    public struct Found: Decodable, Identifiable, Sendable, Equatable {
        public var chat: String, name: String, type: String; public var id: String { chat }
        public init(from decoder: any Decoder) throws {
            let raw = try [String: JSON](from: decoder); (chat, name, type) = (raw["chat_id"].words, raw["name"].words, raw["type"].words)
        }
    }
    public var settings: TelegramSettings, places: [TelegramPlace], layouts: [TelegramLayout], people: [TelegramPerson], found: [Found], counts: [String: Int],
        deliveries: [TelegramDelivery], hasMore: Bool, start: String
    /// What the server said about the step before, once.
    public var said: String?, wrong: String?

    enum Key: String, CodingKey {
        case config, messageConfig, changeConfig, destinations, savedTemplates, users, discoveredChats, counts, deliveries, productionTemplateDefault, flash
    }
    public init(from decoder: any Decoder) throws {
        let page = try decoder.container(keyedBy: Key.self)
        func object(_ key: Key) -> [String: JSON] { (try? page.decode([String: JSON].self, forKey: key)) ?? [:] }
        settings = TelegramSettings(object(.config), object(.messageConfig), object(.changeConfig))
        places = try page.decodeIfPresent([TelegramPlace].self, forKey: .destinations) ?? []
        layouts = try page.decodeIfPresent([TelegramLayout].self, forKey: .savedTemplates) ?? []
        people = try page.decodeIfPresent([TelegramPerson].self, forKey: .users) ?? []
        found = (try? page.decode([Found].self, forKey: .discoveredChats)) ?? []
        // PHP writes an empty list where there is nothing to count.
        counts = object(.counts).compactMapValues { Optional($0).number ?? Int(Optional($0).words) }
        struct List: Decodable { var data: [TelegramDelivery]; var next_page_url: String? }
        let list = try page.decodeIfPresent(List.self, forKey: .deliveries)
        (deliveries, hasMore) = (list?.data ?? [], list?.next_page_url != nil)
        start = (try? page.decode(String.self, forKey: .productionTemplateDefault)) ?? ""
        let flash = object(.flash)
        (said, wrong) = (flash["success"].words.isEmpty ? nil : flash["success"].words, flash["error"].words.isEmpty ? nil : flash["error"].words)
    }
}

/// How a message looks in Telegram, in pieces that a phone can draw. The server makes the text and its few tags.
public struct TelegramText: Sendable, Equatable {
    public struct Style: OptionSet, Hashable, Sendable {
        public let rawValue: Int
        public init(rawValue: Int) { self.rawValue = rawValue }
        public static let bold = Style(rawValue: 1), italic = Style(rawValue: 2), underline = Style(rawValue: 4), strike = Style(rawValue: 8), hidden = Style(rawValue: 16),
            code = Style(rawValue: 32)
    }
    public struct Piece: Sendable, Equatable { public var text: String; public var style: Style }
    public private(set) var pieces: [Piece] = []

    public init(html: String) {
        let styles: [String: Style] = ["b": .bold, "strong": .bold, "i": .italic, "em": .italic, "u": .underline, "s": .strike, "tg-spoiler": .hidden, "code": .code, "pre": .code]
        var open: [String] = [], rest = html[...]
        while !rest.isEmpty {
            let until = rest.firstIndex(of: "<") ?? rest.endIndex
            if until > rest.startIndex {
                let text = Self.plain(String(rest[..<until])), style = open.reduce(into: Style()) { $0.formUnion(styles[$1] ?? []) }
                if let last = pieces.last, last.style == style { pieces[pieces.count - 1].text += text } else { pieces.append(Piece(text: text, style: style)) }
            }
            guard until < rest.endIndex else { break }
            guard let end = rest[until...].firstIndex(of: ">") else { break }
            let tag = rest[rest.index(after: until) ..< end].lowercased()
            if tag.hasPrefix("/") {
                if let last = open.lastIndex(of: String(tag.dropFirst())) { open.remove(at: last) }
            } else {
                open.append(String(tag.prefix { !$0.isWhitespace }))
            }
            rest = rest[rest.index(after: end)...]
        }
    }
    static func plain(_ text: String) -> String {
        [("&lt;", "<"), ("&gt;", ">"), ("&quot;", "\""), ("&#039;", "'"), ("&#39;", "'"), ("&amp;", "&")].reduce(text) { $0.replacingOccurrences(of: $1.0, with: $1.1) }
    }
}

public struct TelegramPreview: Sendable, Equatable {
    public var text: TelegramText, picture: Data?
}

public extension Workspace {
    func telegram(page: Int = 1) async throws -> TelegramPage { try await http.page("settings/telegram", query: ["page": page > 1 ? "\(page)" : nil]) }
    func saveTelegram(_ settings: TelegramSettings) async throws { try await http.put("settings/telegram", settings.fields) }
    func checkTelegramBot() async throws { try await http.post("settings/telegram/verify") }
    func findTelegramChats() async throws { try await http.post("settings/telegram/discover") }

    func saveTelegramPlace(_ place: TelegramPlace) async throws {
        if place.id > 0 {
            try await http.put("settings/telegram/destinations/\(place.id)", place.fields)
        } else {
            try await http.post("settings/telegram/destinations", place.fields)
        }
    }
    func removeTelegramPlace(_ id: Int) async throws { try await http.delete("settings/telegram/destinations/\(id)") }
    func testTelegramPlace(_ id: Int) async throws { try await http.post("settings/telegram/destinations/\(id)/test") }

    func saveTelegramLayout(_ layout: TelegramLayout) async throws {
        let body: [String: JSON] = [
            "name": .string(layout.name.trimmingCharacters(in: .whitespaces)), "template": .string(layout.text), "direction": .string(layout.isRightToLeft ? "rtl" : "ltr"),
            "type": .string(layout.kind.rawValue)
        ]
        if layout.id > 0 { try await http.put("settings/telegram/templates/\(layout.id)", body) } else { try await http.post("settings/telegram/templates", body) }
    }
    func removeTelegramLayout(_ id: Int) async throws { try await http.delete("settings/telegram/templates/\(id)") }
    func tryTelegramLayout(_ layout: TelegramLayout, at place: Int) async throws {
        try await http.post("settings/telegram/destinations/\(place)/template-test", Self.draft(layout))
    }
    func previewTelegram(_ layout: TelegramLayout) async throws -> TelegramPreview {
        struct Answer: Decodable { var html: String?; var image: String? }
        let answer = try JSONDecoder().decode(Answer.self, from: try await http.post("settings/telegram/preview", Self.draft(layout)))
        return TelegramPreview(
            text: TelegramText(html: answer.html ?? ""), picture: answer.image.flatMap { $0.split(separator: ",", maxSplits: 1).last }.flatMap { Data(base64Encoded: String($0)) })
    }
    private static func draft(_ layout: TelegramLayout) -> [String: JSON] {
        ["message_template": .string(layout.text), "language": "en", "direction": .string(layout.isRightToLeft ? "rtl" : "ltr"), "type": .string(layout.kind.rawValue)]
    }

    func saveTelegramNames(_ names: [String], of person: Int) async throws {
        try await http.put("settings/telegram/users/\(person)/usernames", ["telegram_usernames": .list(names.map(JSON.string))])
    }
    func addTelegramNames(_ names: [String], to people: Set<Int>) async throws {
        try await http.post("settings/telegram/users/bulk-usernames", ["user_ids": .list(people.sorted().map(JSON.int)), "telegram_usernames": .list(names.map(JSON.string))])
    }
    func clearTelegramNames() async throws { try await http.post("settings/telegram/users/clear-assignments", ["confirmed": true]) }
    func retryTelegram(_ delivery: Int) async throws { try await http.post("settings/telegram/deliveries/\(delivery)/retry") }
}
