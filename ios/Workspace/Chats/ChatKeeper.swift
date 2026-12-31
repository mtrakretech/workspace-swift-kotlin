import AVFoundation
import Network
import Observation
import SwiftUI
import WorkspaceCore

/// The files of chats that stay on this phone: one folder for each person, which no backup reads. It brings what is likely
/// to be opened, and takes away what was opened longest ago when there is too much.
@Observable
final class ChatKeeper {
    static let shared = ChatKeeper()

    /// A file on its way to this phone.
    @Observable final class Arrival { fileprivate(set) var percent = 0 }
    private struct Weak { weak var load: ChatLoad? }

    /// The names of the files that are here. Rows look at this and not at the shelf, which changes with every opening.
    private(set) var here: Set<String> = []
    private(set) var coming: [String: Arrival] = [:]
    private(set) var shelf = ChatShelf()
    /// So much an administrator lets this phone keep, in GB.
    private(set) var limit = ChatLimits().phone
    private(set) var keep = ChatShelf.Keep(rawValue: UserDefaults.standard.string(forKey: keepKey) ?? "") ?? .always

    /// The desk knows in which chat a file is, and shows those from the server again that are gone.
    @ObservationIgnored var chat: (ChatMedia) -> String? = { _ in nil }
    @ObservationIgnored var left: (Set<String>) -> Void = { _ in }
    /// What is heard, seen or read now. It stays.
    @ObservationIgnored var heard: String?
    @ObservationIgnored var watched: String?

    @ObservationIgnored private var folder: URL?
    @ObservationIgnored private var orders: [String: ChatMedia] = [:]
    @ObservationIgnored private var loads: [String: ChatLoad] = [:]
    /// Also those that only a film holds on to: two that write into one file would spoil it.
    @ObservationIgnored private var known: [String: Weak] = [:]
    @ObservationIgnored private var queue: [ChatMedia] = []
    @ObservationIgnored private var fresh: [String] = []
    @ObservationIgnored private var waiters: [String: [CheckedContinuation<URL, any Error>]] = [:]
    @ObservationIgnored private var saving: Task<Void, Never>?
    @ObservationIgnored private var watch: NWPathMonitor?

    private static let keepKey = "chat-keep"
    private static let all = URL.applicationSupportDirectory.appending(path: "chat-files", directoryHint: .isDirectory)
    static func folder(of person: Int) -> URL { all.appending(path: "\(person)", directoryHint: .isDirectory) }
    private var index: URL? { folder?.appending(path: "index.json") }
    private var parts: URL? { folder?.appending(path: "in", directoryHint: .isDirectory) }

    // MARK: Whose files

    func enter(_ person: Int) {
        let folder = Self.folder(of: person)
        guard self.folder != folder else { return }
        self.folder = folder
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        var place = Self.all, values = URLResourceValues()
        values.isExcludedFromBackup = true
        try? place.setResourceValues(values)
        shelf = index.flatMap { try? Data(contentsOf: $0) }.flatMap { try? JSONDecoder().decode(ChatShelf.self, from: $0) } ?? ChatShelf()
        here = Set(shelf.files.keys)
        let watch = NWPathMonitor()
        watch.start(queue: .main)
        self.watch = watch
        Task {
            try? await Task.sleep(for: .seconds(8))
            guard self.folder == folder else { return }
            tidy()
            makeRoom()
        }
    }

    /// At sign out nothing of it stays.
    func forget() {
        for one in loads.values { one.rest() }
        watch?.cancel()
        saving?.cancel()
        let open = waiters.values.flatMap(\.self)
        (folder, watch, loads, known, orders, queue, fresh, waiters, heard, watched) = (nil, nil, [:], [:], [:], [], [], [:], nil, nil)
        (here, coming, shelf, keep, limit) = ([], [:], ChatShelf(), .always, ChatLimits().phone)
        for one in open { one.resume(throwing: CancellationError()) }
        UserDefaults.standard.removeObject(forKey: Self.keepKey)
        try? FileManager.default.removeItem(at: Self.all)
    }

