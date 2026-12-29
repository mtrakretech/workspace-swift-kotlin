import Foundation
import Observation
import WorkspaceCore

/// The numbers between two days, and the tasks that are late.
@Observable
final class ReportsModel {
    private(set) var range = DayRange(.now)
    private(set) var clientId: Int?
    private(set) var page: Remote<ReportPage>
    let late: Remote<LateWorkPage>
    /// They stay while the numbers of the next choice are on their way.
    private(set) var clients: [ReportPage.Choice] = []
    @ObservationIgnored private unowned let person: SignedIn

    init(person: SignedIn) {
        self.person = person
        let workspace = person.workspace, range = DayRange(.now)
        page = Remote(person.app) { try await workspace.report(from: range.from, through: range.to, client: nil) }
        late = Remote(person.app) { try await workspace.lateWork() }
    }

    func open() async {
        await page.refresh()
        if let known = page.value?.clients { clients = known }
    }

    func choose(_ range: DayRange) { choose(range, clientId) }
    func choose(client: Int?) { choose(range, client) }

    private func choose(_ range: DayRange, _ client: Int?) {
        guard range != self.range || client != clientId else { return }
        (self.range, clientId) = (range, client)
        let workspace = person.workspace
        page = Remote(person.app) { try await workspace.report(from: range.from, through: range.to, client: client) }
        Task { await open() }
    }

    func refresh() async {
        if page.value != nil { await open() }
        if late.value != nil { await late.refresh() }
    }

    func finish(_ tasks: [Int]) async -> Bool { await change(tasks, "done") { try await self.person.workspace.finishLate(tasks) } }

    func give(_ tasks: [Int], to: LateWorkPage.Face, from: Int?) async -> Bool {
        await change(tasks, "with \(to.name) now") { try await self.person.workspace.giveLate(tasks, to: to.id, from: from) }
    }

    private func change(_ tasks: [Int], _ how: String, _ work: () async throws -> Void) async -> Bool {
        let person = person
        let worked = await person.change(tasks.count == 1 ? "The task is \(how)." : "\(tasks.count) tasks are \(how).", work)
        await late.refresh()
        if page.value != nil { page.refreshSoon() }
        return worked
    }
}
