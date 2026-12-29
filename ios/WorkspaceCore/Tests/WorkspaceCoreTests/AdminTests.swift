import Foundation
import Testing
@testable import WorkspaceCore

struct AdminTests {
    private struct Page<Props: Decodable>: Decodable { var props: Props }
    private var members: MembersPage { get throws { try Fixtures.read("ios-users", as: Page<MembersPage>.self).props } }

    @Test func people() throws {
        let page = try members
        #expect(page.waiting.map(\.name) == ["Lana Test"] && page.users.filter(\.isClient).map(\.id) == [9] && page.users[4].isActive == false && !page.users[4].isWaiting)
        #expect(page.users[1].roleWords == "Designer" && page.users[3].roleWords == "No role yet" && page.users[2].businesses.map(\.id) == [14])
    }

    @Test func aClientHasNoOtherRole() throws {
        let page = try members, roles = page.roles, client = roles.first(where: \.isClient)!, designer = roles.first { $0.slug == "designer" }!
        var wish = MemberWish(page.users[2])
        #expect(wish.problem(isNew: false, roles) == nil && wish.isClient(roles))
        wish.turn(designer, roles)
        #expect(wish.roles == [3] && wish.clientId == nil && wish.businesses.isEmpty)
        wish.employeeId = "3"
        wish.turn(client, roles)
        #expect(wish.roles == [5] && wish.employeeId == nil && wish.problem(isNew: false, roles) == "Choose the client that this account belongs to.")
        wish.clientId = 12
        wish.telegram = "cedarcafe, @cedar_two  @cedarcafe"
        let fields = wish.fields(isNew: false, roles)
        #expect(wish.usernames == ["@cedarcafe", "@cedar_two"] && fields["client_id"] == .int(12) && fields["password"] == nil && fields["attendance_employee_id"] == .null)
        #expect(MemberWish().problem(isNew: true, roles) == "Write the name.")
    }

    @Test func roles() throws {
        let page = try Fixtures.read("ios-roles", as: Page<RolesPage>.self).props
        #expect(page.groups.map(\.id) == ["Reports", "Tasks"] && page.roles[3].canDelete && !page.roles[2].canDelete && !page.roles[0].canChange)
        #expect(RolesPage.slug("Video Editor 2!") == "video-editor-2")
    }

