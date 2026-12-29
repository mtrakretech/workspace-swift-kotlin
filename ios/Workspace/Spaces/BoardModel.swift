import SwiftUI
import WorkspaceCore

/// One open board: what is on it, how it is looked at, and what can be taken back.
@Observable final class BoardModel {
    struct Hold: Equatable { var card: Int, side: Side }
    enum Side { case left, right }
    let id: Int
    private(set) var remote: Remote<SpaceBoard>
    var look = SpaceMap.Look()
    var room = SpaceMap.Size(width: 390, height: 700)
    var heights: [Int: Double] = [:]
    /// Places that are still on their way to the server.
    private var moved: [Int: SpacePoint] = [:]
    /// The card whose handle was pressed. The next card that is pressed is joined with it.
    var held: Hold?
    /// The end of a line that a finger is pulling, on the board.
    var pull: (from: Hold, x: Double, y: Double)?
    var glowing: SpaceBoard.Wire.Kind?
    private(set) var steps: [SpaceStep] = []
    private(set) var done = 0
    private(set) var isBusy = false
    private var hasLook = false
    private let person: SignedIn
    private var key: String { "space-look-\(id)" }

    init(id: Int, person: SignedIn) {
        (self.id, self.person) = (id, person)
        let workspace = person.workspace
        remote = Remote(person.app) { try await workspace.space(id) }
        if let kept = UserDefaults.standard.data(forKey: key).flatMap({ try? JSONDecoder().decode(SpaceMap.Look.self, from: $0) }) { (look, hasLook) = (kept, true) }
    }

    var board: SpaceBoard? { remote.value }
    var cards: [SpaceCard] {
        (board?.shown ?? []).map { card in
            var card = card; if let place = moved[card.id] { card.place = place }; return card
        }
    }
    var wires: [SpaceBoard.Wire] { board?.wires ?? [] }
    var canUndo: Bool { done > 0 && !isBusy }
    var canRedo: Bool { done < steps.count && !isBusy }
    func height(_ card: Int) -> Double { heights[card] ?? 150 }

    func refresh() async {
        await remote.refresh()
        // What the server knows by now needs no copy here, which would hide a later move by somebody else.
        for card in board?.shown ?? [] where moved[card.id] == card.place { moved[card.id] = nil }
        if !hasLook, board != nil { hasLook = true; try? await Task.sleep(for: .milliseconds(80)); fit(animated: false) }
    }
    func keepLook() { if let data = try? JSONEncoder().encode(look) { UserDefaults.standard.set(data, forKey: key) } }

    // MARK: Looking

    func fit(animated: Bool = true) {
        let next = SpaceMap.fit(cards.map { ($0.place, height($0.id)) }, in: room)
        if animated { withAnimation(.smooth(duration: 0.4)) { look = next } } else { look = next }
        keepLook()
    }
    func zoom(by amount: Double) {
        withAnimation(.snappy) { look = look.pinched(by: amount, from: (room.width / 2, room.height / 2), to: (room.width / 2, room.height / 2)) }; keepLook()
    }
    /// Where a new card goes: into the middle of what is seen.
    var middle: SpacePoint { let point = look.board(room.width / 2, room.height / 2); return SpacePoint(point.x - 130, point.y - 80) }

    // MARK: Changing

    private func note(_ step: SpaceStep) { steps = Array(steps.prefix(done)) + [step]; done = steps.count }

    @discardableResult func send(_ words: String? = nil, _ work: @escaping () async throws -> Void) async -> Bool {
        isBusy = true
        defer { isBusy = false }
        do { try await work(); await refresh(); if let words { person.tell(words) }; return true } catch {
            person.tell(error.localizedDescription, isProblem: true); await refresh(); return false
        }
    }

    func drag(_ card: Int, to place: SpacePoint) { moved[card] = place }
    func drop(_ card: SpaceCard, from: SpacePoint) {
        guard let to = moved[card.id], to != from else { return }
        Task {
            if await send(nil, { [id, person] in try await person.workspace.changeCard(card.id, ["x": .int(to.x), "y": .int(to.y)], in: id) }) {
                note(.move(card: card.id, from: from, to: to))
            } else {
                moved[card.id] = nil
            }
        }
    }

