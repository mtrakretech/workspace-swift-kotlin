import Foundation
import Testing
@testable import WorkspaceCore

struct ChatsTests {
    private func at(_ text: String) -> Date { ISO8601DateFormatter().date(from: text)! }
    private func message(_ id: String, _ from: Int?, _ time: String) -> ChatMessage { ChatMessage(id: id, from: from, text: id, at: at(time)) }

    /// A client's logo is never cut by a circle, a picture that was chosen fills it.
    @Test func aChosenPictureIsNotTheLogo() {
        var chat = Chat(id: "a", kind: .client, name: "Test Cafe", people: [])
        #expect(!chat.hasOwnPhoto)
        chat.photo = "https://workspace.example/storage/clients/logo.png"
        #expect(!chat.hasOwnPhoto)
        for own in ["https://workspace.example/clients-calendar/workspace/chats/a/photo?v=1", "file:///tmp/a.jpg"] { chat.photo = own; #expect(chat.hasOwnPhoto) }
    }

    @Test func messagesOfOnePersonStandTogether() {
        let lines = ChatLine.lines([
            message("a", 1, "2026-12-30T09:00:00Z"), message("b", 1, "2026-12-30T09:02:00Z"), message("c", 2, "2026-12-30T09:03:00Z"),
            message("d", 2, "2026-12-30T09:20:00Z"), message("e", nil, "2026-12-31T09:00:00Z"), message("f", 2, "2026-12-31T09:01:00Z")
        ], firstUnread: "f")
        let looks = lines.map { line -> String in
            switch line {
            case .day: "day"
            case .unread: "unread"
            case .note(let one): "note \(one.id)"
            case .message(let one, let first, let last): "\(one.id)\(first ? " first" : "")\(last ? " last" : "")"
            }
        }
        #expect(looks == ["day", "a first", "b last", "c first last", "d first last", "day", "note e", "unread", "f first last"])
        #expect(Set(lines.map(\.id)).count == lines.count)
    }

    @Test func daysAreTheOnesInErbil() {
        // 22:30 in London is already the next day in Erbil.
        #expect(ChatLine.lines([message("a", 1, "2026-12-30T20:00:00Z"), message("b", 1, "2026-12-30T22:30:00Z")]).count == 4)
    }

    @Test func onePersonHasOneReaction() {
        var one = message("a", 1, "2026-12-30T09:00:00Z")
        one.react("👍", by: 2)
        one.react("👍", by: 3)
        one.react("🔥", by: 2)
        #expect(one.reactions == [ChatReaction(emoji: "👍", people: [3]), ChatReaction(emoji: "🔥", people: [2])])
        one.react("🔥", by: 2)
        #expect(one.reactions == [ChatReaction(emoji: "👍", people: [3])])
    }

    @Test func pollTakesOneAnswerOrMany() {
        var poll = ChatPoll(question: "Lunch?", options: ["Rice", " ", "Soup"])
        #expect(poll.options.map(\.text) == ["Rice", "Soup"] && poll.isReady)
        poll.choose(0, by: 1)
        poll.choose(1, by: 1)
        #expect(poll.options.map(\.voters) == [[], [1]])
        poll.choose(1, by: 1)
        #expect(poll.voters.isEmpty)
        poll.allowsMany = true
        poll.choose(0, by: 1)
        poll.choose(1, by: 1)
        #expect(poll.options.map(\.voters) == [[1], [1]] && poll.share(poll.options[0]) == 1)
        #expect(!ChatPoll(question: "Only one?", options: ["Yes"]).isReady)
        var list = ChatPoll(question: "To do", options: ["Film"], isChecklist: true)
        list.choose(0, by: 1)
        #expect(list.isReady && list.options[0].voters == [1])
        list.choose(0, by: 2)
        #expect(list.options[0].voters.isEmpty)
    }

    @Test func emojiAloneAreLarge() {
        func large(_ text: String) -> Bool { ChatMessage(from: 1, text: text).isLargeEmoji }
        #expect(large("👍") && large("❤️🔥") && large("👨‍👩‍👧"))
        #expect(!large("123") && !large("ok 👍") && !large("👍👍👍👍") && !large("") && !large("سڵاو"))
    }

    @Test func rightsInAGroup() {
        var chat = Chat(id: "c", kind: .client, name: "Cedar", people: [ChatPerson(id: 1, name: "A", standing: .owner), ChatPerson(id: 2, name: "B")])
        #expect(chat.may(.manage, 1) && chat.may(.pin, 1) && !chat.may(.manage, 2) && !chat.may(.pin, 2) && chat.may(.send, 2))
        #expect(!chat.may(.send, 3))
        chat.rules.canSend = false
        #expect(!chat.may(.sendMedia, 2) && chat.may(.send, 1))
    }

    @Test func listPutsPinnedFirstAndCountsOnlyLoudChats() {
        func chat(_ id: String, _ kind: Chat.Kind, _ time: String, unread: Int, _ set: (inout Chat) -> Void = { _ in }) -> Chat {
            var chat = Chat(id: id, kind: kind, name: id, people: [])
            (chat.last, chat.unread) = (message(id, 1, time), unread)
            set(&chat)
            return chat
        }
        let chats = [
            chat("old", .client, "2026-12-01T09:00:00Z", unread: 2), chat("new", .client, "2026-12-30T09:00:00Z", unread: 1) { $0.isMuted = true },
            chat("team", .team, "2026-11-01T09:00:00Z", unread: 0) { $0.isPinned = true; $0.isMarkedUnread = true }, chat("away", .client, "2026-12-31T09:00:00Z", unread: 5) { $0.isArchived = true }
        ]
        #expect(chats.shown(in: .all).map(\.id) == ["team", "new", "old"])
        #expect(chats.shown(in: .clients).map(\.id) == ["new", "old"] && chats.shown(in: .team).map(\.id) == ["team"])
        #expect(chats.shown(in: .all, isArchive: true).map(\.id) == ["away"] && chats.shown(in: .all, words: "OL").map(\.id) == ["old"])
        #expect(chats.unread == 3)
    }

    @Test func words() {
        let now = at("2026-12-31T09:00:00Z")
        #expect(ChatWords.when(at("2026-12-31T06:05:00Z"), now: now) == "9:05 AM" && ChatWords.when(at("2026-12-29T09:00:00Z"), now: now) == "Tue")
        #expect(ChatWords.when(at("2026-12-20T09:00:00Z"), now: now) == "20/12" && ChatWords.when(at("2025-12-20T09:00:00Z"), now: now) == "20/12/25")
        #expect(ChatWords.moment(at("2026-12-31T06:05:00Z"), now: now) == "Today at 9:05 AM" && ChatWords.moment(at("2026-12-30T10:39:00Z"), now: now) == "Yesterday at 1:39 PM")
        #expect(ChatWords.moment(at("2026-12-20T21:30:00Z"), now: now) == "December 21 at 12:30 AM" && ChatWords.moment(at("2025-12-20T09:00:00Z"), now: now) == "December 20, 2025 at 12:00 PM")
        #expect(ChatWords.listed(at("2026-12-31T06:05:00Z"), now: now) == "Today, 9:05 AM" && ChatWords.listed(at("2026-12-30T09:00:00Z"), now: now) == "Yesterday, 12:00 PM")
        #expect(ChatWords.listed(at("2026-12-29T09:00:00Z"), now: now) == "Tuesday" && ChatWords.listed(at("2026-12-20T09:00:00Z"), now: now) == "December 20" && ChatWords.listed(at("2025-12-20T09:00:00Z"), now: now) == "December 20, 2025")
        #expect(ChatWords.day(now, now: now) == "Today" && ChatWords.day(at("2026-12-30T09:00:00Z"), now: now) == "December 30")
        #expect(["2026-12-30T21:05:00Z", "2026-12-31T09:00:00Z", "2026-12-31T10:39:00Z"].map { ChatWords.time(at($0)) } == ["12:05 AM", "12:00 PM", "1:39 PM"])
        #expect(ChatWords.length(7.9) == "0:07" && ChatWords.length(760) == "12:40" && ChatWords.size(500) == "1 KB" && ChatWords.size(5 << 20) == "5.0 MB")
        #expect(ChatWords.presence(ChatPerson(id: 1, name: "", lastSeen: at("2026-12-31T08:55:00Z")), now: now) == "last seen 5 min ago")
        var photo = ChatMessage(from: 1)
        photo.media = [ChatMedia(kind: .photo, address: "a"), ChatMedia(kind: .photo, address: "b")]
        #expect(photo.summary == "2 photos")
        photo.media.append(ChatMedia(kind: .video, address: "c"))
        #expect(photo.summary == "3 photos and videos")
        #expect(ChatMessage(from: 1, text: "See violakrd.com and https://example.com/a?b=1 now").links.count == 2)
    }
}
