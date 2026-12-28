import Foundation
import Observation
import WorkspaceCore

/// One answer of the server on a screen: the last one stays visible while a new one is on its way, and an error never
/// takes away what is already there.
@Observable
final class Remote<Value: Sendable> {
    private(set) var value: Value?
    private(set) var error: String?
    private(set) var isLoading = false
    @ObservationIgnored private let load: () async throws -> Value
    @ObservationIgnored private weak var app: AppModel?
    @ObservationIgnored private var running: Task<Void, Never>?

    init(_ app: AppModel, kept: Value? = nil, load: @escaping () async throws -> Value) {
        (self.app, value, self.load) = (app, kept, load)
    }

    /// While one request runs, a second one would bring the same, so it waits for the first.
    func refresh() async {
        if let running { return await running.value }
        let work = Task { await self.ask() }
        running = work
        await work.value
        running = nil
    }

    func refreshSoon() { Task { await refresh() } }

    private func ask() async {
        isLoading = true
        defer { isLoading = false }
        do {
            value = try await load()
            error = nil
        } catch WorkspaceError.signedOut {
            app?.expired()
        } catch is CancellationError {
        } catch {
            self.error = error.localizedDescription
        }
    }

    /// Shows a change before the server has confirmed it. The next refresh brings the server's own word.
    func change(_ how: (inout Value) -> Void) {
        guard var changed = value else { return }
        how(&changed)
        value = changed
    }
}
