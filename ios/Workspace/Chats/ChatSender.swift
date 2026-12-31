import Observation
import SwiftUI
import WorkspaceCore

/// Messages with files on their way to the server. Each is written down first, so a closed app or a lost connection loses
/// nothing: it asks the server which parts are missing and goes on. While the app is away, iOS itself sends the parts.
@Observable
final class ChatSender {
    static let shared = ChatSender()
    /// How far the files are that others see already, by message.
    private(set) var percents: [String: Int] = [:]

    @ObservationIgnored weak var desk: ChatDesk?
    @ObservationIgnored private(set) var jobs: [ChatJob] = []
    @ObservationIgnored private var workspace: Workspace?
    @ObservationIgnored private var folder: URL?
    @ObservationIgnored private var works: [String: Task<Void, Never>] = [:]
    /// The parts that the server has, and those that iOS is sending with the bytes that went out, both by upload.
    @ObservationIgnored private var have: [String: Set<Int>] = [:]
    @ObservationIgnored private var flying: [String: [Int: Int]] = [:]
    @ObservationIgnored private var problems: [String: any Error] = [:]
    /// The one part that the open app sends itself.
    @ObservationIgnored private var direct: [String: Task<Void, any Error>] = [:]
    /// Those that wait for a part, and those that wait for a better connection.
    @ObservationIgnored private var idle: Set<String> = []
    @ObservationIgnored private var sleeping: [String: Task<Void, Never>] = [:]
    @ObservationIgnored private var bells: [CheckedContinuation<Void, Never>] = []
    /// Something came through since the last trouble.
    @ObservationIgnored private var moved: Set<String> = []
    @ObservationIgnored private var restored: Task<Void, Never>?
    @ObservationIgnored private var isAway = false
    @ObservationIgnored private var signs: [any NSObjectProtocol] = []
    @ObservationIgnored private var answer: (() -> Void)?

    private static let personKey = "chat-sender"
    static let name = (Bundle.main.bundleIdentifier ?? "viola") + ".chat-files"
    @ObservationIgnored private lazy var session: URLSession = {
        let settings = URLSessionConfiguration.background(withIdentifier: Self.name)
        (settings.sessionSendsLaunchEvents, settings.isDiscretionary, settings.httpMaximumConnectionsPerHost, settings.timeoutIntervalForResource) = (true, false, 2, 86400)
        // The session of the person goes with each request. An old answer must not put an older one back.
        (settings.httpShouldSetCookies, settings.httpCookieAcceptPolicy, settings.urlCache) = (false, .never, nil)
        return URLSession(configuration: settings, delegate: ChatPost(), delegateQueue: .main)
    }()

    // MARK: Whose messages

    func enter(_ person: Int, _ workspace: Workspace) {
        self.workspace = workspace
        let home = ChatKeeper.folder(of: person), folder = home.appending(path: "out", directoryHint: .isDirectory)
        isAway = UIApplication.shared.applicationState == .background
        guard self.folder != folder else { return }
        self.folder = folder
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        UserDefaults.standard.set(person, forKey: Self.personKey)
        jobs = ((try? Data(contentsOf: folder.appending(path: "jobs.json"))).flatMap { try? JSONDecoder().decode([ChatJob].self, from: $0) } ?? []).map { var one = $0; one.message = one.message.moved(to: home); return one }
        for one in jobs where one.isBig && !one.isStopped { percents[one.id] = 0 }
        if signs.isEmpty {
            signs = [(UIApplication.didEnterBackgroundNotification, true), (UIApplication.didBecomeActiveNotification, false)].map { name, isAway in
                NotificationCenter.default.addObserver(forName: name, object: nil, queue: .main) { _ in MainActor.assumeIsolated { ChatSender.shared.went(isAway) } }
            }
        }
        // Without a job iOS has nothing of ours either.
        restored = jobs.isEmpty ? nil : Task { await restore() }
    }
    private func restore() async {
        for task in await session.allTasks {
            guard let (upload, piece) = Self.part(task.taskDescription), jobs.contains(where: { $0.uploads.values.contains(upload) }) else { task.cancel(); continue }
            flying[upload, default: [:]][piece] = max(flying[upload]?[piece] ?? 0, Int(task.countOfBytesSent))
        }
    }

