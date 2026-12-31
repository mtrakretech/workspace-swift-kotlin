import Foundation

/// What was written in one chat, as far as this phone knows it.
public struct ChatTalk: Codable, Sendable, Equatable {
    /// Oldest first. Those that were not sent yet stand at the end.
    public var messages: [ChatMessage] = []
    /// Older messages that somebody here answers to.
    public private(set) var quotes: [String: ChatMessage] = [:]
    /// Everything up to this change of the chat is in here.
    public private(set) var revision = 0
    public private(set) var hasMore = false
    /// The last message each of the others has seen. Older apps kept a talk without it.
    private var places: [Int: String]?
    public init() {}

    /// Who has read up to which message: each person stands once, under the last one they have seen. Whoever wrote that one or something later needs no face there.
    public func faces(besides me: Int) -> [String: [Int]] {
        guard let places, !places.isEmpty else { return [:] }
        var wrote: Set<Int> = [], faces: [String: [Int]] = [:]
        let people = Dictionary(grouping: places.keys) { places[$0]! }
        for one in messages.reversed() {
            if let from = one.from { wrote.insert(from) }
            guard let here = people[one.id]?.filter({ $0 != me && !wrote.contains($0) }), !here.isEmpty else { continue }
            faces[one.id] = here.sorted()
        }
        return faces
    }

    /// Who has seen this message, as far as the phone knows: the last one first, then those whose time is not known here.
    public func seen(_ id: String, me: Int) -> [ChatSeen] {
        guard let place = messages.lastIndex(where: { $0.id == id }) else { return [] }
        let one = messages[place], later = Set(messages[place...].map(\.id))
        let there = Set((places ?? [:]).filter { later.contains($0.value) }.keys).union(one.seen.keys).subtracting([me, one.from].compactMap(\.self))
        return there.map { ChatSeen(person: $0, at: one.seen[$0]) }.sorted()
    }

    /// The first message of every day that is on this phone.
    public var days: [ChatDay] {
        var days: [ChatDay] = []
        for one in messages where !one.isNote && one.seq != nil {
            let day = ErbilTime.calendar.startOfDay(for: one.at)
            if days.last?.day != day { days.append(ChatDay(day: day, message: one.id)) }
        }
        return days
    }

    /// The voice message that comes after this one.
    public func voice(after media: String) -> ChatMessage? {
        guard let place = messages.firstIndex(where: { $0.media.contains { $0.id == media && $0.kind == .voice } }) else { return nil }
        return messages[(place + 1)...].first { $0.media.contains { $0.kind == .voice } }
    }

    public func message(_ id: String) -> ChatMessage? { messages.last { $0.id == id } ?? quotes[id] }
    /// Where the page before this one ends.
    public var oldest: Int? { messages.first { $0.seq != nil }?.seq }

    public struct Page: Sendable {
        public var messages: [ChatMessage], quotes: [ChatMessage], gone: [String], more: Bool, isWhole: Bool, revision: Int, seen: [String: [Int: Date]], places: [Int: String]?
    }

    /// Puts an answer of the server into the conversation. An older page comes before the rest and says nothing about later changes.
    public mutating func take(_ page: Page, isOlder: Bool = false) {
        let known = Dictionary(messages.map { ($0.id, $0) }) { $1 }
        var all = page.isWhole && !isOlder ? messages.filter { $0.seq == nil } : messages
        let new = Set(page.messages.map(\.id)).union(page.gone)
        all.removeAll { new.contains($0.id) }
        all += page.messages.map { $0.over(known[$0.id]) }
        messages = all.filter { $0.seq != nil }.sorted { $0.seq! < $1.seq! } + all.filter { $0.seq == nil }
        for (id, seen) in page.seen { if let place = messages.lastIndex(where: { $0.id == id }), messages[place].seen != seen { messages[place].seen = seen } }
        for one in page.quotes { quotes[one.id] = one }
        for id in page.gone { quotes[id] = nil }
        if isOlder || page.isWhole { hasMore = page.more }
        if !isOlder { (revision, places) = (page.revision, page.places ?? places) }
    }

