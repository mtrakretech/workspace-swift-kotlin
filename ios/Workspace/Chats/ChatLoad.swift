import AVFoundation
import Foundation
import UniformTypeIdentifiers
import WorkspaceCore

/// Brings one file of a chat to this phone. A film plays from it at the same time and may jump to any place: what is missing
/// there comes first. Every byte is kept, so nothing is asked for twice, also after a stop or a new start of the app.
nonisolated final class ChatLoad: NSObject, URLSessionDataDelegate, AVAssetResourceLoaderDelegate, @unchecked Sendable {
    enum News: Sendable { case percent(Int), whole(Int), failed(String) }
    static let unavailable = "Not available right now. Try again."

    /// What is known of the file between two tries.
    private struct Note: Codable { var size = 0, type: String?, here = ChatRanges() }
    /// Bytes that are on their way from one place on.
    private final class Stream { var at: Int, task: URLSessionDataTask, refusal: Data?, unused: Date?; init(at: Int, task: URLSessionDataTask) { (self.at, self.task) = (at, task) } }
    /// Bytes that the player waits for.
    private final class Ask: @unchecked Sendable { let request: AVAssetResourceLoadingRequest; var at: Int, isServing = false; init(_ request: AVAssetResourceLoadingRequest, at: Int) { (self.request, self.at) = (request, at) } }

    /// Everything here happens on this queue, one after the other.
    private static let queue = DispatchQueue(label: "chat-load", qos: .userInitiated)
    private static let session: URLSession = {
        let settings = URLSessionConfiguration.default, line = OperationQueue()
        settings.httpCookieStorage = .shared
        settings.urlCache = nil
        settings.timeoutIntervalForRequest = 45
        (line.underlyingQueue, line.maxConcurrentOperationCount) = (queue, 1)
        return URLSession(configuration: settings, delegate: nil, delegateQueue: line)
    }()

    /// Where the bytes are gathered, and the note about them beside it.
    let part: URL
    private var noted: URL { part.appendingPathExtension("note") }
    private let request: URLRequest, fallback: UTType, tell: @Sendable (News) -> Void
    private var note: Note, file: FileHandle?, streams: [Int: Stream] = [:], asks: [Ask] = []
    /// All of it is wanted, and not only what the player asks for.
    private var isWanted = false
    private var isOver = false, failures = 0, told = -1, hasNews = 0

    init(_ request: URLRequest, to part: URL, name: String, tell: @escaping @Sendable (News) -> Void) {
        (self.request, self.part, self.tell) = (request, part, tell)
        fallback = UTType(filenameExtension: (name as NSString).pathExtension) ?? .data
        note = (try? Data(contentsOf: part.appendingPathExtension("note"))).flatMap { try? JSONDecoder().decode(Note.self, from: $0) } ?? Note()
        super.init()
        if !FileManager.default.fileExists(atPath: part.path(percentEncoded: false)) {
            note = Note()
            try? FileManager.default.createDirectory(at: part.deletingLastPathComponent(), withIntermediateDirectories: true)
            FileManager.default.createFile(atPath: part.path(percentEncoded: false), contents: nil)
        }
        file = try? FileHandle(forUpdating: part)
    }

    /// Brings the whole file, from where it stopped.
    func begin() { Self.queue.async { self.isWanted = true; self.failures = 0; self.tellPercent(); self.go() } }
    /// Only what the player needs from now on.
    func rest() {
        Self.queue.async {
            self.isWanted = false
            if self.asks.isEmpty { for one in self.streams.values { one.task.cancel() }; self.streams = [:] }
            self.save()
        }
    }

    /// The film for the player. It asks this for its bytes. Whoever plays it has to hold on to this.
    func film() -> AVURLAsset {
        let asset = AVURLAsset(url: URL(string: "viola-chat://film/\(part.lastPathComponent)")!)
        asset.resourceLoader.setDelegate(self, queue: Self.queue)
        return asset
    }

    // MARK: What is asked of the server

    private func go() {
        guard !isOver else { return }
        if note.here.isWhole(note.size) { return finish() }
        if isWanted, streams.isEmpty { open(at: 0) }
        for one in asks { serve(one) }
    }
    private func open(at place: Int) {
        var request = request
        if note.size > 0 {
            guard let gap = note.here.gap(from: place, size: note.size) else { return }
            request.setValue("bytes=\(gap.lowerBound)-\(gap.upperBound - 1)", forHTTPHeaderField: "Range")
            start(request, at: gap.lowerBound)
        } else {
            request.setValue("bytes=\(place)-", forHTTPHeaderField: "Range")
            start(request, at: place)
        }
    }
    private func start(_ request: URLRequest, at place: Int) {
        let task = Self.session.dataTask(with: request)
        task.delegate = self
        streams[task.taskIdentifier] = Stream(at: place, task: task)
        task.resume()
    }

    func urlSession(_ session: URLSession, dataTask task: URLSessionDataTask, didReceive response: URLResponse, completionHandler: @escaping @Sendable (URLSession.ResponseDisposition) -> Void) {
        guard let stream = streams[task.taskIdentifier], let answer = response as? HTTPURLResponse else { return completionHandler(.cancel) }
        // A web page in place of the file is the sign-in or the host's check.
        guard [200, 206].contains(answer.statusCode), answer.mimeType != "text/html" || fallback.conforms(to: .html) else { stream.refusal = Data(); return completionHandler(.allow) }
        var size = Int(answer.expectedContentLength)
        if answer.statusCode == 206, let words = answer.value(forHTTPHeaderField: "Content-Range"), let match = words.firstMatch(of: /(\d+)-\d+\/(\d+)/) {
            (stream.at, size) = (Int(match.1) ?? stream.at, Int(match.2) ?? 0)
        } else { stream.at = 0 }
        if size > 0, size != note.size {
            // Another file than the one that was begun.
            if note.size > 0 { note.here = ChatRanges() }
            note.size = size
        }
        if let type = answer.mimeType.flatMap({ UTType(mimeType: $0) }), type != .data { note.type = type.identifier }
        completionHandler(.allow)
        for one in asks { serve(one) }
    }
    func urlSession(_ session: URLSession, dataTask task: URLSessionDataTask, didReceive data: Data) {
        guard let stream = streams[task.taskIdentifier] else { return }
        if stream.refusal != nil { if stream.refusal!.count < 1 << 16 { stream.refusal!.append(data) }; return }
        guard !isOver, let file, (try? file.seek(toOffset: UInt64(stream.at))) != nil, (try? file.write(contentsOf: data)) != nil else { return fail("There is not enough space on this phone.") }
        failures = 0
        note.here.insert(stream.at ..< stream.at + data.count)
        stream.at += data.count
        hasNews += data.count
        if hasNews > 8 << 20 { save() }
        tellPercent()
        for one in asks { serve(one) }
        if !isOver, note.here.isWhole(note.size) { finish() } else { look(at: stream) }
    }
    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: (any Error)?) {
        guard let stream = streams.removeValue(forKey: task.taskIdentifier), !isOver else { return }
        if let refusal = stream.refusal {
            struct Words: Decodable { var message: String? }
            let status = (task.response as? HTTPURLResponse)?.statusCode ?? 0, words = (try? JSONDecoder().decode(Words.self, from: refusal))?.message ?? ""
            return fail(status == 503 || words.isEmpty ? Self.unavailable : words)
        }
        if error == nil {
            // It said nothing about its size.
            if note.size <= 0, stream.at > 0 { note.size = stream.at }
            return go()
        }
        guard failures < 4 else { return fail(Self.unavailable) }
        failures += 1
        Self.queue.asyncAfter(deadline: .now() + pow(2, Double(failures - 1))) { [weak self] in self?.go() }
    }
    /// A film that has enough for now does not go on loading: whoever pays for their data has not asked for all of it.
    private func look(at stream: Stream) {
        if isWanted || asks.contains(where: { $0.at >= stream.at - (4 << 20) && $0.at <= stream.at }) { return stream.unused = nil }
        guard let since = stream.unused else { return stream.unused = .now }
        if Date.now.timeIntervalSince(since) > 2 { save(); streams[stream.task.taskIdentifier] = nil; stream.task.cancel() }
    }

    // MARK: What the player asks for

    func resourceLoader(_ loader: AVAssetResourceLoader, shouldWaitForLoadingOfRequestedResource request: AVAssetResourceLoadingRequest) -> Bool {
        let one = Ask(request, at: Int(request.dataRequest?.requestedOffset ?? 0))
        asks.append(one)
        serve(one)
        return true
    }
    func resourceLoader(_ loader: AVAssetResourceLoader, didCancel request: AVAssetResourceLoadingRequest) { asks.removeAll { $0.request === request } }

    private func serve(_ one: Ask) {
        guard !one.isServing, asks.contains(where: { $0 === one }) else { return }
        if note.size > 0, let about = one.request.contentInformationRequest, about.contentLength == 0 {
            (about.contentType, about.contentLength, about.isByteRangeAccessSupported) = (note.type ?? fallback.identifier, Int64(note.size), true)
        }
        guard let wish = one.request.dataRequest else { if note.size > 0 { end(one) } else if streams.isEmpty { open(at: 0) }; return }
        let last = min(note.size > 0 ? note.size : .max, wish.requestsAllDataToEndOfResource ? .max : Int(wish.requestedOffset) + wish.requestedLength)
        if note.size > 0, one.at >= last { return end(one) }
        let here = min(note.here.end(from: one.at), last)
        guard here > one.at else {
            // One that is about to reach this place is waited for.
            if !streams.values.contains(where: { $0.refusal == nil && $0.at <= one.at && one.at - $0.at < 2 << 20 }) { open(at: one.at) }
            return
        }
        guard let file, (try? file.seek(toOffset: UInt64(one.at))) != nil, let data = try? file.read(upToCount: min(1 << 20, here - one.at)), !data.isEmpty else { return fail(Self.unavailable) }
        wish.respond(with: data)
        one.at += data.count
        // A little at a time: the player says when it has enough, and must be heard.
        one.isServing = true
        Self.queue.asyncAfter(deadline: .now() + 0.01) { [weak self] in one.isServing = false; self?.serve(one) }
    }
    private func end(_ one: Ask) {
        asks.removeAll { $0 === one }
        one.request.finishLoading()
    }

    // MARK: The end

    private func tellPercent() {
        let now = ChatPieces.percent(note.here.bytes, of: note.size)
        if isWanted, now != told { told = now; tell(.percent(now)) }
    }
    private func save() {
        hasNews = 0
        if !isOver { try? JSONEncoder().encode(note).write(to: noted, options: .atomic) }
    }
    private func finish() {
        isOver = true
        for one in streams.values { one.task.cancel() }
        streams = [:]
        try? file?.synchronize()
        try? FileManager.default.removeItem(at: noted)
        // The player goes on reading: an open file stays open when it gets another place.
        for one in asks { serve(one) }
        tell(.whole(note.size))
    }
    private func fail(_ words: String) {
        save()
        for one in streams.values { one.task.cancel() }
        streams = [:]
        isWanted = false
        for one in asks { one.request.finishLoading(with: NSError(domain: "chat-load", code: 1, userInfo: [NSLocalizedDescriptionKey: words])) }
        asks = []
        tell(.failed(words))
    }
}
