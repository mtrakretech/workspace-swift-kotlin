import Foundation
import Testing
@testable import WorkspaceCore

struct WorkTimeTests {
    @Test func theTeamsDayGoesOnCounting() throws {
        let day = try Fixtures.read("team-today", as: TeamDay.self)
        let now = Date(timeIntervalSince1970: 1_798_455_600)
        #expect(day.items.map { $0.worked(since: now.addingTimeInterval(-60), now: now) } == [14880, 28140, nil])
        #expect(day.items[2].onLeave && !day.items[2].hasRecord)
        #expect(day.items[0].came != nil && day.items[0].left == nil)
    }

    @Test func requestsAndMessagesAreOneConversation() throws {
        let requests = try Fixtures.read("ios-attendance-requests", as: TimeRequests.self), chat = try Fixtures.read("ios-attendance-chat", as: StaffChat.self)
        #expect(requests.reviewer && requests.pages == 2)
        #expect(requests.list[0].isOpen && requests.list[1].approval?.name == "Karo Test")
        #expect(TalkEntry.timeline(chat.messages, requests.list).map(\.id) == ["r5a0c1c3e-3f38-4a57-9d9e-2f6a0f0d1a12", "m11", "m12", "r5a0c1c3e-3f38-4a57-9d9e-2f6a0f0d1a11"])
    }

    @Test func theClocksBookIsRead() throws {
        let book = try Fixtures.read("ios-attendance-manage", as: ClockBook.self)
        #expect(ClockBook.Record.time(book.records[0].arrival) == "10:03")
        #expect(book.corrections[0].canBeEdited && book.sync?.queued == false)
    }

    @Test func aCorrectionSendsOnlyWhatItsKindNeeds() throws {
        let day = try #require(Day("2026-12-28"))
        var one = ClockCorrection(day: day, employee: "9")
        #expect(one.problem == "Write a short reason.")
        one.reason = " Forgot "
        #expect(one.problem == nil)
        #expect(
            one.body == [
                "employee_id": .string("9"), "kind": .string("times"), "start": .string("2026-12-28"), "end": .string("2026-12-28"), "friday": .bool(false),
                "reason": .string("Forgot"), "check_in": .string("10:00"), "check_out": .string("18:00")
            ])
        one.kind = .intervals
        one.end = day.adding(days: 3)
        #expect(one.body["end"] == .string("2026-12-28") && one.body["check_in"] == nil)
        #expect(one.body["intervals"] == .list([.object(["start": .string("10:00"), "end": .string("18:00")])]))
        one.kind = .ignore
        #expect(one.problem != nil)
        one.scan = "2026-12-28T10:07:12"
        #expect(one.problem == nil && one.body["timestamp"] == .string("2026-12-28T10:07:12"))
        one.kind = .hours
        one.hours = 7.5
        #expect(one.body["minutes"] == .int(450))
    }
}
