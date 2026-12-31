import Foundation

/// Somebody is writing, recording or sending something in a chat, right now.
public struct ChatDoing: Sendable, Equatable {
    public enum What: String, Sendable { case typing, recording, photo, video, file, voice }
    public var chat: String
    public var person: Int
    public var what: What
    public init(chat: String, person: Int, what: What) { (self.chat, self.person, self.what) = (chat, person, what) }

    /// The server forgets it after twelve seconds, so it is said again before that.
    public static let renewal: Duration = .seconds(6)

    /// Those who do the same thing in one chat, as "Sara and Karo are typing".
    public struct Group: Identifiable, Sendable, Equatable {
        public var what: What
        public var people: [ChatPerson]
        public var id: What { what }
        public var words: String {
            func first(_ one: ChatPerson) -> String { one.name.split(separator: " ").first.map(String.init) ?? one.name }
            let who = switch people.count { case 1: "\(first(people[0])) is"; case 2: "\(first(people[0])) and \(first(people[1])) are"; default: "\(people.count) people are" }
            return "\(who) \(what.words)"
        }
    }

    /// Everybody who does something in this chat, each kind once, in the order in which the server names them.
    public static func groups(_ all: [ChatDoing], in chat: Chat) -> [Group] {
        all.reduce(into: []) { groups, one in
            guard one.chat == chat.id, let person = chat.person(one.person) else { return }
            if let place = groups.firstIndex(where: { $0.what == one.what }) { groups[place].people.append(person) } else { groups.append(Group(what: one.what, people: [person])) }
        }
    }
}

extension ChatDoing.What {
    var words: String {
        switch self {
        case .typing: "typing"
        case .recording: "recording"
        case .photo: "sending a photo"
        case .video: "sending a video"
        case .file: "sending a file"
        case .voice: "sending a voice message"
        }
    }
}

extension ChatMedia.Kind {
    /// What the others see while one of these is on its way.
    public var doing: ChatDoing.What {
        switch self {
        case .photo: .photo
        case .video: .video
        case .voice: .voice
        default: .file
        }
    }
}

extension Workspace {
    public func chatDoings() async throws -> [ChatDoing] {
        struct Raw: Decodable { struct One: Decodable { var chat: String; var person: Int; var what: String }; var doing: [One] }
        let raw: Raw = try await http.get("workspace/chats/doing")
        // A later server may know more than this app.
        return raw.doing.compactMap { one in ChatDoing.What(rawValue: one.what).map { ChatDoing(chat: one.chat, person: one.person, what: $0) } }
    }
    public func say(_ what: ChatDoing.What?, in chat: String) async throws {
        try await http.post("workspace/chats/\(chat)/doing", ["what": what.map { JSON.string($0.rawValue) } ?? .null])
    }
}
