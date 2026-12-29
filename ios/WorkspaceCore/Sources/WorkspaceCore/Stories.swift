import Foundation

/// Null on Home for people who have no stories.
public struct StoryFeed: Decodable, Sendable {
    public struct Owner: Decodable, Sendable {
        public var id: Int
        @Fallback<Blank> public var name: String
        public var avatar: String?
        enum CodingKeys: CodingKey { case id, name, avatar }
    }

    public struct Can: Decodable, Sendable {
        @Fallback<No> public var post: Bool
        @Fallback<No> public var photo: Bool
        @Fallback<No> public var video: Bool
        @Fallback<No> public var text: Bool
        @Fallback<No> public var react: Bool
        @Fallback<No> public var reply: Bool
        public var videoSeconds: Int?
        public var videoMegabytes: Int?
        @Fallback<Empty<String>> public var share: [String]
        @Fallback<Empty<String>> public var shareDefault: [String]
        @Fallback<Empty<Int>> public var hours: [Int]
        @Fallback<No> public var customHours: Bool
        enum CodingKeys: String, CodingKey {
            case post, photo, video, text, react, reply, share, hours
            case videoSeconds = "video_seconds", videoMegabytes = "video_mb", shareDefault = "share_default", customHours = "custom_hours"
        }
    }

    public struct Settings: Decodable, Sendable {
        public var photoSeconds: Int?
        public var maxHours: Int?
        @Fallback<Empty<String>> public var emojis: [String]
        @Fallback<Empty<String>> public var ringNew: [String]
        @Fallback<Empty<String>> public var ringClients: [String]
        enum CodingKeys: String, CodingKey { case photoSeconds = "photo_seconds", maxHours = "max_hours", emojis, ringNew = "ring_new", ringClients = "ring_clients" }
    }

    public var me: Owner
    @Fallback<Empty<StoryPerson>> public var people: [StoryPerson]
    public var can: Can
    public var settings: Settings

    public var mine: StoryPerson? { people.first(where: \.isMine) }
    public var others: [StoryPerson] { people.filter { !$0.isMine } }
    public var isEmpty: Bool { !can.post && people.isEmpty }
    public var hasPreparing: Bool { people.contains { $0.stories.contains { $0.status == .preparing } } }

    /// The two colours around a person's circle, or nil for the quiet line of someone whose stories are all watched.
    public func ring(_ person: StoryPerson) -> [String]? {
        guard person.hasNew else { return nil }
        if let own = person.ring, own.count == 2 { return own }
        return person.stories.allSatisfy(\.isForClients) ? settings.ringClients : settings.ringNew
    }

    public mutating func markWatched(_ ids: Set<Int>) {
        for person in people.indices {
            for story in people[person].stories.indices where ids.contains(people[person].stories[story].id) { people[person].stories[story].isSeen = true }
        }
    }

    /// Changes one story. When the change gives nothing back the story is gone, and with their last one its person too.
    public mutating func change(_ id: Int, _ how: (inout Story) -> Bool) {
        for person in people.indices.reversed() {
            guard let place = people[person].stories.firstIndex(where: { $0.id == id }) else { continue }
            if !how(&people[person].stories[place]) { people[person].stories.remove(at: place) }
            if people[person].stories.isEmpty { people.remove(at: person) }
        }
    }
}

public struct StoryPerson: Decodable, Sendable, Identifiable {
    public var id: Int
    @Fallback<Blank> public var name: String
    public var avatar: String?
    @Fallback<No> public var isMine: Bool
    public var ring: [String]?
    @Fallback<Empty<Story>> public var stories: [Story]
    enum CodingKeys: String, CodingKey { case id, name, avatar, isMine = "mine", ring, stories }

    /// The archive has no people, only your own stories.
    public init(own: StoryFeed.Owner, stories: [Story]) {
        (id, avatar) = (own.id, own.avatar)
        (name, isMine, self.stories) = (own.name, true, stories)
    }

