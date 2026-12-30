import Foundation
import Testing
@testable import WorkspaceCore
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

/// Answers from a list and remembers what was asked.
private actor Script: Transport {
    private var answers: [Answer]
    private(set) var asked: [URLRequest] = []
    init(_ answers: [Answer]) { self.answers = answers }

    func send(_ request: URLRequest) async throws -> Answer {
        asked.append(request)
        if answers.isEmpty { throw URLError(.notConnectedToInternet) }
        return answers.removeFirst()
    }
}

private actor Solver: BrowserCheckSolver {
    private(set) var count = 0
    func solve(_ site: URL) async -> Bool { count += 1; return true }
}

private final class Shelf: AnswerStore, @unchecked Sendable {
    private let lock = NSLock()
    private var saved: [String: Data] = [:]
    func save(_ data: Data, as name: String) { lock.withLock { saved[name] = data } }
    func data(_ name: String) -> Data? { lock.withLock { saved[name] } }
    func remove(_ name: String) { lock.withLock { saved[name] = nil } }
    var names: [String] { lock.withLock { Array(saved.keys) } }
}

private func text(_ body: String, _ status: Int = 200, to location: String? = nil) -> Answer { Answer(status: status, body: Data(body.utf8), location: location) }
private let site = URL(string: "https://workspace.violakrd.com/")!
private let checkPage = "<html>Checking your browser</html>"

struct WorkspaceHTTPTests {
    private func make(_ answers: Answer...) -> (Workspace, Script, Solver) {
        let (script, solver) = (Script(answers), Solver())
        return (Workspace(WorkspaceHTTP(site: site, transport: script, userAgent: "ViolaTest/1", browserCheck: solver)), script, solver)
    }

    @Test func aPageIsReadInFullOnceThenAsData() async throws {
        let (workspace, script, _) = make(Answer(status: 200, body: try Fixtures.html("dashboard")), Answer(status: 200, body: try Fixtures.data("dashboard")))
        #expect(try await workspace.dashboard().dashboardDate == "2026-12-28")
        let again: DashboardPage = try await workspace.http.page("dashboard", component: "Dashboard", only: ["stats", "todayTasks"])
        #expect(again.todayTasks.count == 3)
        let asked = await script.asked
        #expect(asked[0].url?.absoluteString == "https://workspace.violakrd.com/clients-calendar/dashboard?workspace_embed=1")
        #expect(asked[0].value(forHTTPHeaderField: "X-Inertia") == nil)
        #expect(asked[1].value(forHTTPHeaderField: "X-Inertia-Version") == "v1")
        #expect(asked[1].value(forHTTPHeaderField: "X-Inertia-Partial-Data") == "stats,todayTasks")
        #expect(asked[1].value(forHTTPHeaderField: "User-Agent") == "ViolaTest/1")
    }

    @Test func brandingTakesItsTokenFromItsPage() async throws {
        let page = text("<!doctype html><html><head><meta name=\"csrf-token\" content=\"abc123\"></head></html>"),
            next = text("<html><meta name=\"csrf-token\" content=\"def456\"></html>")
        let (workspace, script, _) = make(page, text("{\"ok\":true}"), text("{\"error\":\"Session check failed.\"}", 403), next, text("{\"ok\":true}"))
        try await workspace.choosePresentationSound("a1", nil)
        try await workspace.archivePresentation("a1")
        let asked = await script.asked
        #expect(asked.map { $0.httpMethod ?? "GET" } == ["GET", "POST", "POST", "GET", "POST"])
        #expect(asked[0].url?.absoluteString == "https://workspace.violakrd.com/branding-presentation/")
        #expect(asked[1].url?.absoluteString == "https://workspace.violakrd.com/branding-presentation/api.php?action=soundtrack")
        #expect(asked[1].value(forHTTPHeaderField: "X-CSRF-Token") == "abc123" && asked[4].value(forHTTPHeaderField: "X-CSRF-Token") == "def456")
    }

