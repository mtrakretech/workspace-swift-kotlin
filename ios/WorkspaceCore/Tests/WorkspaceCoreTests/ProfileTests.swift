import Foundation
import Testing
@testable import WorkspaceCore

struct ProfileTests {
    @Test func remindersStandOnTheirSide() throws {
        let page = try Fixtures.read("ios-reminder-history", as: ReminderHistory.self)
        #expect(page.list(.own).map(\.id) == ["r41", "r42", "h12"])
        #expect(page.list(.set).map(\.id) == ["h11"])
        #expect(page.list(.own, .open).count == 2 && page.list(.own, .done).count == 1 && page.list(.set, .removed).count == 1)
        #expect(page.list(.own, .done)[0].delay == "2 hours late")
        #expect(page.reminders[0].finish == 41 && page.reminders[0].setBy?.name == "Lana Test")
        #expect(page.team.count == 3)
    }

    @Test func timeInTheApp() throws {
        let page = try Fixtures.read("ios-screen-time", as: ScreenTime.self)
        #expect(page.items.map(\.daySeconds) == [15240, 9120, 0])
        #expect(page.items[0].online && page.items[2].lastActive == nil)
    }

    @Test func theLogSaysWhatHappened() throws {
        struct Page: Decodable { var props: ActivityBook }
        let logs = try Fixtures.read("activity-logs", as: Page.self).props.logs
        #expect(logs.items.map(\.title) == ["Completed Design for Cedar Cafe", "Updated Production Entry · Record #3", "Signed in"])
        #expect(logs.items.map(\.device) == ["Safari on iOS", "Chrome on Windows", "Unknown device"])
        #expect(
            logs.items[0].changes[0].changes == [
                .init(field: "Completed at", before: "Not set", after: "2026-12-28 14:05:00"), .init(field: "Posting status", before: "pending", after: "completed")
            ])
        #expect(logs.items[1].changes.map(\.title) == ["Production Entry · Record #3", "Submitted information"])
        #expect(logs.items[1].changes[0].changes == [.init(field: "editing", before: "No", after: "Yes")])
        #expect(logs.items[2].metadata == nil && logs.items[2].changes.isEmpty)
        #expect(logs.items.map(\.icon) == ["checkmark", "pencil", "person.badge.key"])
    }

    @Test func thePhonesAddressHasTheLengthsTheServerWants() {
        let keys = PushAddress()
        #expect(keys.p256dh.count == 87 && keys.auth.count == 22 && keys.p256dh.hasPrefix("B"))
        #expect((keys.p256dh + keys.auth).allSatisfy { $0.isASCII && ($0.isLetter || $0.isNumber || $0 == "-" || $0 == "_") })
        #expect(PushAddress.endpoint(Data([0, 10, 255])) == "https://apns.violakrd.app/000aff")
    }
}
