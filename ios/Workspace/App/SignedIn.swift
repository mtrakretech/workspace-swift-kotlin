import Foundation
import Observation
import WorkspaceCore

struct Notice: Equatable, Identifiable {
    let id = UUID()
    var text: String
    var isProblem: Bool
}

/// One signed-in person: what they may do, and the data of every screen. It ends with the sign-out, data and all.
@Observable
final class SignedIn {
    @ObservationIgnored let app: AppModel
    @ObservationIgnored let workspace: Workspace
    var account: Account
    var access: Access { Access(account) }
    private(set) var notice: Notice?

    let home: Remote<DashboardPage>
    let attendance: Remote<Attendance>
    let weather: Remote<Weather>
    let updates: Remote<SectionUpdates>
    let toolOrder: Remote<[String]>
    let inbox: Remote<Inbox>
    /// People who signed up and wait for an administrator.
    let waiting: Remote<[WaitingPerson]>
    @ObservationIgnored private(set) var calendar: CalendarModel!
    @ObservationIgnored private(set) var production: ProductionModel!
    @ObservationIgnored private(set) var clients: ClientsModel!
    @ObservationIgnored private(set) var reports: ReportsModel!
    @ObservationIgnored private(set) lazy var studio = StudioModel(person: self)
    @ObservationIgnored private(set) lazy var bio = BioDesk(person: self)
    @ObservationIgnored private(set) lazy var assistant = AssistantModel(self)
    @ObservationIgnored private(set) lazy var chats = ChatDesk(self)
    @ObservationIgnored private(set) lazy var poster = StoryPoster(self)
    /// When the attendance answer came, so the time at work can go on counting between two answers.
    private(set) var attendanceAt: Date?

    private(set) var city: City

    init(app: AppModel, account: Account, kept: Workspace.Start) {
        let workspace = app.workspace
        (self.app, self.workspace, self.account) = (app, workspace, account)
        city = Self.savedCity
        home = Remote(app, kept: kept.home, keeps: true) { try await workspace.dashboard() }
        attendance = Remote(app, kept: kept.attendance, keeps: true) { try await workspace.attendanceToday() }
        weather = Remote(app, kept: kept.weather, keeps: true) { try await workspace.weather(in: Self.savedCity) }
        updates = Remote(app, kept: kept.updates, keeps: true) { try await workspace.sectionUpdates() }
        toolOrder = Remote(app, kept: kept.order, keeps: true) { try await workspace.toolOrder() }
        inbox = Remote(app, kept: kept.inbox, keeps: true) { try await workspace.inbox() }
        waiting = Remote(app, keeps: true) { try await workspace.waitingPeople() }
        calendar = CalendarModel(app: app, workspace: workspace)
        production = ProductionModel(person: self)
        clients = ClientsModel(person: self)
        reports = ReportsModel(person: self)
        // The pages behind Home are read from the phone right after it, so that each of them opens full.
        Task { [calendar, clients, production, reports, weak self] in
            _ = self?.chats
            await calendar?.warm()
            await clients?.page.warm()
            await production?.board.warm()
            await reports?.warm()
        }
    }

    /// What was fetched while the app was away, before the screen comes back.
    func takeKept() async {
        await home.takeKept()
        await inbox.takeKept()
        await updates.takeKept()
        await weather.takeKept()
        await calendar.takeKept()
    }

    private static var savedCity: City { UserDefaults.standard.string(forKey: "city").flatMap(City.init) ?? .erbil }

    func choose(_ city: City) {
        self.city = city
        UserDefaults.standard.set(city.rawValue, forKey: "city")
        weather.refreshSoon()
    }

    /// The card moves at once and goes back when the server says no.
    func move(_ tool: Tool, to target: Tool) {
        guard let before = toolOrder.value else { return }
        let after = Tool.order(before, moving: tool, to: target)
        toolOrder.change { $0 = after }
        Task {
            do { try await workspace.saveToolOrder(after) } catch {
                toolOrder.change { $0 = before }
                tell(error.localizedDescription, isProblem: true)
            }
        }
    }

