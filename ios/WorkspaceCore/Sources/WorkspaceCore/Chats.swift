import Foundation

/// Somebody in a chat.
public struct ChatPerson: Codable, Sendable, Hashable, Identifiable {
    public enum Standing: String, Codable, Sendable { case owner, admin, member }
    public var id: Int
    public var name: String
    public var photo: String?
    /// The small word beside the name: Founder, Designer.
    public var tag: String?
    public var standing: Standing
    public var isClient: Bool
    public var isOnline: Bool
    public var lastSeen: Date?
    /// Whose account of a client it is. Such a person can only join the group of their own company.
    public var clientId: Int?

    public init(id: Int, name: String, photo: String? = nil, tag: String? = nil, standing: Standing = .member, isClient: Bool = false, isOnline: Bool = false, lastSeen: Date? = nil) {
        (self.id, self.name, self.photo, self.tag, self.standing) = (id, name, photo, tag, standing)
        (self.isClient, self.isOnline, self.lastSeen) = (isClient, isOnline, lastSeen)
    }
}

/// What the people without a role may do in a group.
public struct ChatRules: Codable, Sendable, Hashable {
    public enum Reactions: String, Codable, Sendable, CaseIterable { case all, some, none }
    public var canSend = true
    public var canSendMedia = true
    public var canAdd = false
    public var canPin = false
    public var canChangeInfo = false
    public var seesHistory = true
    public var reactions = Reactions.all
    /// Seconds between two messages of one person.
    public var pause = 0
    public init() {}
    public static let pauses = [0, 5, 10, 30, 60, 300, 900, 3600]
}

public struct Chat: Codable, Sendable, Hashable, Identifiable {
    public enum Kind: String, Codable, Sendable { case team, client, group }
    public var id: String
    public var kind: Kind
    public var name: String
    public var about = ""
    /// The client's logo, or a picture that was chosen.
    public var photo: String?
    public var clientId: Int?
    public var people: [ChatPerson]
    public var rules = ChatRules()
    public var last: ChatMessage?
    public var unread = 0
    /// Counts every change in it, so the phone knows when there is something to fetch.
    public var revision = 0
    public var isMarkedUnread = false
    public var isPinned = false
    public var isMuted = false
    public var isArchived = false
    public var pinned: [ChatMessage] = []
    public var draft = ""

    public init(id: String, kind: Kind, name: String, people: [ChatPerson]) { (self.id, self.kind, self.name, self.people) = (id, kind, name, people) }

    public func person(_ id: Int) -> ChatPerson? { people.first { $0.id == id } }

    /// A picture that was chosen for this chat fills its circle. A client's logo stands whole inside it.
    public var hasOwnPhoto: Bool { photo.map { $0.hasPrefix("file:") || $0.contains("/workspace/chats/") } ?? false }

    public enum Right: Sendable { case send, sendMedia, add, pin, changeInfo, manage }
    /// The one who made the group and its administrators may do everything in it.
    public func may(_ right: Right, _ me: Int) -> Bool {
        // Everybody of the team is in the team's chat by themselves.
        guard let person = person(me), !(right == .add && kind == .team) else { return false }
        if person.standing != .member { return true }
        return switch right {
        case .send: rules.canSend
        case .sendMedia: rules.canSend && rules.canSendMedia
        case .add: rules.canAdd
        case .pin: rules.canPin
        case .changeInfo: rules.canChangeInfo
        case .manage: false
        }
    }

    /// The team may join every group, and a client only the one of their own company.
    public func canTake(_ one: ChatPerson) -> Bool { person(one.id) == nil && kind != .team && (!one.isClient || kind == .client && one.clientId != nil && one.clientId == clientId) }

    /// "14 members, 3 online"
    public var crowd: String {
        let online = people.count(where: \.isOnline)
        return "\(people.count) \(people.count == 1 ? "member" : "members")" + (online > 1 ? ", \(online) online" : "")
    }
}