    public var hasNew: Bool { stories.contains { $0.status == .ready && !$0.isSeen } }
    public var hasFailed: Bool { stories.contains { $0.status == .failed } }
    public var hasReady: Bool { stories.contains { $0.status == .ready } }
    public var unread: Int { stories.reduce(0) { $0 + $1.unread } }
    public var firstNew: Int { stories.firstIndex { !$0.isSeen } ?? 0 }
}

public struct Story: Decodable, Sendable, Identifiable {
    public enum Status: String, Decodable, Sendable { case ready, preparing, failed }
    public enum Kind: String, Decodable, Sendable { case photo, video, text }

    /// A vote is the number of the choice; a written answer is only `true`.
    public enum Given: Decodable, Sendable, Equatable {
        case choice(Int), written
        public init(from decoder: any Decoder) throws {
            let box = try decoder.singleValueContainer()
            self = if (try? box.decode(Bool.self)) != nil { .written } else { .choice(try box.decode(Int.self)) }
        }
    }

    public var id: Int
    public var kind: Kind
    public var status: Status
    public var caption: String?
    public var background: String?
    public var media: String?
    public var poster: String?
    public var audio: String?
    public var durationMs: Int?
    private var createdRaw: String?
    private var expiresRaw: String?
    @Fallback<No> public var isSeen: Bool
    public var emoji: String?
    @Fallback<No> public var isForClients: Bool
    @Fallback<No> public var isHidden: Bool
    @Fallback<No> public var canManage: Bool
    @Fallback<No> public var canSeeViewers: Bool
    @Fallback<No> public var mentionsMe: Bool
    @PhpMap public var answers: [String: Given]
    @Fallback<NoExtras> public var extras: StoryExtras
    @Fallback<Zero> public var views: Int
    @Fallback<Zero> public var replies: Int
    @Fallback<Zero> public var unread: Int
    enum CodingKeys: String, CodingKey {
        case id, kind, status, caption, background, media, poster, audio, emoji, answers, extras, views, replies, unread
        case durationMs = "duration_ms", createdRaw = "created_at", expiresRaw = "expires_at", isSeen = "seen", isForClients = "clients", isHidden = "hidden"
        case canManage = "can_manage", canSeeViewers = "can_see_viewers", mentionsMe = "mentions_me"
    }

    public var created: Date? { ErbilTime.moment(createdRaw) }
    public var expires: Date? { ErbilTime.moment(expiresRaw) }
    public var words: StoryWords? { StoryWords(background) }

    /// The two colours behind a story of words.
    public var back: [String] {
        let pair = words.map { StoryWords.backs[$0.back] } ?? background.flatMap { $0.hasPrefix("#") && $0.contains(",") ? $0 : nil } ?? StoryWords.backs[0]
        return pair.split(separator: ",").map { $0.trimmingCharacters(in: .whitespaces) }
    }
}

public enum NoExtras: FallbackSource { public static var value: StoryExtras { StoryExtras() } }

/// What lies on top of a story.
public struct StoryExtras: Decodable, Sendable {
    /// Places are in percent of the frame, the size in quarters of one percent of its width, the turn in degrees.
    public struct Sticker: Decodable, Sendable {
        public var type: String
        @Fallback<Blank> public var text: String
        public var id: String?
        public var user: Int?
        public var x: Double
        public var y: Double
        public var size: Double
        public var turn: Double?
        @Fallback<Empty<String>> public var options: [String]
        public var move: String?
        public var look: Int?
        public var temp: Int?
        public var icon: String?
        public var until: String?
        public var url: String?
        public var lat: Double?
        public var lng: Double?
        enum CodingKeys: CodingKey { case type, text, id, user, x, y, size, turn, options, move, look, temp, icon, until, url, lat, lng }
    }

    /// Points on a field of 1000 by 1778: x, y, x, y and so on.
    public struct Line: Decodable, Sendable {
        public var color: String
        public var width: Double
        public var points: [Double]
        public init(color: String, width: Double, points: [Double]) { (self.color, self.width, self.points) = (color, width, points) }
    }

