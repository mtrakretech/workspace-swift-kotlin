import Foundation
import Testing
@testable import WorkspaceCore

struct SiteIconTests {
    private let site = URL(string: "https://app.example.com/")!

    @Test func onlyTheFrontDoorOfAPublicSite() {
        #expect(SiteAddress.origin("https://me:secret@App.Example.com/login?user=me#x")?.absoluteString == "https://app.example.com/")
        #expect(SiteAddress.origin("http://example.com:8080/a")?.absoluteString == "https://example.com/")
        #expect(SiteAddress.origin("https://example.com:8443")?.absoluteString == "https://example.com:8443/")
        for bad in [
            "", "ftp://example.com", "javascript:alert(1)", "https://localhost", "https://printer", "https://router.local", "https://nas.home.arpa", "http://192.168.1.1",
            "https://127.1",
            "https://2130706433", "https://10.0.0.0x1", "https://[::1]/", "https://[fe80::1]"
        ] { #expect(SiteAddress.origin(bad) == nil, "\(bad)") }
    }

    @Test func numbersOfTheOwnNetwork() {
        for bad: [UInt8] in [[127, 0, 0, 1], [10, 1, 1, 1], [172, 20, 0, 1], [192, 168, 0, 1], [169, 254, 169, 254], [100, 100, 0, 1], [0, 0, 0, 0], [239, 1, 1, 1], []] {
            #expect(!SiteAddress.isPublic(number: bad), "\(bad)")
        }
        #expect(SiteAddress.isPublic(number: [93, 184, 216, 34]) && SiteAddress.isPublic(number: [172, 32, 0, 1]) && SiteAddress.isPublic(number: [192, 0, 78, 1]))
        func long(_ first: [UInt8], _ last: [UInt8]) -> [UInt8] { first + Array(repeating: 0, count: 16 - first.count - last.count) + last }
        #expect(SiteAddress.isPublic(number: long([0x26, 0x06], [1])) && SiteAddress.isPublic(number: long([0, 0x64, 0xFF, 0x9B], [93, 184, 216, 34])))
        for bad in [long([], [1]), long([], []), long([0xFD], [1]), long([0xFE, 0x80], [1]), long([], [0xFF, 0xFF, 10, 0, 0, 1]), long([0, 0x64, 0xFF, 0x9B], [10, 0, 0, 1])] {
            #expect(!SiteAddress.isPublic(number: bad), "\(bad)")
        }
    }

    @Test func whatBelongsToTheSite() {
        #expect(SiteAddress.isSame("cdn.example.com", as: "app.example.com") && SiteAddress.isSame("www.shop.co.uk", as: "shop.co.uk"))
        #expect(!SiteAddress.isSame("example.org", as: "example.com") && !SiteAddress.isSame("a.co.uk", as: "b.co.uk") && !SiteAddress.isSame("a.vercel.app", as: "b.vercel.app"))
        #expect(!SiteAddress.isSame("example.com.other.net", as: "example.com"))
        #expect(SiteIconFinder.allowed(URL(string: "http://me:x@www.example.com:80/i.png?v=2#a")!, for: site)?.absoluteString == "https://www.example.com/i.png?v=2")
        for bad in ["https://icons.other.net/i.png", "https://127.0.0.1/i.png", "data:image/png;base64,AAAA", "file:///i.png"] {
            #expect(SiteIconFinder.allowed(URL(string: bad)!, for: site) == nil)
        }
    }

    @Test func theIconsAPageNames() {
        let page = IconPage(
            Data(
                """
                <!doctype html><HEAD><!-- <link rel="icon" href="/old.png" sizes="512x512"> --><script>var a = '<link rel="icon" href="/fake.png">'</script>
                <link rel=stylesheet href=/a.css><LINK REL="Shortcut Icon" HREF='/favicon.ico'/><link rel="icon" type="image/svg+xml" href="/i.svg" sizes="any">
                <link href="/i.png?a=1&amp;b=2" sizes="16x16 96x96" rel="icon"><link rel="apple-touch-icon" href="touch.png"><link rel="mask-icon" href="/mask.svg">
                <link rel="manifest" href="/app.webmanifest"><link rel="icon" href="
                """.utf8), at: URL(string: "https://app.example.com/en/")!)
        #expect(page.icons.map(\.url.absoluteString) == ["https://app.example.com/en/touch.png", "https://app.example.com/favicon.ico", "https://app.example.com/i.png?a=1&b=2"])
        #expect(page.icons.map(\.side) == [180, 32, 96] && page.manifest?.path() == "/app.webmanifest")
        #expect(
            IconPage(Data("<base href='https://cdn.example.com/x/'><link rel=icon href=a.png>".utf8), at: site).icons.first?.url.absoluteString == "https://cdn.example.com/x/a.png"
        )
        #expect(IconPage(Data([0xFF, 0x3C, 0x00]), at: site) == IconPage(Data(), at: site))
    }