    func forget() {
        for one in Array(works.values) + Array(sleeping.values) { one.cancel() }
        for one in direct.values { one.cancel() }
        if folder != nil { session.getAllTasks { for one in $0 { one.cancel() } } }
        (jobs, percents, folder, workspace, works, have, flying, problems, direct, idle, sleeping, moved, restored) = ([], [:], nil, nil, [:], [:], [:], [:], [:], [], [:], [], nil)
        UserDefaults.standard.removeObject(forKey: Self.personKey)
        ring()
    }

    /// iOS sent something while the app was closed, and gives it some seconds to go on.
    func woken(_ answer: @escaping () -> Void) {
        self.answer = answer
        let person = UserDefaults.standard.integer(forKey: Self.personKey)
        if folder == nil, person != 0, Browser.hasSession(for: AppModel.site) {
            ChatKeeper.shared.enter(person)
            enter(person, Workspace(WorkspaceHTTP(site: AppModel.site, transport: AppModel.transport, userAgent: Browser.userAgent, store: SavedAnswers())))
        }
        _ = session
        for one in jobs where !one.isStopped { start(one.id) }
    }
    fileprivate func toldAll() {
        guard let answer else { return }
        self.answer = nil
        Task {
            // The next parts have to be with iOS before the app sleeps again.
            for _ in 0 ..< 80 where !works.keys.allSatisfy({ idle.contains($0) || sleeping[$0] != nil }) { try? await Task.sleep(for: .milliseconds(250)) }
            answer()
        }
    }

    // MARK: The jobs

    func job(_ id: String) -> ChatJob? { jobs.first { $0.id == id } }
    var held: Set<String> { jobs.reduce(into: []) { $0.formUnion($1.held) } }

    func add(_ job: ChatJob) {
        jobs.append(job)
        for upload in job.uploads.values { have[upload] = [] }
        if job.isBig { percents[job.id] = 0 }
        save()
    }
    private func edit(_ id: String, _ change: (inout ChatJob) -> Void) {
        guard let place = jobs.firstIndex(where: { $0.id == id }) else { return }
        change(&jobs[place])
        save()
    }
    private func save() {
        guard let folder, let data = try? JSONEncoder().encode(jobs) else { return }
        try? data.write(to: folder.appending(path: "jobs.json"), options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
    }

    /// It arrived, or nobody wants it any more.
    func drop(_ id: String) {
        guard let job = job(id) else { return }
        jobs.removeAll { $0.id == id }
        percents[id] = nil
        save()
        let uploads = Set(job.uploads.values)
        for one in uploads { direct[one]?.cancel(); (have[one], flying[one], problems[one]) = (nil, nil, nil) }
        works.removeValue(forKey: id)?.cancel()
        sleeping[id]?.cancel()
        Task {
            for task in await session.allTasks { if let (upload, _) = Self.part(task.taskDescription), uploads.contains(upload) { task.cancel() } }
            guard let folder else { return }
            for file in (try? FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil)) ?? [] where uploads.contains(where: file.lastPathComponent.hasPrefix) { try? FileManager.default.removeItem(at: file) }
        }
        ring()
    }

    /// Sends it, and comes back when the next message of the chat may go: this one arrived, others see it already, or it has to wait.
    func begin(_ id: String) async {
        guard let job = job(id) else { return }
        if job.isStopped {
            edit(id) { $0.isStopped = false }
            for upload in job.uploads.values { (have[upload], problems[upload]) = (nil, nil) }
            if job.isBig { percents[id] = 0 }
        }
        start(id)
        while works[id] != nil, let now = self.job(id), !(now.isBig && now.isShown), sleeping[id] == nil, !isAway { await bell() }
    }
    /// The connection is back.
    func wake() { for one in sleeping.values { one.cancel() } }

