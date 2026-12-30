import Foundation
import Observation
import WorkspaceCore

/// The numbers between two days, and the tasks that are late.
@Observable
final class ReportsModel {
    private(set) var range = DayRange(.now)
    private(set) var clientId: Int?
    private(set) var page: Remote<ReportPage>
    /// The numbers of the last choice are still there, so the new ones can roll out of them.
    private(set) var isStale = false
    let late: Remote<LateWorkPage>
    /// They stay while the numbers of the next choice are on their way.
    private(set) var clients: [ReportPage.Choice] = []
    @ObservationIgnored private unowned let person: SignedIn

    init(person: SignedIn) {
        self.person = person
        let workspace = person.workspace, range = DayRange(.now)
        page = Remote(person.app, keeps: true) { try await workspace.report(from: range.from, through: range.to, client: nil) }
        late = Remote(person.app, keeps: true) { try await workspace.lateWork() }
    }

    func warm() async {
        await page.warm()
        if let known = page.value?.clients { clients = known }
        await late.warm()
    }

    func open() async {
        let asked = page
        await asked.refresh()
        // Another month may have been chosen in the meantime.
        guard asked === page else { return }
        if asked.error == nil { isStale = false }
        if let known = asked.value?.clients { clients = known }
    }

    func choose(_ range: DayRange) { choose(range, clientId) }
    func choose(client: Int?) { choose(range, client) }

    private func choose(_ range: DayRange, _ client: Int?) {
        guard range != self.range || client != clientId else { return }
        (self.range, clientId) = (range, client)
        let workspace = person.workspace
        let last = page.value
        page = Remote(person.app, kept: last, keeps: true) { try await workspace.report(from: range.from, through: range.to, client: client) }
        isStale = last != nil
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