public struct ChatMedia: Codable, Sendable, Hashable, Identifiable {
    public enum Kind: String, Codable, Sendable {
        case photo, video, voice, music, file
        /// What the server takes of one file.
        public var mostMegabytes: Int { switch self { case .photo: 30; case .video: 300; case .voice: 20; case .music: 50; case .file: 100 } }
    }
    public var id: String
    public var kind: Kind
    /// An address of the server, or a file on this phone while it is on its way.
    public var address: String
    public var preview: String?
    public var name: String
    public var bytes: Int
    public var width: Int?
    public var height: Int?
    public var seconds: Double?
    /// How loud a voice message is, from 0 to 100.
    public var wave: [Int]
    /// The file of the server that this one shows or is a copy of. Sent on, it needs no upload.
    public var source: String?
    /// The addresses of the server, while the file of this phone is still shown.
    var there: [String?]?

    public init(
        id: String = ChatMessage.newId(), kind: Kind, address: String, preview: String? = nil, name: String = "", bytes: Int = 0, width: Int? = nil, height: Int? = nil,
        seconds: Double? = nil, wave: [Int] = []
    ) {
        (self.id, self.kind, self.address, self.preview, self.name, self.bytes) = (id, kind, address, preview, name, bytes)
        (self.width, self.height, self.seconds, self.wave) = (width, height, seconds, wave)
    }
    /// The same file for another message. Each one in a chat has a name of its own.
    public var again: ChatMedia { var one = self; one.id = ChatMessage.newId(); return one }
    public var isSeen: Bool { kind == .photo || kind == .video }
    /// Width against height, never so thin or flat that nothing can be seen.
    public var shape: Double {
        guard let width, let height, width > 0, height > 0 else { return 1 }
        return min(1.9, max(0.62, Double(width) / Double(height)))
    }
}

/// A question with answers to choose from, or a list to tick off.
public struct ChatPoll: Codable, Sendable, Hashable {
    public struct Option: Codable, Sendable, Hashable, Identifiable {
        public var id: Int
        public var text: String
        public var voters: [Int]
        public init(id: Int, text: String, voters: [Int] = []) { (self.id, self.text, self.voters) = (id, text, voters) }
    }
    public var question: String
    public var options: [Option]
    public var showsVoters: Bool
    public var allowsMany: Bool
    public var isChecklist: Bool
    public static let most = 12

    public init(question: String, options: [String], showsVoters: Bool = true, allowsMany: Bool = false, isChecklist: Bool = false) {
        self.question = question
        self.options = options.map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }.filter { !$0.isEmpty }.prefix(Self.most).enumerated().map { Option(id: $0.offset, text: $0.element) }
        (self.showsVoters, self.allowsMany, self.isChecklist) = (showsVoters, allowsMany, isChecklist)
    }
    public var isReady: Bool { !question.trimmingCharacters(in: .whitespaces).isEmpty && options.count >= (isChecklist ? 1 : 2) }
    public var voters: Set<Int> { Set(options.flatMap(\.voters)) }
    public func share(_ option: Option) -> Double { voters.isEmpty ? 0 : Double(option.voters.count) / Double(voters.count) }

    /// The same answer again takes the vote back. With one answer each, a new one takes the place of the last.
    public mutating func choose(_ option: Int, by person: Int) {
        guard let place = options.firstIndex(where: { $0.id == option }) else { return }
        let had = options[place].voters.contains(person)
        if isChecklist {
            options[place].voters = had || !options[place].voters.isEmpty ? [] : [person]
            return
        }
        for index in options.indices where index == place || !allowsMany { options[index].voters.removeAll { $0 == person } }
        if !had { options[place].voters.append(person) }
    }
}

public struct ChatSpot: Codable, Sendable, Hashable {
    public var latitude: Double, longitude: Double, name: String
    public init(latitude: Double, longitude: Double, name: String) { (self.latitude, self.longitude, self.name) = (latitude, longitude, name) }
}

