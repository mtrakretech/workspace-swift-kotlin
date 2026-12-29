import Foundation

/// The whole team's day at work, for a manager and an administrator.
public struct TeamDay: Decodable, Sendable {
    public struct Person: Decodable, Sendable, Identifiable {
        public var id: Int
        @Fallback<Blank> public var name: String
        public var avatar: String?
        public var seconds: Int?
        @Fallback<No> public var estimated: Bool
        @Fallback<No> public var onLeave: Bool
        var arrival: String?
        var departure: String?
        public var came: Date? { ErbilTime.moment(arrival) }
        public var left: Date? { ErbilTime.moment(departure) }
        public var hasRecord: Bool { seconds != nil || arrival != nil || departure != nil }

        /// Counts on while the person is there. `since` is when the answer came.
        public func worked(since: Date, now: Date) -> Int? { seconds.map { estimated ? $0 + max(0, Int(now.timeIntervalSince(since))) : $0 } }
    }
    @Fallback<Blank> public var date: String
    @Fallback<Empty<Person>> public var items: [Person]
}

// MARK: Talk with Manager

public struct TimeRequest: Decodable, Sendable, Identifiable {
    public enum Kind: String, Decodable, Sendable, CaseIterable {
        case hours, timeOff = "time_off", checkIn = "check_in", checkOut = "check_out"
        /// As the website says it to the team, in Sorani.
        public var title: String {
            switch self {
            case .hours: "کاتژمێرە تۆمارکراوەکانی کار"
            case .timeOff: "داوای پشوو"
            case .checkIn: "تۆمارکردنی هاتن لە دەرەوەی ئۆفیس"
            case .checkOut: "تۆمارکردنی ڕۆیشتن لە دەرەوەی ئۆفیس"
            }
        }
        public var needsPhoto: Bool { self != .timeOff }
        /// The website no longer offers the first one, but old requests have it.
        public static let offered: [Kind] = [.timeOff, .checkIn, .checkOut]
    }
    public enum Status: String, Decodable, Sendable { case pending, recording, conflict, approved, declined }
    public struct Approval: Decodable, Sendable {
        @Fallback<Blank> public var name: String
        public var avatar: String?
        @Fallback<Blank> var at: String
        public var time: Date? { ErbilTime.moment(at) }
    }

    public var id: String
    public var userId: Int
    @Fallback<Blank> public var name: String
    public var kind: Kind
    public var status: Status
    @Fallback<No> public var hasPhoto: Bool
    public var approval: Approval?
    @Fallback<Blank> var createdAt: String
    @Fallback<Blank> public var startDate: String
    public var endDate: String?
    public var punchAt: String?

    enum CodingKeys: String, CodingKey {
        case id, userId = "user_id", name, kind, status, hasPhoto = "has_photo", approval, createdAt = "created_at", startDate = "start_date", endDate = "end_date", punchAt =
            "punch_at"
    }

    public var created: Date { ErbilTime.moment(createdAt) ?? .distantPast }
    public var isOpen: Bool { status == .pending || status == .recording }
    public var punch: Date? { ErbilTime.moment(punchAt) }
}

public struct TimeRequests: Decodable, Sendable {
    struct Page: Decodable, Sendable {
        @Fallback<Empty<TimeRequest>> var data: [TimeRequest]
        @Fallback<One> var lastPage: Int
        enum CodingKeys: String, CodingKey { case data, lastPage = "last_page" }
    }
    @Fallback<No> public var reviewer: Bool
    var items: Page
    public var list: [TimeRequest] { items.data }
    public var pages: Int { items.lastPage }
}

public enum One: FallbackSource { public static var value: Int { 1 } }

public struct RequestThread: Decodable, Sendable {
    public struct Message: Decodable, Sendable, Identifiable {
        public var id: Int
        @Fallback<Blank> public var body: String
        @Fallback<Blank> public var name: String
    }
    public var status: TimeRequest.Status
    @Fallback<Empty<Message>> public var messages: [Message]
}

/// What the team wrote to each other beside the requests.
public struct StaffChat: Decodable, Sendable {
    public struct Member: Decodable, Sendable, Identifiable {
        public var id: Int
        @Fallback<Blank> public var name: String
        public var avatar: String?
    }
    public struct Message: Decodable, Sendable, Identifiable {
        public var id: Int
        public var userId: Int
        @Fallback<Blank> public var body: String
        @Fallback<Blank> public var name: String
        public var avatar: String?
        @Fallback<Blank> var createdAt: String
        enum CodingKeys: String, CodingKey { case id, userId = "user_id", body, name, avatar, createdAt = "created_at" }
        public var created: Date { ErbilTime.moment(createdAt) ?? .distantPast }
    }
    @Fallback<Empty<Member>> public var members: [Member]
    @Fallback<Empty<Message>> public var messages: [Message]
    @Fallback<No> public var hasOlder: Bool
    enum CodingKeys: String, CodingKey { case members, messages, hasOlder = "has_older" }
}

