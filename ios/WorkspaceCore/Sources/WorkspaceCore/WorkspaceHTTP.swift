import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

/// Everything that can go wrong, in the words a screen needs.
public enum WorkspaceError: LocalizedError, Equatable, Sendable {
    case signedOut, offline
    /// The host answered with its "Checking your browser" page. The person is still signed in.
    case browserCheck
    case notAllowed(String)
    case invalid(String, fields: [String: String])
    case tooMany
    case server(Int, String)
    case unreadable

    public var errorDescription: String? {
        switch self {
        case .signedOut: "Please sign in again."
        case .offline: "You're offline."
        case .browserCheck: "The connection is being checked. Try again."
        case .notAllowed(let message), .invalid(let message, _), .server(_, let message): message
        case .tooMany: "Too many tries. Wait a minute and try again."
        case .unreadable: "The answer could not be read. Update the app or try again."
        }
    }
}

public struct Answer: Sendable {
    public var status: Int
    public var body: Data
    public var location: String?
    public init(status: Int, body: Data, location: String? = nil) { (self.status, self.body, self.location) = (status, body, location) }

    var isHTML: Bool { body.first { !Set<UInt8>([9, 10, 13, 32]).contains($0) } == UInt8(ascii: "<") }
    var leadsToSignIn: Bool { location.flatMap { URL(string: $0) }?.path().hasSuffix("/login") == true }
}

/// Carries one request. It must not follow redirects: writes and pages answer with one that says nothing new.
public protocol Transport: Sendable {
    func send(_ request: URLRequest) async throws -> Answer
    /// An answer that comes piece by piece, line for line. One that is no success comes whole.
    func open(_ request: URLRequest) async throws -> (answer: Answer, lines: AsyncThrowingStream<String, any Error>)
}
public extension Transport {
    func open(_ request: URLRequest) async throws -> (answer: Answer, lines: AsyncThrowingStream<String, any Error>) {
        let answer = try await send(request)
        return (
            answer,
            AsyncThrowingStream { stream in
                for line in String(decoding: answer.body, as: UTF8.self).split(separator: "\n", omittingEmptySubsequences: false) { stream.yield(String(line)) }
                stream.finish()
            }
        )
    }
}

/// Gets the app past the host's browser check, by opening the site once in a small hidden web view.
public protocol BrowserCheckSolver: Sendable {
    /// True when the check has passed and its cookies are in the shared storage.
    func solve(_ site: URL) async -> Bool
}

/// Keeps the last answers, so the app opens at once and still shows something without internet.
public protocol AnswerStore: Sendable {
    func save(_ data: Data, as name: String)
    func data(_ name: String) -> Data?
    func remove(_ name: String)
}

/// What a screen's readings do with the answers that the phone keeps. A screen reads the same way three times: from the
/// phone, to stand there at once, from the server, and ahead of time while nobody looks. It is off unless a screen asks for
/// it, so passwords, keys and PINs never lie on the phone by accident.
public enum Kept: Sendable {
    /// Asks the server and leaves nothing behind.
    case off
    /// Asks the server and keeps the answer.
    case saving
    /// Answers from the phone alone. What it does not have fails at once, and nothing is ever sent.
    case replaying

    @TaskLocal public static var mode = Kept.off
}

