import Testing
@testable import WorkspaceCore

/// One person of each kind, and what each may open.
struct AccessTests {
    static let people: [(name: String, access: Access)] = [
        ("admin", Access(Account(id: 1, accountType: .superAdmin, roles: ["super-admin"]))),
        ("client", Access(Account(id: 2, accountType: .client, roles: ["client"], permissions: ["workspace-reports-view", "workspace-assets-download"]))),
        ("staff", Access(Account(id: 3, accountType: .employee, roles: ["viola-staff"]))),
        (
            "manager",
            Access(
                Account(
                    id: 4, accountType: .employee, roles: ["manager"],
                    permissions: ["view-production-team", "workspace-spaces", "workspace-reports-view", "workspace-assets-download", "workspace-inspiration"]))
        ),
        ("writer", Access(Account(id: 5, accountType: .employee, roles: ["content-writer"], permissions: ["view-production-team", "workspace-spaces", "edit-settings"]))),
        ("designer", Access(Account(id: 6, accountType: .employee, roles: ["designer"], permissions: ["view-production-team", "workspace-spaces", "workspace-developer"]))),
        ("production", Access(Account(id: 7, accountType: .production, roles: ["production-team"])))
    ]
    private func person(_ name: String) -> Access { Self.people.first { $0.name == name }!.access }
    private func who(_ area: Area) -> [String] { Self.people.filter { $0.access.canOpen(area) }.map(\.name) }

    @Test(arguments: [
        (Area.production, ["admin", "staff", "manager", "writer", "designer", "production"]), (.spaces, ["admin", "staff", "manager", "writer"]),
        (.passwords, ["admin", "staff"]), (.inspiration, ["admin", "staff"]), (.workTimer, ["admin", "staff", "manager"]),
        (.teamAttendance, ["admin", "manager"]), (.bioLink, ["admin", "manager"]), (.liveSponsor, ["admin", "client", "staff", "manager"]),
        (.clientAssets, ["admin", "client", "staff", "manager"]), (.calendarSettings, ["admin", "writer"]),
        (.lateWork, ["admin"]), (.users, ["admin"]), (.roles, ["admin"]), (.fontStudio, ["admin"]), (.announcements, ["admin"]), (.storage, ["admin"])
    ])
    func eachAreaOpensForTheRightPeople(area: Area, names: [String]) { #expect(who(area) == names) }

    @Test func whatEveryoneAndAnAdministratorOpen() {
        for area in [Area.home, .calendar, .reports, .tools, .profile, .assistant, .notes, .support] { #expect(who(area).count == Self.people.count, "\(area)") }
        #expect(Area.allCases.allSatisfy(person("admin").canOpen))
        #expect(Self.people.map(\.access.canCreateTasks) == [true, false, true, true, true, false, false])
        #expect(!person("client").seesTeamDetails)
        #expect(!person("designer").can("workspace-developer") && person("admin").can("workspace-developer"))
    }

    @Test func toolsFollowTheSharedOrderAndHideWhatIsNotAllowed() {
        func tools(_ name: String, _ group: ToolGroup, order: [String] = []) -> [Tool] {
            Tool.visible(to: person(name), sharedOrder: order).first { $0.group == group }?.tools ?? []
        }
        #expect(tools("admin", .workspace, order: ["Notes", "Client Assets"]).prefix(5) == [.workTimer, .inspiration, .notes, .clientAssets, .passwords])
        #expect(tools("admin", .admin) == [.brandingPresentation, .fontStudio, .bioLink])
        #expect(tools("manager", .admin).isEmpty && tools("manager", .workspace).contains(.bioLink))
        #expect(!tools("client", .workspace).contains(.workTimer))
        let moved = Tool.order([], moving: .notes, to: .passwords)
        #expect(moved.prefix(4) == ["Work Timer", "Inspiration", "Notes", "tool:password-manager"] && moved.count == Tool.allCases.count)
    }
}

struct DestinationTests {
    @Test(arguments: [
        ("/?story=88", Destination.story(88)), ("/?support=t-1", .supportThread("t-1")), ("/?approvals=1", .approvals), ("/clients-calendar/users?approvals=1", .approvals),
        ("/?tool=stories", .open(.home)), ("/?tool=password-manager", .open(.passwords)), ("/?tool=logo-branding-brief", .open(.logoBrief)),
        ("/clients-calendar/dashboard#reminder-overdue", .reminders(nil)), ("/clients-calendar/reports", .open(.reports)),
        ("/clients-calendar/production-team/4?month=2026-12&page=1#production-row-5", .productionClient(4, month: "2026-12")),
        ("https://workspace.violakrd.com/clients-calendar/calendar?date=2026-12-28", .calendarDay("2026-12-28")),
        ("/clients-calendar/clients/6", .clientAssets(6)), ("/?destination=%2F%3Fstory%3D3", .story(3)), ("viola://reminder/r12", .reminders("r12"))
    ])
    func everyAddressTheServerSendsHasAScreen(link: String, destination: Destination) { #expect(Destination(link) == destination) }

    @Test(arguments: [
        nil, "", "https://example.com/?story=1", "http://workspace.violakrd.com/?story=1", "javascript:alert(1)", "viola://reminder/r12/../x", "/?tool=unknown", "/api/keys",
        "//example.com/clients-calendar/users"
    ])
    func otherAddressesLeadNowhere(link: String?) { #expect(Destination(link) == .unknown) }
}
