import Observation
import SwiftUI
import WorkspaceCore

/// Every screen that can stand on a tab's stack.
enum Place: Hashable {
    case inbox
    case search
    /// A part that is still the website's own page, shown inside the app.
    case web(title: String, path: String)
}

enum AppTab: String, Hashable, CaseIterable { case home, calendar, tools, profile, assistant }

/// One stack for each tab, so a tab is where the person left it.
@Observable
final class Navigator {
    var tab = AppTab.home
    var stacks: [AppTab: [Place]] = [:]

    func stack(_ tab: AppTab) -> Binding<[Place]> {
        Binding { self.stacks[tab] ?? [] } set: { self.stacks[tab] = $0 }
    }

    func open(_ place: Place, on tab: AppTab? = nil) {
        let tab = tab ?? self.tab
        self.tab = tab
        if stacks[tab]?.last != place { stacks[tab, default: []].append(place) }
    }

    func back() { _ = stacks[tab]?.popLast() }

    func open(_ area: Area, _ access: Access) {
        let (tab, place) = area.place(access)
        if let place { open(place, on: tab) } else { self.tab = tab }
    }

    /// Follows an alert or a link. False when this account may not open it.
    func follow(_ destination: Destination, _ access: Access, openDay: (Day?) -> Void) -> Bool {
        func go(_ area: Area, _ place: Place? = nil) -> Bool {
            guard access.canOpen(area) else { return false }
            if let place { open(place, on: area.place(access).tab) } else { open(area, access) }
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
            return go(.production, .web(title: "Production", path: "/clients-calendar/production-team/\(id)?workspace_embed=1" + (month.map { "&month=\($0)" } ?? "")))
        case .clientAssets(let id): return go(.clientAssets, .web(title: "Client Assets", path: "/clients-calendar/clients/\(id)?workspace_embed=1"))
        case .story(let id): return go(.home, .web(title: "Story", path: "/?story=\(id)"))
        case .supportThread(let id): return go(.support, .web(title: "Support", path: "/?support=\(id)"))
        case .approvals: return go(.users, .web(title: "Users", path: "/clients-calendar/users?approvals=1"))
        case .unknown: return go(.inbox)
        }
    }
}

extension Area {
    /// Where an area lives: its tab, and its screen there. The parts without a native screen open as the website's page.
    func place(_ access: Access) -> (tab: AppTab, place: Place?) {
        func web(_ tab: AppTab, _ title: String, _ path: String) -> (AppTab, Place?) { (tab, .web(title: title, path: path)) }
        return switch self {
        case .home: (.home, nil)
        case .calendar: (.calendar, nil)
        case .tools: (.tools, nil)
        case .profile: (.profile, nil)
        case .assistant: (.assistant, nil)
        case .inbox: (.home, .inbox)
        case .search: (.home, .search)
        case .production: web(.calendar, "Production", "/clients-calendar/production-team?workspace_embed=1")
        case .spaces: web(.calendar, "Spaces", "/clients-calendar/spaces")
        case .reports: web(.calendar, "Reports", "/clients-calendar/reports")
        case .lateWork: web(.calendar, "Late work", "/clients-calendar/reports/late-work")
        case .calendarSettings: web(.profile, "Calendar settings", "/clients-calendar/settings")
        case .clientAssets: web(.tools, "Client Assets", "/clients-calendar/clients?workspace_embed=1")
        case .inspiration: web(.tools, "Inspiration", "/?tool=inspiration")
        case .passwords: web(.tools, "Password Manager", "/?tool=password-manager")
        case .feedback: web(.tools, "Feedback", "/?tool=feedback")
        case .attendanceRequests: web(.tools, "Talk with Manager", "/?tool=attendance-requests")
        case .logoBrief: web(.tools, "Logo Branding Brief", "/?tool=logo-branding-brief")
        case .workTimer, .teamAttendance: web(.tools, "Work Timer", "/")
        case .notes: web(.tools, "Notes", "/")
        case .services: web(.tools, "Viola Services", "/")
        case .packages: web(.tools, "Viola Packages", "/")
        case .support: web(.tools, "Support", "/")
        case .monthlyReport: web(.tools, "Monthly Report", access.isAdmin ? "/monthly-report/" : "/")
        case .socialBrief: web(.tools, "Social Media Brief", "/")
        case .liveSponsor: web(.tools, "Live Sponsor", "/")
        case .brandingPresentation: web(.tools, "Branding Presentation", "/branding-presentation/")
        case .fontStudio: web(.tools, "Font", "/")
        case .bioLink: web(.tools, "Bio Link", "/bio-link/")
        case .users: web(.profile, "Users", "/clients-calendar/users")
        case .roles: web(.profile, "Roles", "/clients-calendar/roles")
        case .telegram: web(.profile, "Telegram", "/clients-calendar/settings/telegram")
        case .activityLog: web(.profile, "Activity log", "/clients-calendar/activity-logs")
        case .screenTime: web(.profile, "Screen time", "/")
        case .storyArchive: web(.profile, "Story archive", "/")
        case .announcements: web(.profile, "Announcements", "/")
        case .storySettings: web(.profile, "Story settings", "/")
        case .seo: web(.profile, "SEO", "/")
        case .storage: web(.profile, "Storage", "/")
        }
    }
}
