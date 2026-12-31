#if DEBUG
import SwiftUI
import Synchronization
import WorkspaceCore

/// Runs the app on the invented answers of `contract/fixtures`, for pictures of every screen without a server:
/// `VIOLA_FIXTURES=<folder> VIOLA_DEMO=<designer|admin|client|out|waiting>`. With `VIOLA_TOUR="calendar notes"` it opens
/// those screens one after the other. When one is ready it leaves a file with its name in `VIOLA_TURN`, and goes on
/// when somebody has taken the picture and the file away. `VIOLA_SLOW=1.5` lets every answer take that many seconds, as on
/// a weak connection, `VIOLA_KEPT=1` starts with what the last start kept, and `VIOLA_TIMES=<file>` writes down when each
/// screen had something to show and how long the main thread stood still. Release builds do not contain any of this.
enum Demo {
    private static let settings = ProcessInfo.processInfo.environment
    fileprivate nonisolated static let lastAnswer = Mutex(Date.now)

    /// Without it every start is a first one, so the pictures of one person never show another's pages.
    nonisolated static let startsWithKept = ProcessInfo.processInfo.environment["VIOLA_KEPT"] != nil
    fileprivate nonisolated static let slowness = ProcessInfo.processInfo.environment["VIOLA_SLOW"].flatMap(Double.init) ?? 0

    /// `VIOLA_CAMERA=1`: the simulator has no camera, so a gray picture stands in for it and the button can be tried.
    static let pretendsCamera = settings["VIOLA_CAMERA"] != nil
    static func photo(_ what: String) -> UIImage {
        print("camera: \(what)")
        return UIGraphicsImageRenderer(size: CGSize(width: 1080, height: 1920)).image { UIColor.darkGray.setFill(); $0.fill(CGRect(x: 0, y: 0, width: 1080, height: 1920)) }
    }

    // MARK: The stopwatch

    private static let times = settings["VIOLA_TIMES"].map { URL(filePath: $0) }
    private static var watch: Watch?

    /// Seconds since the phone started this app.
    private static var sinceStart: Double {
        var info = kinfo_proc(), size = MemoryLayout<kinfo_proc>.stride, name = [CTL_KERN, KERN_PROC, KERN_PROC_PID, getpid()]
        guard sysctl(&name, 4, &info, &size, nil, 0) == 0 else { return 0 }
        let start = info.kp_proc.p_starttime
        return Date.now.timeIntervalSince1970 - Double(start.tv_sec) - Double(start.tv_usec) / 1e6
    }

    fileprivate static var work: Double { Double(clock_gettime_nsec_np(CLOCK_THREAD_CPUTIME_ID)) / 1e6 }

    static func time(_ what: String) {
        guard let times else { return }
        if watch == nil { watch = Watch() }
        // The second number is the work of the main thread so far. Other programs on the Mac do not change it.
        let line = Data("\(String(format: "%7.3f %6.0f", sinceStart, work))  \(what)\n".utf8)
        if let file = try? FileHandle(forWritingTo: times) { _ = try? file.seekToEnd(); try? file.write(contentsOf: line); try? file.close() } else { try? line.write(to: times) }
    }

    /// Notes every moment in which the screen could not move for longer than three pictures.
    private final class Watch: NSObject {
        private var last = CACurrentMediaTime(), before = Demo.work
        override init() {
            super.init()
            CADisplayLink(target: self, selector: #selector(tick)).add(to: .main, forMode: .common)
        }
        @objc private func tick(_ link: CADisplayLink) {
            let now = CACurrentMediaTime(), gap = now - last
            last = now
            if gap > 0.05 { Demo.time("    stood still for \(Int(gap * 1000)) ms, \(Int(Demo.work - before)) of them at work"); last = CACurrentMediaTime() }
            before = Demo.work
        }
    }

    static var transport: (any Transport)? {
        guard let folder = settings["VIOLA_FIXTURES"], let person = settings["VIOLA_DEMO"] else { return nil }
        return DemoTransport(folder: URL(filePath: folder), person: person)
    }

    static var app: AppModel? {
        guard let transport else { return nil }
        if !startsWithKept { SavedAnswers().clear() }
        let app = AppModel(transport: transport, answers: SavedAnswers(), check: nil)
        app.hasUsedAccount = false
        return app
    }

