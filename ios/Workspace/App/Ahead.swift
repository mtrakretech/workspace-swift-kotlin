import BackgroundTasks
import SwiftUI
import WorkspaceCore

/// Fetches what a person opens next before they open it: the main pages, the faces and logos on them, and new stories.
/// It works right after Home is up to date, and, when iOS gives it a moment, also while the app is closed.
/// It only reads. Nothing is marked as seen by it, and a page that takes a red number away when it is read is left alone.
enum Ahead {
    static let task = "com.violakrd.workspace.refresh"
    private static var work: Task<Void, Never>?
    private static var last = Date.distantPast

    // MARK: While the app is open

    static func follow(_ person: SignedIn) {
        guard work == nil, Date.now.timeIntervalSince(last) > 600 else { return }
        work = Task(priority: .utility) {
            // The person comes first: what they open now has the connection for itself.
            try? await Task.sleep(for: .seconds(1.5))
            let isDone = await fetch(person.workspace, person.access, home: person.home.value, isOpen: true, until: .now + 180)
            guard !Task.isCancelled else { return }
            if isDone { last = .now }
            work = nil
        }
    }

    /// At sign out.
    static func stop() {
        work?.cancel()
        (work, last) = (nil, .distantPast)
        BGTaskScheduler.shared.cancelAllTaskRequests()
    }

    // MARK: While it is closed

    /// Asks iOS for a moment later on. The system chooses it by how often the person opens the app, and by the battery.
    static func plan() {
        let wish = BGAppRefreshTaskRequest(identifier: task)
        wish.earliestBeginDate = .now + 20 * 60
        try? BGTaskScheduler.shared.submit(wish)
    }

    /// iOS gives about 30 seconds, and cancels this when they are over. What has come by then stays.
    static func whileClosed(_ app: AppModel?, onlyHome: Bool = false) async {
        guard Browser.hasSession(for: AppModel.site) else { return }
        // Without the hidden browser: there is no screen for it now.
        let workspace = Workspace(WorkspaceHTTP(site: AppModel.site, transport: AppModel.transport, userAgent: Browser.userAgent, store: SavedAnswers()))
        await AppModel.tellOfUpdate(workspace)
        // Only for the person whose pages are here. Everybody else begins by opening the app.
        guard let account = await workspace.keptStart().session?.user, let now = try? await workspace.session().user, now.id == account.id else { return }
        guard let home = try? await workspace.dashboard() else { return }
        if !onlyHome {
            _ = try? await workspace.inbox()
            _ = try? await workspace.sectionUpdates()
            let city = UserDefaults.standard.string(forKey: "city").flatMap(City.init) ?? .erbil
            _ = try? await workspace.weather(in: city)
            await fetch(workspace, Access(now), home: home, isOpen: false, until: .now + 20)
        }
        if case .signedIn(let person)? = app?.state { await person.takeKept() }
    }

    // MARK: What it fetches

    /// True when it got through to the end.
    @discardableResult
    private static func fetch(_ workspace: Workspace, _ access: Access, home: DashboardPage?, isOpen: Bool, until: Date) async -> Bool {
        var addresses: [String?] = []
        if let home {
            let work = home.todayTasks + home.tomorrowTasks + home.yesterdayTasks
            addresses += (home.stories?.people ?? []).map(\.avatar)
            addresses += work.map { $0.client?.mainLogoUrl }
            addresses += work.flatMap { $0.people.map(\.avatarUrl) }
            addresses += home.calendarReminders.map(\.clientLogo)
        }
        // New stories are what people open first.
        if let feed = home?.stories { await StoriesAhead.fetch(feed, until: until) }
        do {
            try await Kept.$mode.withValue(.saving) {
                let month = Month.now, days = DayRange(.now)
                func isOver() -> Bool { Task.isCancelled || Date.now > until }
                // The open app has just read this month.
                for one in (isOpen ? [] : [month]) + [month.adding(1), month.adding(-1)] where !isOver() { _ = try await workspace.calendar(year: one.year, month: one.month) }
                if access.canOpen(.clientAssets), !isOver() { addresses += try await workspace.clients().clients.map(\.logoUrl) }
                if access.canOpen(.production), !isOver() { _ = try await workspace.production(from: days.from, to: days.to) }
                if access.canOpen(.reports), !isOver() { _ = try await workspace.report(from: days.from, through: days.to, client: nil) }
                if access.canOpen(.lateWork), !isOver() { _ = try await workspace.lateWork() }
                if access.canOpen(.teamAttendance) { try await workspace.clockAhead(today: Day(at: .now), isOver: isOver) }
            }
        } catch {
            // Signed out, offline, or not allowed. The open app says so when it matters.
            return false
        }
        await Pictures.shared.fetch(addresses.compactMap(\.self), until: until)
        return !Task.isCancelled && Date.now < until
    }
}
