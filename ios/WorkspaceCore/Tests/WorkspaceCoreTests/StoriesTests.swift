import Foundation
import Testing
@testable import WorkspaceCore

struct StoriesTests {
    private struct Page: Decodable { var props: DashboardPage }
    private var feed: StoryFeed { get throws { try #require(try Fixtures.read("dashboard", as: Page.self).props.stories) } }

    @Test func eachCircleHasItsColours() throws {
        let feed = try feed
        #expect(feed.people.map(feed.ring) == [nil, ["#f6d365", "#fb4b55"], ["#34d399", "#38bdf8"], nil])
        #expect(feed.mine?.unread == 1)
        #expect(feed.others.map(\.name) == ["Karo Test", "Cedar Cafe", "Lana Test"])
        #expect(feed.people[0].stories[0].created != nil)
    }

    @Test func watchingEverythingTakesTheColourOff() throws {
        var feed = try feed
        feed.markWatched([302, 303])
        #expect(feed.ring(feed.others[0]) == nil)
        feed.change(304) { _ in false }
        #expect(feed.people.count == 3)
    }

    @Test func answersComeAsAMapOrAsAnEmptyList() throws {
        let feed = try feed
        #expect(feed.others[0].stories[0].answers.isEmpty)
        #expect(feed.others[2].stories[0].answers == ["q1": .written])
        #expect(feed.others[0].stories[0].extras.stickers.map(\.type) == ["emoji", "poll"])
        #expect(feed.others[1].stories[0].extras.stickers.isEmpty)
    }

    @Test func aSongShowsItsPictureWhenTheServerHasOne() throws {
        let read: (String) throws -> StoryExtras.Song = { try JSONDecoder().decode(StoryExtras.Song.self, from: Data($0.utf8)) }
        #expect(try read(#"{"id":7,"title":"Slow Morning","artist":"Test Band","cover":true}"#).picture == "stories/music/7/cover")
        #expect(try read(#"{"id":7,"title":"Slow Morning","artist":"Test Band","cover":false}"#).picture == nil)
        #expect(try read(#"{"id":7}"#).picture == nil)
    }

    @Test func thePackedWordsAreReadAndWrittenAlike() {
        let words = StoryWords("T21207f3a50483601230")
        #expect(words?.color == "#07f3a5" && words?.x == 4 && words?.y == 83 && words?.size == 60 && words?.turn == 123)
        #expect(words?.packed == "T21207f3a50483601230")
        #expect(StoryWords("#7c3aed,#db2777") == nil)
        #expect(StoryWords().packed.count == 20)
    }

    @Test func theSendKeyIsOneNewLineAndNothingElse() {
        #expect(StoryReply.isSendKey("Nice", "Nice\n"))
        #expect(StoryReply.isSendKey("Nice", "Ni\nce"))
        #expect(StoryReply.isSendKey("زۆر جوانە", "زۆر جوانە\n"))
        #expect(StoryReply.isSendKey("Tea\n", "Tea\n\n"))
        #expect(!StoryReply.isSendKey("Nice", "Nice!"))
        #expect(!StoryReply.isSendKey("", "Tea\nor coffee"))
        #expect(!StoryReply.isSendKey("Nice", "Nic\n"))
        #expect(!StoryReply.isSendKey("Nice\n", "Nice"))
        #expect(!StoryReply.isWorthSending(" \n ") && StoryReply.isWorthSending("🔥"))
    }

    @Test func whoWatchedIsRead() throws {
        let activity = try Fixtures.read("story-activity", as: StoryActivity.self)
        #expect(activity.viewers.map(\.emoji) == ["❤️", nil])
        #expect(activity.answers[0].choice == 1 && activity.replies[0].person == 9)
    }
}