    @Test func aNewlyPublishedWebsiteIsReadInFullAgain() async throws {
        let page = Answer(status: 200, body: try Fixtures.html("dashboard"))
        let (workspace, script, _) = make(page, text("", 409), page)
        _ = try await workspace.dashboard()
        #expect(try await workspace.dashboard().todayTasks.count == 3)
        #expect(await script.asked.count == 3)
    }

    @Test func aRefusedTokenIsReplacedOnceAndTheChangeIsSentAgain() async throws {
        let (workspace, script, _) = make(
            text(#"{"token":"old"}"#), text("{}", 419), text(#"{"token":"new"}"#), text("", 302, to: "https://workspace.violakrd.com/clients-calendar/calendar"))
        try await workspace.http.put("tasks/5/complete", ["notes": .string("done")])
        let asked = await script.asked
        #expect(asked.map { $0.httpMethod ?? "GET" } == ["GET", "PUT", "GET", "PUT"])
        #expect(asked[3].value(forHTTPHeaderField: "X-CSRF-TOKEN") == "new")
    }

    @Test func aFailedChangeIsNeverRepeated() async throws {
        let (workspace, script, _) = make(text(#"{"token":"t"}"#), text(#"{"message":"Server Error"}"#, 500))
        await #expect(throws: WorkspaceError.server(500, "Server Error")) { try await workspace.http.post("tasks") }
        #expect(await script.asked.count == 2)
    }

    @Test func theServersOwnWordsReachThePerson() async {
        let words = "Choose a future date and time."
        let (workspace, _, _) = make(text(#"{"token":"t"}"#), text(#"{"message":"\#(words)","errors":{"time":["\#(words)"]}}"#, 422))
        await #expect(throws: WorkspaceError.invalid(words, fields: ["time": words])) { try await workspace.http.post("calendar/reminders") }
    }

    @Test func theHostsBrowserCheckIsSolvedOnceAndIsNotASignOut() async throws {
        let (workspace, _, solver) = make(text(checkPage), Answer(status: 200, body: try Fixtures.data("attendance")), text(checkPage), text(checkPage))
        #expect(try await workspace.attendanceToday().state == .ready)
        #expect(await solver.count == 1)
        await #expect(throws: WorkspaceError.browserCheck) { try await workspace.attendanceToday() }
    }

    @Test func aChangeThatMeetsTheBrowserCheckIsNotSentTwice() async {
        let (workspace, script, solver) = make(text(#"{"token":"t"}"#), text(checkPage))
        await #expect(throws: WorkspaceError.browserCheck) { try await workspace.http.post("workspace/feedback") }
        #expect(await script.asked.count == 2)
        #expect(await solver.count == 0)
    }

    @Test func signedOutIsToldApartFromEverythingElse() async {
        let (workspace, _, _) = make(text(#"{"message":"Unauthenticated."}"#, 401), text("", 302, to: "https://workspace.violakrd.com/clients-calendar/login"))
        await #expect(throws: WorkspaceError.signedOut) { try await workspace.session() }
        await #expect(throws: WorkspaceError.signedOut) { try await workspace.dashboard() }
        await #expect(throws: WorkspaceError.offline) { try await workspace.session() }
    }

    @Test func aMonthWithoutVideosLeadsToTheOneThatHasThemAndIsNoSignOut() async throws {
        let onward = text("", 302, to: "https://workspace.violakrd.com/clients-calendar/production-team/1?month=2026-12&page=1#production-row-1")
        let (workspace, script, _) = make(onward, Answer(status: 200, body: try Fixtures.html("production-month")), onward, onward)
        #expect(try await workspace.production(client: 1, month: "2027-01").month == "2026-12")
        #expect(await script.asked.last?.url?.absoluteString == "https://workspace.violakrd.com/clients-calendar/production-team/1?month=2026-12&page=1&workspace_embed=1&moved=1")
        // Two pages that point at each other end, and do not go round.
        await #expect(throws: WorkspaceError.unreadable) { try await workspace.production(client: 1, month: "2027-02") }
        #expect(await script.asked.count == 4)
    }

    @Test func aRowThatSomebodyElseSavedFirstKeepsBothChanges() async throws {
        let page = Answer(status: 200, body: try Fixtures.data("production-month"))
        let refused = text(#"{"message":"x","errors":{"version":["Someone else updated this row. Refresh the page before saving."]}}"#, 422)
        let (workspace, script, _) = make(
            Answer(status: 200, body: try Fixtures.html("production-month")), refused, page, text("", 302, to: "https://workspace.violakrd.com/clients-calendar/production-team/1"),
            page)
        await workspace.http.use(token: "t1")
        let month = try await workspace.production(client: 1, month: "2026-12")
        var start = RowDraft(month.rows[0])
        (start.version, start.posted) = (2, true)
        var draft = start
        draft.notes = "Shorter"
        #expect(try await workspace.save(draft, from: start, position: 1, in: month).rows[0].version == 3)
        let second = try #require(await script.asked.filter { $0.httpMethod == "PUT" }.last?.httpBody)
        let sent = try #require(try JSONSerialization.jsonObject(with: second) as? [String: Any])
        #expect(sent["notes"] as? String == "Shorter" && sent["version"] as? Int == 3 && sent["posted"] as? Bool == false)
    }

    @Test func aFileGoesInPartsAndALostPartIsSentAgain() async throws {
        let film = Data((0 ..< (1 << 20) + 10).map { UInt8($0 % 251) })
        let (workspace, script, _) = make(text(#"{"received":1048576,"asset":null}"#), text("busy", 503), text(#"{"received":1048586,"asset":{"id":77}}"#))
        await workspace.http.use(token: "t1")
        #expect(try await workspace.upload(AssetFile(Upload(name: "outro.mp4", type: "video/mp4", data: film)), to: 1, section: .videoOutro) == 77)
        let parts = await script.asked.compactMap(\.httpBody).map { String(decoding: $0, as: Unicode.ASCII.self) }
        func field(_ name: String, _ part: String) -> String? { part.components(separatedBy: "name=\"\(name)\"\r\n\r\n").last?.components(separatedBy: "\r\n").first }
        #expect(parts.map { field("offset", $0) } == ["0", "1048576", "1048576"])
        #expect(Set(parts.map { field("transfer", $0) }).count == 1 && field("category", parts[0]) == "Video Outro")
    }

    @Test func aFileThatTheServerRefusesIsNotSentAgain() async throws {
        let (workspace, script, _) = make(text(#"{"message":"x","errors":{"relative_path":["The folder path is invalid."]}}"#, 422))
        await workspace.http.use(token: "t1")
        await #expect(throws: WorkspaceError.invalid("The folder path is invalid.", fields: ["relative_path": "The folder path is invalid."])) {
            try await workspace.upload(AssetFile(Upload(name: "a.pdf", type: "application/pdf", data: Data([1, 2, 3]))), to: 1, section: .brief)
        }
        #expect(await script.asked.count == 1)
    }

    @Test func theBootAnswerOpensTheWorkspaceAndBringsTheToken() async throws {
        let (workspace, script, _) = make(Answer(status: 200, body: try Fixtures.data("boot")), text("{}"))
        #expect(try await workspace.boot().session?.body?.user?.name == "Rona Test")
        try await workspace.markAllRead()
        #expect(await script.asked.last?.value(forHTTPHeaderField: "X-CSRF-TOKEN") == "made-up-token")
    }

    @Test func onlySafeAddressesAreFollowed() {
        let http = WorkspaceHTTP(site: site, transport: Script([]), userAgent: "")
        #expect(http.resolve("/clients-calendar/a.webp")?.absoluteString == "https://workspace.violakrd.com/clients-calendar/a.webp")
        #expect(http.resolve("https://weatherkit.apple.com/logo.png") != nil)
        #expect(http.resolve("http://example.com/a.png") == nil && http.resolve("file:///etc/passwd") == nil && http.resolve("") == nil)
    }

    @Test func theLastHomeIsThereWithoutInternet() async throws {
        let shelf = Shelf()
        let first = Workspace(WorkspaceHTTP(site: site, transport: Script([Answer(status: 200, body: try Fixtures.html("dashboard"))]), userAgent: "", store: shelf))
        #expect(await first.keptStart().home == nil)
        _ = try await first.dashboard()
        let later = Workspace(WorkspaceHTTP(site: site, transport: Script([]), userAgent: "", store: shelf))
        #expect(await later.keptStart().home?.todayTasks.count == 3)
        await #expect(throws: WorkspaceError.offline) { try await later.dashboard() }
    }

    @Test func aScreenReadsWhatThePhoneKeptWithoutAskingAnybody() async throws {
        let shelf = Shelf(), page = Answer(status: 200, body: try Fixtures.html("clients")), data = Answer(status: 200, body: try Fixtures.data("clients"))
        let script = Script([page, data, text(#"{"message":"No."}"#, 403)])
        let workspace = Workspace(WorkspaceHTTP(site: site, transport: script, userAgent: "", store: shelf))
        // Nothing stays behind of a screen that did not ask for it.
        _ = try await workspace.clients()
        #expect(shelf.names.isEmpty)
        await #expect(throws: WorkspaceError.offline) { try await Kept.$mode.withValue(.replaying) { try await workspace.clients() } }
        _ = try await Kept.$mode.withValue(.saving) { try await workspace.clients() }
        #expect(try await Kept.$mode.withValue(.replaying) { try await workspace.clients() }.clients.count == 3)
        // Reading from the phone sends nothing, and a change cannot slip out with it.
        await #expect(throws: WorkspaceError.offline) { try await Kept.$mode.withValue(.replaying) { try await workspace.markAllRead() } }
        #expect(await script.asked.count == 2)
        // What somebody may not see any more does not stay on the phone.
        await #expect(throws: WorkspaceError.notAllowed("No.")) { try await Kept.$mode.withValue(.saving) { try await workspace.clients() } }
        #expect(shelf.names.isEmpty)
    }

    @Test func eachMonthIsKeptByItselfAndABrokenAnswerTakesNothingAway() async throws {
        let shelf = Shelf(), page = Answer(status: 200, body: try Fixtures.html("ios-calendar"))
        let workspace = Workspace(WorkspaceHTTP(site: site, transport: Script([page, text("{}"), text("{}")]), userAgent: "", store: shelf))
        _ = try await Kept.$mode.withValue(.saving) { try await workspace.calendar(year: 2026, month: 12) }
        await #expect(throws: WorkspaceError.offline) { try await Kept.$mode.withValue(.replaying) { try await workspace.calendar(year: 2026, month: 11) } }
        await #expect(throws: (any Error).self) { try await Kept.$mode.withValue(.saving) { try await workspace.calendar(year: 2026, month: 12) } }
        #expect(try await Kept.$mode.withValue(.replaying) { try await workspace.calendar(year: 2026, month: 12) }.month == 12)
    }

    @Test func signingUpSendsThePhotoWithTheCode() async throws {
        let (workspace, script, _) = make(text(#"{"token":"t1"}"#), text(#"{"message":"sent"}"#), text(#"{"ok":true}"#))
        try await workspace.signUp(name: " Rona Test ", email: " Rona@Example.com ", password: "a long password")
        try await workspace.confirmSignUp(code: "1234", photo: Data([1, 2, 3]))
        let asked = await script.asked
        let first = try JSONDecoder().decode([String: String].self, from: asked[1].httpBody ?? Data())
        #expect(first == ["name": "Rona Test", "email": "rona@example.com", "password": "a long password", "password_confirmation": "a long password"])
        #expect(asked[2].value(forHTTPHeaderField: "Content-Type")?.hasPrefix("multipart/form-data; boundary=viola-") == true)
        let form = String(decoding: asked[2].httpBody ?? Data(), as: UTF8.self)
        #expect(form.contains("name=\"code\"\r\n\r\n1234\r\n") && form.contains("filename=\"profile-photo.jpg\"") && form.hasSuffix("--\r\n"))
    }

    @Test func searchReadsTheItems() async throws {
        let (workspace, script, _) = make(
            text(#"{"items":[{"id":"client-1","title":"Cedar Cafe","subtitle":"Client","category":"Client Assets","url":"/clients-calendar/clients/1"}]}"#))
        #expect(try await workspace.search(" cedar ").map(\.title) == ["Cedar Cafe"])
        #expect(await script.asked[0].url?.query() == "q=cedar")
    }
}