public struct ChatReaction: Codable, Sendable, Hashable, Identifiable {
    public var emoji: String
    public var people: [Int]
    public var id: String { emoji }
    public init(emoji: String, people: [Int]) { (self.emoji, self.people) = (emoji, people) }
}

public struct ChatMessage: Codable, Sendable, Hashable, Identifiable {
    public enum State: String, Codable, Sendable { case sending, sent, failed }
    /// Made on the phone, so a message that is sent twice by a bad connection still stands there once.
    public var id: String
    /// Whose message it is. Nobody's for a line such as "Sara pinned a message".
    public var from: Int?
    /// The name it was written under, for somebody who is not in the group any more.
    public var author: String?
    /// Its place in the conversation, given by the server.
    public var seq: Int?
    public var text: String
    public var at: Date
    public var media: [ChatMedia] = []
    public var poll: ChatPoll?
    public var spot: ChatSpot?
    /// A person of the workspace who was shared.
    public var card: ChatPerson?
    public var replyTo: String?
    /// The name of the one who wrote it first.
    public var forwardedFrom: String?
    public var reactions: [ChatReaction] = []
    public var isEdited = false
    public var isPinned = false
    public var state = State.sent
    /// Who has seen it, and when.
    public var seen: [Int: Date] = [:]

    public init(id: String = ChatMessage.newId(), from: Int?, text: String = "", at: Date = .now) { (self.id, self.from, self.text, self.at) = (id, from, text, at) }

    /// Written as the server writes it, since it compares the letters.
    public static func newId() -> String { UUID().uuidString.lowercased() }
    public var isNote: Bool { from == nil }
    /// Also for somebody who has left the group since.
    public func writer(in chat: Chat) -> String { from.flatMap(chat.person)?.name ?? author ?? "Somebody" }

    /// The same heart again takes it away; another one takes its place, as one person has one reaction.
    public mutating func react(_ emoji: String, by person: Int) {
        let had = reactions.first { $0.emoji == emoji }?.people.contains(person) ?? false
        for index in reactions.indices { reactions[index].people.removeAll { $0 == person } }
        if !had {
            if let place = reactions.firstIndex(where: { $0.emoji == emoji }) { reactions[place].people.append(person) } else { reactions.append(ChatReaction(emoji: emoji, people: [person])) }
        }
        reactions.removeAll { $0.people.isEmpty }
    }

    /// What this person answered with.
    public func reactions(of person: Int) -> [String] { reactions.filter { $0.people.contains(person) }.map(\.emoji) }

    /// One to three emoji alone stand large and without a bubble.
    public var isLargeEmoji: Bool {
        let letters = text.trimmingCharacters(in: .whitespacesAndNewlines)
        return media.isEmpty && poll == nil && spot == nil && card == nil && replyTo == nil && forwardedFrom == nil && (1 ... 3).contains(letters.count) && letters.allSatisfy(\.isPicture)
    }

    /// What the list of chats and a reply say about it.
    public var summary: String {
        if !text.isEmpty { return text.split(whereSeparator: \.isNewline).joined(separator: " ") }
        if let poll { return (poll.isChecklist ? "Checklist: " : "Poll: ") + poll.question }
        if spot != nil { return "Location" }
        if let card { return "Contact: " + card.name }
        guard let first = media.first else { return "" }
        if Set(media.map(\.kind)) == [.photo, .video] { return "\(media.count) photos and videos" }
        return switch first.kind {
        case .photo: media.count > 1 ? "\(media.count) photos" : "Photo"
        case .video: media.count > 1 ? "\(media.count) videos" : "Video"
        case .voice: "Voice message"
        case .music, .file: first.name.isEmpty ? "File" : first.name
        }
    }