    /// The server has this one now. Changes by others are asked for separately, so the revision stays.
    public mutating func confirm(_ message: ChatMessage) {
        let before = messages.first { $0.id == message.id }
        messages.removeAll { $0.id == message.id }
        let place = messages.firstIndex { ($0.seq ?? .max) > (message.seq ?? .max) || $0.seq == nil } ?? messages.endIndex
        messages.insert(message.over(before), at: place)
    }

    /// What the phone keeps for the next start: the newest ones. Whatever was on its way has to be sent again by hand.
    public var kept: ChatTalk {
        var talk = self
        if talk.messages.count > 80 { (talk.messages, talk.hasMore) = (Array(talk.messages.suffix(80)), true) }
        for place in talk.messages.indices {
            if talk.messages[place].state == .sending { talk.messages[place].state = .failed }
            for file in talk.messages[place].media.indices {
                guard let there = talk.messages[place].media[file].there, let address = there.first ?? nil else { continue }
                (talk.messages[place].media[file].address, talk.messages[place].media[file].preview, talk.messages[place].media[file].there) = (address, there.last ?? nil, nil)
            }
        }
        return talk
    }
}

/// Somebody who has seen a message, and when.
public struct ChatSeen: Sendable, Hashable, Identifiable, Comparable {
    public var person: Int, at: Date?
    public var id: Int { person }
    public init(person: Int, at: Date? = nil) { (self.person, self.at) = (person, at) }
    /// The last one first. Whoever has no time stands at the end.
    public static func < (one: ChatSeen, next: ChatSeen) -> Bool {
        switch (one.at, next.at) {
        case (let a?, let b?) where a != b: a > b
        case (_?, nil): true
        case (nil, _?): false
        default: one.person < next.person
        }
    }

    public struct Answer: Decodable, Sendable {
        fileprivate struct Row: Decodable { var person: Int, at: Double }
        fileprivate var seen: [Row]
        public func all(besides me: Int) -> [ChatSeen] { seen.filter { $0.person != me }.map { ChatSeen(person: $0.person, at: Date(timeIntervalSince1970: $0.at)) }.sorted() }
    }
}

/// A day on which something was written, and the first message of it.
public struct ChatDay: Sendable, Hashable {
    public var day: Date, message: String
    public init(day: Date, message: String) { (self.day, self.message) = (day, message) }

    public struct Answer: Decodable, Sendable {
        fileprivate struct Row: Decodable { var message: String, at: Double }
        fileprivate var days: [Row]
        public var all: [ChatDay] { days.map { ChatDay(day: ErbilTime.calendar.startOfDay(for: Date(timeIntervalSince1970: $0.at)), message: $0.message) }.sorted { $0.day < $1.day } }
    }
}

public struct ChatList: Sendable {
    public var chats: [Chat], people: [ChatPerson]
}

// MARK: The words of the server

private func full(_ link: String?, _ site: URL) -> String? { link.map { URL(string: $0, relativeTo: site)?.absoluteString ?? $0 } }

extension ChatPerson {
    fileprivate struct Wire: Decodable {
        var id: Int, name: String, photo: String?, tag: String?, standing: Standing?, isClient: Bool?, clientId: Int?, isOnline: Bool?, lastSeen: Double?
        func person(_ site: URL) -> ChatPerson {
            var one = ChatPerson(id: id, name: name, photo: full(photo, site), tag: tag, standing: standing ?? .member, isClient: isClient ?? false, isOnline: isOnline ?? false, lastSeen: lastSeen.map(Date.init(timeIntervalSince1970:)))
            one.clientId = clientId
            return one
        }
    }
}

extension ChatMessage {
    /// What the server says about a message that stands here already. The picture of this phone stays: loading the same one again would make it blink.
    fileprivate func over(_ before: ChatMessage?) -> ChatMessage {
        guard let before else { return self }
        var one = self
        one.seen = before.seen
        if media.count == before.media.count {
            for (place, old) in before.media.enumerated() where old.address.hasPrefix("file:") {
                one.media[place].there = [media[place].address, media[place].preview]
                (one.media[place].address, one.media[place].preview) = (old.address, old.preview)
            }
        }
        return one
    }

    public struct Answer: Decodable, Sendable {
        fileprivate var message: Wire
        public func at(_ site: URL) -> ChatMessage { message.message(site) }
    }

