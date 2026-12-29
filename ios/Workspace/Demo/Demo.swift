#if DEBUG
import SwiftUI
import Synchronization
import WorkspaceCore

/// Runs the app on the invented answers of `contract/fixtures`, for pictures of every screen without a server:
/// `VIOLA_FIXTURES=<folder> VIOLA_DEMO=<designer|admin|client|out|waiting>`. With `VIOLA_TOUR="calendar notes"` it opens
/// those screens one after the other. When one is ready it leaves a file with its name in `VIOLA_TURN`, and goes on
/// when somebody has taken the picture and the file away. Release builds do not contain any of this.
enum Demo {
    private static let settings = ProcessInfo.processInfo.environment
    fileprivate nonisolated static let lastAnswer = Mutex(Date.now)

    static var app: AppModel? {
        guard let folder = settings["VIOLA_FIXTURES"], let person = settings["VIOLA_DEMO"] else { return nil }
        let app = AppModel(transport: DemoTransport(folder: URL(filePath: folder), person: person), answers: SavedAnswers(), check: nil)
        app.hasUsedAccount = false
        return app
    }

    static func tour(_ navigator: Navigator, _ app: AppModel) async {
        guard let screens = settings["VIOLA_TOUR"], let turn = settings["VIOLA_TURN"].map({ URL(filePath: $0) }) else { return }
        for screen in screens.split(separator: " ").map(String.init) {
            navigator.stacks = [:]
            navigator.tab = .home
            open(screen, navigator, app)
            let opened = Date.now
            // Everything has arrived, and the movement that came with it is over.
            while Date.now.timeIntervalSince(opened) < 3 || Date.now.timeIntervalSince(lastAnswer.withLock { $0 }) < 2.5 { try? await Task.sleep(for: .milliseconds(200)) }
            let mark = turn.appending(path: screen)
            try? Data().write(to: mark)
            while FileManager.default.fileExists(atPath: mark.path()) { try? await Task.sleep(for: .milliseconds(100)) }
        }
        try? Data().write(to: turn.appending(path: "end"))
    }

    private static func open(_ screen: String, _ navigator: Navigator, _ app: AppModel) {
        let areas: [String: Area] = [
            "inbox": .inbox, "search": .search, "calendar": .calendar, "tools": .tools, "profile": .profile, "production": .production, "clients": .clientAssets, "reports": .reports, "late-work": .lateWork,
            "screen-time": .screenTime, "activity-log": .activityLog, "work-time": .teamAttendance, "talk": .attendanceRequests, "passwords": .passwords, "support": .support, "feedback": .feedback, "services": .services,
            "packages": .packages, "notes": .notes, "inspiration": .inspiration, "logo-brief": .logoBrief, "social-brief": .socialBrief, "sponsor": .liveSponsor, "monthly-report": .monthlyReport, "bio": .bioLink, "branding": .brandingPresentation, "font": .fontStudio,
        ]
        let places: [String: (AppTab, [Place])] = [
            "logo-brief-sent": (.tools, [.logoBriefs, .logoBrief(id: "1")]), "logo-form": (.tools, [.logoForm]), "social-form": (.tools, [.socialForm]), "campaign": (.tools, [.sponsor, .campaign(id: "101", days: SponsorDays())]),
            "report-client": (.tools, [.monthlyReport, .reportClient(id: "old-lana")]), "personal": (.profile, [.personal]), "alerts": (.profile, [.alerts]), "my-reminders": (.profile, [.myReminders]), "story-archive": (.profile, [.storyArchive]), "clock": (.tools, [.clock]),
            "presentation": (.tools, [.branding, .presentation(id: "a1b2c3")]), "bio-profile": (.tools, [.bioPages, .bioPage(slug: "cedar-cafe")]), "bio-links": (.tools, [.bioPages, .bioPage(slug: "cedar-cafe")]), "bio-looks": (.tools, [.bioPages, .bioPage(slug: "cedar-cafe")]), "bio-numbers": (.tools, [.bioPages, .bioPage(slug: "cedar-cafe")]),
        ]
        let parts: [String: BioEditor.Part] = ["bio-links": .links, "bio-looks": .looks, "bio-numbers": .numbers]
        if case .signedIn(let person) = app.state { person.bio.editor("cedar-cafe").part = parts[screen] ?? .profile }
        if let area = areas[screen] { navigator.open(area) }
        else if let (tab, stack) = places[screen] { (navigator.stacks[tab], navigator.tab) = (stack, tab) }
        else if screen == "day" { app.waitingLink = .calendarDay("2026-12-01") }
        else if screen == "client" { app.waitingLink = .clientAssets(1) }
        else if screen == "production-client" { app.waitingLink = .productionClient(1, month: "2026-12") }
    }
}