    func arrange() {
        let places = SpaceMap.arranged(cards.map { ($0.id, height($0.id)) }, wires: wires), before = Dictionary(uniqueKeysWithValues: cards.map { ($0.id, $0.place) })
        let changed = places.filter { before[$0.key] != $0.value }.sorted { $0.key < $1.key }
        guard !changed.isEmpty else { return fit() }
        withAnimation(.smooth(duration: 0.45)) {
            moved.merge(changed.map { ($0.key, $0.value) }) { $1 }; look = SpaceMap.fit(cards.map { ($0.place, height($0.id)) }, in: room)
        }
        keepLook()
        Task { await send { [id, person] in for one in changed { try await person.workspace.changeCard(one.key, ["x": .int(one.value.x), "y": .int(one.value.y)], in: id) } } }
    }

    func play(back: Bool) {
        guard back ? canUndo : canRedo else { return }
        let step = steps[back ? done - 1 : done]
        Task { if await send(nil, { [id, person] in try await person.workspace.play(step, back: back, in: id) }) { done += back ? -1 : 1 } else { (steps, done) = ([], 0) } }
    }

    func write(_ card: SpaceCard, _ text: String, _ others: [String: JSON]) async -> Bool {
        let before = card.content ?? "", isNew = text != before
        var fields = others
        if isNew { fields["content"] = .string(text) }
        guard !fields.isEmpty else { return true }
        let isSent = await send { [id, person] in try await person.workspace.changeCard(card.id, fields, in: id) }
        if isSent, isNew, card.kind.isWritten { note(.text(card: card.id, from: before, to: text)) }
        return isSent
    }

    /// Joins two cards. A calendar task is joined in its own way: a card belongs to one task at most.
    func join(_ hold: Hold, with other: Int) {
        (held, pull) = (nil, nil)
        guard let board, let first = board.card(hold.card), let second = board.card(other), first.id != second.id else { return }
        if first.kind == .task || second.kind == .task {
            guard first.kind != second.kind else { return person.tell("Two calendar tasks can't be joined.", isProblem: true) }
            let (card, task) = first.kind == .task ? (second, first.task) : (first, second.task)
            setTask(task, of: card)
        } else {
            let (from, to) = hold.side == .left ? (second.id, first.id) : (first.id, second.id)
            guard !board.lines.contains(where: { $0.from == from && $0.to == to }) else { return }
            Task {
                guard await send(nil, { [id, person] in try await person.workspace.connect(from, to, in: id) }) else { return }
                note(.line(from: from, to: to, made: true))
                if let line = self.board?.lines.first(where: { $0.from == from && $0.to == to }) { glow(.line(line.id)) }
            }
        }
    }
    func setTask(_ task: Int?, of card: SpaceCard) {
        guard card.task != task else { return }
        let step = SpaceStep.task(card: card.id, from: card.task, to: task)
        Task { if await send(nil, { [id, person] in try await person.workspace.play(step, back: false, in: id) }) { note(step); if task != nil { glow(.task(card: card.id)) } } }
    }
    func cut(_ wire: SpaceBoard.Wire) {
        switch wire.id {
        case .task(let card): if let card = board?.card(card) { setTask(nil, of: card) }
        case .line(let line):
            Task { if await send(nil, { [id, person] in try await person.workspace.disconnect(line, in: id) }) { note(.line(from: wire.from, to: wire.to, made: false)) } }
        }
    }
    private func glow(_ wire: SpaceBoard.Wire.Kind) {
        glowing = wire
        Task {
            try? await Task.sleep(for: .seconds(1.1)); if glowing == wire { withAnimation(.easeOut(duration: 0.4)) { glowing = nil } }
        }
    }

    /// The line nearest to a finger, when it is close enough.
    func wire(at point: CGPoint) -> SpaceBoard.Wire? {
        let here = look.board(point.x, point.y), places = Dictionary(uniqueKeysWithValues: cards.map { ($0.id, $0.place) })
        let near = wires.compactMap { wire in places[wire.from].flatMap { from in places[wire.to].map { (wire, SpaceMap.Curve(from: from, to: $0).distance(here.x, here.y)) } } }
            .min { $0.1 < $1.1 }
        return near.flatMap { $0.1 * look.zoom < 16 ? $0.0 : nil }
    }
    /// The card under a finger, with some room around it.
    func card(at x: Double, _ y: Double, not: Int) -> Int? {
        cards.last {
            $0.id != not && x > Double($0.place.x) - 52 && x < Double($0.place.x) + SpaceMap.cardWidth + 52 && y > Double($0.place.y) - 30
                && y < Double($0.place.y) + height($0.id) + 30
        }?.id
    }
}
