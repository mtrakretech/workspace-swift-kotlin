import Foundation
import Testing
@testable import WorkspaceCore

struct BioTests {
    private var page: BioPage { get throws { BioPage(raw: try Fixtures.read("bio-page", as: [String: JSON].self)) } }

    @Test func aPageKeepsWhatTheAppDoesNotKnow() throws {
        var page = try page
        #expect(page.title == "Cedar Cafe" && page.links.count == 5 && page.shownLinks.map(\.id) == ["a1", "a2", "a3", "a4"] && page.links[3].isSmall)
        page.title = "Cedar"
        page[.radius] = 40
        page[.kicker] = true
        let again = try #require(BioPage(backup: page.backup))
        #expect(again == page && again.raw["somethingNew"].fields["kept"].isOn == true && again[.radius] == 40 && again[.kicker] && !again[.monthlySummary])
        #expect(BioPage(backup: Data("{}".utf8)) == nil)
    }

    @Test func linksBuildTheirAddress() {
        #expect(
            BioLink.Kind.whatsapp.address("0750 000 0000") == "https://wa.me/9647500000000" && BioLink.Kind.whatsapp.address("+964 0750 000 0000") == "https://wa.me/9647500000000")
        #expect(BioLink.Kind.phone.address("٠٧٥٠ ٠٠٠ ٠٠٠٠") == "tel:07500000000" && BioLink.Kind.phone.address("12") == "")
        #expect(BioLink.Kind.link.address("instagram.com/name") == "https://instagram.com/name" && BioLink.Kind.link.address("javascript:alert(1)") == "")
        #expect(
            BioLink.Kind.telegram.address("@cedar_cafe") == "https://t.me/cedar_cafe" && BioLink.Kind.telegram.address("https://t.me/cedar_cafe/3") == "https://t.me/cedar_cafe")
        #expect(BioLink.Kind.email.address("hello@example.com") == "mailto:hello@example.com" && BioLink.Kind.email.address("hello") == "")
        #expect(BioLink.Kind.maps.address("Cedar Cafe, Erbil") == "https://www.google.com/maps/search/?api=1&query=Cedar%20Cafe%2C%20Erbil")
    }

    @Test func aKnownSiteBringsItsIconAndName() {
        var link = BioLink()
        link.value = "instagram.com/cedar"
        #expect(link.icon == "instagram" && link.title == "Instagram")
        link.value = "https://www.tiktok.com/@cedar"
        #expect(link.icon == "tiktok" && link.title == "TikTok")
        link.title = "Watch us"
        link.icon = "star"
        link.value = "youtube.com/@cedar"
        #expect(link.icon == "star" && link.title == "Watch us")
        link.kind = .phone
        #expect(link.icon == "star" && link.value.isEmpty && link.address.isEmpty)
    }

    @Test func openingHours() throws {
        let page = try page, week = try #require(page.hours)
        func at(_ time: String) -> (isOpen: Bool, words: String)? { BioHours.now(week, page.specialDays, ErbilTime.moment(time)!, .english) }
        // The 28th is a Monday, the 31st a Thursday that is a holiday.
        #expect(at("2026-12-28 14:20:00")! == (true, "Open now · until 23:00") && at("2026-12-28 23:30:00")! == (false, "Closed · opens tomorrow 09:00"))
        #expect(at("2026-12-28 08:00:00")! == (false, "Closed · opens 09:00") && at("2026-12-31 12:00:00")! == (false, "Closed · New Year · opens Saturday 10:00"))
        // Saturday's evening runs past midnight.
        #expect(at("2026-12-27 00:30:00")! == (true, "Open now · until 01:00"))
        let days = BioHours.week(week, page.specialDays, from: ErbilTime.moment("2026-12-28 14:20:00")!, .english)
        #expect(days[0] == ("Monday", "", "09:00 – 23:00") && days[3] == ("Thursday", "New Year", "Closed") && days.count == 7)
        #expect(BioHours.now([BioHours?](repeating: BioHours(open: "00:00", close: "00:00"), count: 7), [], Date.now, .kurdish)?.words == "ئێستا کراوەیە")
    }

    @Test func looks() throws {
        var page = try page
        #expect(page.wears(BioLook.themes.first { $0.id == "coffee" }!) && page.has(BioLook.styles[0]) && !page.has(BioLook.styles[1]))
        page.take(BioLook.styles[1])
        #expect(page.has(BioLook.styles[1]) && page[.linkLayout] == "classic" && page[.kicker] && page[.title].font == "sans" && page[.title].size == 28)
        page[.title].font = "Cedar Sans"
        page.remove(page.fonts[0])
        #expect(page.fonts.isEmpty && page[.title].font == "sans")
        for look in BioLook.brand(main: "#6b3f22", accent: "#f1d9b8") + BioLook.brand(main: "#ffffff", accent: nil) {
            #expect(BioLook.contrast(look.colours[.text]!, look.colours[.panel]!) >= 6.9 && BioLook.contrast(look.colours[.muted]!, look.colours[.panel]!) >= 4.4)
        }
        #expect(BioLook.mix("#000000", "#ffffff", 0.5) == "#808080")
    }

    @Test func theListAndItsNumbers() throws {
        struct Pages: Decodable { var profiles: [BioSummary] }
        struct Clients: Decodable { var clients: [BioClient] }
        let pages = try Fixtures.read("bio-pages", as: Pages.self).profiles, site = URL(string: "https://example.com")!
        #expect(pages.map(\.taps) == [301, 655, 0] && pages[0].isAgency && pages[2].changed == nil)
        #expect(pages.map { $0.link(site).absoluteString } == ["https://example.com/bio-link", "https://cedar.violakrd.com", "https://example.com/bio-link/blue-hill"])
        let clients = try Fixtures.read("bio-clients", as: Clients.self).clients
        #expect(
            clients[0].owns(title: "Cedar", clientId: nil) && !clients[2].owns(title: "Cedar", clientId: nil) && clients[1].owns(title: "x", clientId: "14")
                && clients[1].themes.isEmpty)
        let stats = try Fixtures.read("bio-stats", as: BioStats.self), menu = try page.links[0]
        #expect(stats.contacts?.whatsapp == 212 && stats.taps(menu) == 281)
        #expect(BioAddress.clean("Café Cedar & Co.") == "cafe-cedar-co")
    }
}