    @Test func mailAndAnnouncements() throws {
        struct Mail: Decodable { var settings: [String: JSON] }
        var mail = MailSettings(try Fixtures.read("ios-mail-settings", as: Mail.self).settings)
        #expect(mail.hasPassword && mail.password.isEmpty && mail.problem == nil)
        mail.templates[0].body = "No code"
        #expect(mail.problem != nil)
        let page = try Fixtures.read("ios-announcements", as: AnnouncementPage.self), reach = try Fixtures.read("announcement-reach", as: AnnouncementReach.self)
        #expect(
            page.items.map(\.audience) == ["Everyone", "Team"] && page.items[0].date == ErbilTime.moment("2026-12-27 10:05:00")
                && reach.recipients.filter { $0.readAt != nil }.count == 1)
        #expect(try Fixtures.read("ios-daily-messages", as: DailyMessages.self).templates.count == 6)
    }

    @Test func storyRules() throws {
        let rules = try Fixtures.read("story-rules", as: StoryRules.self)
        #expect(rules.ruledRoles.map(\.name) == ["Manager"] && rules.freeRoles.map(\.name) == ["Designer"] && rules.ruledPeople.map(\.id) == [8] && rules.freePeople.count == 2)
        #expect(
            rules.rule(.team).summary(rules.standard) == "Watches, posts." && rules.rule(.clients).summary(rules.standard) == "Cannot watch, cannot post."
                && rules.rule(.role, 6).summary() == "Watches, posts, manages others, 2 more settings.")
        var rule = rules.rule(.role, 6)
        #expect(rule.hours == [24, 72] && rule[shares: "share"] == [.team, .clients] && rule[isOn: "photo"] == nil)
        rule.own("hours", nil)
        rule[shares: "share"] = []
        #expect(
            rule.hours == nil && rule.problem != nil && rules.words("share", rules.standard[value: "share"]) == "team"
                && rules.words("hours", .list([.int(24), .int(48), .int(5)])) == "1 day, 2 days, 5 hours")
        #expect(StoryRule.hours("12, 24 24 x") == [12, 24] && rules.settings.problem == nil && rules.settings.ringNew.count == 2)
    }

    @Test func theSitesWords() {
        #expect(SiteWords([:]).title == "Viola Workspace" && SiteWords(["robots": "index"]).isFound && SiteWords(["robots": "noindex"]).fields.last?.1 == "noindex")
    }

    @Test func telegram() throws {
        let page = try Fixtures.read("ios-telegram", as: Page<TelegramPage>.self).props
        var settings = page.settings
        #expect(
            settings.isOn && settings.isTeam && settings.teams == [1] && settings.rules == ["editing": .both, "posted": .checked, "cancelled": .off] && settings.date == "set"
                && settings.combines && settings.onXam && !settings.onDate)
        #expect(
            settings.isAlive(at: settings.heartbeat!.addingTimeInterval(60)) && !settings.isAlive(at: settings.heartbeat!.addingTimeInterval(600))
                && TelegramSettings.wait(90) == "1 minute 30 seconds" && TelegramSettings.wait(0) == "Immediately")
        #expect(settings.fields["bot_token"] == nil && settings.fields["message_templates"].fields.count == 3 && settings.fields["enabled"] == true)
        settings.forgetsToken = true
        #expect(settings.fields["enabled"] == false && settings.fields["clear_token"] == true && !TelegramSettings.isToken("abc"))
        #expect(
            page.wrong == "Unauthorized" && page.said == nil && page.found.map(\.name) == ["Design group"] && page.counts == ["sent": 41, "failed": 1, "pending": 2] && page.hasMore
        )
        #expect(page.places.map(\.topic) == [nil, 12] && page.places[0].layout == 3 && page.places[1].problem == nil && page.layouts.map(\.kind) == [.text, .graphic])
        #expect(page.people.map(\.names) == [["@rona_test"], []] && page.people.map(\.isActive) == [true, false])
        #expect(page.deliveries.map(\.client) == ["Cedar Cafe", nil] && page.deliveries[1].error != nil && page.deliveries[0].sent != nil)
        var place = TelegramPlace(found: page.found[0])
        #expect(place.problem == nil && place.fields["thread_id"] == .null)
        place.kind = .person
        #expect(place.problem != nil)
        #expect(TelegramPerson.names("rona_test, @dilan_1 rona_test") == ["@rona_test", "@dilan_1"] && TelegramPerson.names("no") == nil && TelegramPerson.names("") == [])
        var layout = page.layouts[0]
        #expect(layout.problem == nil)
        layout.text = "```\n{{edited}}"
        #expect(layout.problem != nil)
    }

    @Test func aTelegramMessageKeepsItsLook() {
        let text = TelegramText(html: "🎬 <b>Cedar &amp; Sons <i>new</i></b>\n<pre>A &lt; B</pre><tg-spoiler>x</tg-spoiler>")
        #expect(
            text.pieces == [
                .init(text: "🎬 ", style: []), .init(text: "Cedar & Sons ", style: .bold), .init(text: "new", style: [.bold, .italic]), .init(text: "\n", style: []),
                .init(text: "A < B", style: .code), .init(text: "x", style: .hidden)
            ])
    }

    @Test func calendarSettings() throws {
        var page = try Fixtures.read("ios-calendar-settings", as: Page<CalendarSettingsPage>.self).props
        #expect(
            page.values["calendar_page_title"] == "Our calendar" && page.values["calendar_add_task_text"] == "Add Task" && page.values["day_color_post"] == "#1FAF57"
                && page.opacity == 100 && page.values["footer_text"] == nil)
        #expect(page.colours.map(\.id) == ["Header", "Phases"] && page.colours[1].items.map(\.id) == ["day_color_prepare", "day_color_post"] && page.words.count == 2)
        page.opacity = 40
        #expect(page.values["calendar_weekday_opacity"] == "40" && CalendarSettingsPage.isColour("#12aBcD") && !CalendarSettingsPage.isColour("#12aBc"))
    }
}
