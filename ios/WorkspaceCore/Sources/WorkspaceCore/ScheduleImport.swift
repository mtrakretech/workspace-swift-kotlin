import Foundation

/// A word on a page of a PDF: its left edge and its line, with `y` growing downwards.
public struct PlacedWord: Sendable, Equatable {
    public var text: String, x: Double, y: Double, height: Double, width: Double
    public init(_ text: String, x: Double, y: Double, height: Double, width: Double) { (self.text, self.x, self.y, self.height, self.width) = (text, x, y, height, width) }
}
public struct UnreadableSchedule: LocalizedError, Equatable { public var errorDescription: String?; public init(_ words: String) { errorDescription = words } }

/// The team's schedule: a date, a weekday and a column of clients for each of two people.
public struct Schedule: Sendable, Equatable {
    public struct Line: Sendable, Equatable { public var day: Int, first: [String], second: [String] }
    public var firstName: String, secondName: String, days: [Line]

    private struct Cell { var x: Double, text: String, end: Double }
    private struct Row {
        var y: Double, words: [PlacedWord]
        var cells: [Cell] {
            words.sorted { $0.x < $1.x }.reduce(into: []) { cells, word in
                let text = word.text.trimmingCharacters(in: .whitespaces)
                if let last = cells.last, word.x - last.end < word.height * 0.8 {
                    cells[cells.count - 1].text += " " + text; cells[cells.count - 1].end = word.x + word.width
                } else {
                    cells.append(Cell(x: word.x, text: text, end: word.x + word.width))
                }
            }
        }
        var height: Double { words.map(\.height).max() ?? 0 }
        /// A cell belongs to the column it begins in, however long it is.
        func text(_ from: Double, _ to: Double) -> String { cells.filter { $0.x >= from && $0.x < to }.map(\.text).joined(separator: " ").trimmingCharacters(in: .whitespaces) }
    }

    public init(reading pages: [[PlacedWord]]) throws {
        var names = ("", ""), found: [Line] = []
        func name(_ cell: Cell) -> String? { cell.text.wholeMatch(of: /(?i)(.+?)\s+tasks\b.*/).map { String($0.1) } }
        for words in pages {
            var rows: [Row] = []
            for word in words.filter({ !$0.text.trimmingCharacters(in: .whitespaces).isEmpty }).sorted(by: { ($0.y, $0.x) < ($1.y, $1.x) }) {
                if let place = rows.firstIndex(where: { abs($0.y - word.y) < max(1.25, word.height * 0.25) }) {
                    rows[place].words.append(word)
                } else {
                    rows.append(Row(y: word.y, words: [word]))
                }
            }
            // The heads of the columns: DATE, DAY, "<name> TASKS" and "<name> TASKS". Without them, where they usually stand.
            let head = rows.firstIndex { $0.cells.count { name($0) != nil } >= 2 }
            let heads = head.map { rows[$0].cells } ?? [], columns = heads.filter { name($0) != nil }
            func x(_ word: String, _ usual: Double) -> Double { heads.first { $0.text.lowercased() == word }?.x ?? usual }
            let firstX = columns.first?.x ?? 194, secondX = columns.dropFirst().first?.x ?? 373
            if columns.count >= 2 { names = (name(columns[0]) ?? "", name(columns[1]) ?? "") }
            let dayX = x("day", 120), a = (x("date", 61) + dayX) / 2, b = (dayX + firstX) / 2, c = (firstX + secondX) / 2

            let rest = rows.enumerated().filter { $0.offset != head }.map(\.element)
            var dated: [(row: Int, day: Int, first: [String], second: [String])] = rest.indices.compactMap { place in
                guard let match = rest[place].text(-.infinity, a).wholeMatch(of: /(?i)(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\s+(\d{1,2})/), let day = Int(match.2),
                    (1 ... 31).contains(day)
                else { return nil }
                return (place, day, [], [])
            }
            for (place, row) in rest.enumerated() {
                // A cell of two lines can begin above the date of its row.
                func distance(_ one: Int) -> Double { abs(rest[dated[one].row].y - row.y) }
                guard
                    let owner = dated.firstIndex(where: { $0.row == place })
                        ?? (row.text(-.infinity, b).isEmpty ? dated.indices.min { distance($0) < distance($1) }.flatMap { distance($0) < row.height * 1.5 ? $0 : nil } : nil)
                else { continue }
                let (one, two) = (row.text(b, c), row.text(c, .infinity))
                if !one.isEmpty { dated[owner].first.append(one) }
                if !two.isEmpty { dated[owner].second.append(two) }
            }
            func split(_ lines: [String]) -> [String] {
                lines.joined(separator: " ").split(separator: ",").map { $0.trimmingCharacters(in: .whitespaces) }.filter { $0.contains { $0.isLetter || $0.isNumber } }
            }
            found += dated.map { Line(day: $0.day, first: split($0.first), second: split($0.second)) }.filter { !$0.first.isEmpty || !$0.second.isEmpty }
        }
        if found.isEmpty { throw UnreadableSchedule("No days were found. Use the team schedule with a date, a day and two columns of tasks.") }
        if Set(found.map(\.day)).count != found.count { throw UnreadableSchedule("A day stands in this file twice. Check it before you import it.") }
        (firstName, secondName, days) = (names.0, names.1, found.sorted { $0.day < $1.day })
    }

    /// Names are compared by their letters and digits only.
    public static func key(_ name: String) -> String { name.lowercased().filter { $0.isLetter || $0.isNumber } }
    /// The client a short name means. None when it could be two.
    public static func client(_ name: String, in clients: [ClientRef]) -> ClientRef? {
        let key = key(name)
        guard !key.isEmpty else { return nil }
        if let same = clients.first(where: { self.key($0.name) == key }) { return same }
        let holding = clients.filter { self.key($0.name).contains(key) }
        if !holding.isEmpty { return holding.count == 1 ? holding[0] : nil }
        // "Sun toys" for "Sun Sun Toys": every word of the short name is there.
        let words = name.lowercased().split { !$0.isLetter && !$0.isNumber }, all = clients.filter { client in words.allSatisfy { self.key(client.name).contains($0) } }
        return all.count == 1 ? all[0] : nil
    }
    /// The person a column's head means. Letters can be left out of it.
    public static func person(_ name: String, in people: [Member]) -> Member? {
        let key = key(name)
        guard let start = key.first else { return nil }
        let firsts = people.map { ($0, self.key(String($0.name.split(separator: " ").first ?? ""))) }.filter { !$0.1.isEmpty }
        if let same = firsts.first(where: { $0.1 == key }) { return same.0 }
        let fitting = firsts.filter { _, whole in
            var rest = key[...]
            for letter in whole where rest.first == letter { rest.removeFirst() }
            return rest.isEmpty && whole.first == start
        }
        return fitting.count == 1 ? fitting[0].0 : nil
    }
}

/// A schedule on its way into the calendar: every row can still be changed before it is sent.
public struct ScheduleImport: Sendable {
    public struct Row: Identifiable, Sendable { public var id: Int, day: Int, date: Day?, first: [String], second: [String] }
    public var id = UUID().uuidString.lowercased(), fileName: String
    public private(set) var month: Month
    public var workType: Int?, firstPerson: Int?, secondPerson: Int?, rows: [Row], clients: [ClientRef]
    /// Clients picked by hand, by their key.
    public var chosen: [String: Int] = [:]

