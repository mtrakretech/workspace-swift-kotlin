import Foundation

/// Everybody's hours over a week, a month or any days, added up the way the attendance website does it: eight hours from
/// Saturday to Thursday, paid leave fills the target, unpaid leave lowers it, and a day that has not come is not missing.
public struct WorkTotals: Sendable {
    public static let dayTarget = 8 * 3600

    public struct Line: Sendable, Identifiable {
        public var day: Day
        public var worked = 0
        public var required = 0
        /// The part of the target that paid leave fills.
        public var credit = 0
        /// Approved by hand. The clock did not record it, so it stands beside the recorded hours.
        public var overtime = 0
        public var leave: String?
        public var arrival: String?
        public var departure: String?
        public var status = ""
        public var id: Day { day }
        public var missing: Int { max(0, required - worked - credit) }
        public var isFriday: Bool { day.weekday == 6 }
    }

    public struct Person: Sendable, Identifiable {
        public var id: String
        public var name: String
        public var lines: [Line]
        /// What is missing until today.
        public var short: Int
        public var worked: Int { lines.reduce(0) { $0 + $1.worked } }
        public var required: Int { lines.reduce(0) { $0 + $1.required } }
        public var credit: Int { lines.reduce(0) { $0 + $1.credit } }
        public var overtime: Int { lines.reduce(0) { $0 + $1.overtime } }
        public var daysWorked: Int { lines.count { $0.worked > 0 } }
        public var part: Double { WorkTotals.part(worked + credit, of: required) }
    }

    public var people: [Person]
    public var today: Day

    public var worked: Int { people.reduce(0) { $0 + $1.worked } }
    public var required: Int { people.reduce(0) { $0 + $1.required } }
    public var credit: Int { people.reduce(0) { $0 + $1.credit } }
    public var overtime: Int { people.reduce(0) { $0 + $1.overtime } }
    public var short: Int { people.reduce(0) { $0 + $1.short } }
    public var part: Double { Self.part(worked + credit, of: required) }

    /// The whole team, one line for each day.
    public var lines: [Line] {
        guard var all = people.first?.lines.map({ Line(day: $0.day) }) else { return [] }
        for person in people {
            for (place, line) in person.lines.enumerated() {
                all[place].worked += line.worked
                all[place].required += line.required
                all[place].credit += line.credit
            }
        }
        return all
    }

    public init(from: Day, to: Day, today: Day, books: [Day: ClockBook]) {
        self.today = today
        let days = Self.days(from: from, to: to)
        var names: [(id: String, name: String)] = [], known: Set<String> = []
        // The newest day comes first, because it has the name a person has now.
        for day in days.reversed() {
            for one in books[day]?.employees ?? [] where known.insert(one.id).inserted { names.append((one.id, one.name)) }
        }
        people = names.map { who in
            let lines = days.map { Self.line($0, of: who.id, in: books[$0]) }
            return Person(id: who.id, name: who.name, lines: lines, short: lines.reduce(0) { $0 + ($1.day <= today ? $1.missing : 0) })
        }
        .sorted { ($1.worked, $0.name) < ($0.worked, $1.name) }
    }

    private static func line(_ day: Day, of id: String, in book: ClockBook?) -> Line {
        var line = Line(day: day)
        line.required = line.isFriday ? 0 : dayTarget
        if let record = book?.records.first(where: { $0.employeeId == id }) {
            (line.worked, line.arrival, line.departure, line.status) = (record.seconds, record.arrival, record.departure, record.status)
        }
        let all = book?.statuses.filter { $0.employeeId == id } ?? []
        line.overtime = all.reduce(0) { $0 + ($1.type == "Overtime" ? $1.minutes * 60 : 0) }
        if let leave = all.first(where: { $0.type != "Overtime" && $0.type != "Scan overtime approval" }) {
            line.leave = leave.type
            if leave.type == "Unpaid leave" { line.required -= min(line.required, leave.minutes * 60) }
            if leave.type == "Paid leave" { line.credit = min(line.required, leave.minutes * 60, max(0, line.required - line.worked)) }
        }
        return line
    }

    private static func part(_ done: Int, of whole: Int) -> Double { whole > 0 ? min(1, Double(done) / Double(whole)) : done > 0 ? 1 : 0 }

    public static func days(from: Day, to: Day) -> [Day] { from <= to ? (0 ... from.days(to: to)).map { from.adding(days: $0) } : [] }

    /// "231h 30m"
    public static func words(_ seconds: Int) -> String { "\(seconds / 3600)h \(seconds / 60 % 60)m" }

    /// The clock knows "Karo" and the workspace "Karo Test", without a number that joins them. A photo is only given when
    /// the name can mean one person on both sides.
    public func photo(of person: Person, in team: [TeamDay.Person]) -> String? {
        func first(_ name: String) -> String { name.split(separator: " ").first?.lowercased() ?? "" }
        let same = team.filter { $0.name.lowercased() == person.name.lowercased() }
        if same.count == 1 { return same[0].avatar }
        let name = first(person.name), near = team.filter { first($0.name) == name }
        return near.count == 1 && people.count { first($0.name) == name } == 1 ? near[0].avatar : nil
    }
}

/// The clock's books of many days. The server gives one day at a time, so the days that are over are kept, and only a few
/// are asked for at once.
public actor ClockShelf {
    private var books: [Day: ClockBook] = [:]
    private var turn = 0
    private let ask: @Sendable (Day) async throws -> ClockBook

    public init(ask: @escaping @Sendable (Day) async throws -> ClockBook) { self.ask = ask }

    public func clear() { books = [:] }

    /// What the phone kept, to stand there while the server is asked. One missing day would make a wrong total, so it is all or nothing.
    private func replay(_ days: [Day]) async throws -> [Day: ClockBook] {
        var kept: [Day: ClockBook] = [:]
        for day in days { kept[day] = try await ask(day) }
        return kept
    }

    /// Days that have not come are not asked for. Yesterday is asked for again, because a shift can end at night.
    /// A newer call stops an older one, for a person who goes quickly through the months.
    public func read(from: Day, to: Day, today: Day, atOnce: Int = 4) async throws -> [Day: ClockBook] {
        if Kept.mode == .replaying { return try await replay(WorkTotals.days(from: from, to: min(to, today))) }
        turn += 1
        let mine = turn, ask = ask
        let days = WorkTotals.days(from: from, to: min(to, today)), yesterday = today.adding(days: -1)
        var waiting = days.filter { books[$0] == nil || $0 >= yesterday }.reversed().makeIterator()
        try await withThrowingTaskGroup(of: (Day, ClockBook).self) { group in
            for _ in 0 ..< atOnce { if let day = waiting.next() { group.addTask { (day, try await ask(day)) } } }
            while let (day, book) = try await group.next() {
                books[day] = book
                guard mine == turn else { throw CancellationError() }
                if let day = waiting.next() { group.addTask { (day, try await ask(day)) } }
            }
        }
        return books.filter { from <= $0.key && $0.key <= to }
    }
}

public extension Workspace {
    /// Reads this month's days ahead for ``WorkTotals``: those the phone does not have, and the last two, which still change.
    func clockAhead(today: Day, isOver: () -> Bool) async throws {
        for day in WorkTotals.days(from: Month(of: today).first, to: today).reversed() where !isOver() {
            if day < today.adding(days: -1), (try? await Kept.$mode.withValue(.replaying, operation: { try await clockBook(on: day) })) != nil { continue }
            _ = try await Kept.$mode.withValue(.saving) { try await clockBook(on: day) }
        }
    }
}