private nonisolated struct DemoTransport: Transport {
    var folder: URL
    var person: String

    func send(_ request: URLRequest) async throws -> Answer {
        // The live marks are asked for again and again, and draw nothing.
        if request.url?.path().hasSuffix("workspace-live") == false { Demo.lastAnswer.withLock { $0 = .now } }
        let path = request.url?.path() ?? ""
        func file(_ name: String) throws -> Answer { Answer(status: 200, body: try Data(contentsOf: folder.appending(path: "\(name).json"))) }
        func text(_ text: String) -> Answer { Answer(status: 200, body: Data(text.utf8)) }
        /// The first read of a page is a web page with the data inside.
        func page(_ name: String) throws -> Answer {
            let data = String(decoding: try file(name).body, as: UTF8.self)
            return text("<div id=\"app\" data-page=\"\(data.replacingOccurrences(of: "&", with: "&amp;").replacingOccurrences(of: "\"", with: "&quot;"))\"></div>")
        }
        guard request.httpMethod == "GET" else { return text("{}") }
        switch path {
        case _ where path.hasSuffix("workspace/session"): return text(session)
        case _ where path.hasSuffix("/dashboard"): return try page("dashboard")
        case _ where path.hasSuffix("/calendar"): return try page("calendar")
        case _ where path.hasSuffix("/clients"): return try page("clients")
        case _ where path.contains("/clients/"): return try page("client")
        case _ where path.hasSuffix("/reports"): return try page("reports")
        case _ where path.hasSuffix("/late-work"): return try page("late-work")
        case _ where path.hasSuffix("/production-team"): return try page("production-board")
        case _ where path.contains("/production-team/"): return try page("production-month")
        case _ where path.hasSuffix("attendance/today"): return try file("attendance")
        case _ where path.contains("/weather/"): return try file("weather")
        case _ where path.hasSuffix("notifications/inbox"): return try file("inbox")
        case _ where path.hasSuffix("section-updates"): return try file("section-updates")
        case _ where path.hasSuffix("card-order"): return text(#"{"order":[]}"#)
        case _ where path.hasSuffix("workspace/reminders"): return try file("reminder-history")
        case _ where path.hasSuffix("attendance/team-today"): return try file("team-today")
        case _ where path.hasSuffix("attendance/requests"): return try file("attendance-requests")
        case _ where path.hasSuffix("requests/chat"): return try file("attendance-chat")
        case _ where path.hasSuffix("attendance/manage"): return try file("attendance-manage")
        case _ where path.hasSuffix("workspace/passwords"): return try file("passwords")
        case _ where path.hasSuffix("workspace/support"): return try file("support")
        case _ where path.hasSuffix("workspace/feedback"): return try file("feedback")
        case _ where path.hasSuffix("workspace/notes"): return try file("notes")
        case _ where path.hasSuffix("workspace/inspiration"): return try file("inspiration")
        case _ where path.hasSuffix("logo-brief/api/admin/submissions"): return try file("logo-briefs")
        case _ where path.contains("logo-brief/api/admin/submissions/"): return try file("logo-brief")
        case _ where path.hasSuffix("admin/form-links"): return try file("form-links")
        case _ where path.hasSuffix("workspace/social-briefs"): return try file("social-briefs")
        case _ where path.contains("workspace/social-briefs/"): return try file("social-brief")
        case _ where path.hasSuffix("monthly-report/api/workspace"): return try file("report-studio")
        case _ where path.hasSuffix("workspace/report-catalog"): return try file("report-catalog")
        case _ where path.hasSuffix("api/scoped-reports"): return try file("scoped-reports")
        case _ where path.hasSuffix("monthly-report/api/keys"): return text(#"{"count":2}"#)
        case _ where path.hasSuffix("meta-ads/campaigns"): return try file("campaigns")
        case _ where path.hasSuffix("meta-ads/report"): return try file("campaign")
        case _ where path.hasSuffix("workspace/fonts"): return text(#"{"files":[{"id":"1","name":"Cedar Sans Bold.ttf"}]}"#)
        case _ where path.hasSuffix("branding-presentation/api.php"):
            let query = request.url?.query() ?? ""
            if query.contains("action=list") { return try file("branding") }
            return query.contains("action=detail") ? try file("branding-detail") : text(#"{"links":[]}"#)
        case _ where path.hasSuffix("bio-link/api/admin/profiles"): return try file("bio-pages")
        case _ where path.hasSuffix("bio-link/api/profile"): return try file("bio-page")
        case _ where path.hasSuffix("bio-link/api/admin/client-logos"): return try file("bio-clients")
        case _ where path.hasSuffix("bio-link/api/admin/stats"): return try file("bio-stats")
        case _ where path.hasSuffix("activity/tracker"): return try file("screen-time")
        case _ where path.hasSuffix("activity-logs/feed"):
            struct Page: Decodable { struct Props: Decodable { var logs: JSON }; var props: Props }
            let logs = try JSONDecoder().decode(Page.self, from: try file("activity-logs").body).props.logs
            return Answer(status: 200, body: try JSONEncoder().encode(["logs": logs]))
        case _ where path.hasSuffix("/activity-logs"): return try page("activity-logs")
        case _ where path.hasSuffix("workspace-live"): return text(#"{"areas":{}}"#)
        default: return Answer(status: 404, body: Data())
        }
    }

    private var session: String {
        func user(_ type: String, _ role: String, _ name: String, clock: String = "\"7\"", permissions: String = "") -> String {
            """
            {"user":{"id":7,"email":"rona@example.com","name":"\(name)","jobTitle":"Graphic designer","attendanceEmployeeId":\(clock),
             "roles":["\(role)"],"permissions":[\(permissions)],"accountType":"\(type)"},"pending":false}
            """
        }
        return switch person {
        case "admin": user("super-admin", "super-admin", "Karo Test")
        case "client": user("client", "client", "Cedar Cafe", clock: "null", permissions: "\"workspace-reports-view\"")
        case "waiting": #"{"user":null,"pending":true,"pendingUser":{"name":"Lana Test"},"administrator":{"name":"Karo Test"}}"#
        case "out": #"{"user":null,"pending":false}"#
        default: user("employee", "designer", "Rona Test")
        }
    }
}
#endif