/// Talks to the workspace server the way its own website does: a cookie session, a CSRF token on every write,
/// and pages read as data. Nothing on the server has to change for it.
public actor WorkspaceHTTP {
    /// The site's address, for pictures and files.
    public nonisolated let site: URL
    private let transport: any Transport
    private let userAgent: String
    private let browserCheck: (any BrowserCheckSolver)?
    private let store: (any AnswerStore)?
    private var token: String?
    private var pageVersion: String?
    private var brandingToken: String?

    public init(site: URL, transport: any Transport, userAgent: String, browserCheck: (any BrowserCheckSolver)? = nil, store: (any AnswerStore)? = nil) {
        (self.site, self.transport, self.userAgent, self.browserCheck, self.store) = (site, transport, userAgent, browserCheck, store)
    }

    /// A full address for a path or address from the server. Nil when it leaves our site and is not https.
    public nonisolated func resolve(_ link: String?) -> URL? {
        guard let link, !link.isEmpty, let url = URL(string: link, relativeTo: site)?.absoluteURL else { return nil }
        return url.scheme == "https" || (url.host() == site.host() && url.scheme == site.scheme) ? url : nil
    }

    // MARK: Reading

    /// Reads `/clients-calendar/{path}` as JSON. With `keep`, the answer is saved under that name for ``kept(_:as:)``.
    public func get<Value: Decodable & Sendable>(
        _ path: String, query: [String: String?] = [:], keep: String? = nil, as type: Value.Type = Value.self
    ) async throws -> Value {
        let request = json(path, query)
        return try await shelved(request.url, keep, Self.decode) { try checked(await send(request)).body }
    }

    /// Answers a reading as ``Kept/mode`` says. What has a name of its own is always kept.
    private func shelved<Value>(_ place: URL?, _ name: String?, _ decode: (Data) throws -> Value, _ ask: () async throws -> Data) async throws -> Value {
        let mode = Kept.mode
        guard name != nil || mode != .off, let shelf = name ?? place.map(Self.shelf) else { return try decode(try await ask()) }
        if mode == .replaying {
            guard let data = store?.data(shelf) else { throw WorkspaceError.offline }
            return try decode(data)
        }
        do {
            let data = try await ask()
            // Only what can be read again takes the place of the last one.
            let value = try decode(data)
            store?.save(data, as: shelf)
            return value
        } catch let problem as WorkspaceError {
            // No longer for this person, or gone.
            switch problem {
            case .notAllowed, .server(404, _), .server(410, _): store?.remove(shelf)
            default: break
            }
            throw problem
        }
    }

    /// The name under which the phone keeps the answer of an address.
    public static func shelf(_ place: URL) -> String {
        "at-" + String(place.absoluteString.utf8.reduce(0xcbf2_9ce4_8422_2325 as UInt64) { ($0 ^ UInt64($1)) &* 0x100_0000_01b3 }, radix: 16)
    }

    /// The answer saved the last time, when this version of the app can still read it.
    public nonisolated func kept<Value: Decodable>(_ name: String, as type: Value.Type = Value.self) -> Value? {
        store?.data(name).flatMap { try? JSONDecoder().decode(Value.self, from: $0) }
    }

    public nonisolated func keptPage<Props: Decodable>(_ name: String, as type: Props.Type = Props.self) -> Props? {
        kept(name, as: Page<Props>.self)?.props
    }

    /// Reads an address from the site's root, such as the live marks and the app versions.
    public func getFromSite<Value: Decodable & Sendable>(_ path: String, as type: Value.Type = Value.self) async throws -> Value {
        var request = URLRequest(url: site.appending(path: path))
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        return try Self.decode(try checked(await send(request)).body)
    }

    private struct Page<Props: Decodable>: Decodable {
        var component: String?
        var version: String?
        var props: Props
    }

    private struct PageHead: Decodable { var component: String? }

    /// Reads a page's data. `only` asks for some parts, which is how a screen refreshes without loading everything.
    /// The page component's name is needed for that, for example `Dashboard`.
    public func page<Props: Decodable & Sendable>(
        _ path: String, query: [String: String?] = [:], component: String? = nil, only: [String] = [], keep: String? = nil, as type: Props.Type = Props.self
    ) async throws -> Props {
        // Without it some pages send a browser back to the website's shell.
        let asked = address(path, query.merging(["workspace_embed": "1"]) { $1 })
        let page: Page<Props> = try await shelved(only.isEmpty ? asked : asked.appending(queryItems: [URLQueryItem(name: "only", value: only.joined(separator: ","))]), keep, Self.decode) {
            var url = asked
            while true {
                do { return try await page(at: url, component: component, only: only) } catch let moved as Moved { url = moved.url }
            }
        }
        // An old page does not know the website's version of today.
        if Kept.mode != .replaying { pageVersion = page.version }
        return page.props
    }

    /// The server sent the reader on to another page of the calendar, once. Production does it for a month without rows.
    private struct Moved: Error { var url: URL }

    private func moved(_ answer: Answer, from url: URL) -> Moved? {
        guard (300 ..< 400).contains(answer.status), !answer.leadsToSignIn, let place = answer.location.flatMap({ URL(string: $0, relativeTo: url)?.absoluteURL }),
            place.host() == site.host(), place.path().contains("/clients-calendar/"), url.query()?.contains("moved=1") != true,
            var parts = URLComponents(url: place, resolvingAgainstBaseURL: false)
        else { return nil }
        // The mark keeps two pages that point at each other from going round for ever.
        parts.queryItems =
            (parts.queryItems ?? []).filter { $0.name != "workspace_embed" } + [URLQueryItem(name: "workspace_embed", value: "1"), URLQueryItem(name: "moved", value: "1")]
        parts.fragment = nil
        return parts.url.map(Moved.init)
    }

    private func page(at url: URL, component: String?, only: [String]) async throws -> Data {
        if let version = pageVersion {
            var request = URLRequest(url: url)
            request.setValue("application/json", forHTTPHeaderField: "Accept")
            request.setValue("XMLHttpRequest", forHTTPHeaderField: "X-Requested-With")
            request.setValue("true", forHTTPHeaderField: "X-Inertia")
            request.setValue(version, forHTTPHeaderField: "X-Inertia-Version")
            if let component, !only.isEmpty {
                request.setValue(component, forHTTPHeaderField: "X-Inertia-Partial-Component")
                request.setValue(only.joined(separator: ","), forHTTPHeaderField: "X-Inertia-Partial-Data")
            }
            let answer = try await send(request)
            if let moved = moved(answer, from: url) { throw moved }
            // The website was published again: its page version is new, so read the page once in full.
            if answer.status != 409 { return try whole(try checked(answer, html: true).body) }
            pageVersion = nil
        }
        var request = URLRequest(url: url)
        request.setValue("text/html", forHTTPHeaderField: "Accept")
        let reply = try await send(request)
        if let moved = moved(reply, from: url) { throw moved }
        let answer = try checked(reply, html: true)
        guard let data = Self.embeddedPage(answer.body) else { throw WorkspaceError.browserCheck }
        return try whole(data)
    }

    /// The sign-in page comes with a good status too.
    private func whole(_ data: Data) throws -> Data {
        if let head = try? JSONDecoder().decode(PageHead.self, from: data), head.component?.hasPrefix("Auth/") == true { throw WorkspaceError.signedOut }
        return data
    }

    // MARK: Writing

    @discardableResult
    public func post(_ path: String, _ body: [String: JSON] = [:]) async throws -> Data { try await write("POST", path, body) }
    @discardableResult
    public func put(_ path: String, _ body: [String: JSON] = [:]) async throws -> Data { try await write("PUT", path, body) }
    @discardableResult
    public func patch(_ path: String, _ body: [String: JSON] = [:]) async throws -> Data { try await write("PATCH", path, body) }
    @discardableResult
    public func delete(_ path: String) async throws -> Data { try await write("DELETE", path, [:]) }

    /// Sends a change. A 419 means the server refused the token before doing anything, so it is sent once more with a
    /// fresh one. No other failure is repeated: the change may already have been saved.
    private func write(_ method: String, _ path: String, _ body: [String: JSON]) async throws -> Data {
        try await write(method, path, body: JSONEncoder().encode(body), type: "application/json")
    }

    /// Sends a form with files.
    @discardableResult
    public func post(_ path: String, form: FormBody) async throws -> Data {
        try await write("POST", path, body: form.data, type: "multipart/form-data; boundary=\(form.boundary)")
    }

    private func write(_ method: String, _ path: String, body: Data, type: String) async throws -> Data {
        var request = json(path, [:])
        request.httpMethod = method
        request.httpBody = body
        request.setValue(type, forHTTPHeaderField: "Content-Type")
        request.setValue(try await csrf(), forHTTPHeaderField: "X-CSRF-TOKEN")
        var answer = try await send(request)
        if answer.status == 419 {
            request.setValue(try await csrf(refresh: true), forHTTPHeaderField: "X-CSRF-TOKEN")
            answer = try await send(request)
        }
        // "Back to where you were" is how the calendar says a change was saved.
        if (300 ..< 400).contains(answer.status) {
            if answer.leadsToSignIn { throw WorkspaceError.signedOut }
            return Data()
        }
        return try checked(answer).body
    }

    // MARK: The services beside the calendar

    /// They live on the same site, know the person by the same cookie, and ask a write for the page it came from.
    public enum Service: String, Sendable {
        case logoBrief = "logo-brief/api", bioLink = "bio-link/api", monthlyReport = "monthly-report/api", assistant = "api", branding = "branding-presentation"
    }

    public func read<Value: Decodable & Sendable>(_ service: Service, _ path: String, query: [String: String?] = [:], as type: Value.Type = Value.self) async throws -> Value {
        try await shelved(ask(service, "GET", path, query: query).url, nil, Self.decode) { try await call(service, "GET", path, query: query) }
    }

    @discardableResult
    public func send(_ service: Service, _ method: String, _ path: String, query: [String: String?] = [:], _ body: [String: JSON]? = nil) async throws -> Data {
        try await call(service, method, path, query: query, body: body.map { try JSONEncoder().encode($0) }, type: "application/json")
    }

    @discardableResult
    public func send(_ service: Service, _ path: String, form: FormBody) async throws -> Data {
        try await call(service, "POST", path, body: form.data, type: "multipart/form-data; boundary=\(form.boundary)")
    }

    /// A service that cannot reach the calendar says 401 too. That must not sign the person out.
    public func call(
        _ service: Service, _ method: String, _ path: String, query: [String: String?] = [:], body: Data? = nil, type: String? = nil, headers: [String: String] = [:]
    ) async throws -> Data {
        let answer = try await send(ask(service, method, path, query: query, body: body, type: type, headers: headers))
        if answer.status == 401 {
            // Viola AI has a sign-in of its own, made from the workspace's. It is renewed once, unseen.
            guard service == .assistant, !path.hasPrefix("auth/") else { throw WorkspaceError.server(401, "This part does not answer right now. Try again.") }
            try await meetAssistant()
            let second = try await send(ask(service, method, path, query: query, body: body, type: type, headers: headers))
            if second.status == 401 { throw WorkspaceError.server(401, "Viola AI could not connect. Try again.") }
            return try checked(second).body
        }
        return try checked(answer).body
    }

    /// Signs in to Viola AI with the session of the workspace.
    private func meetAssistant() async throws {
        struct Token: Decodable { var csrfToken: String }
        let token: Token = try Self.decode(try await call(.assistant, "GET", "auth/csrf"))
        var form = URLComponents()
        form.queryItems = [.init(name: "csrfToken", value: token.csrfToken), .init(name: "callbackUrl", value: site.absoluteString), .init(name: "json", value: "true")]
        let body = Data((form.percentEncodedQuery ?? "").replacingOccurrences(of: "+", with: "%2B").utf8)
        struct Place: Decodable { var url: String? }
        let answer = try await call(.assistant, "POST", "auth/callback/workspace", body: body, type: "application/x-www-form-urlencoded", headers: ["X-Auth-Return-Redirect": "1"])
        if let place: Place = try? Self.decode(answer), place.url?.contains("error=") == true { throw WorkspaceError.server(401, "Viola AI is not open for this account.") }
    }

    /// A question whose answer comes piece by piece: every `data:` line, as it arrives.
    public func listen(_ service: Service, _ path: String, _ body: [String: JSON]) async throws -> AsyncThrowingStream<Data, any Error> {
        var request = ask(service, "POST", path, body: try JSONEncoder().encode(body), type: "application/json", headers: ["Accept": "text/event-stream"])
        request.setValue(userAgent, forHTTPHeaderField: "User-Agent")
        // The thinking before the first word can take a while.
        request.timeoutInterval = 180
        let asked = request
        var opened = try await open(asked)
        if opened.answer.status == 401 { try await meetAssistant(); opened = try await open(asked) }
        if opened.answer.status == 401 { throw WorkspaceError.server(401, "Viola AI could not connect. Try again.") }
        if opened.answer.isHTML { throw WorkspaceError.browserCheck }
        _ = try checked(opened.answer)
        let lines = opened.lines
        return AsyncThrowingStream { stream in
            let work = Task {
                do {
                    for try await line in lines where line.hasPrefix("data:") { stream.yield(Data(line.dropFirst(5).utf8)) }
                    stream.finish()
                } catch { stream.finish(throwing: error is CancellationError || (error as? URLError)?.code == .cancelled ? CancellationError() : WorkspaceError.offline) }
            }
            stream.onTermination = { _ in work.cancel() }
        }
    }

    private func open(_ request: URLRequest) async throws -> (answer: Answer, lines: AsyncThrowingStream<String, any Error>) {
        if Kept.mode == .replaying { throw WorkspaceError.offline }
        do { return try await transport.open(request) } catch let error as WorkspaceError { throw error } catch {
            throw Task.isCancelled || (error as? URLError)?.code == .cancelled ? CancellationError() : WorkspaceError.offline
        }
    }

    private func ask(
        _ service: Service, _ method: String, _ path: String, query: [String: String?] = [:], body: Data? = nil, type: String? = nil, headers: [String: String] = [:]
    ) -> URLRequest {
        var url = site.appending(path: service.rawValue).appending(path: path)
        let items = query.compactMap { name, value in value.map { URLQueryItem(name: name, value: $0) } }
        if !items.isEmpty { url.append(queryItems: items.sorted { $0.name < $1.name }) }
        var request = URLRequest(url: url)
        (request.httpMethod, request.httpBody) = (method, body)
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        if let type { request.setValue(type, forHTTPHeaderField: "Content-Type") }
        if method != "GET" { request.setValue("https://" + (site.host() ?? ""), forHTTPHeaderField: "Origin") }
        for (name, value) in headers { request.setValue(value, forHTTPHeaderField: name) }
        return request
    }

    /// Branding knows a change by a token of its own, which only its page holds.
    public func sendBranding(_ action: String, _ body: Data, type: String = "application/json") async throws -> Data {
        for isSecond in [false, true] {
            if brandingToken == nil {
                var request = URLRequest(url: URL(string: "\(Service.branding.rawValue)/", relativeTo: site.appending(path: "/"))?.absoluteURL ?? site)
                request.setValue("text/html", forHTTPHeaderField: "Accept")
                brandingToken = Self.pageToken(try checked(try await send(request)).body)
                guard brandingToken != nil else { throw WorkspaceError.unreadable }
            }
            do {
                return try await call(.branding, "POST", "api.php", query: ["action": action], body: body, type: type, headers: ["X-CSRF-Token": brandingToken ?? ""])
            } catch WorkspaceError.notAllowed(let words) {
                // Its session ended, and a new one has a new token.
                brandingToken = nil
                if isSecond { throw WorkspaceError.notAllowed(words) }
            }
        }
        throw WorkspaceError.unreadable
    }

    public nonisolated func keep(_ value: some Encodable, as name: String) { if let data = try? JSONEncoder().encode(value) { store?.save(data, as: name) } }

    private struct SignInAnswer: Decodable { var pending: Bool? }

    /// True when the account still waits for an administrator.
    public func signIn(email: String, password: String) async throws -> Bool {
        let answer = try await post(
            "workspace/login",
            [
                "email": .string(email.trimmingCharacters(in: .whitespacesAndNewlines)), "password": .string(password), "remember": .bool(true)
            ])
        // Signing in starts a new session, and with it a new token.
        forgetSession()
        return (try? JSONDecoder().decode(SignInAnswer.self, from: answer))?.pending == true
    }

    public func signOut(pushEndpoint: String?) async throws {
        try await post("workspace/logout", pushEndpoint.map { ["pushEndpoint": .string($0)] } ?? [:])
        forgetSession()
    }

    public func use(token: String) { self.token = token }
    private func forgetSession() { (token, pageVersion, brandingToken) = (nil, nil, nil) }

    private struct Token: Decodable, Sendable { var token: String }

    private func csrf(refresh: Bool = false) async throws -> String {
        if !refresh, let token { return token }
        let fresh: Token = try await get("workspace/csrf")
        token = fresh.token
        return fresh.token
    }

    // MARK: The plumbing

    private func address(_ path: String, _ query: [String: String?]) -> URL {
        let url = site.appending(path: "clients-calendar").appending(path: path)
        let items = query.compactMap { name, value in value.map { URLQueryItem(name: name, value: $0) } }
        return items.isEmpty ? url : url.appending(queryItems: items.sorted { $0.name < $1.name })
    }

    private func json(_ path: String, _ query: [String: String?]) -> URLRequest {
        var request = URLRequest(url: address(path, query))
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        if path.hasPrefix("workspace/chats") { request.setValue(Self.chatMark.value, forHTTPHeaderField: Self.chatMark.name) }
        return request
    }

    /// A change whose body iOS sends from a file, by itself.
    public func signed(_ path: String, type: String) async throws -> URLRequest {
        var request = json(path, [:])
        request.httpMethod = "POST"
        for (name, value) in [("Content-Type", type), ("X-CSRF-TOKEN", try await csrf()), ("User-Agent", userAgent)] { request.setValue(value, forHTTPHeaderField: name) }
        return request
    }
    /// The server did not take the token of such a change. The next one asks for a new one.
    public func forgetToken() { token = nil }

    private func send(_ original: URLRequest, afterCheck: Bool = false) async throws -> Answer {
        if Kept.mode == .replaying { throw WorkspaceError.offline }
        var request = original
        request.timeoutInterval = 30
        request.setValue(userAgent, forHTTPHeaderField: "User-Agent")
        let answer: Answer
        do {
            answer = try await transport.send(request)
        } catch let error as WorkspaceError {
            throw error
        } catch {
            if Task.isCancelled || (error as? URLError)?.code == .cancelled { throw CancellationError() }
            throw WorkspaceError.offline
        }
        let wantsHTML = original.value(forHTTPHeaderField: "Accept") == "text/html"
        let check = answer.isHTML && (!wantsHTML || (Self.embeddedPage(answer.body) == nil && Self.pageToken(answer.body) == nil))
        // A web page in place of data is the host's browser check, or its error page when it is overloaded.
        guard check, !(300 ..< 400).contains(answer.status), answer.status != 419 else { return answer }
        // A change is not sent twice, even when the check page seems to say that the first one never arrived.
        if !afterCheck, (original.httpMethod ?? "GET") == "GET", let browserCheck, await browserCheck.solve(site) {
            return try await send(original, afterCheck: true)
        }
        throw answer.status >= 500 ? WorkspaceError.server(answer.status, "The server is busy. Try again.") : .browserCheck
    }

    private struct Refusal: Decodable {
        var message: String?
        /// The small services call it this.
        var error: String?
        var errors: [String: [String]]?
    }

    private func checked(_ answer: Answer, html: Bool = false) throws -> Answer {
        if (200 ..< 300).contains(answer.status) { return answer }
        if answer.status == 401 || ((300 ..< 400).contains(answer.status) && answer.leadsToSignIn) { throw WorkspaceError.signedOut }
        // Sent somewhere that is no page of the calendar. The person is still signed in.
        if html, (300 ..< 400).contains(answer.status) { throw WorkspaceError.unreadable }
        let refusal = try? JSONDecoder().decode(Refusal.self, from: answer.body)
        let fields = (refusal?.errors ?? [:]).compactMapValues(\.first)
        let message = fields.min { $0.key < $1.key }?.value ?? [refusal?.message, refusal?.error].compactMap(\.self).first { !$0.isEmpty } ?? "Unable to complete the request."
        throw switch answer.status {
        case 403: WorkspaceError.notAllowed(message)
        case 422: WorkspaceError.invalid(message, fields: fields)
        case 429: WorkspaceError.tooMany
        default: WorkspaceError.server(answer.status, message)
        }
    }

    private static func decode<Value: Decodable>(_ data: Data) throws -> Value {
        do { return try JSONDecoder().decode(Value.self, from: data) } catch { throw WorkspaceError.unreadable }
    }

    /// The token that a page carries for its own changes.
    static func pageToken(_ html: Data) -> String? {
        String(decoding: html.prefix(4096), as: UTF8.self).firstMatch(of: #/<meta name="csrf-token" content="([A-Za-z0-9]+)">/#).map { String($0.1) }
    }

    /// The data a page carries for its first drawing: JSON inside one attribute.
    static func embeddedPage(_ html: Data) -> Data? {
        let text = String(decoding: html, as: UTF8.self)
        guard let start = text.range(of: "data-page=\""), let end = text[start.upperBound...].firstIndex(of: "\"") else { return nil }
        var plain = String(text[start.upperBound ..< end])
        for (code, letter) in [("&quot;", "\""), ("&#039;", "'"), ("&lt;", "<"), ("&gt;", ">"), ("&amp;", "&")] {
            plain = plain.replacingOccurrences(of: code, with: letter)
        }
        return Data(plain.utf8)
    }
}

/// Fields and files as a browser's form sends them.
public struct FormBody: Sendable {
    let boundary: String
    private var parts = Data()
    public init(boundary: String = "viola-\(UUID().uuidString)") { self.boundary = boundary }

    public mutating func add(_ name: String, _ value: String) {
        parts.append(Data("--\(boundary)\r\nContent-Disposition: form-data; name=\"\(Self.quoted(name))\"\r\n\r\n\(value)\r\n".utf8))
    }

    public mutating func add(_ name: String, file: Data, named fileName: String, type: String) {
        parts.append(
            Data("--\(boundary)\r\nContent-Disposition: form-data; name=\"\(Self.quoted(name))\"; filename=\"\(Self.quoted(fileName))\"\r\nContent-Type: \(type)\r\n\r\n".utf8))
        parts.append(file)
        parts.append(Data("\r\n".utf8))
    }

    var data: Data { parts + Data("--\(boundary)--\r\n".utf8) }

    /// A quote or a line break in a file's name must not end the header.
    private static func quoted(_ text: String) -> String {
        text.replacingOccurrences(of: "\"", with: "%22").replacingOccurrences(of: "\r", with: " ").replacingOccurrences(of: "\n", with: " ")
    }
}

/// A value in a change sent to the server, or one read from it whose shape is not known before.
public enum JSON: Codable, Sendable, Equatable {
    case string(String), int(Int), number(Double), bool(Bool), list([JSON]), object([String: JSON]), null

    public init(from decoder: any Decoder) throws {
        let box = try decoder.singleValueContainer()
        self =
            if box.decodeNil() { .null } else if let value = try? box.decode(Bool.self) { .bool(value) } else if let value = try? box.decode(Int.self) {
                .int(value)
            } else if let value = try? box.decode(Double.self) { .number(value) } else if let value = try? box.decode(String.self) {
                .string(value)
            } else if let value = try? box.decode([JSON].self) { .list(value) } else { try .object(box.decode([String: JSON].self)) }
    }

    public func encode(to encoder: any Encoder) throws {
        var box = encoder.singleValueContainer()
        switch self {
        case .string(let value): try box.encode(value)
        case .int(let value): try box.encode(value)
        case .number(let value): try box.encode(value)
        case .bool(let value): try box.encode(value)
        case .list(let value): try box.encode(value)
        case .object(let value): try box.encode(value)
        case .null: try box.encodeNil()
        }
    }
}

// Short ways into a value of an unknown shape.
extension JSON {
    var object: [String: JSON]? { if case .object(let all) = self { all } else { nil } }
    var isNothing: Bool { self == .null || self == .string("") }
    var words: String { Optional(self).words }
}

extension JSON? {
    var words: String {
        switch self {
        case .string(let text)?: text;
        case .int(let number)?: String(number);
        case .number(let number)?: String(number);
        default: ""
        }
    }
    var number: Int? {
        switch self {
        case .int(let number)?: number;
        case .number(let number)?: Int(number);
        case .string(let text)?: Int(text);
        default: nil
        }
    }
    var decimal: Double? {
        switch self {
        case .int(let number)?: Double(number);
        case .number(let number)?: number;
        case .string(let text)?: Double(text);
        default: nil
        }
    }
    var isOn: Bool? { if case .bool(let value)? = self { value } else { nil } }
    var items: [JSON] { if case .list(let all)? = self { all } else { [] } }
    var fields: [String: JSON] { self?.object ?? [:] }
}
