import Foundation
import Testing
@testable import WorkspaceCore

struct BrandingTests {
    @Test func aPresentation() throws {
        struct Library: Decodable { var presentations: [Presentation] }
        let all = try Fixtures.read("ios-branding", as: Library.self).presentations, page = try Fixtures.read("branding-detail", as: PresentationPage.self)
        #expect(all.map(\.views) == [18, 4, 0] && all[2].client.isEmpty)
        #expect(page.pages.map(\.id) == ["f1", "p1", "p2", "i1"] && page.sounds.map(\.id) == ["s1"] && page.presentation.soundId == "s1")
        // The PDF has pictures of its pages, so a client sees those in its place.
        #expect(page.shown.map(\.id) == ["p1", "p2", "i1"])
        let now = Date(timeIntervalSince1970: 1_767_000_000)
        #expect(page.links.map { $0.state(now) } == [.active, .ended, .revoked] && page.links[0].isPublic && page.links[0].canDownload)
    }

    @Test func aLinkIsCheckedBeforeItIsSent() {
        #expect(PresentationLink.name("Cedar Café — 2nd round!") == "cedar-caf-2nd-round" && PresentationLink.name("کوردی") == "presentation")
        #expect(LinkWish(label: "x", slug: "cedar-cafe").problem == nil && LinkWish(label: "x", slug: "Cedar cafe").problem != nil && LinkWish(slug: "a").problem != nil)
        #expect(LinkWish(label: "x", slug: "a", ends: .distantPast).problem != nil)
    }
}