    @Test func theIconsAManifestNames() {
        let text =
            #"{"icons":[{"src":"/a.png","sizes":"192x192"},{"src":"/b.png","sizes":"512x512","purpose":"maskable"},{"src":"/c.png","sizes":"48x48 256x256","purpose":"any maskable"},{"src":"/d.svg","sizes":"any"},{}]}"#
        #expect(IconPage.manifest(Data(text.utf8), at: site).map(\.side) == [192, 256] && IconPage.manifest(Data("<html>".utf8), at: site).isEmpty)
        let sizes = [32, 512, 96, 192, 180].map { IconLink(url: site.appending(path: "\($0)"), side: $0) }
        #expect(IconLink.ordered(sizes + sizes).map(\.side) == [180, 192, 512, 96, 32])
    }

    /// A website of files, where a picture's text is its size.
    private actor Web {
        var asked: [String] = []
        let files: [String: String], isDown: Bool
        init(_ files: [String: String], isDown: Bool = false) { (self.files, self.isDown) = (files, isDown) }
        func read(_ url: URL) throws -> (data: Data, url: URL)? {
            asked.append(url.absoluteString)
            if isDown { throw URLError(.notConnectedToInternet) }
            return files[url.path()].map { (Data($0.utf8), url) }
        }
        nonisolated var finder: SiteIconFinder { SiteIconFinder(side: { Int(String(decoding: $0, as: UTF8.self)) }) { url, _ in try await self.read(url) } }
    }

    @Test func theBestIconWins() async throws {
        // The one that says it is large is not a picture at all, so the next one is taken.
        let web = Web([
            "/":
                "<link rel=icon href=/32.png sizes=32x32><link rel=apple-touch-icon href=/broken.png><link rel=icon href=/192.png sizes=192x192><link rel=icon href=https://other.net/1.png sizes=512x512>",
            "/broken.png": "<html>", "/192.png": "192", "/32.png": "32"
        ])
        #expect(try await web.finder.icon(of: site) == Data("192".utf8))
        #expect(await web.asked == ["https://app.example.com/", "https://app.example.com/broken.png", "https://app.example.com/192.png"])
    }

    @Test func theManifestAndTheUsualPlacesHelp() async throws {
        let app = Web([
            "/": "<link rel=icon href=/32.png sizes=32x32><link rel=manifest href=/m.json>", "/m.json": #"{"icons":[{"src":"/512.png","sizes":"512x512"}]}"#, "/512.png": "512"
        ])
        #expect(try await app.finder.icon(of: site) == Data("512".utf8))
        let closed = Web(["/favicon.ico": "48"])
        #expect(try await closed.finder.icon(of: site) == Data("48".utf8))
        #expect(await closed.asked.map { URL(string: $0)!.path() } == ["/", "/apple-touch-icon.png", "/favicon.ico"])
        #expect(try await Web([:]).finder.icon(of: site) == nil)
        // Icons that stand on another company's address are not asked for and do not use up the tries.
        let foreign = Web(["/": (1 ... 9).map { "<link rel=icon sizes=\($0 * 100)x1 href=https://other.net/\($0).png>" }.joined(), "/favicon.ico": "48"])
        #expect(try await foreign.finder.icon(of: site) == Data("48".utf8))
        await #expect(throws: URLError.self) { try await Web([:], isDown: true).finder.icon(of: site) }
    }
}