    /// The cards of the Lock Screen, drawn inside the app because a picture of the Lock Screen cannot be asked for.
    @Observable final class Cards {
        var isShown = false; var story: StoryStart?; var isFiltering = false; var focus: CalendarFocus?; var homePart: String?; var isFinishing = false
        var folder: Int?; var isFolderHeld = false; var part: String?; var picks: String?; var reports = ""
    }
    static let cards = Cards()

    /// "reports-900" scrolls Reports down, and "reports-month" goes one month back.
    static func walk(_ model: ReportsModel, _ scroll: (CGFloat) -> Void) async {
        guard cards.reports.hasPrefix("reports-") else { return }
        try? await Task.sleep(for: .seconds(1.5))
        if let y = Double(cards.reports.dropFirst(8)) { scroll(y) } else { model.choose(model.range.step(-1)) }
    }

    /// A logo wider than it is high, so a picture shows when one is cut. It stands in for every logo of the invented clients.
    static func picture(_ address: String?) -> UIImage? {
        guard settings["VIOLA_DEMO"] != nil, address?.contains("cedar") == true else { return nil }
        return UIGraphicsImageRenderer(size: CGSize(width: 420, height: 220)).image { page in
            UIColor(red: 0.96, green: 0.77, blue: 0.45, alpha: 1).setStroke()
            let frame = UIBezierPath(rect: CGRect(x: 5, y: 5, width: 410, height: 210))
            frame.lineWidth = 10
            frame.stroke()
            ("CEDAR" as NSString).draw(at: CGPoint(x: 44, y: 60), withAttributes: [.font: UIFont.systemFont(ofSize: 92, weight: .heavy), .foregroundColor: UIColor.white])
        }
    }

    static var isOn: Bool { settings["VIOLA_DEMO"] != nil }

    /// Invented icons: a whole square, and dark lines on nothing. Every other site has none. A picture never asks a website.
    static func siteIcon(_ site: URL) -> SiteIcon? {
        guard let host = site.host(), host.hasPrefix("studio") || host.hasPrefix("photos") else { return nil }
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        let isWhole = host.hasPrefix("studio")
        let data = UIGraphicsImageRenderer(size: CGSize(width: 192, height: 192), format: format).pngData { page in
            if isWhole {
                UIColor(red: 0.24, green: 0.36, blue: 0.95, alpha: 1).setFill()
                page.fill(CGRect(x: 0, y: 0, width: 192, height: 192))
            }
            (isWhole ? UIColor.white : UIColor.black).setStroke()
            let ring = UIBezierPath(ovalIn: CGRect(x: 48, y: 48, width: 96, height: 96))
            ring.lineWidth = 22
            ring.stroke()
        }
        return SiteIcon(data)
    }

    /// The invented photos and the film of `contract/fixtures/stories`, named as the ones that came ahead: "303-media.mp4".
    nonisolated static func story(_ name: String) -> URL? {
        let settings = ProcessInfo.processInfo.environment
        guard settings["VIOLA_DEMO"] != nil, let folder = settings["VIOLA_FIXTURES"].map({ URL(filePath: $0).appending(path: "stories") }) else { return nil }
        return ((try? FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil)) ?? []).first { $0.deletingPathExtension().lastPathComponent == name }
    }

    static func tour(_ navigator: Navigator, _ app: AppModel) async {
        guard let screens = settings["VIOLA_TOUR"], let turn = settings["VIOLA_TURN"].map({ URL(filePath: $0) }) else { return }
        // The phone still opens the app while the first screen is ready already.
        var least = 9.0
        for screen in screens.split(separator: " ").map(String.init) {
            navigator.stacks = [:]
            navigator.tab = .home
            time("open \(screen)")
            // What iOS starts while the app is closed. The simulator never does it by itself.
            // Signs out while the pages behind Home are still on their way.
            if screen == "sign-out" { try? await Task.sleep(for: .seconds(2)); return app.signOut() }
            if screen == "closed" { await Ahead.whileClosed(app); time("  fetched while closed") }
            open(screen, navigator, app)
            let opened = Date.now
            // Everything has arrived, and the movement that came with it is over.
            while Date.now.timeIntervalSince(opened) < least || Date.now.timeIntervalSince(lastAnswer.withLock { $0 }) < 2.5 { try? await Task.sleep(for: .milliseconds(200)) }
            least = screen.hasPrefix("reports") ? 6 : 3
            let mark = turn.appending(path: screen)
            try? Data().write(to: mark)
            while FileManager.default.fileExists(atPath: mark.path()) { try? await Task.sleep(for: .milliseconds(100)) }
        }
        try? Data().write(to: turn.appending(path: "end"))
    }

