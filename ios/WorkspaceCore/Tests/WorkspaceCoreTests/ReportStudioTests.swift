import Foundation
import Testing
@testable import WorkspaceCore

@Suite struct ReportStudioTests {
    private struct Answer: Decodable { var workspace: JSON }
    private struct Plans: Decodable { var clients: [ReportPlan] }
    private func studio() throws -> ReportStudio { ReportStudio(try Fixtures.read("report-studio", as: Answer.self).workspace) }
    private func plans() throws -> [ReportPlan] { try Fixtures.read("report-catalog", as: Plans.self).clients }

    @Test func theDocumentSurvivesTheApp() throws {
        let saved = try Fixtures.read("report-studio", as: Answer.self).workspace
        #expect(ReportStudio(saved).json == saved)
        var studio = ReportStudio(saved)
        studio.clients[0].name = "Lana"
        studio.settings.most = 5000
        guard case .object(let all) = studio.json, case .object(let settings)? = all["settings"], case .list(let clients)? = all["clients"], case .object(let lana) = clients[0]
        else { Issue.record("not a document"); return }
        #expect(settings["futureSetting"] == .object(["kept": .bool(true)]) && settings["resultsLimit"] == .int(1000))
        #expect(lana["futureField"] == .string("kept") && lana["name"] == .string("Lana"))
        #expect(all["mode"] == .string("single"))
        #expect(ReportStudio(file: studio.file)?.json == studio.json)
        #expect(ReportStudio(file: Data(#"{"settings":{},"clients":[{"name":"No id"}]}"#.utf8)) == nil && ReportStudio(file: Data("[]".utf8)) == nil)
    }

    @Test func aReportHoldsItsDaysAndChannels() throws {
        var studio = try studio()
        let lana = studio.clients[0], noor = studio.clients[1]
        #expect(studio.posts(of: lana).count == 10, "one post is left out, one is from November")
        #expect(studio.posts(of: noor).count == 4, "Facebook is not in this report")
        studio.settings.channels = [.instagram, .facebook]
        #expect(studio.posts(of: noor).count == 5)
        #expect(studio.settings.period == "December 2026" && studio.settings.range == "Dec 1, 2026 – Dec 31, 2026")
        #expect(studio.fileName(lana) == "Lana Coffee and Viola Agency - December")
        studio.settings.choose(from: nil, to: nil)
        #expect(studio.posts(of: lana).count == 11 && studio.settings.period == "All fetched dates")
        studio.settings.choose(from: Day(2026, 11, 20), to: Day(2026, 12, 2))
        #expect(studio.posts(of: lana).count == 2 && studio.settings.period == "Nov 20, 2026 – Dec 2, 2026")
    }

    @Test func aWeekGoesFromSaturdayToFriday() throws {
        var studio = try studio()
        studio.settings.isWeekly = true
        for day in 26 ... 31 {
            studio.settings.choose(weekOf: Day(2026, 12, day))
            #expect(studio.settings.from == Day(2026, 12, 26) && studio.settings.to == Day(2027, 1, 1))
        }
        studio.settings.choose(weekOf: Day(2026, 12, 25))
        #expect(studio.settings.from == Day(2026, 12, 19))
        #expect(studio.settings.period == "Weekly · Dec 19, 2026 – Dec 25, 2026")
    }

    @Test func calendarClientsFindTheirReport() throws {
        var studio = try studio()
        let plans = try plans()
        studio.take(plans)
        #expect(studio.clients.map(\.id) == ["old-lana", "calendar-12", "calendar-14", "calendar-15"])
        #expect(studio.clients[0].calendarId == "11", "found by its name")
        let lana = studio.clients[0], noor = studio.clients[1]
        let month = studio.package(of: lana, posts: studio.posts(of: lana), plans: plans)
        #expect(month.published == .init(designs: 6, reels: 4) && month.target == .init(designs: 12, reels: 4))
        #expect(studio.package(of: noor, posts: [], plans: plans).target == .init(designs: 6, reels: 2), "December has its own package")
        studio.settings.isWeekly = true
        studio.settings.choose(weekOf: Day(2026, 12, 28))
        #expect(studio.package(of: lana, posts: [], plans: plans).target == .init(designs: 3, reels: 2))
        #expect(studio.package(of: ReportStudio.newClient(name: "Own"), posts: [], plans: plans).target == nil)
    }