    #if DEBUG
    func pretend(_ shelf: ChatShelf, coming: [String: Int]) {
        (self.shelf, here) = (shelf, Set(shelf.files.keys))
        self.coming = coming.mapValues { let one = Arrival(); one.percent = $0; return one }
    }
    #endif

    // MARK: What is here

    func isHere(_ media: ChatMedia) -> Bool { here.contains(media.key) || media.address.hasPrefix("file:") }

    /// The file on this phone.
    func place(_ media: ChatMedia) -> URL? {
        let mine = URL(string: media.address).flatMap { $0.isFileURL ? $0 : nil }, kept = shelf.files[media.key].flatMap { folder?.appending(path: $0.path) }
        return [mine, kept].compactMap(\.self).first { FileManager.default.fileExists(atPath: $0.path(percentEncoded: false)) }
    }
    /// It was looked at, so others go first.
    func opened(_ media: ChatMedia) {
        guard here.contains(media.key) else { return }
        shelf.open(media.key)
        saving?.cancel()
        saving = Task { try? await Task.sleep(for: .seconds(1)); if !Task.isCancelled { save() } }
    }
    private func save() {
        guard let index, let data = try? JSONEncoder().encode(shelf) else { return }
        try? data.write(to: index, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
    }

    private static func safe(_ name: String) -> String { name.filter { $0.isASCII && ($0.isLetter || $0.isNumber || $0 == "-" || $0 == "_") }.ifEmpty("file") }
    /// The name comes from others, so nothing in it may lead to another folder. The phone knows by its end what it is.
    private static func name(_ media: ChatMedia) -> String {
        let name = URL(filePath: media.name).lastPathComponent, end = switch media.kind { case .photo: "jpg"; case .video: "mp4"; case .voice, .music: "m4a"; case .file: "" }
        let base = name.isEmpty || name == "/" || name == ".." ? media.kind.rawValue : String(name.suffix(120))
        return (base as NSString).pathExtension.isEmpty && !end.isEmpty ? base + "." + end : base
    }

    // MARK: One's own files

    /// A file that is about to be sent goes straight in. It has to be there when the app is opened again, and nobody loads it a second time.
    func take(_ media: ChatMedia, of chat: String) -> ChatMedia {
        guard let folder, media.source == nil, let file = URL(string: media.address), file.isFileURL, !file.path().hasPrefix(folder.path()) else { return media }
        let room = Self.safe(media.id), to = folder.appending(path: room, directoryHint: .isDirectory), path = room + "/" + Self.name(media)
        try? FileManager.default.createDirectory(at: to, withIntermediateDirectories: true)
        guard (try? FileManager.default.moveItem(at: file, to: folder.appending(path: path))) != nil else { return media }
        var media = media
        media.address = folder.appending(path: path).absoluteString
        if let preview = media.preview.flatMap(URL.init(string:)), preview.isFileURL {
            let still = to.appending(path: "preview.jpg")
            if (try? FileManager.default.moveItem(at: preview, to: still)) != nil { media.preview = still.absoluteString }
        }
        shelf.add(ChatShelf.File(id: media.id, path: path, chat: chat, kind: media.kind, bytes: media.bytes, opened: .now))
        here.insert(media.id)
        save()
        return media
    }
    /// The server has them now, under names of its own.
    func rename(_ mine: [ChatMedia], to there: [ChatMedia]) {
        guard mine.count == there.count else { return }
        for (one, new) in zip(mine, there) where one.source == nil && here.contains(one.id) { shelf.rename(one.id, to: new.key); here.remove(one.id); here.insert(new.key) }
        save()
    }

    // MARK: Bringing files

    /// The file on this phone, after it has come.
    func bring(_ media: ChatMedia) async throws -> URL {
        if let file = place(media) { opened(media); return file }
        try start(media, isAsked: true)
        return try await withCheckedThrowingContinuation { waiters[media.key, default: []].append($0) }
    }
    /// Somebody tapped on it, or wants it no more. What came already stays for the next time.
    func press(_ media: ChatMedia) throws { if coming[media.key] != nil { cancel(media) } else { try start(media, isAsked: true) } }
    func cancel(_ media: ChatMedia) {
        let key = media.key
        loads.removeValue(forKey: key)?.rest()
        coming[key] = nil
        for one in waiters.removeValue(forKey: key) ?? [] { one.resume(throwing: CancellationError()) }
        next()
    }

    /// What may be opened soon, as far as the connection allows. What was taken away here does not come back by itself.
    func wish(_ all: [ChatMedia]) {
        guard folder != nil else { return }
        let net = net
        for one in all where net.brings(one) && !isHere(one) && coming[one.key] == nil && !shelf.isGone(one.key) && !queue.contains(where: { $0.key == one.key }) { queue.append(one) }
        next()
    }
    private func next() {
        while coming.count < 2, !queue.isEmpty {
            let one = queue.removeFirst()
            if net.brings(one), !isHere(one) { try? start(one, isAsked: false) }
        }
    }

    private var net: ChatNet {
        guard let path = watch?.currentPath, !path.isConstrained, !ProcessInfo.processInfo.isLowPowerModeEnabled else { return .saving }
        return (path.usesInterfaceType(.wifi) || path.usesInterfaceType(.wiredEthernet)) && !path.isExpensive ? .wifi : .mobile
    }

    private func start(_ media: ChatMedia, isAsked: Bool) throws {
        guard media.waiting == nil else { throw Trouble("This file is still on its way.") }
        let key = media.key
        guard coming[key] == nil else { return }
        // Small ones always open, also on a full phone. They leave it again soon.
        guard shelf.hasRoom(media.bytes, free: Self.free, busy: busy) || isAsked && media.bytes <= ChatLimits.big else { throw Trouble("There is not enough space on this phone.") }
        guard let load = load(media) else { throw Trouble(ChatLoad.unavailable) }
        makeRoom(for: media.bytes)
        queue.removeAll { $0.key == key }
        (loads[key], coming[key]) = (load, Arrival())
        load.begin()
    }

    private func load(_ media: ChatMedia) -> ChatLoad? {
        let key = media.key
        if let load = known[key]?.load { return load }
        guard let parts, let url = URL(string: media.online, relativeTo: AppModel.site)?.absoluteURL, url.scheme == "https" else { return nil }
        var request = URLRequest(url: url)
        request.setValue(Browser.userAgent, forHTTPHeaderField: "User-Agent")
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        // Only our own site is told anything. It speaks HTTP/3, which slows down less on a weak line; without it the phone takes the older way by itself.
        if url.host() == AppModel.site.host() { request.setValue(WorkspaceHTTP.chatMark.value, forHTTPHeaderField: WorkspaceHTTP.chatMark.name); request.assumesHTTP3Capable = true }
        let load = ChatLoad(request, to: parts.appending(path: Self.safe(key)), name: Self.name(media)) { news in
            DispatchQueue.main.async { MainActor.assumeIsolated { ChatKeeper.shared.hear(news, of: key) } }
        }
        (known[key], orders[key]) = (Weak(load: load), media)
        return load
    }

    /// A film that plays while it loads, and what has to be held until it is closed. Nothing when there is no room for it here.
    func film(_ media: ChatMedia) -> (film: AVURLAsset, hold: ChatLoad)? {
        guard shelf.hasRoom(media.bytes, free: Self.free, busy: busy), let load = load(media) else { return nil }
        makeRoom(for: media.bytes)
        // Where data costs nothing, all of it comes.
        if coming[media.key] == nil, net.brings(media) { try? start(media, isAsked: true) }
        return (load.film(), load)
    }

    private func hear(_ news: ChatLoad.News, of key: String) {
        guard let folder, let parts, let media = orders[key] else { return }
        switch news {
        case .percent(let percent): coming[key]?.percent = percent
        case .whole(let bytes):
            let room = Self.safe(key), path = room + "/" + Self.name(media), to = folder.appending(path: path)
            try? FileManager.default.createDirectory(at: folder.appending(path: room), withIntermediateDirectories: true)
            try? FileManager.default.removeItem(at: to)
            let isMoved = (try? FileManager.default.moveItem(at: parts.appending(path: room), to: to)) != nil
            (orders[key], known[key], loads[key], coming[key]) = (nil, nil, nil, nil)
            if isMoved {
                shelf.add(ChatShelf.File(id: key, path: path, chat: chat(media) ?? "", kind: media.kind, bytes: bytes, opened: .now))
                here.insert(key)
                fresh = fresh.suffix(3) + [key]
                save()
            }
            for one in waiters.removeValue(forKey: key) ?? [] { if isMoved { one.resume(returning: to) } else { one.resume(throwing: Trouble(ChatLoad.unavailable)) } }
            makeRoom()
            next()
        case .failed(let words):
            (loads[key], coming[key]) = (nil, nil)
            for one in waiters.removeValue(forKey: key) ?? [] { one.resume(throwing: Trouble(words)) }
            next()
        }
    }

    // MARK: Taking files away

    private var busy: Set<String> { ChatSender.shared.held.union(fresh).union([heard, watched].compactMap(\.self)) }
    static var free: Int { Int((try? URL.applicationSupportDirectory.resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey]))?.volumeAvailableCapacityForImportantUsage ?? .max >> 8) }

    private func makeRoom(for bytes: Int = 0) {
        guard folder != nil else { return }
        remove(shelf.leaving(limit: limit << 30, free: Self.free, room: bytes, days: keep.days, busy: busy))
    }
    func remove(_ ids: [String]) {
        let gone = ids.filter { shelf.files[$0] != nil }
        guard !gone.isEmpty else { return }
        for one in gone {
            if let room = shelf.files[one]?.path.split(separator: "/").first, let folder { try? FileManager.default.removeItem(at: folder.appending(path: String(room))) }
        }
        shelf.remove(gone)
        here.subtract(gone)
        save()
        left(Set(gone))
    }
    /// Takes away the files of one chat, or of all. What is being sent or played stays.
    func clear(_ chat: String?) {
        let busy = ChatSender.shared.held.union([heard, watched].compactMap(\.self))
        remove(shelf.files.values.filter { (chat == nil || $0.chat == chat) && !busy.contains($0.id) }.map(\.id))
        if chat == nil { tidy(olderThan: 0) }
    }
    func set(limit: Int) {
        guard limit != self.limit else { return }
        self.limit = limit
        makeRoom()
    }
    func set(keep: ChatShelf.Keep) {
        self.keep = keep
        UserDefaults.standard.set(keep.rawValue, forKey: Self.keepKey)
        makeRoom()
    }

    /// Files that were begun and never finished, and folders that nothing knows of.
    private func tidy(olderThan days: Double = 2) {
        guard let folder, let parts else { return }
        let store = FileManager.default, alive = Set(known.filter { $0.value.load != nil }.keys.map(Self.safe))
        for one in (try? store.contentsOfDirectory(at: parts, includingPropertiesForKeys: [.contentModificationDateKey])) ?? [] where !alive.contains(one.deletingPathExtension().lastPathComponent) {
            let day = (try? one.resourceValues(forKeys: [.contentModificationDateKey]))?.contentModificationDate ?? .distantPast
            if Date.now.timeIntervalSince(day) >= days * 86400 { try? store.removeItem(at: one) }
        }
        let rooms = Set(shelf.files.values.compactMap { $0.path.split(separator: "/").first.map(String.init) } + ChatSender.shared.held.map(Self.safe) + ["in", "out", "index.json"])
        for one in (try? store.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil)) ?? [] where !rooms.contains(one.lastPathComponent) { try? store.removeItem(at: one) }
    }
}