    /// The same for the screens before somebody is in: `VIOLA_TOUR="welcome signIn signUp"`.
    static func tour(_ show: (String) -> Void) async {
        guard let screens = settings["VIOLA_TOUR"], let turn = settings["VIOLA_TURN"].map({ URL(filePath: $0) }) else { return }
        for (place, screen) in screens.split(separator: " ").map(String.init).enumerated() {
            show(screen)
            try? await Task.sleep(for: .seconds(place == 0 ? 9 : 3))
            let mark = turn.appending(path: screen)
            try? Data().write(to: mark)
            while !Task.isCancelled, FileManager.default.fileExists(atPath: mark.path()) { try? await Task.sleep(for: .milliseconds(100)) }
        }
    }

    private static func open(_ screen: String, _ navigator: Navigator, _ app: AppModel) {
        let areas: [String: Area] = [
            "inbox": .inbox, "search": .search, "calendar": .calendar, "tools": .tools, "profile": .profile, "production": .production, "clients": .clientAssets,
            "clients-open": .clientAssets, "clients-press": .clientAssets,
            "reports": .reports, "late-work": .lateWork,
            "screen-time": .screenTime, "activity-log": .activityLog, "work-time": .teamAttendance, "talk": .attendanceRequests, "passwords": .passwords,
            "password-accounts": .passwords, "password-one": .passwords, "password-another": .passwords, "password-found": .passwords, "talk-new": .attendanceRequests,
            "talk-day": .attendanceRequests, "support": .support,
            "feedback": .feedback, "services": .services,
            "packages": .packages, "notes": .notes, "inspiration": .inspiration, "logo-brief": .logoBrief, "social-brief": .socialBrief, "sponsor": .liveSponsor,
            "monthly-report": .monthlyReport, "bio": .bioLink, "branding": .brandingPresentation, "font": .fontStudio, "users": .users, "roles": .roles,
            "announcements": .announcements, "story-settings": .storySettings, "seo": .seo, "telegram": .telegram, "calendar-settings": .calendarSettings, "storage": .storage
        ]
        let places: [String: (AppTab, [Place])] = [
            "logo-brief-sent": (.tools, [.logoBriefs, .logoBrief(id: "1")]), "logo-form": (.tools, [.logoForm]), "social-form": (.tools, [.socialForm]),
            "campaign": (.tools, [.sponsor, .campaign(id: "101", days: SponsorDays())]),
            "report-client": (.tools, [.monthlyReport, .reportClient(id: "old-lana")]), "personal": (.profile, [.personal]), "about": (.profile, [.about]), "alerts": (.profile, [.alerts]),
            "alert-sounds": (.profile, [.alerts, .alertSounds]), "reminder-card": (.profile, [.alerts]), "my-reminders": (.profile, [.myReminders]),
            "story-archive": (.profile, [.storyArchive]), "clock": (.tools, [.clock]), "clock-form": (.tools, [.clock]), "clock-time": (.tools, [.clock]), "work-totals": (.tools, [.workTime, .workTotals]),
            "spaces": (.calendar, [.spaces]), "board": (.calendar, [.spaces, .space(id: 4, name: "January ideas")]), "assistant": (.chats, [.violaAI]),
            "chats": (.chats, []), "chat-files": (.chats, [.chat(id: "files")]),
            "assistant-talk": (.chats, [.violaAI]), "assistant-notes": (.chats, [.violaAI, .assistantNotes]),
            "assistant-admin": (.chats, [.violaAI, .assistantAdmin]), "assistant-models": (.chats, [.violaAI, .assistantAdmin, .assistantPart(.models)]),
            "assistant-use": (.chats, [.violaAI, .assistantAdmin, .assistantPart(.use)]),
            "daily": (.profile, [.dailyMessages]), "mail": (.profile, [.mailSettings]), "presentation": (.tools, [.branding, .presentation(id: "a1b2c3")]),
            "bio-profile": (.tools, [.bioPages, .bioPage(slug: "cedar-cafe")]), "bio-links": (.tools, [.bioPages, .bioPage(slug: "cedar-cafe")]),
            "bio-looks": (.tools, [.bioPages, .bioPage(slug: "cedar-cafe")]), "bio-numbers": (.tools, [.bioPages, .bioPage(slug: "cedar-cafe")])
        ]
        let parts: [String: BioEditor.Part] = ["bio-links": .links, "bio-looks": .looks, "bio-numbers": .numbers]
        if case .signedIn(let person) = app.state { person.bio.editor("cedar-cafe").part = parts[screen] ?? .profile }
        app.pretendUpdate(screen == "update")
        (cards.story, cards.isFiltering) = (nil, screen == "calendar-clients")
        // "calendar-reels" and the others: that figure is pressed, and the page stands at its end.
        cards.focus = !cards.isFiltering && screen.hasPrefix("calendar-") ? CalendarFocus(rawValue: String(screen.dropFirst(9))) : nil
        if cards.focus != nil { return navigator.open(.calendar) }
        // The lower parts of Home, for which Home must be open already, and the question that comes before work is marked as done.
        (cards.homePart, cards.isFinishing) = (["home-days": "reminders", "home-numbers": "numbers"][screen], screen == "day-finish")
        // The folder is pressed when the list has come. "clients-open" lets it stay open for the picture,
        // and "clients-press" goes into the client and comes back.
        (cards.folder, cards.isFolderHeld) = (nil, screen == "clients-open")
        if screen == "clients-open" || screen == "clients-press" {
            Task {
                try? await Task.sleep(for: .seconds(5))
                cards.folder = 1
                guard screen == "clients-press" else { return }
                try? await Task.sleep(for: .seconds(2.5))
                navigator.back()
            }
        }
        (cards.part, cards.picks) = (screen, ["talk-day": "First day", "clock-time": "Arrival"][screen])
        if screen == "story-viewer" || screen == "story-camera", case .signedIn(let person) = app.state, let feed = person.home.value?.stories {
            person.poster.start = screen == "story-camera" ? StoryPoster.Start(feed: feed) : nil
            if screen == "story-viewer" { cards.story = StoryStart(feed: feed, person: 9) }
            return
        }
        if screen.hasPrefix("story-editor"), case .signedIn(let person) = app.state, let feed = person.home.value?.stories {
            var draft = StoryDraft()
            (draft.caption, draft.words.back, draft.words.y) = ("Winter menu", 1, 24)
            draft.stickers = [.init("badge", "COFFEE FIRST ☕", y: 52, look: 3), .init("badge", "نوێ", x: 72, y: 34, look: 0)]
            let tools: [String: StoryEditorModel.Tool] = ["story-editor-words": .words, "story-editor-stickers": .stickers, "story-editor-sound": .sound]
            if screen == "story-editor-words" { draft = StoryDraft() }
            person.poster.start = .init(feed: feed, draft: draft, tool: tools[screen])
            return
        }
        if case .signedIn(let person) = app.state { person.poster.start = nil }
        if screen == "assistant-talk", case .signedIn(let person) = app.state { Task { await person.assistant.open("t1") } }
        cards.isShown = screen == "reminder-card"
        if screen != "search" { navigator.closeSearch() }
        cards.reports = screen
        if let area = areas[screen] ?? (screen.hasPrefix("reports-") ? .reports : nil) {
            navigator.open(area)
            if area == .search { navigator.searchWords = "cedar" }
        } else if let (tab, stack) = places[screen] {
            (navigator.stacks[tab], navigator.tab) = (stack, tab)
        } else if screen == "day" || screen == "day-finish" {
            app.waitingLink = .calendarDay("2026-12-29")
        } else if screen == "client" {
            app.waitingLink = .clientAssets(1)
        } else if screen == "production-client" {
            app.waitingLink = .productionClient(1, month: "2026-12")
        } else if ["production-jump", "production-finish", "production-end"].contains(screen), case .signedIn(let person) = app.state {
            navigator.open(.production)
            Task {
                try? await Task.sleep(for: .seconds(3))
                // As a press on a card of a queue, and then as one on "Posted". The invented server answers with the old row.
                let board = person.production.board.value
                person.production.aim = screen == "production-end" ? board?.pendingPosting.first : board?.pendingEditing.first
                navigator.open(.clientProduction(id: 1, month: "2026-12"))
                guard screen == "production-finish" else { return }
                try? await Task.sleep(for: .seconds(4))
                let client = person.production.client(1, month: "2026-12")
                client.month?.rows.first { $0.position == 2 }.flatMap(client.editor)?.change { $0.posted = true }
            }
        }
    }
}