    /// The logos of all clients this person has seen so far, for places where the server sends only words.
    var clientLogos: [ClientLogo] {
        let calendar = calendar.lists, home = home.value
        let tasks = home.map { $0.yesterdayTasks + $0.todayTasks + $0.tomorrowTasks } ?? []
        return (clients.page.value?.clients ?? []).compactMap { ClientLogo($0.name, $0.logoUrl) }
            + ((calendar?.clients ?? []) + (calendar?.clientPreviewClients ?? []) + tasks.compactMap(\.client)).compactMap { ClientLogo($0.name, $0.mainLogoUrl) }
            + (production.board.value?.clients ?? []).compactMap { ClientLogo($0.name, $0.logoUrl) }
            + (home?.calendarReminders ?? []).compactMap { ClientLogo($0.client, $0.clientLogo) }
    }

    // MARK: Staying up to date

    /// Runs while the app is on screen. Push does the rest.
    func follow() async {
        // The marks are watched beside everything else, so nothing that loads slowly keeps a new message waiting.
        let beside = [Task { await countMinutes() }, Task { await watch() }]
        defer { for one in beside { one.cancel() } }
        await refreshAll()
        Ahead.follow(self)
        await PhoneCards.report(app)
        await PhoneSound.follow(workspace)
        // A slow second way, for a change that the marks missed.
        while !Task.isCancelled {
            try? await Task.sleep(for: .seconds(60))
            guard !Task.isCancelled else { return }
            await refreshAll()
            Ahead.follow(self)
        }
    }

    private func watch() async {
        // The marks cost the server next to nothing, so whoever is in the chats looks more often.
        await LiveWatch(every: { LiveWatch.pace(isWatched: self.chats.isWatched, quiet: self.chats.quiet) }) { try await self.workspace.liveMarks() } began: {
            // Something may have been written between the first pages and the first marks.
            self.chats.moved(isOnlySeen: false)
        } changed: { areas in
            if areas.contains("chat-doing") { self.chats.lookWhoIsDoing() }
            if !areas.isDisjoint(with: ["chats", "chat-seen"]) { self.chats.moved(isOnlySeen: !areas.contains("chats")) }
            let others = areas.subtracting(["chats", "chat-seen", "chat-doing"])
            for area in areas where area != "chat-doing" { self.changes[area, default: 0] += 1 }
            guard !others.isEmpty else { return }
            self.movedAreas.formUnion(others)
            Task { await self.others.run() }
        }.run()
    }

    /// The time in the app for Screen Time. Leaving the screen ends the count.
    private func countMinutes() async {
        let phone = UserDefaults.standard.string(forKey: "phone") ?? UUID().uuidString.lowercased()
        UserDefaults.standard.set(phone, forKey: "phone")
        while !Task.isCancelled {
            try? await workspace.stillHere(true, device: phone)
            try? await Task.sleep(for: .seconds(60))
        }
        let workspace = workspace
        Task { try? await workspace.stillHere(false, device: phone, isLast: true) }
    }

    func refreshAll() async {
        async let home: Void = refreshHome()
        async let inbox: Void = inbox.refresh()
        async let updates: Void = updates.refresh()
        async let order: Void = toolOrder.refresh()
        async let month: Void = calendar.refresh()
        async let people: Void = refreshWaiting()
        async let talks: Void = chats.refresh()
        _ = await (home, inbox, updates, order, month, people, talks)
    }

    private func refreshWaiting() async { if access.isAdmin { await waiting.refresh() } }

    func refreshHome() async {
        async let page: Void = home.refresh()
        async let weather: Void = weather.refresh()
        async let attendance: Void = refreshAttendance()
        _ = await (page, weather, attendance)
    }

    func refreshAttendance() async {
        guard access.hasAttendance else { return }
        await attendance.refresh()
        attendanceAt = .now
    }

    /// How often something changed on the server in these areas, for the screens that ask for their own data.
    private(set) var changes: [String: Int] = [:]
    func moves(of areas: [String]) -> Int { areas.reduce(0) { $0 + (changes[$1] ?? 0) } }