    fileprivate struct Wire: Decodable {
        struct File: Decodable { var id: String, kind: String, address: String, preview: String?, name: String?, bytes: Int?, width: Int?, height: Int?, seconds: Double?, wave: [Int]? }
        var id: String, seq: Int, from: Int?, author: String?, text: String, at: Double, media: [File], poll: ChatPoll?, spot: ChatSpot?, replyTo: String?, forwardedFrom: String?
        var reactions: [ChatReaction.Wire], isEdited: Bool, isPinned: Bool

        func message(_ site: URL) -> ChatMessage {
            var one = ChatMessage(id: id, from: from, text: text, at: Date(timeIntervalSince1970: at))
            (one.seq, one.author, one.poll, one.spot, one.replyTo, one.forwardedFrom, one.isEdited, one.isPinned) = (seq, author, poll, spot, replyTo, forwardedFrom, isEdited, isPinned)
            one.reactions = reactions.map { ChatReaction(emoji: $0.emoji, people: $0.people) }
            one.media = media.map { file in
                var made = ChatMedia(
                    id: file.id, kind: ChatMedia.Kind(rawValue: file.kind) ?? .file, address: full(file.address, site) ?? "", preview: full(file.preview, site), name: file.name ?? "", bytes: file.bytes ?? 0, width: file.width, height: file.height,
                    seconds: file.seconds, wave: file.wave ?? [])
                made.source = file.id
                return made
            }
            return one
        }
    }

    /// The message as it is sent. `uploads` names what was uploaded for each new file; what the server has already goes by its own name.
    public func body(uploads: [String: String]) -> [String: JSON] {
        var body: [String: JSON] = ["id": .string(id), "text": .string(text)]
        if let replyTo { body["replyTo"] = .string(replyTo) }
        if let forwardedFrom { body["forwardedFrom"] = .string(forwardedFrom) }
        if !media.isEmpty {
            body["media"] = .list(media.compactMap { one in
                if let source = one.source { return .object(["file": .string(source)]) }
                guard let upload = uploads[one.id] else { return nil }
                var file: [String: JSON] = ["upload": .string(upload), "kind": .string(one.kind.rawValue), "name": .string(one.name)]
                if let seconds = one.seconds { file["seconds"] = .number(seconds) }
                if !one.wave.isEmpty { file["wave"] = .list(one.wave.map(JSON.int)) }
                return .object(file)
            })
        }
        if let poll {
            body["poll"] = .object([
                "question": .string(poll.question), "options": .list(poll.options.map { .string($0.text) }), "showsVoters": .bool(poll.showsVoters), "allowsMany": .bool(poll.allowsMany), "isChecklist": .bool(poll.isChecklist)
            ])
        }
        if let spot { body["spot"] = .object(["latitude": .number(spot.latitude), "longitude": .number(spot.longitude), "name": .string(spot.name)]) }
        return body
    }
}
extension ChatReaction { fileprivate struct Wire: Decodable { var emoji: String, people: [Int] } }

extension ChatTalk.Page {
    /// The answer before its addresses are whole.
    public struct Raw: Decodable, Sendable {
        fileprivate var messages: [ChatMessage.Wire], quotes: [ChatMessage.Wire], gone: [String], more: Bool, isWhole: Bool, revision: Int, seen: [String: [String: Double]], places: [Place]?
        fileprivate struct Place: Decodable { var person: Int, message: String }
        public func at(_ site: URL) -> ChatTalk.Page {
            ChatTalk.Page(
                messages: messages.map { $0.message(site) }, quotes: quotes.map { $0.message(site) }, gone: gone, more: more, isWhole: isWhole, revision: revision,
                seen: seen.mapValues { all in Dictionary(all.compactMap { id, at in Int(id).map { ($0, Date(timeIntervalSince1970: at)) } }) { $1 } }, places: places.map { Dictionary($0.map { ($0.person, $0.message) }) { $1 } })
        }
    }
}

