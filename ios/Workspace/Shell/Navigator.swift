import Foundation
import Observation
import SwiftUI
import WorkspaceCore

/// Every screen that can stand on a tab's stack.
enum Place: Hashable {
    case inbox
    case production
    case clients
    case client(id: Int)
    case clientFiles(id: Int, section: ClientSection)
    case clientProduction(id: Int, month: String?)
    case reports
    case lateWork
    case personal
    case security
    case myReminders
    case alerts
    case alertSounds
    case storyArchive
    case screenTime
    case activityLog
    case workTime
    case clock
    case workTotals
    case talk
    case passwords
    case support
    case supportTalk(id: String)
    case feedback
    case services
    case packages
    case notes
    /// A new one without an id.
    case note(id: String?)
    case inspiration
    case ideas(IdeaCategory)
    case logoBriefs
    case logoBrief(id: String)
    case logoForm
    case logoLinks
    case socialBriefs
    case socialBrief(id: Int)
    case socialForm
    case sponsor
    case campaign(id: String, days: SponsorDays)
    case sponsorSettings
    case monthlyReport
    case reportClient(id: String)
    case members
    case mailSettings
    case roles
    case announcements
    case dailyMessages
    case reminderText
    case storySettings
    case siteWords
    case storage
    case about
    /// Viola AI stands in the chats.
    case violaAI
    case chat(id: String)
    case chatInfo(id: String)
    case spaces
    case space(id: Int, name: String)
    case assistantNotes
    case assistantRules
    case assistantKeys
    case assistantAdmin
    case assistantPart(AssistantPart)
    case telegram
    case calendarSettings
    case fontStudio
    case branding
    case presentation(id: String)
    case bioPages
    case bioPage(slug: String)
    /// A part whose own screen is still being built. It never opens the website instead.
}

enum AppTab: String, Hashable, CaseIterable {
    case home, calendar, tools, profile, chats
    static let capsule: [AppTab] = [.home, .calendar, .tools, .profile]

    var title: String {
        switch self {
        case .home: "Home"
        case .calendar: "Calendar"
        case .tools: "Tools"
        case .profile: "Profile"
        case .chats: "Chats"
        }
    }
}

/// One stack for each tab, so a tab is where the person left it.
@Observable
final class Navigator {
    var tab = AppTab.home
    /// Chats are being chosen, and the buttons for them stand in place of the dock.
    var isChoosingChats = false
    /// The chat that opens with its search.
    var chatSearch: String?
    /// The message that the next chat opens at.
    var chatMessage: String?
    var stacks: [AppTab: [Place]] = [:]
    /// Calendar's small menu of the parts beside it.
    var isMenuOpen = false
    private(set) var isDockSmall = false
    /// Search is open over the page.
    private(set) var isSearching = false
    var searchWords = ""
    /// Goes up with every press in the dock, for the light tap under it.
    private(set) var presses = 0
    /// False while the circles of the stories are scrolled away.
    var areStoriesSeen = true
    /// Goes up when the reminders on Home are asked for.
    private(set) var reminderCalls = 0
    @ObservationIgnored private var way: CGFloat = 0
    @ObservationIgnored private var lastPress: (tab: AppTab, at: Date)?

    func stack(_ tab: AppTab) -> Binding<[Place]> {
        Binding {
            self.stacks[tab] ?? []
        } set: {
            self.stacks[tab] = $0
        }
    }

    // MARK: The dock

    /// A small dock only grows with the first press. Pressing a tab twice goes back to its first screen.
    func press(_ tab: AppTab, hasMenu: Bool) {
        presses += 1
        if isDockSmall, !isMenuOpen { return grow() }
        let isSecond = lastPress.map { $0.tab == tab && Date.now.timeIntervalSince($0.at) < 0.35 } ?? false
        lastPress = (tab, .now)
        if isSecond {
            stacks[tab] = []
            (self.tab, isMenuOpen) = (tab, false)
        } else if tab == .calendar, hasMenu {
            isMenuOpen.toggle()
        } else {
            if self.tab == tab { stacks[tab] = [] }
            (self.tab, isMenuOpen) = (tab, false)
        }
        grow()
    }

    /// The parts beside the calendar stand in its place, not on top of what was open there.
    func openPart(_ area: Area) {
        presses += 1
        isMenuOpen = false
        stacks[.calendar] = area.place.place.map { [$0] } ?? []
        tab = .calendar
        grow()
    }