    /// The areas that moved and whose pages were not asked for yet.
    @ObservationIgnored private var movedAreas: Set<String> = []
    @ObservationIgnored private lazy var others = pagesToAsk()
    private func pagesToAsk() -> Fetch { Fetch(pauses: []) { [weak self] in
        // A short wait of its own for each phone, so the whole team does not ask in the same moment.
        try? await Task.sleep(for: .milliseconds(Int.random(in: 0 ..< 1200)))
        guard let self else { return true }
        let areas = movedAreas
        movedAreas = []
        await refresh(areas)
        return true
    } }

    private func refresh(_ areas: Set<String>) async {
        if !areas.isDisjoint(with: ["tasks", "clients", "people", "stories"]) {
            await home.refresh()
            await calendar.refresh()
        }
        if areas.contains("tasks") { await PhoneCards.report(app) }
        if areas.contains("attendance") { await refreshAttendance() }
        if areas.contains("people") { await refreshWaiting() }
        if areas.contains("inbox") { await inbox.refresh() }
        if areas.contains("production") { await production.refresh() }
        if !areas.isDisjoint(with: ["clients", "updates"]) { await clients.refresh() }
        if !areas.isDisjoint(with: ["tasks", "clients", "production"]) { await reports.refresh() }
        if !areas.isDisjoint(with: ["updates", "production", "inspiration"]) { await updates.refresh() }
        if areas.contains("settings") { await toolOrder.refresh() }
        if areas.contains("people") { await app.checkNow() }
        if areas.contains("app") { await app.lookForUpdate() }
    }

    /// Opening a tool takes its red number away.
    func seen(_ tool: Tool) async {
        guard let page = updates.value, let through = page.through[tool.id], page.unread(tool) > 0 else { return }
        updates.change { $0.counts[tool.id] = 0 }
        try? await workspace.markSeen(tool.id, through: through)
    }

    // MARK: Changes

    func tell(_ text: String, isProblem: Bool = false) { notice = Notice(text: text, isProblem: isProblem) }
    func dismiss(_ shown: Notice) { if notice == shown { notice = nil } }

    /// Sends a change, says how it went, and asks for fresh pages. Also after a failure: somebody else may have been first.
    @discardableResult
    func change(_ words: String?, _ work: () async throws -> Void) async -> Bool {
        var worked = false
        do {
            try await work()
            if let words { tell(words) }
            worked = true
        } catch WorkspaceError.signedOut {
            app.expired()
            return false
        } catch {
            tell(error.localizedDescription, isProblem: true)
        }
        home.refreshSoon()
        calendar.refreshSoon()
        return worked
    }

    /// After a form that sent something itself.
    func added(_ words: String) {
        tell(words)
        home.refreshSoon()
        calendar.refreshSoon()
    }

    func finish(_ task: WorkspaceTask, _ phase: TaskPhase, notes: String, tellTeam: Bool) async -> Bool {
        await change("Done. Well done!") { try await workspace.finish(task, phase, notes: notes, tellTeam: tellTeam) }
    }
    func delete(_ task: WorkspaceTask) async -> Bool { await change("The task is deleted.") { try await workspace.delete(task) } }
    func reopen(_ task: WorkspaceTask, _ phase: TaskPhase) async { await change("The task is open again.") { try await workspace.reopen(task, phase) } }
    func publish(_ task: WorkspaceTask, _ published: Bool) async {
        await change(published ? "Marked as published." : "Marked as not published.") { try await workspace.setPublished(task, published) }
    }
    func finish(_ reminder: Reminder) async -> Bool { await change("Reminder done.") { try await workspace.finish(reminder) } }
    func delete(_ reminder: Reminder) async -> Bool { await change("Reminder deleted.") { try await workspace.delete(reminder) } }

    func read(_ item: InboxItem) {
        guard item.isUnread else { return }
        let now = Date.now.ISO8601Format()
        inbox.change { page in
            if let place = page.items.firstIndex(where: { $0.id == item.id }) { page.items[place].readRaw = now }
            page.unreadCount = max(0, page.unreadCount - 1)
        }
        Task { try? await workspace.markRead(item) }
    }

    func readAll() {
        let now = Date.now.ISO8601Format()
        inbox.change { page in
            for place in page.items.indices where page.items[place].isUnread { page.items[place].readRaw = now }
            page.unreadCount = 0
        }
        Task {
            try? await workspace.markAllRead()
            await inbox.refresh()
        }
    }
}