/// Requests and messages in one conversation, by the time they were written.
public enum TalkEntry: Identifiable, Sendable {
    case message(StaffChat.Message), request(TimeRequest)
    public var id: String {
        switch self {
        case .message(let one): "m\(one.id)"
        case .request(let one): "r\(one.id)"
        }
    }
    public var at: Date {
        switch self {
        case .message(let one): one.created
        case .request(let one): one.created
        }
    }
    public static func timeline(_ messages: [StaffChat.Message], _ requests: [TimeRequest]) -> [TalkEntry] {
        (messages.map(TalkEntry.message) + requests.map(TalkEntry.request)).sorted { ($0.at, $0.id) < ($1.at, $1.id) }
    }
}

// MARK: Managing the clock

public struct ClockBook: Decodable, Sendable {
    public struct Employee: Decodable, Sendable, Identifiable {
        public var id: String
        @Fallback<Blank> public var name: String
        enum CodingKeys: String, CodingKey { case id = "employee_id", name }
    }
    public struct Record: Decodable, Sendable {
        public var employeeId: String
        public var arrival: String?
        public var departure: String?
        @Fallback<Zero> public var seconds: Int
        @Fallback<Blank> public var status: String
        enum CodingKeys: String, CodingKey { case employeeId = "employee_id", arrival, departure, seconds, status }
        /// The service writes the day and the time, and only the time is shown.
        public static func time(_ stamp: String?) -> String? { stamp.flatMap { $0.count > 11 ? String($0.dropFirst(11).prefix(5)) : nil } }
    }
    public struct Correction: Decodable, Sendable, Identifiable {
        public var id: Int
        public var employeeId: String
        @Fallback<Blank> public var kind: String
        @Fallback<Blank> public var start: String
        @Fallback<Blank> public var end: String
        @Fallback<Blank> public var reason: String
        @Fallback<Blank> public var checkIn: String
        @Fallback<Blank> public var checkOut: String
        public var cancelledAt: String?
        enum CodingKeys: String, CodingKey {
            case id, employeeId = "employee_id", kind, start, end, reason, checkIn = "check_in", checkOut = "check_out", cancelledAt = "cancelled_at"
        }
        public var canBeEdited: Bool { cancelledAt == nil && ["times", "arrival", "departure"].contains(kind) }
    }
    public struct Leave: Decodable, Sendable, Identifiable {
        public var id: Int
        public var employeeId: String
        @Fallback<Blank> public var type: String
        @Fallback<Zero> public var minutes: Int
        enum CodingKeys: String, CodingKey { case id, employeeId = "employee_id", type, minutes }
    }
    public struct Sync: Decodable, Sendable {
        public var state: String?
        public var lastSuccess: String?
        @Fallback<No> public var queued: Bool
        enum CodingKeys: String, CodingKey { case state, lastSuccess = "last_success", queued }
    }
    @Fallback<Empty<Employee>> public var employees: [Employee]
    @Fallback<Empty<Record>> public var records: [Record]
    @Fallback<Empty<Correction>> public var corrections: [Correction]
    @Fallback<Empty<Leave>> public var statuses: [Leave]
    public var sync: Sync?
}

/// A change of somebody's hours, with exactly the fields its kind needs.
public struct ClockCorrection: Sendable, Equatable {
    public enum Kind: String, CaseIterable, Sendable {
        case times, arrival, departure, hours, full, intervals, schedule, ignore
        public var title: String {
            switch self {
            case .full: "Complete day"
            case .hours: "Set daily hours"
            case .times: "Arrival and departure"
            case .arrival: "Arrival only"
            case .departure: "Departure only"
            case .ignore: "Ignore a scan"
            case .schedule: "Start-time rule"
            case .intervals: "Several shifts"
            }
        }
        public var hasEnd: Bool { ![.arrival, .departure, .intervals].contains(self) }
        public var hasArrival: Bool { [.times, .arrival, .schedule].contains(self) }
        public var hasDeparture: Bool { [.times, .departure, .schedule].contains(self) }
        public var asksForFriday: Bool { self != .ignore && self != .schedule }
    }
    public struct Shift: Sendable, Equatable, Identifiable {
        public let id = UUID()
        public var start: String
        public var end: String
        public init(start: String = "10:00", end: String = "18:00") { (self.start, self.end) = (start, end) }
        public static func == (left: Shift, right: Shift) -> Bool { left.start == right.start && left.end == right.end }
    }
    public var employee: String?
    public var kind = Kind.times
    public var start: Day
    public var end: Day
    public var arrival = "10:00"
    public var departure = "18:00"
    public var hours = 8.0
    public var shifts = [Shift()]
    /// The exact time of the scan that should not count.
    public var scan = ""
    public var worksFriday = false
    public var reason = ""

    public init(day: Day, employee: String? = nil) { (start, end, self.employee) = (day, day, employee) }

