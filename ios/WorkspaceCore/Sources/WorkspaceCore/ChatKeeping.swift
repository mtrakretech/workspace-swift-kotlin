import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

/// What the server says about files in chats: how large one may be, in MB, and how many GB this person's phone may keep.
public struct ChatLimits: Codable, Sendable, Equatable {
    public var phone = 50
    /// The server takes parts in any order and shows a message before its file is there.
    public var isNew = false
    private var most = [ChatMedia.Kind.photo.rawValue: 30, ChatMedia.Kind.video.rawValue: 300, ChatMedia.Kind.voice.rawValue: 20, ChatMedia.Kind.music.rawValue: 50, ChatMedia.Kind.file.rawValue: 100]
    /// Larger files are seen at once, while they are still on their way.
    public static let big = 20 << 20
    public init() {}

    struct Wire: Decodable { var limits: [String: Int], phone: Int }
    init(_ wire: Wire) {
        most.merge(wire.limits) { $1 }
        (phone, isNew) = (max(1, wire.phone), true)
    }

    public func megabytes(_ kind: ChatMedia.Kind) -> Int { most[kind.rawValue] ?? 0 }
    /// Why this file cannot be sent, when it cannot.
    public func problem(_ media: ChatMedia) -> String? { media.bytes > megabytes(media.kind) << 20 ? "The file is larger than \(megabytes(media.kind)) MB." : nil }
    public func waits(_ media: ChatMedia) -> Bool { isNew && media.source == nil && media.bytes > Self.big }

    /// What an administrator may write for a phone.
    public static func gigabytes(_ words: String) -> Int? { Int(words.trimmingCharacters(in: .whitespaces)).flatMap { (1 ... 1000).contains($0) ? $0 : nil } }
}

extension ChatMessage {
    /// A message that is seen before its file is there has only this one. So the big files of an album go by themselves, and the words stay with the first message.
    public func apart(_ limits: ChatLimits) -> [ChatMessage] {
        let big = media.filter(limits.waits), small = media.filter { !limits.waits($0) }
        guard media.count > 1, !big.isEmpty else { return [self] }
        return ((small.isEmpty ? [] : [small]) + big.map { [$0] }).enumerated().map { place, media in
            var one = place == 0 ? self : ChatMessage(from: from, at: at)
            one.media = media
            return one
        }
    }
    /// Its file is still on its way to the server.
    public var isWaiting: Bool { media.contains { $0.waiting != nil } }
}
extension ChatMedia {
    /// It came to the server and nothing could be made of it.
    public var isBroken: Bool { (waiting ?? 0) < 0 }
    /// The name under which it is kept on this phone.
    public var key: String { source ?? id }
    /// Its address on the server, also while the file of this phone is shown.
    public var online: String { there?.first.flatMap(\.self) ?? address }
}

extension ChatMessage {
    /// Its files after the folder of the app got another place.
    public func moved(to folder: URL) -> ChatMessage {
        var one = self
        for place in one.media.indices { (one.media[place].address, one.media[place].preview) = (ChatShelf.moved(media[place].address, to: folder), media[place].preview.map { ChatShelf.moved($0, to: folder) }) }
        return one
    }
}
extension ChatTalk {
    /// These files left the phone. From now on they are shown from the server. False when none of them is here.
    @discardableResult
    public mutating func letGo(_ files: Set<String>) -> Bool {
        var isMoved = false
        for one in messages.indices {
            for place in messages[one].media.indices where messages[one].media[place].there != nil && files.contains(messages[one].media[place].key) {
                messages[one].media[place].goOnline()
                isMoved = true
            }
        }
        return isMoved
    }
}
extension ChatMedia {
    mutating func goOnline() {
        guard let there, let address = there.first ?? nil else { return }
        (self.address, preview, self.there) = (address, there.last ?? nil, nil)
    }
}

/// A file in parts of 6 MB.
public enum ChatPieces {
    public static func range(_ piece: Int, size: Int) -> Range<Int> { let start = piece * Workspace.chatPart; return start ..< max(start, min(size, start + Workspace.chatPart)) }
    public static func missing(size: Int, have: [Int]) -> [Int] {
        let have = Set(have)
        return (0 ..< (size + Workspace.chatPart - 1) / Workspace.chatPart).filter { !have.contains($0) }
    }
    /// 100 only when all of it is there.
    public static func percent(_ done: Int, of size: Int) -> Int { size > 0 ? min(100, max(0, done * 100 / size)) : 0 }
}

/// Which bytes of a file are on this phone already.
public struct ChatRanges: Codable, Sendable, Equatable {
    /// In order, and never touching each other.
    private var all: [Range<Int>] = []
    public init() {}
    public var bytes: Int { all.reduce(0) { $0 + $1.count } }

