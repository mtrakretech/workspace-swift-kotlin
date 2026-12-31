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

    /// One short line for all of them, as "Sara is typing…". Nothing when nobody here does anything.
    public static func words(_ all: [ChatDoing], in chat: Chat) -> String? {
        let here = all.compactMap { one in one.chat == chat.id ? chat.person(one.person).map { (name: $0.name.split(separator: " ").first.map(String.init) ?? $0.name, what: one.what) } : nil }
        guard let first = here.first else { return nil }
        let same = here.filter { $0.what == first.what }
        let who = switch same.count { case 1: "\(first.name) is"; case 2: "\(first.name) and \(same[1].name) are"; default: "\(same.count) people are" }
        return "\(who) \(first.what.words)…"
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
