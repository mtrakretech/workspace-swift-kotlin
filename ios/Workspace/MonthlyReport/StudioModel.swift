import Observation
import SwiftUI
import UIKit
import WorkspaceCore

/// The whole Monthly Report tool of an administrator: the saved document, what is chosen on this phone, and the reading
/// of new posts, which goes on while other screens are open.
@Observable
final class StudioModel {
    struct Page: Sendable {
        var studio: ReportStudio
        var plans: [ReportPlan]
        var keys: Int
    }

    struct Reading { var name: String, done: Int, total: Int, isStopping = false }

    @ObservationIgnored private unowned let person: SignedIn
    let remote: Remote<Page>
    /// The days and channels chosen on this phone. The website keeps its own.
    private var own: ReportStudio.Settings?
    /// Nil means every client.
    var chosen: Set<String>?
    private(set) var reading: Reading?
    @ObservationIgnored private var work: Task<Void, Never>?

    init(person: SignedIn) {
        self.person = person
        let workspace = person.workspace
        remote = Remote(person.app) {
            async let saved = workspace.reportStudio(), plans = workspace.reportPlans(), keys = workspace.sourceKeys()
            var studio = try await saved
            studio.take(try await plans)
            return Page(studio: studio, plans: try await plans, keys: (try? await keys) ?? 0)
        }
    }

    var settings: ReportStudio.Settings {
        get { own ?? remote.value?.studio.settings ?? ReportStudio(nil).settings }
        set { own = newValue }
    }
    /// The saved document with this phone's days in it.
    var studio: ReportStudio? {
        guard var studio = remote.value?.studio else { return nil }
        studio.settings = settings
        return studio
    }
    var plans: [ReportPlan] { remote.value?.plans ?? [] }

    /// The clients that the calendar still works for.
    var clients: [ReportStudio.Client] {
        let active = Set(plans.map(\.id))
        return (studio?.clients ?? []).filter { active.contains($0.calendarId) }
    }
    var selected: [ReportStudio.Client] { clients.filter { chosen?.contains($0.id) ?? true } }

    // MARK: Changes

    /// Changes the shared document. The words come when it is saved.
    @discardableResult
    func save(_ words: String?, _ change: @escaping @Sendable (inout ReportStudio) -> Void) async -> Bool {
        // Held until this is done: a sign-out meanwhile must not take the person away from under it.
        let person = person
        do {
            try await person.workspace.changeReport(plans, change)
            if let words { person.tell(words) }
            await remote.refresh()
            return true
        } catch WorkspaceError.signedOut { person.app.expired() } catch { person.tell(error.localizedDescription, isProblem: true) }
        return false
    }

    // MARK: Reading new posts

    func read(_ clients: [ReportStudio.Client]) {
        let ready = clients.filter { !$0.sources(settings.channels).isEmpty }
        guard reading == nil else { return }
        guard let first = ready.first else {
            return person.tell(clients.count == 1 ? "Add an Instagram profile first." : "No chosen client has an Instagram profile.", isProblem: true)
        }
        reading = Reading(name: first.name, done: 0, total: ready.count)
        // A reading that is cut off when the app goes to the back is started again by hand; this gives it the time iOS allows.
        let rest = RestTime("Reading posts")
        work = Task { [person] in
            var failed: [String] = []
            for client in ready where !Task.isCancelled {
                reading?.name = client.name
                do { try await person.workspace.fetchPosts(of: client, settings: settings, plans: plans) } catch WorkspaceError.signedOut { person.app.expired(); break } catch {
                    if Task.isCancelled { break }
                    failed.append(client.name)
                    if ready.count == 1 { person.tell(error.localizedDescription, isProblem: true) }
                }
                reading?.done += 1
                await remote.refresh()
            }
            let isStopped = Task.isCancelled
            reading = nil
            if isStopped {
                person.tell("Stopped. The posts read so far are saved.")
            } else if ready.count > 1 || failed.isEmpty {
                person.tell(
                    failed.isEmpty
                        ? (ready.count == 1 ? "\(first.name) is up to date." : "\(ready.count) clients are up to date.")
                        : "\(ready.count - failed.count) of \(ready.count) are up to date. Not read: \(failed.joined(separator: ", ")).", isProblem: !failed.isEmpty)
            }
            rest.end()
        }
    }

    func stop() {
        reading?.isStopping = true
        work?.cancel()
    }
}