extension ChatList {
    public struct Raw: Decodable, Sendable {
        fileprivate struct Row: Decodable {
            var id: String, kind: Chat.Kind, name: String, about: String, photo: String?, clientId: Int?, people: [ChatPerson.Wire], rules: ChatRules, last: ChatMessage.Wire?, unread: Int, revision: Int
            var isMarkedUnread: Bool, isPinned: Bool, isMuted: Bool, isArchived: Bool, pinned: [ChatMessage.Wire]
        }
        /// One that cannot be read is left out, and the others stay.
        private struct Try: Decodable { var row: Row?; init(from decoder: any Decoder) throws { row = try? Row(from: decoder) } }
        private enum Key: CodingKey { case chats, people }
        fileprivate var chats: [Row], people: [ChatPerson.Wire]
        public init(from decoder: any Decoder) throws {
            let box = try decoder.container(keyedBy: Key.self)
            chats = try box.decode([Try].self, forKey: .chats).compactMap(\.row)
            people = try box.decode([ChatPerson.Wire].self, forKey: .people)
        }
        public func at(_ site: URL) -> ChatList {
            ChatList(
                chats: chats.map { row in
                    var chat = Chat(id: row.id, kind: row.kind, name: row.name, people: row.people.map { $0.person(site) })
                    (chat.about, chat.photo, chat.clientId, chat.rules, chat.last, chat.unread, chat.revision) = (row.about, full(row.photo, site), row.clientId, row.rules, row.last?.message(site), row.unread, row.revision)
                    (chat.isMarkedUnread, chat.isPinned, chat.isMuted, chat.isArchived, chat.pinned) = (row.isMarkedUnread, row.isPinned, row.isMuted, row.isArchived, row.pinned.map { $0.message(site) })
                    return chat
                }, people: people.map { $0.person(site) })
        }
    }
}

/// A message that a search found, and the chat it stands in.
public struct ChatFound: Sendable, Hashable, Identifiable {
    public var chat: String, message: ChatMessage
    public var id: String { message.id }
    public init(chat: String, message: ChatMessage) { (self.chat, self.message) = (chat, message) }

    /// The words of the message from a little before the place that was found, when that is far inside.
    public func excerpt(_ words: String) -> String {
        let whole = message.summary
        guard let place = whole.range(of: words, options: [.caseInsensitive, .diacriticInsensitive]), whole.distance(from: whole.startIndex, to: place.lowerBound) > 40 else { return whole }
        let near = whole.index(place.lowerBound, offsetBy: -20)
        return "…" + whole[(whole[near ..< place.lowerBound].firstIndex(of: " ").map(whole.index(after:)) ?? near)...]
    }

    public struct Answer: Decodable, Sendable {
        fileprivate struct Row: Decodable { var chat: String, message: ChatMessage.Wire }
        fileprivate var found: [Row]
        public func at(_ site: URL) -> [ChatFound] { found.map { ChatFound(chat: $0.chat, message: $0.message.message(site)) } }
    }
}

// MARK: What is asked

extension Workspace {
    public static let chatPart = 6 * 1024 * 1024
    private var place: URL { http.site }

    public func chats() async throws -> ChatList {
        let raw: ChatList.Raw = try await http.get("workspace/chats", keep: "chats")
        return raw.at(place)
    }
    /// The list of the last time, to open with.
    public func keptChats() -> ChatList? { http.kept("chats", as: ChatList.Raw.self)?.at(place) }
    public func keptTalk(_ chat: String) -> ChatTalk? { http.kept("talk-" + chat) }
    public func keep(_ talk: ChatTalk, of chat: String) { http.keep(talk.kept, as: "talk-" + chat) }

    /// With `to`, the page before a message reaches as far back as that one, in as few answers as possible.
    public func talk(_ chat: String, since: Int? = nil, before: Int? = nil, to: String? = nil) async throws -> ChatTalk.Page {
        let raw: ChatTalk.Page.Raw = try await http.get("workspace/chats/\(chat)/messages", query: ["since": since.map(String.init), "before": before.map(String.init), "to": to])
        return raw.at(place)
    }
    /// Everybody who has seen one message, also a message of somebody else.
    public func seen(_ message: String, in chat: String, me: Int = 0) async throws -> [ChatSeen] {
        let answer: ChatSeen.Answer = try await http.get("workspace/chats/\(chat)/messages/\(message)/seen")
        return answer.all(besides: me)
    }
    /// The days with messages, the first one first.
    public func chatDays(_ chat: String) async throws -> [ChatDay] {
        let answer: ChatDay.Answer = try await http.get("workspace/chats/\(chat)/days")
        return answer.all
    }

