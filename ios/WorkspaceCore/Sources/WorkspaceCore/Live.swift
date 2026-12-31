import Foundation

/// Something that is asked of the server again and again, by many places in the app. It never runs twice side by side.
/// Whoever asks gets an answer that began after the question, and one that failed is tried again by itself.
@MainActor public final class Fetch {
    private let pauses: [Duration]
    private let work: @MainActor () async -> Bool
    private var running: Task<Void, Never>?
    private var again: Task<Void, Never>?
    private var isAskedAgain = false
    private var failures = 0

    /// `work` says whether it is done. After a false it runs again when each of the pauses is over, until it works.
    public init(pauses: [Duration] = [.milliseconds(400), .seconds(1), .seconds(2), .seconds(4)], _ work: @escaping @MainActor () async -> Bool) { (self.pauses, self.work) = (pauses, work) }

    public func run() async {
        if let running {
            isAskedAgain = true
            return await running.value
        }
        again?.cancel()
        let task = Task {
            var isDone = true
            repeat {
                isAskedAgain = false
                isDone = await work()
            } while isAskedAgain
            running = nil
            if isDone { failures = 0 } else { later() }
        }
        running = task
        await task.value
    }

    private func later() {
        guard failures < pauses.count else { return failures = 0 }
        let pause = pauses[failures]
        failures += 1
        again = Task { [weak self] in
            try? await Task.sleep(for: pause)
            guard !Task.isCancelled else { return }
            // Not stopped by the next question, which this one is itself.
            self?.again = nil
            await self?.run()
        }
    }
}

/// Asks the server for its marks and tells which areas moved. It only tells: the work is done elsewhere, so that a slow
/// page never keeps a new message waiting.
@MainActor public struct LiveWatch {
    public var every: @MainActor () -> Duration
    public var marks: @MainActor () async throws -> LiveMarks
    /// The first answer, from which on every change is told.
    public var began: @MainActor () -> Void
    public var changed: @MainActor (Set<String>) -> Void

    public init(every: @escaping @MainActor () -> Duration, marks: @escaping @MainActor () async throws -> LiveMarks, began: @escaping @MainActor () -> Void = {}, changed: @escaping @MainActor (Set<String>) -> Void) {
        (self.every, self.marks, self.began, self.changed) = (every, marks, began, changed)
    }

    /// Until the task around it is cancelled.
    public func run() async {
        var known: LiveMarks?
        var failures = 0
        while !Task.isCancelled {
            do {
                let now = try await marks()
                let moved = now.changed(since: known), isFirst = known == nil
                (known, failures) = (now, 0)
                if isFirst { began() }
                if !moved.isEmpty { changed(moved) }
            } catch { failures += 1 }
            try? await Task.sleep(for: Self.pause(every(), after: failures))
        }
    }

    /// The marks cost the server next to nothing. Whoever looks at chats where something just happened asks most often.
    public nonisolated static func pace(isWatched: Bool, quiet: Duration) -> Duration { !isWatched ? .seconds(3) : quiet < .seconds(45) ? .milliseconds(350) : .milliseconds(600) }

    /// One lost answer is asked for again at once. Only a server that stays away is asked less and less.
    nonisolated static func pause(_ every: Duration, after failures: Int) -> Duration { min(.seconds(30), every * (1 << max(0, min(failures, 6) - 1))) }
}