    /// Slow to make, and safe to share.
    nonisolated(unsafe) private static let finder = try? NSDataDetector(types: NSTextCheckingResult.CheckingType.link.rawValue)
    /// The addresses written in it, for the list of links.
    public var links: [URL] {
        guard text.contains("."), let finder = Self.finder else { return [] }
        return finder.matches(in: text, range: NSRange(text.startIndex..., in: text)).compactMap(\.url).filter { $0.scheme == "https" || $0.scheme == "http" }
    }
}

extension Character {
    var isPicture: Bool {
        guard let first = unicodeScalars.first else { return false }
        return first.properties.isEmojiPresentation || (first.properties.isEmoji && unicodeScalars.count > 1 && first.value > 0xFF)
    }
}

/// One line of a conversation, with what its place says about its look.
public enum ChatLine: Sendable, Hashable, Identifiable {
    case day(Date)
    case unread
    case note(ChatMessage)
    /// `isFirst` shows the name, `isLast` the face and the bubble's tail.
    case message(ChatMessage, isFirst: Bool, isLast: Bool)

    public var id: String {
        switch self {
        case .day(let date): "day-\(Int(date.timeIntervalSince1970 / 3600))"
        case .unread: "unread"
        case .note(let one), .message(let one, _, _): one.id
        }
    }
    public var message: ChatMessage? {
        switch self {
        case .note(let one), .message(let one, _, _): one
        case .day, .unread: nil
        }
    }

    /// Oldest first. Messages of one person stand together while no more than five minutes pass between them.
    public static func lines(_ messages: [ChatMessage], firstUnread: String? = nil) -> [ChatLine] {
        let calendar = ErbilTime.calendar
        func together(_ one: ChatMessage?, _ next: ChatMessage?) -> Bool {
            guard let one, let next, let from = one.from, next.from == from, next.id != firstUnread else { return false }
            return calendar.isDate(one.at, inSameDayAs: next.at) && next.at.timeIntervalSince(one.at) <= 300
        }
        var lines: [ChatLine] = []
        lines.reserveCapacity(messages.count + 8)
        for (index, one) in messages.enumerated() {
            let before = index > 0 ? messages[index - 1] : nil, after = index + 1 < messages.count ? messages[index + 1] : nil
            if before.map({ !calendar.isDate($0.at, inSameDayAs: one.at) }) ?? true { lines.append(.day(calendar.startOfDay(for: one.at))) }
            if one.id == firstUnread { lines.append(.unread) }
            lines.append(one.isNote ? .note(one) : .message(one, isFirst: !together(before, one), isLast: !together(one, after)))
        }
        return lines
    }
}

public enum ChatWords {
    private static func style() -> Date.FormatStyle { Date.FormatStyle(locale: Locale(identifier: "en_US"), calendar: ErbilTime.calendar, timeZone: ErbilTime.zone) }

    /// "0:07", "12:40"
    public static func length(_ seconds: Double) -> String {
        let all = Int(max(0, seconds).rounded(.down))
        return "\(all / 60):" + (all % 60 < 10 ? "0" : "") + "\(all % 60)"
    }

    public static func size(_ bytes: Int) -> String {
        if bytes >= 1 << 30 { return String(format: "%.1f GB", Double(bytes) / Double(1 << 30)) }
        if bytes >= 1 << 20 { return String(format: "%.1f MB", Double(bytes) / Double(1 << 20)) }
        return "\(max(1, bytes >> 10)) KB"
    }

    /// "1:39 PM"
    public static func time(_ date: Date) -> String {
        let parts = ErbilTime.calendar.dateComponents([.hour, .minute], from: date)
        return String(format: "%d:%02d %@", ((parts.hour ?? 0) + 11) % 12 + 1, parts.minute ?? 0, (parts.hour ?? 0) < 12 ? "AM" : "PM")
    }