    public struct Tag: Decodable, Sendable, Equatable { public var user: Int; public var text: String }
    public struct Source: Decodable, Sendable { public var id: Int?; public var name: String }
    public struct Song: Decodable, Sendable, Equatable {
        public var id: Int
        @Fallback<Blank> public var title: String
        @Fallback<Blank> public var artist: String
        public var license: String?
        public var page: String?
        /// The server keeps a picture of the song.
        public var cover: Bool?
        public var picture: String? { cover == true ? "stories/music/\(id)/cover" : nil }
        enum CodingKeys: CodingKey { case id, title, artist, license, page, cover }
        public static func == (left: Song, right: Song) -> Bool { left.id == right.id }
    }

    @Fallback<Empty<Sticker>> public var stickers: [Sticker]
    @Fallback<Empty<Line>> public var lines: [Line]
    @Fallback<Empty<Tag>> public var tags: [Tag]
    public var from: Source?
    public var song: Song?
    enum CodingKeys: CodingKey { case stickers, lines, tags, from, song }
    public init() {}
}

/// How the words on a story look and where they stand, kept as 20 characters: T, font, fill, align, colour, x, y, size, turn, back.
public struct StoryWords: Sendable, Equatable {
    public var font = 0, fill = 0, align = 0, color = "#ffffff", x = 50, y = 50, size = 28, turn = 0, back = 0
    public static let fonts = ["Classic", "Strong", "Modern", "Typewriter", "Elegant", "Neon"]
    public static let inks = ["#ffffff", "#000000", "#3897f0", "#70c050", "#fdcb5c", "#fd8d32", "#ed4956", "#d10869", "#a307ba", "#ffc6d0", "#8a5a3c", "#7d7d7d"]
    public static let backs = [
        "#7c3aed,#db2777", "#0ea5e9,#4f46e5", "#059669,#0f766e", "#ea580c,#e11d48", "#ca8a04,#9a3412", "#334155,#0f172a", "#be185d,#4c1d95", "#111827,#111827"
    ]

    public init() {}

    public init?(_ text: String?) {
        guard let text, text.utf8.count == 20, text.hasPrefix("T") else { return nil }
        let letters = Array(text)
        func number(_ from: Int, _ count: Int) -> Int? { letters[from ..< from + count].allSatisfy(\.isNumber) ? Int(String(letters[from ..< from + count])) : nil }
        let ink = String(letters[4 ..< 10])
        guard ink.allSatisfy(\.isHexDigit), let font = number(1, 1), let fill = number(2, 1), let align = number(3, 1), let x = number(10, 2), let y = number(12, 2),
            let size = number(14, 2), let turn = number(16, 3), let back = number(19, 1)
        else { return nil }
        (self.font, self.fill, self.align, color) = (min(font, Self.fonts.count - 1), fill, min(align, 2), "#\(ink)")
        (self.x, self.y, self.size, self.turn, self.back) = (x, y, size, turn, min(back, Self.backs.count - 1))
    }

    public var packed: String {
        func pad(_ value: Int, _ length: Int) -> String { String(repeating: "0", count: max(0, length - "\(value)".count)) + "\(value)" }
        return
            "T\(font)\(fill)\(align)\(color.dropFirst())\(pad(min(99, max(0, x)), 2))\(pad(min(99, max(0, y)), 2))\(pad(min(99, max(10, size)), 2))\(pad((turn % 360 + 360) % 360, 3))\(back)"
    }
}

/// What somebody writes below a story.
public enum StoryReply {
    public static let most = 1000
    public static func isWorthSending(_ words: String) -> Bool { !words.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }

    /// Whether the only thing that happened is one new line: the send key. Pasted lines stay words.
    public static func isSendKey(_ before: String, _ now: String) -> Bool {
        guard now.count == before.count + 1 else { return false }
        let same = zip(before, now).prefix { $0 == $1 }.count, rest = now.dropFirst(same)
        return rest.first?.isNewline == true && rest.dropFirst() == before.dropFirst(same)
    }
}