    func showReminders() {
        presses += 1
        stacks[.home] = []
        (tab, isMenuOpen) = (.home, false)
        reminderCalls += 1
    }

    func search() {
        presses += 1
        isMenuOpen = false
        grow()
        isSearching = true
    }

    func closeSearch() { (isSearching, searchWords) = (false, "") }

    func grow() { (isDockSmall, way) = (false, 0) }

    /// Down past 80 and 24 further makes the dock small; up 16, or near the top, brings it back.
    func scrolled(from old: CGFloat, to new: CGFloat) {
        let step = new - old
        guard abs(step) >= 1, abs(step) < 400 else { return }
        way = (way < 0) == (step < 0) ? way + step : step
        if new < 32 || way < -16 { if isDockSmall { isDockSmall = false } } else if new > 80, way > 24, !isMenuOpen, !isDockSmall { isDockSmall = true }
    }

    func open(_ place: Place, on tab: AppTab? = nil) {
        let tab = tab ?? self.tab
        isMenuOpen = false
        closeSearch()
        grow()
        self.tab = tab
        if stacks[tab]?.last != place { stacks[tab, default: []].append(place) }
    }

    func back() { _ = stacks[tab]?.popLast() }

    func open(_ area: Area) {
        if area == .search { return search() }
        closeSearch()
        let (tab, place) = area.place
        if let place { open(place, on: tab) } else { self.tab = tab }
    }

    /// Follows an alert or a link. False when this account may not open it.
    func follow(_ destination: Destination, _ access: Access, openDay: (Day?) -> Void) -> Bool {
        func go(_ area: Area, _ place: Place? = nil) -> Bool {
            guard access.canOpen(area) else { return false }
            if let place { open(place, on: area.place.tab) } else { open(area) }
            return true
        }
        switch destination {
        case .open(let area): return go(area)
        case .calendarDay(let date):
            let opened = go(.calendar)
            if opened { openDay(Day(date)) }
            return opened
        case .reminders: return go(.home)
        case .productionClient(let id, let month):
            return go(.production, .clientProduction(id: id, month: month))
        case .clientAssets(let id): return go(.clientAssets, .client(id: id))
        case .story: return go(.home)
        case .supportThread(let id): return go(.support, .supportTalk(id: id))
        case .chat(let id, let message):
            // The list stands behind it, also when the alert came while another chat was open.
            tab = .chats
            stacks[.chats] = []
            chatMessage = message
            open(.chat(id: id), on: .chats)
            return true
        case .approvals: return go(.users)
        case .unknown: return go(.inbox)
        }
    }
}

extension Area {
    /// Where an area lives: its tab, and its screen there.
    var place: (tab: AppTab, place: Place?) {
        switch self {
        case .home: (.home, nil)
        case .calendar: (.calendar, nil)
        case .tools: (.tools, nil)
        case .profile: (.profile, nil)
        case .assistant: (.chats, .violaAI)
        case .inbox: (.home, .inbox)
        case .search: (.home, nil)
        case .production: (.calendar, .production)
        case .spaces: (.calendar, .spaces)
        case .reports: (.calendar, .reports)
        case .lateWork: (.calendar, .lateWork)
        case .clientAssets: (.tools, .clients)
        case .inspiration: (.tools, .inspiration)
        case .passwords: (.tools, .passwords)
        case .feedback: (.tools, .feedback)
        case .attendanceRequests: (.tools, .talk)
        case .logoBrief: (.tools, .logoBriefs)
        case .workTimer, .teamAttendance: (.tools, .workTime)
        case .notes: (.tools, .notes)
        case .services: (.tools, .services)
        case .packages: (.tools, .packages)
        case .support: (.tools, .support)
        case .monthlyReport: (.tools, .monthlyReport)
        case .socialBrief: (.tools, .socialBriefs)
        case .liveSponsor: (.tools, .sponsor)
        case .brandingPresentation: (.tools, .branding)
        case .fontStudio: (.tools, .fontStudio)
        case .bioLink: (.tools, .bioPages)
        case .calendarSettings: (.profile, .calendarSettings)
        case .users: (.profile, .members)
        case .roles: (.profile, .roles)
        case .telegram: (.profile, .telegram)
        case .activityLog: (.profile, .activityLog)
        case .screenTime: (.profile, .screenTime)
        case .storyArchive: (.profile, .storyArchive)
        case .announcements: (.profile, .announcements)
        case .storySettings: (.profile, .storySettings)
        case .seo: (.profile, .siteWords)
        case .storage: (.profile, .storage)
        }
    }

}