private nonisolated struct DemoTransport: Transport {
    var folder: URL
    var person: String

    func send(_ request: URLRequest) async throws -> Answer {
        if Demo.slowness > 0 { try await Task.sleep(for: .seconds(Demo.slowness)) }
        // The live marks are asked for again and again, and draw nothing.
        if request.url?.path().hasSuffix("workspace-live") == false { Demo.lastAnswer.withLock { $0 = .now } }
        let path = request.url?.path() ?? ""
        func file(_ name: String) throws -> Answer { Answer(status: 200, body: try Data(contentsOf: folder.appending(path: "\(name).json"))) }
        func text(_ text: String) -> Answer { Answer(status: 200, body: Data(text.utf8)) }
        /// The first read of a page is a web page with the data inside.
        func page(_ name: String, days: String? = nil) throws -> Answer {
            if let days, case .object(var whole) = try JSONDecoder().decode(JSON.self, from: file(name).body), case .object(let props)? = whole["props"] {
                // The work of the three days in every state, in place of the few pieces the tests read.
                whole["props"] = .object(props.merging(try JSONDecoder().decode([String: JSON].self, from: file(days).body)) { $1 })
                let body = try JSONEncoder().encode(whole)
                if request.value(forHTTPHeaderField: "X-Inertia") != nil { return Answer(status: 200, body: body) }
                return text(
                    "<div id=\"app\" data-page=\"\(String(decoding: body, as: UTF8.self).replacingOccurrences(of: "&", with: "&amp;").replacingOccurrences(of: "\"", with: "&quot;"))\"></div>"
                )
            }
            if request.value(forHTTPHeaderField: "X-Inertia") != nil { return try file(name) }
            let data = String(decoding: try file(name).body, as: UTF8.self)
            return text("<div id=\"app\" data-page=\"\(data.replacingOccurrences(of: "&", with: "&amp;").replacingOccurrences(of: "\"", with: "&quot;"))\"></div>")
        }
        guard request.httpMethod == "GET" else { return text("{}") }
        // Viola AI has a service of its own. One file holds its answers.
        if path.hasPrefix("/api/") || path.hasSuffix("ai-directory") || request.url?.query() == "for=ai" {
            let name = path.hasSuffix("ai-directory") ? "directory" : path.hasPrefix("/api/") ? String(path.dropFirst(5)) : "work-clients"
            let all = try JSONDecoder().decode([String: JSON].self, from: try file("assistant").body)
            guard let answer = all[name] else { return Answer(status: 404, body: Data()) }
            return Answer(status: 200, body: try JSONEncoder().encode(answer))
        }
        switch path {
        case _ where path.hasSuffix("workspace/session"): return text(session)
        // Put such a file into a copy of the fixtures to try the card about a new version. Without it there is no answer.
        case _ where path.hasSuffix("app-versions.json"): return try file("app-versions")
        case _ where path.hasSuffix("workspace/chats/storage"): return text("{\"people\":[\((1 ... 60).map { "{\"id\":\($0),\"gb\":\($0.isMultiple(of: 2) ? 120 : 50)}" }.joined(separator: ","))]}")
        case _ where path.hasSuffix("workspace/csrf"): return text(#"{"token":"demo"}"#)
        case _ where path.hasSuffix("/dashboard"): return try page("dashboard", days: "ios-home-days")
        case _ where path.hasSuffix("/calendar"): return try page("ios-calendar")
        case _ where path.hasSuffix("/clients"): return try page("clients")
        case _ where path.contains("/clients/"): return try page("client")
        case _ where path.hasSuffix("/reports"): return try page(request.url?.query()?.contains("month=2026-11") == true ? "reports-before" : "reports")
        case _ where path.hasSuffix("/late-work"): return try page("late-work")
        case _ where path.hasSuffix("/production-team"): return try page("ios-production-board")
        case _ where path.contains("/production-team/"):
            let answer = try page("ios-production-month")
            guard request.httpMethod == "GET", request.url?.query()?.contains("page=2") == true else { return answer }
            // The same rows again, as those of the second page.
            var words = String(decoding: answer.body, as: UTF8.self)
            for mark in ["\"", "&quot;"] {
                words = words.replacing(try Regex("(\(mark)page\(mark): ?)1(?=[,}])", as: (Substring, Substring).self)) { "\($0.output.1)2" }
                words = words.replacing(try Regex("(\(mark)position\(mark): ?)([0-9]+)", as: (Substring, Substring, Substring).self)) { "\($0.output.1)2\($0.output.2)" }
            }
            return text(words)
        case _ where path.hasSuffix("attendance/today"): return try file("attendance")
        case _ where path.contains("/weather/"): return try file("ios-weather")
        case _ where path.hasSuffix("notifications/inbox"): return try file("ios-inbox")
        case _ where path.hasSuffix("workspace/search"):
            return text(
                #"{"items":[{"id":"client-1","title":"Cedar Cafe","subtitle":"Client","url":"/clients-calendar/clients/1","category":"Client Assets"},{"id":"task-4","title":"Cedar Cafe","subtitle":"Reel, 28 December","url":"/clients-calendar/calendar?date=2026-12-28","category":"Calendar"},{"id":"idea-2","title":"بیرۆکەی ڕیلی زستانە بۆ قاوە","subtitle":"Inspiration","url":"/clients-calendar/dashboard","category":"Inspiration"}]}"#
            )
        case _ where path.hasSuffix("section-updates"): return try file("section-updates")
        case _ where path.hasSuffix("card-order"): return text(#"{"order":[]}"#)
        case _ where path.hasSuffix("workspace/reminders"): return try file("ios-reminder-history")
        case _ where path.hasSuffix("attendance/team-today"): return try file("team-today")
        case _ where path.hasSuffix("attendance/requests"): return try file("ios-attendance-requests")
        case _ where path.hasSuffix("requests/chat"): return try file("ios-attendance-chat")
        case _ where path.hasSuffix("attendance/manage"):
            // Days that are over differ from each other, so the totals of a month have something to show.
            guard let day = Day(request.url?.query()?.replacingOccurrences(of: "date=", with: "")), day < Day(at: .now) else { return try file("ios-attendance-manage") }
            let records = ["7", "9"].enumerated().map { place, id in
                #"{"employee_id":"\#(id)","arrival":"\#(day)T10:03:00","departure":"\#(day)T18:20:00","seconds":\#(25_200 + (day.day * (place + 3) % 7) * 1500),"status":"Checked out"}"#
            }
            let people = #""employees":[{"employee_id":"7","name":"Karo"},{"employee_id":"9","name":"Lana Test"}]"#
            return text("{\(people),\"records\":[\(day.weekday == 6 ? "" : records.joined(separator: ","))]}")
        case _ where path.hasSuffix("workspace/passwords"): return try file("ios-passwords-many")
        case _ where path.hasSuffix("workspace/support"): return try file("ios-support")
        case _ where path.hasSuffix("workspace/feedback"): return try file("ios-feedback")
        case _ where path.hasSuffix("workspace/notes"): return try file("notes")
        case _ where path.hasSuffix("workspace/inspiration"): return try file("ios-inspiration")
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
        case _ where path.hasSuffix("notification-sounds/list"): return try file("alert-sounds")
        case _ where path.hasSuffix("settings/telegram"): return try page("ios-telegram")
        case _ where path.hasSuffix("clients-calendar/settings"): return try page("ios-calendar-settings")
        case _ where path.hasSuffix("/spaces"): return try page("ios-spaces")
        case _ where path.contains("/spaces/"): return try page("ios-space")
        case _ where path.hasSuffix("/users"): return try page("ios-users")
        case _ where path.hasSuffix("/roles"): return try page("ios-roles")
        case _ where path.hasSuffix("approval-requests"): return text(#"{"users":[{"id":10,"name":"Lana Test","email":"lana@example.com"}]}"#)
        case _ where path.hasSuffix("attendance/employees"): return text(#"{"employees":[{"employee_id":"7","name":"Rona Test"},{"employee_id":"9","name":"Dilan Test"}]}"#)
        case _ where path.hasSuffix("workspace/mail-settings"): return try file("ios-mail-settings")
        case _ where path.hasSuffix("notifications/campaigns"): return try file(request.url?.query()?.contains("id=") == true ? "announcement-reach" : "ios-announcements")
        case _ where path.hasSuffix("notifications/daily-settings"): return try file("ios-daily-messages")
        case _ where path.hasSuffix("notifications/reminder-settings"): return text(#"{"title":"Reminder","message":"{client} · {note}","sound":"chime","push":true}"#)
        case _ where path.hasSuffix("notifications/delivery-health"): return text(#"{"devices":{"apple":9,"android":6,"web":4},"queued":0,"failed":1,"recent":[]}"#)
        case _ where path.hasSuffix("stories/archive"):
            struct One: Decodable { var stories: JSON }
            struct People: Decodable { var people: [One] }
            struct Page<Stories: Decodable>: Decodable { struct Props: Decodable { var stories: Stories }; var props: Props }
            let home = try file("dashboard").body
            let feed = try JSONDecoder().decode(Page<JSON>.self, from: home).props.stories
            let people = try JSONDecoder().decode(Page<People>.self, from: home).props.stories.people
            return Answer(status: 200, body: try JSONEncoder().encode(["feed": feed, "stories": people.first?.stories ?? .list([])]))
        case _ where path.hasSuffix("stories/music"):
            return text(
                #"{"tracks":[{"id":1,"title":"Slow Morning","artist":"Test Band","seconds":142,"image":null,"saved":true},{"id":2,"title":"گۆرانی تاقیکردنەوە","artist":"Karo Test","seconds":96,"image":null,"saved":false},{"id":3,"title":"Cinnamon","artist":"Lana Test","seconds":31,"image":null,"saved":false}],"limited":false}"#
            )
        case _ where path.hasSuffix("stories/people"): return text(#"{"users":[{"id":3,"name":"Karo Test","avatar":null}]}"#)
        case _ where path.hasSuffix("stories/settings"): return try file("story-rules")
        case _ where path.hasSuffix("workspace/seo"):
            return text(##"{"title":"Viola Workspace","description":"One place for the whole team.","theme_color":"#080808","robots":"noindex"}"##)
        case _ where path.hasSuffix("workspace/storage"):
            return text(
                #"{"rows":[{"label":"Private Calendar files","bytes":2400000000,"guidance":"Keep: workspace uploads and private files."},{"label":"Logs","bytes":84000000,"guidance":"Check retention before rotating."}],"measuredAt":"2026-12-28T11:20:00Z"}"#
            )
        case _ where path.hasSuffix("workspace/fonts"): return text(#"{"files":[{"id":"1","name":"Cedar Sans Bold.ttf"}]}"#)
        case _ where path.hasSuffix("branding-presentation/api.php"):
            let query = request.url?.query() ?? ""
            if query.contains("action=list") { return try file("ios-branding") }
            return query.contains("action=detail") ? try file("branding-detail") : text(#"{"links":[]}"#)
        case _ where path.hasSuffix("bio-link/api/admin/profiles"): return try file("bio-pages")
        case _ where path.hasSuffix("bio-link/api/profile"): return try file("bio-page")
        case _ where path.hasSuffix("bio-link/api/admin/client-logos"): return try file("bio-clients")
        case _ where path.hasSuffix("bio-link/api/admin/stats"): return try file("bio-stats")
        case _ where path.hasSuffix("activity/tracker"): return try file("ios-screen-time")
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

struct DemoCards: View {
    private func card(_ name: String, _ note: String, _ minutes: Double, _ by: String, _ others: Int, _ more: Int?, _ colors: String?) -> some View {
        ReminderCard(
            reminder: CardReminder(
                .init(ticket: "0.demo", reminder: "r1", logo: "", colors: colors),
                .init(name: name, note: note, due: Date.now.timeIntervalSince1970 + minutes * 60, by: by, others: others, late: minutes <= 0, more: more))
        )
        .clipShape(.rect(cornerRadius: 24, style: .continuous))
    }
    var body: some View {
        VStack(spacing: 14) {
            card("Cedar Cafe", "Send the final reel and the cover to the client", 42, "Sara", 2, 3, "3b2116,7a4a2b,ffffff,f4c98b")
            card("Blue Door Studio", "Call about the January plan", -18, "", 0, nil, "0d2a4d,2c66a8,ffffff,9ccbff")
            card("North Star Gym", "", 180, "Omar", 0, nil, nil)
        }
        .padding(16).frame(maxWidth: .infinity, maxHeight: .infinity).background(Look.night)
    }
}
#endif