    public init(_ schedule: Schedule, fileName: String, month: Month, lists: CalendarPage) {
        (self.fileName, self.month, clients) = (fileName, month, lists.clients)
        workType = lists.workTypes.first { $0.slug == "post" }?.id
        (firstPerson, secondPerson) = (Schedule.person(schedule.firstName, in: lists.employees)?.id, Schedule.person(schedule.secondName, in: lists.employees)?.id)
        rows = schedule.days.enumerated().map { Row(id: $0, day: $1.day, date: Self.date($1.day, month), first: $1.first, second: $1.second) }
    }
    private static func date(_ day: Int, _ month: Month) -> Day? { (1 ... month.count).contains(day) ? Day(month.year, month.month, day) : nil }

    public mutating func move(to month: Month) { self.month = month; for place in rows.indices { rows[place].date = Self.date(rows[place].day, month) } }
    public mutating func addDay() {
        let next = rows.compactMap(\.date).max()?.adding(days: 1) ?? month.first, day = Month(of: next) == month ? next : month.first
        rows.append(Row(id: (rows.map(\.id).max() ?? 0) + 1, day: day.day, date: day, first: [], second: []))
    }
    public func client(_ name: String) -> ClientRef? { chosen[Schedule.key(name)].flatMap { id in clients.first { $0.id == id } } ?? Schedule.client(name, in: clients) }
    private var names: [String] { rows.flatMap { $0.first + $0.second } }
    public var count: Int { names.count }
    public var unmatched: Int { names.count { client($0) == nil } }

    public var problem: String? {
        let usesFirst = rows.contains { !$0.first.isEmpty }, usesSecond = rows.contains { !$0.second.isEmpty }
        if count == 0 { return "There is no work in this schedule." }
        if count > 500 { return "At most 500 tasks can be added at once." }
        if workType == nil { return "The Design kind of work is missing in the calendar." }
        if usesFirst && firstPerson == nil || usesSecond && secondPerson == nil { return "Choose who each column belongs to." }
        if usesFirst, usesSecond, firstPerson == secondPerson { return "The two columns belong to two different people." }
        if unmatched > 0 { return unmatched == 1 ? "One name still needs its client." : "\(unmatched) names still need their client." }
        if rows.contains(where: { $0.date == nil }) { return "One of the days does not exist in this month. Give it a date." }
        if rows.contains(where: { $0.date.map { Month(of: $0) != month } ?? true }) { return "One of the dates is outside of the chosen month." }
        return nil
    }
    var body: [String: JSON] {
        func one(_ person: Int?, _ name: String, _ day: Day?) -> JSON {
            .object([
                "user_id": person.map(JSON.int) ?? .null, "client_id": client(name)?.id.map(JSON.int) ?? .null, "work_type_id": workType.map(JSON.int) ?? .null,
                "scheduled_date": .string(day?.description ?? "")
            ])
        }
        let tasks = rows.flatMap { row in row.first.map { one(firstPerson, $0, row.date) } + row.second.map { one(secondPerson, $0, row.date) } }
        return ["import_id": .string(id), "source_filename": .string(String(fileName.prefix(255))), "target_month": .string(month.text), "tasks": .list(tasks)]
    }
}

/// An import of before. It can be taken back as a whole.
public struct PastImport: Decodable, Identifiable, Sendable, Equatable {
    public var id: String
    @Fallback<Blank> public var fileName: String
    @Fallback<Blank> public var month: String
    @Fallback<Zero> public var created: Int
    @Fallback<Zero> public var skipped: Int
    private var removedRaw: String?
    enum CodingKeys: String, CodingKey {
        case id, fileName = "source_filename", month = "target_month", created = "created_count", skipped = "skipped_count", removedRaw = "removed_at"
    }
    public var isRemoved: Bool { removedRaw != nil }
}

public extension Workspace {
    func addSchedule(_ plan: ScheduleImport) async throws { try await http.post("calendar/import-schedule", plan.body) }
    /// Removes exactly the tasks that one import made.
    func removeSchedule(_ id: String) async throws { try await http.delete("calendar/import-schedule/\(id)") }
}