    public mutating func insert(_ new: Range<Int>) {
        guard !new.isEmpty else { return }
        let near = all.filter { $0.lowerBound <= new.upperBound && $0.upperBound >= new.lowerBound }
        let whole = near.reduce(new) { min($0.lowerBound, $1.lowerBound) ..< max($0.upperBound, $1.upperBound) }
        all = (all.filter { !near.contains($0) } + [whole]).sorted { $0.lowerBound < $1.lowerBound }
    }
    /// How far it goes on from here without a gap.
    public func end(from place: Int) -> Int { all.first { $0.contains(place) }?.upperBound ?? place }
    /// The next bytes that are missing.
    public func gap(from place: Int, size: Int) -> Range<Int>? {
        let start = end(from: place)
        guard start < size else { return nil }
        return start ..< min(size, all.first { $0.lowerBound > start }?.lowerBound ?? size)
    }
    public func isWhole(_ size: Int) -> Bool { size > 0 && gap(from: 0, size: size) == nil }
}

/// The files of chats on this phone, and which of them have to go.
public struct ChatShelf: Codable, Sendable, Equatable {
    public struct File: Codable, Sendable, Equatable, Identifiable {
        /// The file's name on the server, or the one of this phone while it is on its way there.
        public var id: String
        /// Inside the folder of this person.
        public var path: String
        public var chat: String
        public var kind: ChatMedia.Kind
        public var bytes: Int
        public var opened: Date
        public init(id: String, path: String, chat: String, kind: ChatMedia.Kind, bytes: Int, opened: Date) { (self.id, self.path, self.chat, self.kind, self.bytes, self.opened) = (id, path, chat, kind, bytes, opened) }
    }
    public enum Keep: String, Sendable, CaseIterable {
        case week = "1 week", month = "1 month", always = "Always"
        public var days: Int? { switch self { case .week: 7; case .month: 30; case .always: nil } }
    }
    public private(set) var files: [String: File] = [:]
    /// Taken away here. They come back when somebody opens them, and not by themselves.
    private var gone: [String] = []
    /// So much of the phone stays free always.
    public static let free = 5 << 30
    public init() {}

    public var bytes: Int { files.values.reduce(0) { $0 + $1.bytes } }
    /// Songs count as files.
    public var sizes: [ChatMedia.Kind: Int] { files.values.reduce(into: [:]) { $0[$1.kind == .music ? .file : $1.kind, default: 0] += $1.bytes } }
    /// The largest first.
    public var chats: [(chat: String, bytes: Int)] {
        files.values.reduce(into: [String: Int]()) { $0[$1.chat, default: 0] += $1.bytes }.map { (chat: $0.key, bytes: $0.value) }.sorted { ($0.bytes, $1.chat) > ($1.bytes, $0.chat) }
    }
    public func isGone(_ id: String) -> Bool { gone.contains(id) }

    public mutating func add(_ file: File) { files[file.id] = file; gone.removeAll { $0 == file.id } }
    public mutating func open(_ id: String, at now: Date = .now) { files[id]?.opened = now }
    public mutating func remove(_ ids: [String]) {
        for id in ids where files.removeValue(forKey: id) != nil { gone.append(id) }
        gone = gone.suffix(3000)
    }
    /// The server has it now, under a name of its own.
    public mutating func rename(_ id: String, to name: String) {
        guard id != name, var file = files.removeValue(forKey: id) else { return }
        file.id = name
        files[name] = file
    }

    /// What has to go, the one opened longest ago first. `room` is for a file that is about to come. `busy` ones are being sent or played.
    public func leaving(limit: Int, free: Int, room: Int = 0, days: Int? = nil, busy: Set<String>, now: Date = .now) -> [String] {
        var much = max(bytes + room - limit, Self.free + room - free)
        var leaving: [String] = []
        for one in files.values.sorted(by: { ($0.opened, $0.id) < ($1.opened, $1.id) }) where !busy.contains(one.id) {
            guard much > 0 || days.map({ now.timeIntervalSince(one.opened) > Double($0) * 86400 }) ?? false else { break }
            much -= one.bytes
            leaving.append(one.id)
        }
        return leaving
    }
    /// Whether a file can come when everything that may go is gone.
    public func hasRoom(_ size: Int, free: Int, busy: Set<String>) -> Bool { free + files.values.reduce(0) { $0 + (busy.contains($1.id) ? 0 : $1.bytes) } - size >= Self.free }

    /// The folder of an app has another place after every update. A file in it is found again by what comes after its name.
    public static func moved(_ address: String, to folder: URL) -> String {
        let mark = "/chat-files/" + folder.lastPathComponent + "/"
        guard address.hasPrefix("file:"), let place = address.range(of: mark), let rest = String(address[place.upperBound...]).removingPercentEncoding else { return address }
        return folder.appending(path: rest).absoluteString
    }
}

