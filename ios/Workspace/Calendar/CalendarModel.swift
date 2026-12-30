import Observation
import SwiftUI
import WorkspaceCore

@Observable
final class CalendarModel {
    struct Filter: Equatable {
        var clientId: Int?
        var personId: Int?
        var isEmpty: Bool { clientId == nil && personId == nil }
    }

    private(set) var shown = Month.now
    private(set) var filter = Filter()
    /// A day that a link or an alert asked for. The screen opens it.
    var dayToOpen: Day?
    private var months: [Month: Remote<CalendarPage>] = [:]
    @ObservationIgnored private unowned let app: AppModel
    @ObservationIgnored private let workspace: Workspace

    init(app: AppModel, workspace: Workspace) {
        (self.app, self.workspace) = (app, workspace)
        months[shown] = make(shown)
    }

    private func make(_ month: Month) -> Remote<CalendarPage> {
        let (filter, workspace) = (filter, workspace)
        return Remote(app, keeps: true) {
            try await workspace.calendar(year: month.year, month: month.month, clientId: filter.clientId, personId: filter.personId)
        }
    }

    func warm() async { await months[shown]?.warm() }
    func takeKept() async { await months[shown]?.takeKept() }

    /// Never makes anything, so a view can ask while it draws.
    func page(_ month: Month) -> Remote<CalendarPage>? { months[month] }

    func show(_ month: Month) {
        shown = month
        let remote = months[month] ?? make(month)
        months[month] = remote
        remote.refreshSoon()
    }

    func choose(_ filter: Filter) {
        self.filter = filter
        months = [:]
        show(shown)
    }

    func open(_ day: Day) {
        dayToOpen = day
        show(Month(of: day))
    }

    /// The month on screen is asked for again now, the others when they are looked at.
    func refresh() async {
        months = months.filter { $0.key == shown }
        await months[shown]?.refresh()
    }

    func refreshSoon() { Task { await refresh() } }

    /// Any loaded month: the clients, people and kinds of work are the same in all of them.
    var lists: CalendarPage? { months[shown]?.value ?? months.values.lazy.compactMap(\.value).first }

    func task(_ id: Int) -> WorkspaceTask? {
        for remote in months.values {
            for day in remote.value?.days.values.map({ $0 }) ?? [] {
                if let found = (day.post + day.prepare + day.production).first(where: { $0.id == id }) { return found }
            }
        }
        return nil
    }
}
