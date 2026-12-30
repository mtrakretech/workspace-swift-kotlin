import Foundation
import Testing
@testable import WorkspaceCore

struct DeskTests {
    @Test func aSharedAccount() throws {
        struct Page: Decodable { var items: [Login] }
        let items = try Fixtures.read("ios-passwords", as: Page.self).items
        #expect(SiteAddress.origin(items[0].url)?.absoluteString == "https://photos.example.com/" && SiteAddress.origin(items[1].url) == nil)
        #expect(items[1].twoFactor.isEmpty && items[1].body["codes"] == .null)
        var new = Login()
        (new.name, new.url) = (" Shop ", "shop.example.com")
        #expect(new.body["url"] == .string("https://shop.example.com") && new.body["name"] == .string("Shop") && new.body["id"] == .null)
    }

    @Test func theSupportDesk() throws {
        let desk = try Fixtures.read("ios-support", as: SupportDesk.self)
        #expect(desk.threads.map(\.isApproved) == [true, false] && desk.threads.map(\.title) == ["Post or design", "Sponsorship"])
        #expect(desk.call?.absoluteString == "tel:+9647500000000" && desk.mail?.absoluteString == "mailto:hello@example.com")
        #expect(SupportTopic.sponsor.title(.kurdish) == "سپۆنسەر")
    }

    @Test func theWallOfFeedback() throws {
        let wall = try Fixtures.read("ios-feedback", as: FeedbackWall.self)
        #expect(wall.items.map(\.rating) == [5, 4] && wall.own?.rating == 4 && wall.hasSubmitted)
    }
}
