import Foundation
import Synchronization
import Testing
@testable import WorkspaceCore

struct WorkTotalsTests {
    private let hour = 3600

    private func book(_ records: [(String, Int)] = [], leave: [(String, String, Int)] = []) throws -> ClockBook {
        let rows = records.map { #"{"employee_id":"\#($0.0)","seconds":\#($0.1),"status":"Checked out"}"# }.joined(separator: ",")
        let away = leave.enumerated().map { #"{"id":\#($0),"employee_id":"\#($1.0)","type":"\#($1.1)","minutes":\#($1.2)}"# }.joined(separator: ",")
        return try JSONDecoder().decode(
            ClockBook.self, from: Data(#"{"employees":[{"employee_id":"7","name":"Karo"},{"employee_id":"9","name":"Lana"}],"records":[\#(rows)],"statuses":[\#(away)]}"#.utf8))
    }

    @Test func aMonthHasEightHoursADayWithoutFridays() throws {
        let month = Month(2026, 12), today = Day(2026, 12, 29)
        let books = Dictionary(uniqueKeysWithValues: try WorkTotals.days(from: month.first, to: today).map { ($0, try book([("7", $0.weekday == 6 ? 0 : 8 * hour)])) })
        let totals = WorkTotals(from: month.first, to: month.last, today: today, books: books)
        #expect(totals.people.map(\.name) == ["Karo", "Lana"])
        #expect(totals.people[0].required == 216 * hour && totals.people[0].worked == 200 * hour && totals.people[0].daysWorked == 25)
        // The two days that have not come are in the target and are not missing.
        #expect(totals.people[0].short == 0 && totals.people[1].short == 200 * hour)
        #expect(totals.required == 432 * hour && totals.lines.count == 31 && totals.lines[0].worked == 8 * hour)
    }

    @Test func longDaysDoNotHideShortOnes() throws {
        let first = Day(2026, 12, 1)
        let totals = WorkTotals(
            from: first, to: Day(2026, 12, 2), today: Day(2026, 12, 29), books: [first: try book([("7", 10 * hour)]), Day(2026, 12, 2): try book([("7", 7 * hour)])])
        #expect(totals.people[0].worked == 17 * hour && totals.people[0].short == hour && totals.people[0].part == 1)
    }

    @Test func leaveCountsAsOnTheWebsite() throws {
        let day = Day(2026, 12, 1)
        func one(_ type: String, _ minutes: Int, worked: Int = 0) throws -> WorkTotals.Line {
            WorkTotals(from: day, to: day, today: day, books: [day: try book([("7", worked)], leave: [("7", type, minutes)])]).people.first { $0.id == "7" }!.lines[0]
        }
        let paid = try one("Paid leave", 480, worked: 3 * hour), unpaid = try one("Unpaid leave", 240), sick = try one("Sick leave", 480),
            extra = try one("Overtime", 90, worked: 8 * hour)
        #expect(paid.credit == 5 * hour && paid.missing == 0 && paid.required == 8 * hour)
        #expect(unpaid.required == 4 * hour && unpaid.missing == 4 * hour)
        #expect(sick.leave == "Sick leave" && sick.missing == 8 * hour)
        #expect(extra.overtime == 5400 && extra.worked == 8 * hour && extra.leave == nil)
    }

    @Test func aPhotoIsOnlyGivenToOnePossiblePerson() throws {
        let day = Day(2026, 12, 1), totals = WorkTotals(from: day, to: day, today: day, books: [day: try book()])
        func team(_ names: String...) throws -> [TeamDay.Person] {
            try names.enumerated().map { try JSONDecoder().decode(TeamDay.Person.self, from: Data(#"{"id":\#($0),"name":"\#($1)","avatar":"/\#($0).jpg"}"#.utf8)) }
        }
        let karo = totals.people.first { $0.name == "Karo" }!
        #expect(totals.photo(of: karo, in: try team("Lana Test", "Karo Test")) == "/1.jpg")
        #expect(totals.photo(of: karo, in: try team("Karo One", "Karo Two")) == nil)
        #expect(totals.photo(of: karo, in: try team("Karo", "Karo Two")) == "/0.jpg")
    }

    @Test func hoursAreWrittenAsOnTheWebsite() { #expect(WorkTotals.words(231 * hour + 30 * 60 + 59) == "231h 30m") }

    @Test func theShelfAsksOnceForDaysThatAreOver() async throws {
        let asked = Mutex<[Day]>([]), empty = try book()
        let shelf = ClockShelf { day in
            asked.withLock { $0.append(day) }; return empty
        }
        let today = Day(2026, 12, 29), first = Day(2026, 12, 1)
        let books = try await shelf.read(from: first, to: Day(2026, 12, 31), today: today)
        #expect(books.count == 29 && Set(asked.withLock { $0 }).count == 29)
        asked.withLock { $0 = [] }
        _ = try await shelf.read(from: first, to: Day(2026, 12, 31), today: today)
        #expect(Set(asked.withLock { $0 }) == [today, today.adding(days: -1)])
        await shelf.clear()
        asked.withLock { $0 = [] }
        _ = try await shelf.read(from: first, to: Day(2026, 12, 31), today: today)
        #expect(asked.withLock { $0 }.count == 29)
        #expect(try await shelf.read(from: Day(2027, 1, 1), to: Day(2027, 1, 31), today: today).isEmpty)
    }

    @Test func aProblemIsNotAWrongTotal() async throws {
        let empty = try book()
        let shelf = ClockShelf { day in
            if day.day == 5 { throw WorkspaceError.tooMany }; return empty
        }
        await #expect(throws: WorkspaceError.tooMany) { try await shelf.read(from: Day(2026, 12, 1), to: Day(2026, 12, 9), today: Day(2026, 12, 29)) }
    }

    private final class Phone: AnswerStore {
        private let saved = Mutex<[String: Data]>([:])
        func save(_ data: Data, as name: String) { saved.withLock { $0[name] = data } }
        func data(_ name: String) -> Data? { saved.withLock { $0[name] } }
        func remove(_ name: String) { saved.withLock { $0[name] = nil } }
    }
    private final class Server: Transport {
        let asked = Mutex(0)
        func send(_ request: URLRequest) async throws -> Answer {
            asked.withLock { $0 += 1 }
            return Answer(status: 200, body: Data(#"{"employees":[{"employee_id":"7","name":"Karo"}],"records":[{"employee_id":"7","seconds":28800}]}"#.utf8))
        }
        func count() -> Int {
            asked.withLock {
                let all = $0; $0 = 0; return all
            }
        }
    }

    @Test func savedDaysStandThereWithoutAskingTheServer() async throws {
        let server = Server(), today = Day(2026, 12, 29), first = Day(2026, 12, 1)
        let workspace = Workspace(WorkspaceHTTP(site: URL(string: "https://workspace.violakrd.com/")!, transport: server, userAgent: "Test", store: Phone()))
        func replay(_ day: Day) async throws -> [Day: ClockBook] {
            try await Kept.$mode.withValue(.replaying) { try await ClockShelf { try await workspace.clockBook(on: $0) }.read(from: first, to: Day(2026, 12, 31), today: day) }
        }
        await #expect(throws: WorkspaceError.offline) { try await replay(today) }
        try await workspace.clockAhead(today: today) { false }
        #expect(server.count() == 29)
        #expect(try await replay(today).count == 29 && server.count() == 0)
        // The next morning: a new day is missing, so no total stands there, and only the last two days are asked for.
        await #expect(throws: WorkspaceError.offline) { try await replay(today.adding(days: 1)) }
        try await workspace.clockAhead(today: today.adding(days: 1)) { false }
        #expect(server.count() == 2)
        #expect(try await replay(today.adding(days: 1)).count == 30)
    }

    @Test func whatIsReadByTheScreenIsKept() async throws {
        let server = Server(), day = Day(2026, 12, 1)
        let workspace = Workspace(WorkspaceHTTP(site: URL(string: "https://workspace.violakrd.com/")!, transport: server, userAgent: "Test", store: Phone()))
        let shelf = ClockShelf { try await workspace.clockBook(on: $0) }
        _ = try await Kept.$mode.withValue(.saving) { try await shelf.read(from: day, to: day.adding(days: 9), today: Day(2026, 12, 29)) }
        #expect(server.count() == 10)
        let again = try await Kept.$mode.withValue(.replaying) {
            try await ClockShelf { try await workspace.clockBook(on: $0) }.read(from: day, to: day.adding(days: 9), today: Day(2026, 12, 29))
        }
        #expect(again.count == 10 && server.count() == 0)
    }
}