    @Test func thePostIsKnownBehindEveryAddress() {
        #expect(ReportStudio.key("https://www.instagram.com/reel/AbC_1-x/?stkn=1") == "instagram:abc_1-x")
        #expect(ReportStudio.key("https://instagram.com/p/AbC_1-x") == "instagram:abc_1-x")
        #expect(ReportStudio.key("https://www.instagram.com/lana.example/") == "")
        #expect(ReportStudio.key("https://www.tiktok.com/@lana.example/video/7300112233?lang=en") == "tiktok:7300112233")
        #expect(ReportStudio.key("https://m.facebook.com/photo/?fbid=99001&set=a.1") == "facebook:99001")
        #expect(ReportStudio.key("https://www.facebook.com/lana/posts/pfbid0Ab") == "facebook:pfbid0ab")
        #expect(ReportStudio.key("https://instagram.com.example/p/AbC") == "" && ReportStudio.key("nothing") == "")
        #expect(ReportStudio.isInstagramPost("https://www.instagram.com/tv/Xyz/") && !ReportStudio.isInstagramPost("https://www.tiktok.com/@a/video/1"))
        #expect(ReportStudio.handle("https://www.instagram.com/lana.example/", name: "Lana") == "@lana.example")
        #expect(ReportStudio.handle("https://www.tiktok.com/@lana.example?x=1", name: "Lana") == "@lana.example")
    }

    @Test func everySourceBecomesTheSamePosts() throws {
        let instagram = try JSONDecoder().decode(
            [JSON].self,
            from: Data(
                #"""
                [{"latestPosts":[{"id":"1","type":"Sidecar","timestamp":"2026-12-02T10:00:00.000Z","displayUrl":"https://scontent.example/a.jpg","images":["https://scontent.example/b.jpg"],"childPosts":[{},{},{}],"url":"https://www.instagram.com/p/One/","likesCount":7},{"id":"2","type":"Image"}]},
                 {"id":"3","type":"Video","productType":"clips","timestamp":"2026-12-05T10:00:00.000Z","displayUrl":"https://www.instagram.com/p/x/","url":"https://www.instagram.com/reel/Three/"}]
                """#.utf8))
        let posts = ReportStudio.posts(from: instagram, channel: .instagram)
        #expect(posts.map(\.kind) == [.carousel, .reel], "a post without a date is no post")
        #expect(posts[0].pictures == ["https://scontent.example/a.jpg", "https://scontent.example/b.jpg"])
        #expect(posts[0].raw["carouselSlideCount"] == .int(3) && posts[0].raw["likes"] == .int(7))
        #expect(posts[1].pictures.isEmpty)
        let facebook = try JSONDecoder().decode(
            [JSON].self,
            from: Data(
                #"[{"posts":[{"created_time":"2026-09-01T00:00:00Z","full_picture":"https://scontent.xx.fbcdn.net/image.jpg","permalink_url":"https://www.facebook.com/photo/?fbid=1","attachments":{"data":[{"media":{"image":{"src":"https://scontent.xx.fbcdn.net/big.jpg"}}}]}}]}]"#
                    .utf8))
        let one = try #require(ReportStudio.posts(from: facebook, channel: .facebook).first)
        #expect(one.pictures == ["https://scontent.xx.fbcdn.net/image.jpg", "https://scontent.xx.fbcdn.net/big.jpg"] && one.address.contains("facebook.com"))
        let tiktok = try JSONDecoder().decode(
            [JSON].self,
            from: Data(
                #"[{"id":"9","createTime":1796121600,"videoMeta":{"coverUrl":"https://p16.example/c.jpeg"},"mediaType":"video","webVideoUrl":"https://www.tiktok.com/@a/video/9","diggCount":12}]"#
                    .utf8))
        let clip = try #require(ReportStudio.posts(from: tiktok, channel: .tiktok).first)
        #expect(clip.kind == .reel && clip.day == Day(2026, 12, 1) && clip.pictures == ["https://p16.example/c.jpeg"])
        #expect(ReportStudio.joined(posts, [posts[0], one]).map(\.address).count == 3)
    }

    @Test func theQuestionNamesTheProfile() {
        let tiktok = ReportStudio.question(.tiktok, "https://www.tiktok.com/@lana.example", most: 50, from: nil)
        #expect(tiktok["profiles"] == .list([.string("lana.example")]))
        let instagram = ReportStudio.question(.instagram, "https://www.instagram.com/lana/", most: 50, from: Day(2026, 12, 1))
        #expect(instagram["onlyPostsNewerThan"] == .string("2026-12-01") && instagram["resultsLimit"] == .int(50))
        #expect(ReportStudio.question(.instagram, "https://www.instagram.com/p/A/", most: 50, from: Day(2026, 12, 1), isPost: true)["resultsLimit"] == .int(1))
    }

    @Test func readersSeeTheirMonth() throws {
        struct Published: Decodable { var reports: [PublishedReport] }
        let lana = try Fixtures.read("scoped-reports", as: Published.self).reports[0]
        let posts = lana.posts(in: Month(2026, 12))
        #expect(posts.count == 10 && posts.count { $0.isReel } == 4)
        let table = PublishedReport.table([.init(date: "2026-12-26T22:00:00.000Z", platform: "instagram", type: "Reel", url: "=1+1")])
        #expect(table == "\"Date\",\"Platform\",\"Type\",\"URL\"\n\"2026-12-27\",\"instagram\",\"Reel\",\"'=1+1\"")
    }
}
