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
        board = Remote(person.app, keeps: true) { try await workspace.production(from: range.from, to: range.to) }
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
        board = Remote(person.app, kept: board.value, keeps: true) { try await workspace.production(from: range.from, to: range.to) }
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

/// One client's month with all its rows, which the server gives in pages. Every row saves itself a moment after the last change to it.
@Observable
final class ClientProduction {
    let id: Int
    private(set) var month: ProductionMonth?
    private(set) var error: String?
    private(set) var isAdding = false
    /// The first rows are there, and more are on their way.
    private(set) var isLoadingMore = false
    @ObservationIgnored private var asked: String
    /// What the server gave, by the number of the page. A row is saved into the page it came from.
    @ObservationIgnored private var pages: [Int: ProductionMonth] = [:]
    /// Goes up with every answer to a save, so a slower reading does not bring an old row back.
    @ObservationIgnored private var saves: [Int: Int] = [:]
    @ObservationIgnored private var turn = 0
    @ObservationIgnored private var editors: [String: RowEditor] = [:]
    @ObservationIgnored fileprivate unowned let person: SignedIn

    init(person: SignedIn, id: Int, month: String) { (self.person, self.id, asked) = (person, id, month) }

    func refresh() async {
        // A save under way brings the month with it.
        guard !editors.values.contains(where: \.isSaving) else { return }
        await open(asked)
    }

    /// The server answers with another month when this one has no videos and older ones still wait.
    func open(_ month: String) async {
        turn += 1
        asked = month
        // Held until this is done: a sign-out meanwhile must not take the person away from under it.
        let (person, turn, before, id) = (person, turn, saves, id), workspace = person.workspace
        func read(_ kept: Kept) async throws -> ProductionMonth { try await Kept.$mode.withValue(kept) { try await workspace.production(client: id, month: month) } }
        // Only the last thing that was asked for is shown.
        defer { if turn == self.turn { isLoadingMore = false } }
        do {
            // The rows as they were the last time, until those of the server are there.
            if self.month == nil, let last = try? await read(.replaying), turn == self.turn, self.month == nil { show(last) }
            let first = try await read(.saving)
            guard turn == self.turn else { return }
            asked = first.month
            if first.month != self.month?.month { (pages, saves) = ([:], [:]) }
            pages = pages.filter { $0.key <= max(1, first.pageCount) }
            take(first, unlessSavedSince: before)
            guard first.pageCount > 1 else { return }
            isLoadingMore = pages.count < first.pageCount
            let rest = try await person.workspace.production(client: id, month: first.month, pages: 2 ... first.pageCount)
            guard turn == self.turn else { return }
            for page in rest where page.month == first.month { take(page, unlessSavedSince: before) }
        } catch WorkspaceError.signedOut {
            person.app.expired()
        } catch is CancellationError {
        } catch {
            if turn == self.turn { self.error = error.localizedDescription }
        }
    }

    func step(_ months: Int) async {
        guard let from = Month(month?.month ?? asked) else { return }
        await open(from.adding(months).text)
    }

    private func take(_ fresh: ProductionMonth, unlessSavedSince before: [Int: Int]) {
        if saves[fresh.page, default: 0] == before[fresh.page, default: 0] || pages[fresh.page] == nil { show(fresh) }
    }

    fileprivate func showSaved(_ fresh: ProductionMonth) {
        guard month?.month == fresh.month else { return }
        saves[fresh.page, default: 0] += 1
        show(fresh)
    }

    private func show(_ fresh: ProductionMonth) {
        for row in fresh.rows {
            let key = "\(fresh.month)-\(row.position)"
            if let editor = editors[key] { editor.take(row, since: RowDraft(editor.row)) } else { editors[key] = RowEditor(row, in: self) }
        }
        pages[fresh.page] = fresh
        (month, error) = (.whole(Array(pages.values), newest: fresh), nil)
    }

    /// The page of the server that holds this row.
    fileprivate func page(of row: ProductionRow) -> ProductionMonth? { pages.values.first { $0.rows.contains { $0.position == row.position } } }

    func editor(_ row: ProductionRow) -> RowEditor? { month.flatMap { editors["\($0.month)-\(row.position)"] } }

    /// Answers the place of the new row.
    func addExtra() async -> Int? {
        guard let month else { return nil }
        let person = person
        isAdding = true
        defer { isAdding = false }
        guard await person.change("An extra video is added.", { try await person.workspace.addExtraVideo(client: id, month: month.month) }) else { return nil }
        await open(month.month)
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
        guard let month = client.page(of: row), !isSaving else { return }
        let (start, sent) = (RowDraft(row), draft)
        isSaving = true
        do {
            let fresh = try await person.workspace.save(sent, from: start, position: row.position, in: month)
            isSaving = false
            if let saved = fresh.rows.first(where: { $0.position == row.position }) { take(saved, since: sent) }
            client.showSaved(fresh)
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
