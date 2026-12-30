import Foundation
import Testing
@testable import WorkspaceCore

struct StoryDraftTests {
    private let people = [StoryMember(id: 1, name: "Rona", avatar: nil), StoryMember(id: 2, name: "Rona Test", avatar: nil), StoryMember(id: 3, name: "Karo Test", avatar: nil)]

    @Test func namesInTheText() {
        #expect(StoryTags.find("Thanks @Rona Test and @Karo Test!", in: people).map(\.user) == [2, 3])
        #expect(StoryTags.find("@Rona, @Ronaldo", in: people).map(\.user) == [1] && StoryTags.find("rona@example.com", in: people).isEmpty)
        #expect(StoryTags.asked("Hello @Ka") == "Ka" && StoryTags.asked("Hello Ka") == nil && StoryTags.asked("a@b") == nil)
        #expect(
            StoryTags.offers("Hello @te", people).map(\.id) == [2, 3] && StoryTags.finish("Hello @Ka", with: people[2]) == "Hello @Karo Test "
                && StoryTags.offers("Hello @Karo Test ", people).isEmpty)
    }

    @Test func aPictureStaysOverItsFrame() throws {
        let screen = 9.0 / 16
        #expect(StoryView().crop(ratio: 0.75, screen: screen) == nil)
        let twice = try #require(StoryView(zoom: 2).crop(ratio: screen, screen: screen))
        #expect(twice == StoryCrop(x: 0.25, y: 0.25, w: 0.5, h: 0.5))
        let kept = StoryView(zoom: 2, x: 3, y: -3).kept(ratio: screen, screen: screen)
        #expect(kept == StoryView(zoom: 2, x: 0.5, y: -0.5))
        // A wide photo stands whole in the middle. At twice the size half of its width is in sight, and all of its height.
        let wide = try #require(StoryView(zoom: 2).crop(ratio: 1.5, screen: screen))
        #expect(abs(wide.w - 0.5) < 0.001 && abs(wide.h - 1) < 0.001)
    }

    @Test func aDrawingLosesOnlyWhatNobodySees() {
        #expect(StoryExtras.Line.thin([0, 0, 50, 1, 100, 0]) == [0, 0, 100, 0])
        #expect(StoryExtras.Line.thin([0, 0, 50, 40, 100, 0]) == [0, 0, 50, 40, 100, 0])
        #expect(!StoryExtras.isFull([.init(color: "#ffffff", width: 14, points: [0, 0])]))
    }

    @Test func whatIsSent() throws {
        let feed = try JSONDecoder().decode(
            StoryFeed.self,
            from: Data(
                #"{"me":{"id":1,"name":"Rona Test"},"people":[],"can":{"post":true,"photo":true,"share":["team","clients"],"share_default":["team"],"hours":[12,24]},"settings":{}}"#
                    .utf8))
        var draft = StoryDraft(.photo(Data()))
        draft.stickers = [StoryExtras.Sticker("poll", "Tea?", options: ["Yes", "No"]), StoryExtras.Sticker("mention", "Karo Test", user: 3)]
        draft.stickers[0].turn = -10
        draft.lines = [.init(color: "#ffffff", width: 14, drawn: [1.4, 2.6])]
        var body = draft.body(upload: "u", can: feed.can)
        #expect(body["background"] == nil && body["hours"] == .int(24) && body["audience"].fields["team"] == .bool(true) && body["audience"].fields["clients"] == .bool(false))
        let extras = body["extras"].fields
        #expect(
            Optional(extras["stickers"].items[0]).fields["turn"] == .number(350) && Optional(extras["stickers"].items[1]).fields["user"] == .int(3)
                && Optional(extras["lines"].items[0]).fields["points"] == .list([.int(1), .int(3)]))
        draft.caption = " Good morning "
        body = draft.body(upload: "u", can: feed.can)
        #expect(body["caption"] == "Good morning" && body["background"] == "T000ffffff50502800000".prefixed(20))
    }

    @Test func stickersAreTheSameOnBothPhones() throws {
        struct List: Decodable {
            struct Group: Decodable { var name: String, stickers: [One] }
            struct One: Decodable, Equatable { var text: String, look: Int, move: String }
            var groups: [Group]
        }
        let wanted = try Fixtures.read("story-stickers", as: List.self).groups
        #expect(StoryExtras.groups.map(\.name) == wanted.map(\.name))
        for (here, there) in zip(StoryExtras.groups, wanted) {
            #expect(here.stickers.map { List.One(text: $0.text, look: $0.look ?? -1, move: $0.move ?? "") } == there.stickers)
        }
        let all = StoryExtras.groups.flatMap(\.stickers)
        // The server takes no more letters, colours or movements than these.
        #expect(all.allSatisfy { $0.text.unicodeScalars.count <= 24 && (0 ... 7).contains($0.look ?? -1) && StoryExtras.moves.contains($0.move ?? "") })
    }

    @Test func ownStickersAreNeverSentAsStickers() throws {
        let feed = try JSONDecoder().decode(
            StoryFeed.self, from: Data(#"{"me":{"id":1,"name":"Rona Test"},"people":[],"can":{"post":true,"share":["team"],"share_default":["team"],"hours":[24]},"settings":{}}"#.utf8))
        var draft = StoryDraft(.photo(Data()))
        draft.stickers = [StoryExtras.Sticker(StoryExtras.own, "1-abc")]
        #expect(draft.body(upload: "u", can: feed.can)["extras"] == nil)
        draft.stickers.append(StoryExtras.Sticker("badge", "NEW", move: "beat", look: 0))
        guard case .object(let extras)? = draft.body(upload: "u", can: feed.can)["extras"], case .list(let sent)? = extras["stickers"], case .object(let badge)? = sent.first else {
            Issue.record("The badge is missing.")
            return
        }
        #expect(sent.count == 1 && badge["type"] == .string("badge"))
    }

    @Test func aSongStartsALittleWayIn() throws {
        let track = try JSONDecoder().decode(StoryTrack.self, from: Data(#"{"id":4,"title":"Slow Rain","artist":"Test Band","seconds":200,"image":null,"saved":false}"#.utf8))
        var sound = StorySound(track, isVideo: false, length: 30)
        #expect(sound.start == 40 && sound.lasts(30) == 15)
        sound.move(to: 500, length: 30)
        #expect(sound.start == 185 && StorySound(track, isVideo: true, length: 60).lasts(60) == 60)
    }

    @Test func aVideoWithoutItsSoundKeepsItsSong() throws {
        let feed = try JSONDecoder().decode(StoryFeed.self, from: Data(#"{"me":{"id":1,"name":"Rona Test"},"people":[],"can":{"post":true,"share":["team"],"share_default":["team"],"hours":[24]},"settings":{}}"#.utf8))
        let track = try JSONDecoder().decode(StoryTrack.self, from: Data(#"{"id":4,"title":"Slow Rain","artist":"Test Band","seconds":200,"image":null,"saved":false}"#.utf8))
        var draft = StoryDraft(.video(URL(filePath: "/film.mp4")))
        draft.sound = StorySound(track, isVideo: true, length: 20)
        func original() -> JSON? { if case .object(let sound)? = draft.body(upload: "u", can: feed.can)["sound"] { sound["original"] } else { nil } }
        #expect(original() == .int(40))
        draft.isMuted = true
        #expect(original() == .int(0) && draft.sound?.original == 40)
        draft.sound = nil
        #expect(draft.body(upload: "u", can: feed.can)["sound"] == nil)
    }

    @Test func addressesAndCollages() {
        #expect(
            webAddress("example.com/menu")?.absoluteString == "https://example.com/menu" && webAddress("hello") == nil && webAddress("two words.com") == nil
                && webAddress("ftp://example.com") == nil)
        let cells = StoryCollage.cells(3)
        #expect(cells.count == 3 && cells[0].w == 1080 && cells[0].h == 956 && cells[1].w == 536 && cells[2].x == 544)
        #expect(skyEmoji("HeavyRain", isDay: true) == "🌧️" && skyEmoji("Clear", isDay: false) == "🌙")
    }
}

private extension String { func prefixed(_ count: Int) -> JSON { .string(String(prefix(count))) } }