    public var problem: String? {
        if employee == nil { return "Choose who it is for." }
        if kind.hasEnd, end < start { return "The last day is before the first one." }
        if kind == .hours, !(0.017 ... 16).contains(hours) { return "Between one minute and 16 hours a day." }
        if kind == .ignore, scan.wholeMatch(of: /\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}/) == nil { return "Write the scan as 2026-12-28T10:07:12." }
        if reason.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return "Write a short reason." }
        return nil
    }

    public var body: [String: JSON] {
        var body: [String: JSON] = [
            "employee_id": .string(employee ?? ""), "kind": .string(kind.rawValue), "start": .string("\(start)"), "end": .string("\(kind.hasEnd ? end : start)"),
            "friday": .bool(kind.asksForFriday && worksFriday), "reason": .string(reason.trimmingCharacters(in: .whitespacesAndNewlines))
        ]
        if kind.hasArrival { body["check_in"] = .string(arrival) }
        if kind.hasDeparture { body["check_out"] = .string(departure) }
        if kind == .hours { body["minutes"] = .int(Int((hours * 60).rounded())) }
        if kind == .ignore { body["timestamp"] = .string(scan) }
        if kind == .intervals { body["intervals"] = .list(shifts.map { .object(["start": .string($0.start), "end": .string($0.end)]) }) }
        return body
    }
}

public enum LeaveKind {
    public static let all = ["Paid leave", "Unpaid leave", "Sick leave", "Public holiday", "Business trip", "Remote work", "Absence", "Overtime", "Scan overtime approval"]
}

public extension Workspace {
    func teamDay() async throws -> TeamDay { try await http.get("workspace/attendance/team-today") }

    func timeRequests(page: Int = 1) async throws -> TimeRequests { try await http.get("workspace/attendance/requests", query: ["page": "\(page)"]) }
    func requestThread(_ id: String) async throws -> RequestThread { try await http.get("workspace/attendance/requests/\(id)/messages") }
    func answer(request id: String, _ words: String) async throws { try await http.post("workspace/attendance/requests/\(id)/messages", ["body": .string(words)]) }
    func decide(request id: String, approve: Bool) async throws {
        try await http.post("workspace/attendance/requests/\(id)/decision", ["decision": .string(approve ? "approved" : "declined")])
    }
    func staffChat(before: Int? = nil) async throws -> StaffChat { try await http.get("workspace/attendance/requests/chat", query: ["before": before.map(String.init)]) }
    func write(toStaff words: String) async throws { try await http.post("workspace/attendance/requests/chat", ["body": .string(words)]) }
    /// The photo is a JPG taken now, and only time off needs none.
    func askForTime(_ kind: TimeRequest.Kind, from start: Day? = nil, until end: Day? = nil, note: String, photo: Data? = nil) async throws {
        var form = FormBody()
        form.add("kind", kind.rawValue)
        form.add("body", note)
        if kind == .timeOff {
            if let start { form.add("start_date", "\(start)") }
            if let end { form.add("end_date", "\(end)") }
        }
        if let photo, kind.needsPhoto { form.add("proof", file: photo, named: "attendance-proof.jpg", type: "image/jpeg") }
        try await http.post("workspace/attendance/requests", form: form)
    }
    nonisolated static func proofPath(_ id: String) -> String { "/clients-calendar/workspace/attendance/requests/\(id)/proof?preview=1" }

    func clockBook(on day: Day) async throws -> ClockBook { try await http.get("workspace/attendance/manage", query: ["date": "\(day)"]) }
    func save(_ correction: ClockCorrection) async throws { try await http.post("workspace/attendance/manage/correction", correction.body) }
    /// An empty time keeps the old one.
    func change(correction id: Int, arrival: String?, departure: String?, reason: String) async throws {
        var body: [String: JSON] = ["action": .string("edit-times"), "id": .int(id), "reason": .string(reason)]
        if let arrival { body["check_in"] = .string(arrival) }
        if let departure { body["check_out"] = .string(departure) }
        try await http.post("workspace/attendance/manage/correction", body)
    }
    func cancel(correction id: Int, reason: String) async throws {
        try await http.post("workspace/attendance/manage/correction", ["action": .string("cancel"), "id": .int(id), "reason": .string(reason)])
    }
    func saveLeave(of employee: String, _ type: String, from start: Day, to end: Day, minutes: Int, note: String) async throws {
        try await http.post(
            "workspace/attendance/manage/status",
            ["employee_id": .string(employee), "type": .string(type), "start": .string("\(start)"), "end": .string("\(end)"), "minutes": .int(minutes), "note": .string(note)])
    }
    func importScans(_ file: Data, named name: String) async throws -> Int {
        struct Answer: Decodable { @Fallback<Zero> var added: Int }
        var form = FormBody()
        form.add("file", file: file, named: name, type: "application/octet-stream")
        return try JSONDecoder().decode(Answer.self, from: try await http.post("workspace/attendance/manage/import", form: form)).added
    }
    func syncClock() async throws { try await http.post("workspace/attendance/manage/sync") }
}
