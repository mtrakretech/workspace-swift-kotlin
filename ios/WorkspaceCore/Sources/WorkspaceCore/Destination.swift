import Foundation

/// Where an alert, a link or a reminder card leads.
public enum Destination: Equatable, Sendable {
    case open(Area)
    case story(Int)
    case supportThread(String)
    /// At one of its messages when one is named.
    case chat(String, message: String? = nil)
    /// People who signed up and wait for an administrator.
    case approvals
    /// Home, with this reminder in view when one is named. `r12` is a calendar reminder and `t5` a task's.
    case reminders(String?)
    case calendarDay(String?)
    case productionClient(Int, month: String?)
    case clientAssets(Int)
    /// Nothing in the app fits, so the notification centre opens, as on the website.
    case unknown

    private static let home = URL(string: "https://workspace.violakrd.com/")!
    private static let tools: [String: Area] = [
        "stories": .home, "inspiration": .inspiration, "logo-branding-brief": .logoBrief, "social-media-brief": .socialBrief,
        "feedback": .feedback, "attendance-requests": .attendanceRequests, "password-manager": .passwords
    ]

    /// Only our own addresses lead anywhere. Everything else is ``unknown``, whatever it contains.
    public init(_ link: String?) {
        self = .unknown
        guard let link, !link.isEmpty else { return }
        if let card = link.wholeMatch(of: /viola:\/\/reminder\/([rt][0-9]{1,18})/) {
            self = .reminders(String(card.1))
            return
        }
        guard let url = URL(string: link, relativeTo: Self.home)?.absoluteURL, url.scheme == "https", url.host() == Self.home.host(),
            let parts = URLComponents(url: url, resolvingAgainstBaseURL: false)
        else { return }
        let query = Dictionary((parts.queryItems ?? []).map { ($0.name, $0.value ?? "") }) { first, _ in first }
        guard url.path().isEmpty || url.path() == "/" else {
            self = Self.calendarApp(url, query)
            return
        }
        if let inner = query["destination"] {
            if !inner.contains("destination=") { self = Destination(inner) }
        } else if let story = query["story"].flatMap({ Int($0) }) {
            self = .story(story)
        } else if let thread = query["support"], !thread.isEmpty {
            self = .supportThread(thread)
        } else if let chat = query["chat"], !chat.isEmpty {
            self = .chat(chat, message: query["message"].flatMap { $0.isEmpty ? nil : $0 })
        } else if query["approvals"] == "1" {
            self = .approvals
        } else if let tool = query["tool"] {
            if let area = Self.tools[tool] { self = .open(area) }
        } else if query.isEmpty {
            self = .open(.home)
        }
    }

    private static func calendarApp(_ url: URL, _ query: [String: String]) -> Destination {
        let parts = url.path().split(separator: "/").map(String.init)
        guard parts.first == "clients-calendar" else { return .unknown }
        let id = parts.count > 2 ? Int(parts[2]) : nil
        return switch parts.count > 1 ? parts[1] : "dashboard" {
        case "dashboard": url.fragment()?.hasPrefix("reminder") == true ? .reminders(nil) : .open(.home)
        case "calendar": .calendarDay(query["date"])
        case "production-team": id.map { .productionClient($0, month: query["month"]) } ?? .open(.production)
        case "reports": .open(parts.count > 2 && parts[2] == "late-work" ? .lateWork : .reports)
        case "clients": id.map { .clientAssets($0) } ?? .open(.clientAssets)
        case "users": query["approvals"] == "1" ? .approvals : .open(.users)
        case "roles": .open(.roles)
        case "spaces": .open(.spaces)
        case "activity-logs": .open(.activityLog)
        default: .unknown
        }
    }
}
