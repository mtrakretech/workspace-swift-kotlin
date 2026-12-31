import Foundation
import Testing
@testable import WorkspaceCore

@MainActor @Suite struct LiveTests {
    private final class Count { var value = 0; var isOpen = false; var told: [Set<String>] = [] }
    private func until(_ what: () -> Bool) async { for _ in 0 ..< 400 where !what() { try? await Task.sleep(for: .milliseconds(5)) } }

    @Test func anAnswerIsNeverOlderThanTheQuestion() async {
        let count = Count()
        let fetch = Fetch { count.value += 1; while !count.isOpen { try? await Task.sleep(for: .milliseconds(2)) }; return true }
        async let first: Void = fetch.run()
        await until { count.value == 1 }
        // A message arrives while the first answer is on its way: that answer may not have it.
        async let second: Void = fetch.run()
        async let third: Void = fetch.run()
        try? await Task.sleep(for: .milliseconds(20))
        count.isOpen = true
        _ = await (first, second, third)
        #expect(count.value == 2)
    }

    @Test func whatFailedIsTriedAgainByItself() async {
        let count = Count()
        let fetch = Fetch(pauses: [.milliseconds(5), .milliseconds(5)]) { count.value += 1; return count.value == 3 }
        await fetch.run()
        #expect(count.value == 1)
        await until { count.value == 3 }
        try? await Task.sleep(for: .milliseconds(40))
        #expect(count.value == 3)
    }

    @Test func itGivesUpAfterTheLastPauseAndStartsAnewWhenAsked() async {
        let count = Count()
        let fetch = Fetch(pauses: [.milliseconds(5)]) { count.value += 1; return false }
        await fetch.run()
        try? await Task.sleep(for: .milliseconds(60))
        #expect(count.value == 2)
        await fetch.run()
        await until { count.value == 4 }
        #expect(count.value == 4)
    }

    @Test func aLostAnswerLosesNoChange() async {
        let count = Count()
        let answers: [[String: Double]?] = [["chats": 1], nil, ["chats": 2], ["chats": 2], ["chats": 2, "tasks": 1]]
        let watch = LiveWatch(every: { .milliseconds(1) }) {
            defer { count.value += 1 }
            guard let areas = answers[min(count.value, answers.count - 1)] else { throw WorkspaceError.offline }
            return LiveMarks(areas: areas)
        } began: { count.isOpen = true } changed: { count.told.append($0) }
        let task = Task { await watch.run() }
        await until { count.told.count == 2 }
        task.cancel()
        #expect(count.isOpen && count.told == [["chats"], ["tasks"]])
    }

    @Test func oneLostAnswerDoesNotMakeItSlow() {
        #expect([0, 1, 2, 3].map { LiveWatch.pause(.seconds(1), after: $0) } == [.seconds(1), .seconds(1), .seconds(2), .seconds(4)])
        #expect(LiveWatch.pause(.seconds(3), after: 40) == .seconds(30))
    }

    @Test func whoeverLooksAtAMovingChatWaitsLeast() {
        #expect(LiveWatch.pace(isWatched: true, quiet: .seconds(2)) == .milliseconds(350))
        #expect(LiveWatch.pace(isWatched: true, quiet: .seconds(60)) == .milliseconds(600))
        #expect(LiveWatch.pace(isWatched: false, quiet: .zero) == .seconds(3))
    }

    @Test func saysWhoIsDoingWhat() {
        let chat = Chat(id: "a", kind: .group, name: "Shoot", people: [ChatPerson(id: 1, name: "Sara Ali"), ChatPerson(id: 2, name: "Karo"), ChatPerson(id: 3, name: "Rona")])
        func groups(_ all: (Int, ChatDoing.What)...) -> [ChatDoing.Group] { ChatDoing.groups(all.map { ChatDoing(chat: "a", person: $0.0, what: $0.1) }, in: chat) }
        #expect(groups().isEmpty && groups((9, .typing)).isEmpty && ChatDoing.groups([ChatDoing(chat: "b", person: 1, what: .typing)], in: chat).isEmpty)
        #expect(groups((1, .typing)).map(\.words) == ["Sara is typing"])
        #expect(groups((1, .typing), (2, .typing)).map(\.words) == ["Sara and Karo are typing"])
        #expect(groups((1, .typing), (2, .typing), (3, .typing)).map(\.words) == ["3 people are typing"])
        #expect(groups((3, .photo), (3, .file)).map(\.words) == ["Rona is sending a photo", "Rona is sending a file"])
        // Everybody has a place in the chat, each kind once.
        let both = groups((2, .recording), (1, .typing), (3, .recording))
        #expect(both.map(\.what) == [.recording, .typing] && both[0].people.map(\.id) == [2, 3])
        #expect(ChatMedia.Kind.video.doing == .video && ChatMedia.Kind.voice.doing == .voice)
    }

    @Test func aPressAndAHoldBothRecord() {
        var hold = VoiceHold()
        #expect(hold.down() == .start && hold.down() == nil)
        // A short press goes on without the finger, until it is sent or thrown away.
        #expect(hold.up(after: 0.1) == .lock && hold.isLocked && hold.up(after: 3) == nil)
        hold.end()
        // Held, it ends with the finger.
        #expect(hold.down() == .start && hold.up(after: 2) == .send && !hold.isLocked)
    }

    @Test func aHeldVoiceMessageIsThrownAwayOrLockedBySliding() {
        var hold = VoiceHold()
        _ = hold.down()
        #expect(hold.moved(x: -60, y: -20) == nil && hold.moved(x: -121, y: 0) == .cancel)
        // The finger is still there: nothing more comes from it.
        #expect(hold.moved(x: 0, y: -90) == nil && hold.up(after: 2) == nil)
        #expect(hold.down() == .start && hold.moved(x: 0, y: -81) == .lock && hold.moved(x: -130, y: 0) == nil && hold.up(after: 2) == nil && hold.isLocked)
    }

    @Test func aReactionStandsBesideItsPerson() {
        var one = ChatMessage(from: 1, text: "Hi")
        one.react("❤️", by: 2); one.react("🙏", by: 3)
        #expect(one.reactions(of: 2) == ["❤️"] && one.reactions(of: 3) == ["🙏"] && one.reactions(of: 4).isEmpty)
    }
}
