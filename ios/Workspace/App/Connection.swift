import Foundation
import os
import Synchronization
import UIKit
import WebKit
import WorkspaceCore

/// Sends requests with the phone's own cookie storage, which keeps the session between two starts.
nonisolated final class WebTransport: NSObject, Transport, URLSessionTaskDelegate {
    func send(_ request: URLRequest) async throws -> Answer {
        let (data, response) = try await Self.session.data(for: request, delegate: self)
        let answer = response as? HTTPURLResponse
        return Answer(status: answer?.statusCode ?? 0, body: data, location: answer?.value(forHTTPHeaderField: "Location"))
    }

    func open(_ request: URLRequest) async throws -> (answer: Answer, lines: AsyncThrowingStream<String, any Error>) {
        let (bytes, response) = try await Self.session.bytes(for: request, delegate: self)
        let answer = response as? HTTPURLResponse, status = answer?.statusCode ?? 0, location = answer?.value(forHTTPHeaderField: "Location")
        guard status == 200, answer?.mimeType == "text/event-stream" else {
            var body = Data()
            for try await byte in bytes { body.append(byte); if body.count > 1 << 20 { break } }
            return (Answer(status: status, body: body, location: location), AsyncThrowingStream { $0.finish() })
        }
        return (
            Answer(status: status, body: Data(), location: location),
            AsyncThrowingStream { stream in
                let work = Task { do { for try await line in bytes.lines { stream.yield(line) }; stream.finish() } catch { stream.finish(throwing: error) } }
                stream.onTermination = { _ in work.cancel() }
            }
        )
    }

    // Writes and pages answer with a redirect that says nothing new, so it is not followed.
    func urlSession(
        _: URLSession, task _: URLSessionTask, willPerformHTTPRedirection _: HTTPURLResponse, newRequest _: URLRequest, completionHandler: @escaping @Sendable (URLRequest?) -> Void
    ) { completionHandler(nil) }

    /// Pages hold clients' names and people's numbers, so the system keeps no copy of them.
    private static let session: URLSession = {
        let settings = URLSessionConfiguration.default
        settings.httpCookieStorage = .shared
        settings.urlCache = nil
        settings.requestCachePolicy = .reloadIgnoringLocalCacheData
        // Each request ends after half a minute without a byte. This is for a large file on a slow connection.
        settings.timeoutIntervalForResource = 15 * 60
        return URLSession(configuration: settings)
    }()
}

/// The last answers of the screens, in a folder no backup reads.
nonisolated final class SavedAnswers: AnswerStore {
    private let folder = URL.applicationSupportDirectory.appending(path: "pages", directoryHint: .isDirectory)

    func save(_ data: Data, as name: String) {
        // Some briefs hold whole pictures. They come when they are opened.
        guard data.count < 6 << 20 || !name.hasPrefix("at-") else { return }
        // An answer that was still on its way at sign out is not kept. Who is signed in now is said first of all.
        guard name == "session" || !Self.isClosed.withLock({ $0 }) else { return }
        var folder = folder
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try? folder.setResourceValues(values)
        try? data.write(to: folder.appending(path: name), options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
    }

    func data(_ name: String) -> Data? { try? Data(contentsOf: folder.appending(path: name)) }
    func remove(_ name: String) { try? FileManager.default.removeItem(at: folder.appending(path: name)) }

    /// Takes away pages that nobody opened for a month, the oldest first when there are very many. Drafts always stay.
    @concurrent func tidy() async {
        let files = (try? FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: [.contentModificationDateKey])) ?? []
        // The three names are those of an earlier version.
        let pages = files.filter { $0.lastPathComponent.hasPrefix("at-") || ["calendar", "clients", "production"].contains($0.lastPathComponent) }
            .map { (file: $0, day: (try? $0.resourceValues(forKeys: [.contentModificationDateKey]))?.contentModificationDate ?? .distantPast) }.sorted { $0.day > $1.day }
        for (place, page) in pages.enumerated() where place >= 300 || page.day < Date.now.addingTimeInterval(-30 * 86400) || !page.file.lastPathComponent.hasPrefix("at-") {
            try? FileManager.default.removeItem(at: page.file)
        }
    }

    /// At sign out. A phone can be shared, so nothing of the last person stays.
    func clear() {
        Self.isClosed.withLock { $0 = true }
        try? FileManager.default.removeItem(at: folder)
    }

    private static let isClosed = Mutex(false)
    /// Somebody signed in.
    static func open() { isClosed.withLock { $0 = false } }
}