    /// Messages with these words in every chat, the newest first.
    public func findInChats(_ words: String) async throws -> [ChatFound] {
        let answer = try await http.post("workspace/chats/search", ["words": .string(words)])
        guard let found = try? JSONDecoder().decode(ChatFound.Answer.self, from: answer) else { throw WorkspaceError.unreadable }
        return found.at(place)
    }

    /// One part of a file. The same part may be sent again.
    public func sendChatPart(_ upload: String, offset: Int, size: Int, _ data: Data) async throws {
        var form = FormBody()
        for (name, value) in [("upload", upload), ("offset", "\(offset)"), ("size", "\(size)")] { form.add(name, value) }
        form.add("file", file: data, named: "part", type: "application/octet-stream")
        try await http.post("workspace/chats/upload", form: form)
    }
    /// The message as the server has it now.
    public func send(_ message: ChatMessage, uploads: [String: String], in chat: String) async throws -> ChatMessage {
        let answer = try await http.post("workspace/chats/\(chat)/messages", message.body(uploads: uploads))
        guard let sent = try? JSONDecoder().decode(ChatMessage.Answer.self, from: answer) else { throw WorkspaceError.unreadable }
        return sent.at(place)
    }
    public func edit(_ message: String, _ text: String, in chat: String) async throws { try await http.patch("workspace/chats/\(chat)/messages/\(message)", ["text": .string(text)]) }
    public func delete(_ messages: [String], in chat: String) async throws { try await http.post("workspace/chats/\(chat)/messages/delete", ["ids": .list(messages.map(JSON.string))]) }
    public func pin(_ message: String, _ isPinned: Bool, in chat: String) async throws { try await http.post("workspace/chats/\(chat)/messages/\(message)/pin", ["pinned": .bool(isPinned)]) }
    /// Without an emoji the reaction is taken back.
    public func react(_ emoji: String?, to message: String, in chat: String) async throws { try await http.post("workspace/chats/\(chat)/messages/\(message)/react", ["emoji": emoji.map(JSON.string) ?? .null]) }
    public func vote(_ option: Int, on message: String, in chat: String) async throws { try await http.post("workspace/chats/\(chat)/messages/\(message)/vote", ["option": .int(option)]) }

    public func readChats(_ chats: [(id: String, upTo: String?)]) async throws {
        try await http.post("workspace/chats/read", ["chats": .list(chats.map { one in .object(["id": .string(one.id)].merging(one.upTo.map { ["upTo": .string($0)] } ?? [:]) { $1 }) })])
    }
    public func makeChat(_ id: String, name: String, with people: [Int]) async throws { try await http.post("workspace/chats", ["id": .string(id), "name": .string(name), "people": .list(people.map(JSON.int))]) }
    public func change(_ chat: String, _ what: [String: JSON]) async throws { try await http.patch("workspace/chats/\(chat)", what) }
    public func archiveChats(_ ids: [String], _ isAway: Bool) async throws { try await http.post("workspace/chats/archive", ["ids": .list(ids.map(JSON.string)), "away": .bool(isAway)]) }
    public func leaveChats(_ ids: [String]) async throws { try await http.post("workspace/chats/leave", ["ids": .list(ids.map(JSON.string))]) }
    public func pinChats(_ ids: [String]) async throws { try await http.put("workspace/chats/pins", ["ids": .list(ids.map(JSON.string))]) }
    public func add(_ people: [Int], to chat: String) async throws { try await http.post("workspace/chats/\(chat)/people", ["people": .list(people.map(JSON.int))]) }
    public func remove(_ person: Int, from chat: String) async throws { try await http.delete("workspace/chats/\(chat)/people/\(person)") }
    public func set(_ person: Int, as standing: ChatPerson.Standing, in chat: String) async throws { try await http.patch("workspace/chats/\(chat)/people/\(person)", ["standing": .string(standing.rawValue)]) }
}

extension ChatRules {
    public var body: JSON {
        .object([
            "canSend": .bool(canSend), "canSendMedia": .bool(canSendMedia), "canAdd": .bool(canAdd), "canPin": .bool(canPin), "canChangeInfo": .bool(canChangeInfo), "seesHistory": .bool(seesHistory), "reactions": .string(reactions.rawValue),
            "pause": .int(pause)
        ])
    }
}