    private func went(_ isAway: Bool) {
        self.isAway = isAway
        // What the app was sending itself would stand still with it. iOS takes the parts also without a connection, and sends them later.
        if isAway { for one in direct.values { one.cancel() } }
        wake()
        ring()
    }

    private func start(_ id: String) {
        guard works[id] == nil, folder != nil else { return }
        let rest = RestTime("Send a file")
        works[id] = Task {
            await restored?.value
            await run(id)
            if !Task.isCancelled { works[id] = nil }
            rest.end()
            ring()
        }
    }

    private func run(_ id: String) async {
        var tries = 0, conflicts = 0
        while let job = job(id), !job.isStopped, !Task.isCancelled {
            do { return try await send(job) } catch {
                if error is CancellationError || Task.isCancelled { return }
                if moved.remove(id) != nil { tries = 0 }
                for upload in job.uploads.values {
                    problems[upload] = nil
                    // The server may have more or fewer parts than we think. Without a connection it cannot be asked.
                    if error as? WorkspaceError != .offline { have[upload] = nil }
                }
                switch error {
                case WorkspaceError.signedOut: desk?.app?.expired(); return
                case WorkspaceError.server(404, _) where self.job(id)?.isShown == true, WorkspaceError.server(410, _) where self.job(id)?.isShown == true:
                    // Somebody deleted it.
                    drop(id)
                    if let desk { Task { await desk.sync(job.chat) } }
                    return
                case WorkspaceError.server(409, _) where conflicts < 3: conflicts += 1
                case WorkspaceError.server(let status, _) where (400 ..< 500).contains(status) && ![408, 419, 425].contains(status): return stop(id, error)
                case WorkspaceError.invalid, WorkspaceError.notAllowed, is Trouble: return stop(id, error)
                default: break
                }
                tries += 1
                let pause = Duration.seconds(min(60, 1 << min(tries - 1, 6))), wait = Task { _ = try? await Task.sleep(for: pause) }
                sleeping[id] = wait
                ring()
                await wait.value
                sleeping[id] = nil
            }
        }
    }
    private func stop(_ id: String, _ error: any Error) {
        guard let job = job(id) else { return }
        edit(id) { $0.isStopped = true }
        percents[id] = nil
        desk?.failed(id, in: job.chat, error)
    }

    // MARK: One message

    private func send(_ job: ChatJob) async throws {
        guard let workspace else { throw CancellationError() }
        if job.isBig, !job.isShown { try await announce(job, workspace) }
        for one in job.message.media { if let upload = job.uploads[one.id] { try await sendParts(one, upload, job, workspace) } }
        let sent: ChatMessage
        if job.isBig {
            do { sent = try await workspace.ready(job.id, in: job.chat).message } catch WorkspaceError.invalid(let words, _) {
                // All of it is there, and nothing can be made of it. Sending it again would not help.
                drop(job.id)
                desk?.broken(words, in: job.chat)
                return
            }
        } else { sent = try await workspace.send(job.message, uploads: job.uploads, in: job.chat) }
        try await check(job, workspace)
        ChatKeeper.shared.rename(job.message.media, to: sent.media)
        desk?.arrived(sent, in: job.chat)
        drop(job.id)
    }
    /// It may have been deleted while the server took it.
    private func check(_ job: ChatJob, _ workspace: Workspace) async throws {
        guard self.job(job.id) == nil else { return }
        if folder != nil { _ = await Task { try? await workspace.delete([job.id], in: job.chat) }.value }
        throw CancellationError()
    }

