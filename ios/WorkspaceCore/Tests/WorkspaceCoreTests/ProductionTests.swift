import Foundation
import Testing
@testable import WorkspaceCore

struct ProductionTests {
    private func month() throws -> ProductionMonth { try Fixtures.props("production-month") }

    @Test func theBoardIsRead() throws {
        let board: ProductionBoard = try Fixtures.props("production-board")
        #expect(board.clients.map(\.postedCount) == [3, 4] && board.clients.map(\.editedCount) == [4, 0] && board.clients.map(\.isComplete) == [false, true])
        #expect(board.pendingEditing[0].recordedBy?.name == "Lana Test" && board.pendingEditing[0].day == Day(2026, 12, 20))
        #expect(board.pendingPosting[0].has(.edited) && !board.pendingPosting[0].has(.registered))
    }

    @Test func aMonthKnowsItsWaitingVideosAndWhoDidWhat() throws {
        let month = try month()
        #expect(month.waiting.map(\.recordingName) == ["First snow", "Winter coffee"])
        let people = month.rows[0].people
        #expect(people.map(\.name) == ["Karo Test", "Rona Test"])
        #expect(people.map(\.steps) == [["Edited"], ["XAM", "Date"]])
        #expect(month.rows[1].isBlank && month.rows[2].extra)
    }

    @Test func theRowsOfAllPagesStandUnderEachOtherOnce() throws {
        var first = try month(), second = first, other = first
        for place in second.rows.indices { second.rows[place].position += 20 }
        (second.page, other.month) = (2, "2026-11")
        let whole = ProductionMonth.whole([first, second, other], newest: second)
        #expect(whole.rows.map(\.position) == first.rows.map(\.position) + second.rows.map(\.position) && whole.page == 2)
        // A row that was just saved wins over its older self.
        first.rows[0].recordingName = "Saved"
        #expect(ProductionMonth.whole([try month(), second], newest: first).rows[0].recordingName == "Saved")
    }

    @Test func aDraftIsSentWithItsVersionAndNeedsANameForADay() throws {
        let month = try month()
        var draft = RowDraft(month.rows[1])
        draft.day = Day(2026, 12, 30)
        #expect(!draft.canSave)
        draft.recordingName = "New year"
        #expect(draft.canSave)
        #expect(
            draft.body(month: "2026-12") == [
                "month": .string("2026-12"), "recording_name": .string("New year"), "recorded_at": .string("2026-12-30"), "editing": .bool(false), "posted": .bool(false),
                "cancelled": .bool(false), "notes": .string(""), "version": .int(0)
            ])
    }

    @Test func whatAPersonTypedStaysWhenSomebodyElseSavedFirst() throws {
        let old = try month().rows[0]
        var new = old
        (new.version, new.posted, new.recordingName) = (4, true, "Winter coffee 2")
        var draft = RowDraft(old)
        draft.notes = "Shorter"
        let merged = draft.rebased(from: RowDraft(old), onto: RowDraft(new))
        #expect(merged.notes == "Shorter" && merged.posted && merged.recordingName == "Winter coffee 2" && merged.version == 4)
    }

    @Test func thePostedStepAlsoTakesBackACancelledVideo() throws {
        var draft = RowDraft(try month().rows[0])
        draft.toggle(.posted)
        #expect(draft.posted)
        (draft.posted, draft.cancelled) = (false, true)
        #expect(draft.has(.posted))
        draft.toggle(.posted)
        #expect(!draft.cancelled && !draft.posted)
    }
}
