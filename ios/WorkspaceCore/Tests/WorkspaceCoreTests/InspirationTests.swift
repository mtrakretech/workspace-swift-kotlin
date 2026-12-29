import Foundation
import Testing
@testable import WorkspaceCore

struct InspirationTests {
    private struct Page: Decodable { var board: InspirationBoard }
    private var board: InspirationBoard { get throws { try Fixtures.read("ios-inspiration", as: Page.self).board } }

    @Test func theBoardIsRead() throws {
        let board = try board
        let ideas = board.ideas(in: board.categories[0])
        #expect(ideas.map(\.id) == ["insp_2", "insp_1"])
        #expect(ideas[0].platform == .instagram && ideas[0].opensSource && ideas[0].picture == nil)
        #expect(ideas[1].thumbnail == "/clients-calendar/workspace/inspiration/images/team-abc123.jpg?thumbnail=1" && !ideas[1].opensSource && ideas[1].authorName == "Rona Test")
        let old = board.ideas(in: board.categories[1])[0]
        #expect(old.link?.absoluteString == "https://www.example.com/towers" && old.note.isEmpty && old.platform == nil && old.picture == "https://example.com/tower.jpg")
    }

    @Test func changesKeepWhatTheAppDoesNotKnow() throws {
        var board = try board
        let coffee = board.categories[0], idea = board.ideas(in: coffee)[1]
        board.rename(coffee, to: "Cafes")
        board.write(idea, note: " Soft light ", link: "")
        let changed = try #require(board.ideas.first { $0.id == idea.id })
        #expect(changed.note == "Soft light" && changed.raw["sourceUrl"] == .null && changed.raw["tags"] == .list([.string("kept")]) && changed.raw["category"] == .string("Cafes"))
        guard case .list(let items)? = board.body["items"], case .object(let first) = items[0] else { Issue.record("no items"); return }
        #expect(first["author"] == nil && board.body["revision"] == .int(4))
        board.delete(board.categories[0])
        #expect(board.ideas.map(\.id) == ["insp_3"] && board.categories.count == 5)
    }

    @Test func aNewCategoryHasAnIdTheServerTakes() {
        #expect(IdeaCategory(name: "Toys").id.wholeMatch(of: #/custom-[a-z0-9-]{1,80}/#) != nil)
    }
}
