import Foundation
import Testing
@testable import WorkspaceCore

struct SpaceTests {
    private struct Page<Props: Decodable>: Decodable { var props: Props }
    private var board: SpaceBoard { get throws { try Fixtures.read("ios-space", as: Page<SpaceBoard>.self).props } }

    @Test func aBoard() throws {
        let board = try board
        #expect(
            board.shown.map(\.id) == [21, 22, 23, 24] && board.shown[3].place == SpacePoint(x: 740, y: 65) && board.cards[2].name == "List" && board.cards[2].colour == "#c2c2c2")
        #expect(board.wires.map(\.id) == [.task(card: 21), .line(31), .line(32)] && board.wires[0].to == 24 && board.wires[1].colour == "#c2c2c2")
        #expect(
            board.cards[1].assets.map(\.isPicture) == [true, false] && board.tasks[0].day == Day("2027-01-04") && board.tasks[0].typeName == "Reel"
                && board.clients[0].picture == "/clients-calendar/storage/logos/cedar.png")
        #expect(try Fixtures.read("ios-spaces", as: Page<SpacesPage>.self).props.spaces[0].changed != nil)
    }

    @Test func whatIsUnderTheFingersStaysThere() {
        let look = SpaceMap.Look(x: 30, y: -20, zoom: 0.8), before = look.board(100, 200), next = look.pinched(by: 1.5, from: (100, 200), to: (120, 180)),
            after = next.board(120, 180)
        #expect(abs(before.x - after.x) < 0.001 && abs(before.y - after.y) < 0.001 && next.zoom == 0.8 * 1.5 && look.pinched(by: 99, from: (0, 0), to: (0, 0)).zoom == 2)
    }

    @Test func everythingFitsAndIsArranged() throws {
        let board = try board, cards = board.shown.map { (place: $0.place, height: 160.0) }, room = SpaceMap.Size(width: 400, height: 800)
        let look = SpaceMap.fit(cards, in: room)
        for card in cards {
            let x = Double(card.place.x) * look.zoom + look.x, y = Double(card.place.y) * look.zoom + look.y
            #expect(x >= 0 && x + 260 * look.zoom <= 400 && y >= 0 && y + 160 * look.zoom <= 800)
        }
        #expect(SpaceMap.fit([], in: room).zoom == 1)
        let places = SpaceMap.arranged((1 ... 5).map { ($0, 200) }, wires: [.init(id: .line(1), from: 4, to: 5, colour: "")])
        #expect(
            places[4] == SpacePoint(x: 100, y: 80) && places[5] == SpacePoint(x: 500, y: 80) && places[1] == SpacePoint(x: 900, y: 80) && places[2] == SpacePoint(x: 100, y: 380))
    }

    @Test func aLineIsFoundByAFinger() {
        let line = SpaceMap.Curve(from: SpacePoint(x: 0, y: 0), to: SpacePoint(x: 600, y: 200))
        #expect(line.x1 == 292 && line.x4 == 568 && line.distance(292, 65) < 0.001 && line.distance(430, 165) < 2 && line.distance(430, 400) > 150)
        #expect(SpaceMap.Curve(from: SpacePoint(x: 600, y: 0), to: SpacePoint(x: 0, y: 0)).x1 == 568)
    }

    @Test func stepsGoBackAndForth() {
        let move = SpaceStep.move(card: 3, from: SpacePoint(x: 1, y: 2), to: SpacePoint(x: 5, y: 6)).request(back: true)
        #expect(move.path == "nodes/3/history-position" && move.body["expected_x"] == 5 && move.body["y"] == 2)
        let line = SpaceStep.line(from: 1, to: 2, made: true)
        #expect(line.request(back: true).body["present"] == false && line.request(back: false).body["present"] == true)
        let task = SpaceStep.task(card: 3, from: nil, to: 9).request(back: false).body
        #expect(task["expected"] == .null && task["task_id"] == 9 && SpaceStep.text(card: 1, from: "a", to: "b").request(back: true).body["content"] == "a")
    }
}