/// Who watched one of your stories, and what they wrote.
public struct StoryActivity: Decodable, Sendable {
    public struct Viewer: Decodable, Sendable, Identifiable {
        public var id: Int
        @Fallback<Blank> public var name: String
        public var avatar: String?
        private var time: String?
        public var emoji: String?
        enum CodingKeys: String, CodingKey { case id, name, avatar, time = "at", emoji }
        public var at: Date? { ErbilTime.moment(time) }
    }

    public struct Reply: Decodable, Sendable, Identifiable {
        public var id: Int
        public var person: Int
        @Fallback<Blank> public var name: String
        public var avatar: String?
        @Fallback<Blank> public var body: String
        private var time: String?
        enum CodingKeys: String, CodingKey { case id = "key", person = "id", name, avatar, body, time = "at" }
        public var at: Date? { ErbilTime.moment(time) }
    }

    public struct Answer: Decodable, Sendable, Identifiable {
        public var id: Int
        public var person: Int
        @Fallback<Blank> public var name: String
        public var avatar: String?
        @Fallback<Blank> public var sticker: String
        public var choice: Int?
        public var body: String?
        enum CodingKeys: String, CodingKey { case id = "key", person = "id", name, avatar, sticker, choice, body }
    }

    @Fallback<Empty<Viewer>> public var viewers: [Viewer]
    @Fallback<Empty<Reply>> public var replies: [Reply]
    @Fallback<Empty<Answer>> public var answers: [Answer]
}

/// `GET /workspace/stories/archive`: your own stories of the last week.
public struct StoryArchive: Decodable, Sendable {
    public var feed: StoryFeed
    @Fallback<Empty<Story>> public var stories: [Story]
    @Fallback<No> public var more: Bool
}

private struct Feed: Decodable, Sendable { var stories: StoryFeed? }

public extension Workspace {
    func stories() async throws -> StoryFeed? {
        let answer: Feed = try await http.get("workspace/stories")
        return answer.stories
    }

    /// `again` is the rest of the same viewing, after the app was in the background.
    func watched(_ story: Int, milliseconds: Int, finished: Bool, again: Bool) async throws {
        try await http.post("workspace/stories/\(story)/view", ["watched_ms": .int(milliseconds), "finished": .bool(finished), "again": .bool(again)])
    }

    /// Nil takes the reaction back.
    func react(to story: Int, _ emoji: String?) async throws { try await http.post("workspace/stories/\(story)/react", ["emoji": emoji.map(JSON.string) ?? .null]) }
    func reply(to story: Int, _ words: String) async throws {
        try await http.post("workspace/stories/\(story)/reply", ["body": .string(words.trimmingCharacters(in: .whitespacesAndNewlines))])
    }
    func vote(on story: Int, sticker: String, _ choice: Int) async throws {
        try await http.post("workspace/stories/\(story)/answer", ["sticker": .string(sticker), "choice": .int(choice)])
    }
    func answer(_ story: Int, sticker: String, _ words: String) async throws {
        try await http.post("workspace/stories/\(story)/answer", ["sticker": .string(sticker), "body": .string(words.trimmingCharacters(in: .whitespacesAndNewlines))])
    }

    func activity(of story: Int) async throws -> StoryActivity { try await http.get("workspace/stories/\(story)/seen") }
    func deleteStory(_ story: Int) async throws { try await http.post("workspace/stories/\(story)/delete") }
    /// A story that mentions you, copied to your own.
    func shareStory(_ story: Int) async throws { try await http.post("workspace/stories/\(story)/share") }
    func repostStory(_ story: Int) async throws { try await http.post("workspace/stories/\(story)/repost") }
    func storyArchive(before: Int? = nil) async throws -> StoryArchive { try await http.get("workspace/stories/archive", query: ["before": before.map(String.init)]) }
}