    /// Lets everybody see it, with a small picture, before its file is there.
    private func announce(_ job: ChatJob, _ workspace: Workspace) async throws {
        guard let one = job.message.media.first, let upload = job.uploads[one.id] else { throw CancellationError() }
        var poster: String?
        if one.isSeen, let picture = await ChatFiles.poster(of: one) {
            let name = ChatMessage.newId()
            try await workspace.sendChatPart(name, offset: 0, size: picture.count, picture)
            poster = name
        }
        let sent = try await workspace.announce(job.message, upload: upload, poster: poster, in: job.chat)
        try await check(job, workspace)
        edit(job.id) { $0.isShown = true; $0.hold(sent.media.map(\.key)) }
        desk?.arrived(sent, in: job.chat)
        ring()
    }

    private func sendParts(_ media: ChatMedia, _ upload: String, _ job: ChatJob, _ workspace: Workspace) async throws {
        guard let file = URL(string: media.address), file.isFileURL, let size = try? file.resourceValues(forKeys: [.fileSizeKey]).fileSize, size > 0 else { throw Trouble("This file is not on this phone any more.") }
        if have[upload] == nil { have[upload] = Set(try await workspace.chatParts(upload)) }
        count(upload, size, job)
        while true {
            guard self.job(job.id) != nil, !Task.isCancelled else { throw CancellationError() }
            if let problem = problems.removeValue(forKey: upload) { throw problem }
            let missing = ChatPieces.missing(size: size, have: Array(have[upload] ?? [])), air = flying[upload] ?? [:], next = missing.filter { air[$0] == nil }
            if missing.isEmpty { return }
            if !job.isBig, !isAway, air.isEmpty, let piece = next.first {
                // A photo goes fastest when the app sends it itself.
                let range = ChatPieces.range(piece, size: size)
                let work = Task { try await workspace.sendChatPart(upload, offset: range.lowerBound, size: size, try await ChatFiles.part(of: file, at: range.lowerBound, range.count)) }
                direct[upload] = work
                defer { direct[upload] = nil }
                do {
                    try await work.value
                    have[upload]?.insert(piece)
                    moved.insert(job.id)
                } catch { if !work.isCancelled { throw error } }
                continue
            }
            let room = most - flying.values.reduce(0) { $0 + $1.count }
            if room > 0, !next.isEmpty {
                for piece in next.prefix(room) {
                    guard self.job(job.id) != nil else { throw CancellationError() }
                    try await hand(over: piece, of: file, upload, size, workspace)
                }
                continue
            }
            idle.insert(job.id)
            await bell()
            idle.remove(job.id)
        }
    }
    /// How many parts lie with iOS at once. A sleeping app is not woken for every single one, so then it has as many as there is room for.
    private var most: Int { isAway ? min(120, max(12, (ChatKeeper.free - ChatShelf.free) / Workspace.chatPart)) : 4 }

    private func hand(over piece: Int, of file: URL, _ upload: String, _ size: Int, _ workspace: Workspace) async throws {
        guard let folder else { throw CancellationError() }
        let range = ChatPieces.range(piece, size: size), data = try await ChatFiles.part(of: file, at: range.lowerBound, range.count), place = folder.appending(path: "\(upload)-\(piece)")
        var (request, body) = try await workspace.chatPartRequest(upload, piece: piece, size: size, data)
        do { try await ChatFiles.write(body, to: place) } catch { throw Trouble("There is not enough space on this phone.") }
        guard jobs.contains(where: { $0.uploads.values.contains(upload) }) else { try? FileManager.default.removeItem(at: place); throw CancellationError() }
        for (name, value) in HTTPCookie.requestHeaderFields(with: HTTPCookieStorage.shared.cookies(for: AppModel.site) ?? []) { request.setValue(value, forHTTPHeaderField: name) }
        let task = session.uploadTask(with: request, fromFile: place)
        task.taskDescription = "\(upload) \(piece)"
        flying[upload, default: [:]][piece] = 0
        task.resume()
    }
    private static func part(_ words: String?) -> (upload: String, piece: Int)? {
        guard let all = words?.split(separator: " "), all.count == 2, let piece = Int(all[1]) else { return nil }
        return (String(all[0]), piece)
    }

