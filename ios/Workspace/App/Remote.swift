import Foundation
import Observation
import WorkspaceCore

/// One answer of the server on a screen: the last one stays visible while a new one is on its way, and an error never
/// takes away what is already there. With `keeps`, the phone keeps each answer, and the next time the screen opens with it.
@Observable
final class Remote<Value: Sendable> {
    private(set) var value: Value? {
        didSet {
            #if DEBUG
            if oldValue == nil, value != nil { Demo.time("  shows \(Value.self)") }
            #endif
        }
    }
    private(set) var error: String?
    private(set) var isLoading = false
    @ObservationIgnored private let load: () async throws -> Value
    @ObservationIgnored private let keeps: Bool
    /// What is shown came from the phone, and the server has not said yet that it still holds.
    @ObservationIgnored private var isFromPhone: Bool
    @ObservationIgnored private weak var app: AppModel?
    @ObservationIgnored private var running: Task<Void, Never>?

    init(_ app: AppModel, kept: Value? = nil, keeps: Bool = false, load: @escaping () async throws -> Value) {
        (self.app, value, self.keeps, isFromPhone, self.load) = (app, kept, keeps, kept != nil, load)
    }

    /// Shows what the phone kept, unless there is something already. It asks nobody.
    func warm() async {
        guard keeps, value == nil, let last = try? await Kept.$mode.withValue(.replaying, operation: { try await load() }) else { return }
        if value == nil, !Task.isCancelled { (value, isFromPhone) = (last, true) }
    }

    /// Takes over what was fetched while the app was away.
    func takeKept() async {
        guard keeps, running == nil, let last = try? await Kept.$mode.withValue(.replaying, operation: { try await load() }) else { return }
        if running == nil { value = last }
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
        // The last answer stands there while the new one is on its way.
        let last = Task { await warm() }
        defer {
            isLoading = false
            last.cancel()
        }
        do {
            value = try await Kept.$mode.withValue(keeps ? .saving : .off) { try await load() }
            (error, isFromPhone) = (nil, false)
        } catch WorkspaceError.signedOut {
            app?.expired()
        } catch WorkspaceError.notAllowed(let words) {
            // Somebody who may not see this any more does not go on seeing what the phone kept of it.
            if isFromPhone { value = nil }
            error = words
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