/// How this phone is connected, and what comes by itself then. Anything else waits for a tap.
public enum ChatNet: Sendable {
    case wifi, mobile
    /// Low Data or Low Power Mode.
    case saving
    public func brings(_ media: ChatMedia) -> Bool {
        guard media.waiting == nil else { return false }
        return switch media.kind {
        case .voice: true
        case .photo: self != .saving
        case .video, .music, .file: self == .wifi && media.bytes <= 200 << 20
        }
    }
}

/// A message whose files are on their way to the server. It is kept, so that a closed app loses nothing.
public struct ChatJob: Codable, Sendable, Equatable, Identifiable {
    public var chat: String
    public var message: ChatMessage
    /// The name of each file on its way, by the file.
    public private(set) var uploads: [String: String]
    /// The others see the message before the file is there.
    public var isBig: Bool
    /// They see it already.
    public var isShown = false
    /// It went wrong for good. Only the person can start it again.
    public var isStopped = false
    /// The names of its files, here and on the server. They must stay on this phone.
    public private(set) var held: Set<String>
    public var id: String { message.id }
    public init(chat: String, message: ChatMessage, isBig: Bool) {
        (self.chat, self.message, self.isBig) = (chat, message, isBig)
        let new = message.media.filter { $0.source == nil }.map(\.id)
        (uploads, held) = (Dictionary(uniqueKeysWithValues: new.map { ($0, ChatMessage.newId()) }), Set(new))
    }
    public mutating func hold(_ names: [String]) { held.formUnion(names) }
}

// MARK: What is asked

extension WorkspaceHTTP {
    /// Apps that know waiting messages and large files say so in every request about chats.
    public static let chatMark = (name: "X-Viola-Files", value: "2")
}

extension Workspace {
    /// One part as a request without its body, and the body for a file: iOS sends it also while the app is closed.
    public func chatPartRequest(_ upload: String, piece: Int, size: Int, _ data: Data) async throws -> (request: URLRequest, body: Data) {
        let form = Self.chatForm(upload, offset: piece * Self.chatPart, size: size, data)
        return (try await http.signed("workspace/chats/upload", type: "multipart/form-data; boundary=\(form.boundary)"), form.data)
    }
    static func chatForm(_ upload: String, offset: Int, size: Int, _ data: Data) -> FormBody {
        var form = FormBody()
        for (name, value) in [("upload", upload), ("offset", "\(offset)"), ("size", "\(size)")] { form.add(name, value) }
        form.add("file", file: data, named: "part", type: "application/octet-stream")
        return form
    }
    /// The parts that the server has already.
    public func chatParts(_ upload: String) async throws -> [Int] {
        struct Parts: Decodable { var parts: [Int] }
        let answer: Parts = try await http.get("workspace/chats/upload/\(upload)")
        return answer.parts
    }

    /// Shows the message to everybody while its file is still on its way.
    public func announce(_ message: ChatMessage, upload: String, poster: String?, in chat: String) async throws -> ChatMessage {
        let answer = try await http.post("workspace/chats/\(chat)/messages", message.body(waiting: upload, poster: poster))
        guard let sent = try? JSONDecoder().decode(ChatMessage.Answer.self, from: answer) else { throw WorkspaceError.unreadable }
        return sent.at(http.site)
    }
    /// All parts are there. While the server still works on it, the end comes with the next changes of the chat.
    @discardableResult
    public func ready(_ message: String, in chat: String) async throws -> (message: ChatMessage, isWorking: Bool) {
        struct Working: Decodable { var working: Bool? }
        let answer = try await http.post("workspace/chats/\(chat)/messages/\(message)/ready")
        guard let sent = try? JSONDecoder().decode(ChatMessage.Answer.self, from: answer) else { throw WorkspaceError.unreadable }
        return (sent.at(http.site), (try? JSONDecoder().decode(Working.self, from: answer))?.working ?? false)
    }

    /// How many GB each person's phone may keep.
    public func chatStorage() async throws -> [Int: Int] {
        struct Row: Decodable { var id: Int, gb: Int }
        struct Rows: Decodable { var people: [Row] }
        let answer: Rows = try await http.get("workspace/chats/storage")
        return Dictionary(answer.people.map { ($0.id, $0.gb) }) { $1 }
    }
    public func setChatStorage(_ person: Int, to gigabytes: Int) async throws { try await http.put("workspace/chats/storage/\(person)", ["gb": .int(gigabytes)]) }
}

extension ChatMessage {
    func body(waiting upload: String, poster: String?) -> [String: JSON] {
        var body = body(uploads: media.first.map { [$0.id: upload] } ?? [:])
        guard let one = media.first, case .list(let all)? = body["media"], case .object(var file)? = all.first else { return body }
        (file["waiting"], file["size"]) = (.bool(true), .int(one.bytes))
        if let poster { file["poster"] = .string(poster) }
        if let width = one.width, let height = one.height { (file["width"], file["height"]) = (.int(width), .int(height)) }
        body["media"] = .list([.object(file)])
        return body
    }
}