    // MARK: What iOS tells

    fileprivate func sent(_ words: String?, _ bytes: Int) {
        guard let (upload, piece) = Self.part(words), flying[upload]?[piece] != nil else { return }
        flying[upload]?[piece] = bytes
        count(upload)
    }
    fileprivate func ended(_ words: String?, _ status: Int, isPage: Bool, _ body: Data) {
        guard let (upload, piece) = Self.part(words) else { return }
        if let folder { try? FileManager.default.removeItem(at: folder.appending(path: "\(upload)-\(piece)")) }
        flying[upload]?[piece] = nil
        guard let job = jobs.first(where: { $0.uploads.values.contains(upload) }) else { return }
        if (200 ..< 300).contains(status), !isPage {
            have[upload]?.insert(piece)
            moved.insert(job.id)
        } else {
            struct Words: Decodable { var message: String? }
            if status == 419, let workspace { Task { await workspace.http.forgetToken() } }
            // A page is the host's own word, and a lost part is asked for again.
            let isFinal = (400 ..< 500).contains(status) && ![408, 419, 425, 429].contains(status) && !isPage
            problems[upload] = status == 401 ? WorkspaceError.signedOut : isFinal ? WorkspaceError.server(status, (try? JSONDecoder().decode(Words.self, from: body))?.message ?? "This file could not be sent.") : WorkspaceError.offline
        }
        count(upload)
        ring()
    }

    @ObservationIgnored private var sizes: [String: Int] = [:]
    private func count(_ upload: String, _ size: Int, _ job: ChatJob) { if job.isBig { sizes[upload] = size; count(upload) } }
    private func count(_ upload: String) {
        guard let size = sizes[upload], let job = jobs.first(where: { $0.uploads.values.contains(upload) }), !job.isStopped else { return }
        let done = (have[upload] ?? []).reduce(0) { $0 + ChatPieces.range($1, size: size).count } + (flying[upload] ?? [:]).reduce(0) { $0 + min($1.value, ChatPieces.range($1.key, size: size).count) }
        let percent = ChatPieces.percent(done, of: size)
        if percents[job.id] != percent { percents[job.id] = percent }
    }

    private func bell() async { await withCheckedContinuation { bells.append($0) } }
    private func ring() {
        let all = bells
        bells = []
        for one in all { one.resume() }
    }
}

/// What iOS says about the parts it sends. All of it comes on the main thread.
nonisolated private final class ChatPost: NSObject, URLSessionDataDelegate, @unchecked Sendable {
    /// Only used on the main thread.
    private var bodies: [Int: Data] = [:]
    func urlSession(_ session: URLSession, task: URLSessionTask, didSendBodyData new: Int64, totalBytesSent all: Int64, totalBytesExpectedToSend: Int64) {
        let words = task.taskDescription
        MainActor.assumeIsolated { ChatSender.shared.sent(words, Int(all)) }
    }
    func urlSession(_ session: URLSession, dataTask task: URLSessionDataTask, didReceive data: Data) { if bodies[task.taskIdentifier, default: Data()].count < 1 << 16 { bodies[task.taskIdentifier, default: Data()].append(data) } }
    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: (any Error)?) {
        let words = task.taskDescription, answer = task.response as? HTTPURLResponse, body = bodies.removeValue(forKey: task.taskIdentifier) ?? Data()
        let status = error == nil ? answer?.statusCode ?? 0 : 0, isPage = answer?.mimeType == "text/html"
        MainActor.assumeIsolated { ChatSender.shared.ended(words, status, isPage: isPage, body) }
    }
    func urlSessionDidFinishEvents(forBackgroundURLSession session: URLSession) { MainActor.assumeIsolated { ChatSender.shared.toldAll() } }
}
