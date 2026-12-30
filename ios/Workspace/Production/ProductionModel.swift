import Foundation
import Observation
import WorkspaceCore

/// What waits for an editor or a post, and how far each client is between two days.
@Observable
final class ProductionModel {
    private(set) var range = DayRange(.now)
    private(set) var board: Remote<ProductionBoard>
    /// The video that was pressed in a queue. The client's page opens at its row.
    @ObservationIgnored var aim: WaitingVideo?
    @ObservationIgnored private var client: ClientProduction?
    @ObservationIgnored private unowned let person: SignedIn

    init(person: SignedIn) {
        self.person = person
        let workspace = person.workspace, range = DayRange(.now)
        board = Remote(person.app, kept: workspace.keptProduction) { try await workspace.production(from: range.from, to: range.to) }
    }

    func open() async {
        if let updates = person.updates.value, updates.production > 0, let through = updates.through["production"] {
            Task { [person] in
                try? await person.workspace.markSeen("production", through: through)
                await person.updates.refresh()
            }
        }
        await board.refresh()
    }

    func choose(_ range: DayRange) {
        guard range != self.range else { return }
        self.range = range
        let workspace = person.workspace
        // The clients stay on screen until the answer for the new days is there.
        board = Remote(person.app, kept: board.value) { try await workspace.production(from: range.from, to: range.to) }
        board.refreshSoon()
    }

    func client(_ id: Int, month: String?) -> ClientProduction {
        if let client, client.id == id, month == nil || client.month?.month == month { return client }
        let opened = ClientProduction(person: person, id: id, month: month ?? Month.now.text)
        client = opened
        return opened
    }

    func takeAim(_ client: Int) -> WaitingVideo? {
        defer { aim = nil }
        return aim?.clientId == client ? aim : nil
    }

    /// Somebody changed a row somewhere.
    func refresh() async {
        if board.value != nil { await board.refresh() }
        await client?.refresh()
    }
}

/// One client's month. Every row saves itself a moment after the last change to it.
@Observable
final class ClientProduction {
    let id: Int
    private(set) var month: ProductionMonth?
    private(set) var error: String?
    private(set) var isAdding = false
    @ObservationIgnored private var asked: (month: String, page: Int)
    @ObservationIgnored private var editors: [String: RowEditor] = [:]
    @ObservationIgnored fileprivate unowned let person: SignedIn

    init(person: SignedIn, id: Int, month: String) { (self.person, self.id, asked) = (person, id, (month, 1)) }

    func refresh() async {
        // A save under way brings the month with it.
        guard !editors.values.contains(where: \.isSaving) else { return }
        await open(asked.month, page: asked.page)
    }

    /// The server answers with another month when this one has no videos and older ones still wait.
    func open(_ month: String, page: Int = 1) async {
        asked = (month, page)
        // Held until this is done: a sign-out meanwhile must not take the person away from under it.
        let person = person
        do {
            let fresh = try await person.workspace.production(client: id, month: month, page: page)
            // Someone may have pressed again while this answer was on its way.
            if asked == (month, page) { show(fresh) }
        } catch WorkspaceError.signedOut {
            person.app.expired()
        } catch is CancellationError {
        } catch {
            self.error = error.localizedDescription
        }
    }

    func step(_ months: Int) async {
        guard let from = Month(month?.month ?? asked.month) else { return }
        await open(from.adding(months).text)
    }

    fileprivate func show(_ fresh: ProductionMonth) {
        for row in fresh.rows {
            let key = "\(fresh.month)-\(row.position)"
            if let editor = editors[key] { editor.take(row, since: RowDraft(editor.row)) } else { editors[key] = RowEditor(row, in: self) }
        }
        (month, error, asked) = (fresh, nil, (fresh.month, fresh.page))
    }

    func editor(_ row: ProductionRow) -> RowEditor? { month.flatMap { editors["\($0.month)-\(row.position)"] } }

    /// Answers the place of the new row.
    func addExtra() async -> Int? {
        guard let month else { return nil }
        let person = person
        isAdding = true
        defer { isAdding = false }
        guard await person.change("An extra video is added.", { try await person.workspace.addExtraVideo(client: id, month: month.month) }) else { return nil }
        // The new one is the last row, which can be on a page of its own.
        await open(month.month, page: (month.rowCount + 20) / 20)
        person.production.board.refreshSoon()
        return self.month?.rows.last?.position
    }
}

@Observable
final class RowEditor {
    private(set) var row: ProductionRow
    private(set) var draft: RowDraft
    private(set) var isSaving = false
    private(set) var failed = false
    @ObservationIgnored private var waiting: Task<Void, Never>?
    @ObservationIgnored private weak var client: ClientProduction?

    fileprivate init(_ row: ProductionRow, in client: ClientProduction) { (self.row, draft, self.client) = (row, RowDraft(row), client) }

    var isChanged: Bool { draft != RowDraft(row) }
    var state: String { isSaving ? "Saving" : failed ? "Not saved. Try again" : isChanged ? "Not saved yet" : row.version > 0 ? "Saved" : "Empty" }

    func change(_ how: (inout RowDraft) -> Void) {
        how(&draft)
        failed = false
        save(after: .milliseconds(650))
    }

    func save(after wait: Duration = .zero) {
        waiting?.cancel()
        // The change made while a save runs goes out when that one is back.
        guard let client, !isSaving, isChanged, draft.canSave else { return }
        // Not tied to the screen, so leaving it does not lose what was typed.
        waiting = Task { [person = client.person] in
            try? await Task.sleep(for: wait)
            if !Task.isCancelled { await send(client, person) }
        }
    }

    private func send(_ client: ClientProduction, _ person: SignedIn) async {
        guard let month = client.month, !isSaving else { return }
        let (start, sent) = (RowDraft(row), draft)
        isSaving = true
        do {
            let fresh = try await person.workspace.save(sent, from: start, position: row.position, in: month)
            isSaving = false
            if let saved = fresh.rows.first(where: { $0.position == row.position }) { take(saved, since: sent) }
            if client.month?.month == fresh.month, client.month?.page == fresh.page { client.show(fresh) }
            person.production.board.refreshSoon()
            save(after: .milliseconds(650))
        } catch WorkspaceError.signedOut {
            isSaving = false
            person.app.expired()
        } catch {
            (isSaving, failed) = (false, true)
            person.tell(error.localizedDescription, isProblem: true)
        }
    }

    fileprivate func take(_ fresh: ProductionRow, since start: RowDraft) {
        draft = draft.rebased(from: start, onto: RowDraft(fresh))
        row = fresh
    }
}