    /// The right side of a row: a time today, a weekday this week, then a date.
    public static func when(_ date: Date, now: Date = .now) -> String {
        let calendar = ErbilTime.calendar
        if calendar.isDate(date, inSameDayAs: now) { return time(date) }
        let days = calendar.dateComponents([.day], from: calendar.startOfDay(for: date), to: calendar.startOfDay(for: now)).day ?? 0
        if (1 ..< 7).contains(days) { return date.formatted(style().weekday(.abbreviated)) }
        let parts = calendar.dateComponents([.day, .month, .year], from: date)
        let isThisYear = parts.year == calendar.component(.year, from: now)
        return String(format: isThisYear ? "%02d/%02d" : "%02d/%02d/%02d", parts.day ?? 0, parts.month ?? 0, (parts.year ?? 0) % 100)
    }

    /// In the list of chats: "Today, 1:39 PM", "Yesterday, 1:39 PM", "Tuesday", then "December 20".
    public static func listed(_ date: Date, now: Date = .now) -> String {
        let calendar = ErbilTime.calendar
        switch calendar.dateComponents([.day], from: calendar.startOfDay(for: date), to: calendar.startOfDay(for: now)).day ?? 0 {
        case 0: return "Today, \(time(date))"
        case 1: return "Yesterday, \(time(date))"
        case 2 ..< 7: return date.formatted(style().weekday(.wide))
        default: return day(date, now: now)
        }
    }

    /// A day and its hour: "Today at 1:39 PM", "Yesterday at 1:39 PM", "December 30 at 1:39 PM".
    public static func moment(_ date: Date, now: Date = .now) -> String {
        let calendar = ErbilTime.calendar
        let isYesterday = calendar.dateComponents([.day], from: calendar.startOfDay(for: date), to: calendar.startOfDay(for: now)).day == 1
        return "\(isYesterday ? "Yesterday" : day(date, now: now)) at \(time(date))"
    }

    /// Between the messages: "Today", "December 30".
    public static func day(_ date: Date, now: Date = .now) -> String {
        let calendar = ErbilTime.calendar
        if calendar.isDate(date, inSameDayAs: now) { return "Today" }
        let plain = style().month(.wide).day()
        return date.formatted(calendar.component(.year, from: date) == calendar.component(.year, from: now) ? plain : plain.year())
    }

    public static func presence(_ person: ChatPerson, now: Date = .now) -> String {
        if person.isOnline { return "online" }
        guard let seen = person.lastSeen else { return "last seen recently" }
        let minutes = Int(now.timeIntervalSince(seen) / 60)
        if minutes < 1 { return "last seen just now" }
        if minutes < 60 { return "last seen \(minutes) min ago" }
        return ErbilTime.calendar.isDate(seen, inSameDayAs: now) ? "last seen at \(time(seen))" : "last seen \(when(seen, now: now))"
    }

    public static func pause(_ seconds: Int) -> String { seconds == 0 ? "Off" : seconds < 60 ? "\(seconds)s" : seconds < 3600 ? "\(seconds / 60)m" : "\(seconds / 3600)h" }
}

extension [Chat] {
    public enum Folder: String, Sendable, CaseIterable { case all = "All", team = "Team", clients = "Clients" }

    /// Pinned ones first, in the order that was chosen, then the newest.
    public func shown(in folder: Folder, isArchive: Bool = false, words: String = "") -> [Chat] {
        let words = words.trimmingCharacters(in: .whitespaces)
        let found = filter { chat in
            chat.isArchived == isArchive && (folder == .all || (folder == .clients) == (chat.kind == .client)) && (words.isEmpty || chat.name.localizedStandardContains(words))
        }
        return found.filter(\.isPinned) + found.filter { !$0.isPinned }.sorted { ($0.last?.at ?? .distantPast) > ($1.last?.at ?? .distantPast) }
    }

    /// The number on the button in the bar: silent chats do not count.
    public var unread: Int { reduce(0) { $0 + ($1.isMuted || $1.isArchived ? 0 : Swift.max($1.unread, $1.isMarkedUnread ? 1 : 0)) } }
}