/// The web view's side of the session.
enum Browser {
    /// The host's browser check gives its pass to one browser name, so the app and the check out of sight share theirs.
    static let userAgent: String = {
        let info = Bundle.main.infoDictionary
        let version = [info?["CFBundleShortVersionString"], info?["CFBundleVersion"]].compactMap { $0 as? String }.joined(separator: ".")
        let system = UIDevice.current.systemVersion.replacingOccurrences(of: ".", with: "_")
        return "Mozilla/5.0 (iPhone; CPU iPhone OS \(system) like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Mobile/15E148 ViolaNative/\(version)"
    }()

    static func hasSession(for site: URL) -> Bool {
        #if DEBUG
        if Demo.isOn { return Demo.startsWithKept }
        #endif
        return HTTPCookieStorage.shared.cookies(for: site)?.isEmpty == false
    }

    /// The first start after the update: the app before this one kept its login in the web view.
    static func takeOverOldLogin(for site: URL) async {
        if !hasSession(for: site) { await share(for: site) }
    }

    /// Gives the app's connection what the web view was given. The person's own session is never replaced by it.
    static func share(for site: URL) async {
        let known = Set((HTTPCookieStorage.shared.cookies(for: site) ?? []).map(\.name))
        for cookie in await WKWebsiteDataStore.default().httpCookieStore.allCookies()
        where site.host()?.hasSuffix(cookie.domain.trimmingPrefix(".")) == true && !known.contains(cookie.name) {
            HTTPCookieStorage.shared.setCookie(cookie)
        }
    }

    static func forget(_ site: URL) {
        for cookie in HTTPCookieStorage.shared.cookies(for: site) ?? [] { HTTPCookieStorage.shared.deleteCookie(cookie) }
        let store = WKWebsiteDataStore.default()
        Task { await store.removeData(ofTypes: WKWebsiteDataStore.allWebsiteDataTypes(), modifiedSince: .distantPast) }
    }
}

/// The host sometimes answers with a page that wants to see a real browser. This opens the site once, out of sight, the
/// way the old app did all the time, and shares what the browser was given with the app's own connection.
@MainActor
final class HiddenBrowserCheck: BrowserCheckSolver {
    private var running: Task<Bool, Never>?

    func solve(_ site: URL) async -> Bool {
        // Several requests meet the page at the same moment. The first one solves it for all.
        if let running { return await running.value }
        let work = Task { await self.open(site) }
        running = work
        let passed = await work.value
        running = nil
        return passed
    }

    private func open(_ site: URL) async -> Bool {
        let view = WKWebView(frame: CGRect(x: 0, y: 0, width: 2, height: 2))
        view.customUserAgent = Browser.userAgent
        view.alpha = 0.01
        view.isUserInteractionEnabled = false
        // A web view outside every window is slowed down by the system.
        let window = UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.keyWindow }.first
        window?.addSubview(view)
        defer {
            view.stopLoading()
            view.removeFromSuperview()
        }
        view.load(URLRequest(url: site))
        for _ in 0 ..< 60 {
            try? await Task.sleep(for: .milliseconds(400))
            // The website's own page has this element. The check's page does not.
            if let found = try? await view.evaluateJavaScript("document.getElementById('root') !== null") as? Bool, found {
                await Browser.share(for: site)
                return true
            }
        }
        return false
    }
}

/// Files that need the person's session, kept only until the app is next cleaned up by the system.
enum Downloads {
    static func file(_ address: URL, named name: String) async throws -> URL {
        var request = URLRequest(url: address)
        request.setValue(Browser.userAgent, forHTTPHeaderField: "User-Agent")
        let (place, answer) = try await URLSession.shared.download(for: request)
        guard (answer as? HTTPURLResponse)?.statusCode == 200 else { throw URLError(.badServerResponse) }
        let folder = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        // The name comes from the server, so nothing in it may lead to another folder.
        let safe = URL(filePath: name).lastPathComponent
        let file = folder.appending(path: safe.isEmpty || safe == "/" ? "file" : safe)
        try FileManager.default.moveItem(at: place, to: file)
        return file
    }
}
