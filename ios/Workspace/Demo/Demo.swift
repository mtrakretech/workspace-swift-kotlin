#if DEBUG
import SwiftUI
import WorkspaceCore

/// Runs the app on the invented answers of `contract/fixtures`, for pictures of every screen without a server:
/// `VIOLA_FIXTURES=<folder> VIOLA_DEMO=<designer|admin|client|out|waiting> VIOLA_SCREEN=<screen>`. Release builds do not contain it.
enum Demo {
    static let settings = ProcessInfo.processInfo.environment
    static var screen: String? { settings["VIOLA_SCREEN"] }

    static var app: AppModel? {
        guard let folder = settings["VIOLA_FIXTURES"], let person = settings["VIOLA_DEMO"] else { return nil }
        let app = AppModel(transport: DemoTransport(folder: URL(filePath: folder), person: person), answers: SavedAnswers(), check: nil)
        app.hasUsedAccount = false
        app.waitingLink = switch screen {
        case "inbox": .open(.inbox)
        case "search": .open(.search)
        case "calendar": .open(.calendar)
        case "day": .calendarDay("2026-12-01")
        case "tools": .open(.tools)
        case "profile": .open(.profile)
        case "production": .open(.production)
        case "clients": .open(.clientAssets)
        case "client": .clientAssets(1)
        case "reports": .open(.reports)
        case "late-work": .open(.lateWork)
        case "screen-time": .open(.screenTime)
        case "activity-log": .open(.activityLog)
        case "work-time": .open(.teamAttendance)
        case "talk": .open(.attendanceRequests)
        case "passwords": .open(.passwords)
        case "support": .open(.support)
        case "feedback": .open(.feedback)
        case "services": .open(.services)
        case "packages": .open(.packages)
        case "notes": .open(.notes)
        case "inspiration": .open(.inspiration)
        case "logo-brief": .open(.logoBrief)
        case "social-brief": .open(.socialBrief)
        case "sponsor": .open(.liveSponsor)
        case "production-client": .productionClient(1, month: "2026-12")
        default: nil
        }
        return app
    }
}

private nonisolated struct DemoTransport: Transport {
    var folder: URL
    var person: String

    func send(_ request: URLRequest) async throws -> Answer {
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
        case _ where path.hasSuffix("meta-ads/campaigns"): return try file("campaigns")
        case _ where path.hasSuffix("meta-ads/report"): return try file("campaign")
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
