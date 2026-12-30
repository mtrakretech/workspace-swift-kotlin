import Foundation

/// How far a piece of work is. The website gives each its own colour: open is dark, finished is yellow, published is green.
public enum WorkState: Sendable, CaseIterable { case open, done, published }

public extension WorkspaceTask {
    /// On the calendar a task has a state for each of its days; without a day it is the state of the whole task.
    func state(_ phase: TaskPhase? = nil) -> WorkState {
        if isPublished, phase == nil || phase == .post { return .published }
        return (phase.map { status($0) == .completed } ?? isDone) ? .done : .open
    }

    /// Only a plain design is marked as published. The server refuses it for everything else.
    var canPublish: Bool { workType?.name.trimmingCharacters(in: .whitespaces).lowercased() == "design" && (canEdit || mayFinish(.post)) }
}

/// The figures under the month. A press on one narrows the month to the work it counts.
public enum CalendarFocus: String, CaseIterable, Sendable {
    case clients, total, designs, reels, stories, extraDesigns, extraReels, completed, pending

    fileprivate func counts(_ entry: CalendarEntry) -> Bool {
        let slug = entry.workType?.slug ?? ""
        return switch self {
        case .clients, .total: true
        case .designs: ["post", "over-post"].contains(slug)
        case .reels: ["reel", "over-reel"].contains(slug)
        case .stories: ["story", "over-story"].contains(slug)
        case .extraDesigns: slug == "over-post"
        case .extraReels: slug == "over-reel"
        case .completed: entry.status == .completed
        case .pending: entry.status == .pending
        }
    }
}

public extension CalendarSummary {
    func count(_ focus: CalendarFocus) -> Int {
        switch focus {
        case .clients: clients
        case .total: total
        case .designs: designs
        case .reels: reels
        case .stories: stories
        case .extraDesigns: extraDesigns
        case .extraReels: extraReels
        case .completed: completed
        case .pending: pending
        }
    }
}

public extension CalendarPage {
    /// The work of this month on the day it is posted, all of it or only what one of the figures counts.
    /// "Clients" keeps the first work of each client, so there are as many logos as clients.
    func posts(_ focus: CalendarFocus? = nil) -> [Day: [CalendarEntry]] {
        var found: [Day: [CalendarEntry]] = [:], clients: Set<Int> = []
        for number in 0 ..< Month(year, month).count {
            let day = Month(year, month).first.adding(days: number)
            let list = entries(on: day).filter { entry in
                guard entry.phase == .post, focus?.counts(entry) ?? true else { return false }
                return focus != .clients || entry.client?.id.map { clients.insert($0).inserted } == true
            }
            if !list.isEmpty { found[day] = list }
        }
        return found
    }
}
