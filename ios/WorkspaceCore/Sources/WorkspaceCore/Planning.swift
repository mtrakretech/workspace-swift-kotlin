import Foundation

/// A file chosen on the phone, on its way to the server.
public struct Upload: Sendable, Identifiable {
    public let id = UUID()
    public var name: String
    /// Such as `image/jpeg`.
    public var type: String
    public var data: Data
    public init(name: String, type: String, data: Data) { (self.name, self.type, self.data) = (name, type, data) }
    public var isImage: Bool { type.hasPrefix("image/") }
}

public extension TaskMode {
    /// What a person can choose for new work. Nobody plans a CGI day any more.
    static let choices: [TaskMode] = [.post, .prepare, .both, .production]

    var label: String {
        switch self {
        case .post: "Post"
        case .prepare: "Prepare"
        case .both: "Prepare and post"
        case .production: "Production"
        case .cgi: "CGI"
        }
    }
}

/// The days of a piece of work. Only those of its mode are sent.
public struct WorkDays: Sendable, Equatable {
    public var mode: TaskMode
    public var post: Day
    public var prepare: Day
    public var production: Day

    public init(_ day: Day, mode: TaskMode = .post) { (self.mode, post, prepare, production) = (mode, day, day, day) }

    fileprivate var fields: [(String, String)] {
        [("task_mode", mode.rawValue)] + (mode == .post || mode == .both ? [("scheduled_date", post.description)] : [])
            + (mode == .prepare || mode == .both ? [("prepare_date", prepare.description)] : [])
            + (mode == .production ? [("production_date", production.description)] : [])
    }

    /// The day that repeats. Work with two days has none, because nothing says how far apart they would stay.
    fileprivate var single: WritableKeyPath<WorkDays, Day>? {
        switch mode {
        case .post: \.post
        case .prepare: \.prepare
        case .production: \.production
        case .both, .cgi: nil
        }
    }
}

/// The limits the server has for the files and links of one task.
public enum WorkLimits {
    public static let tasks = 50, files = 10, links = 20, notes = 1000
    public static let fileSize = 50 << 20, together = 200 << 20

    static func links(_ lines: [String]) -> [String] { lines.map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }.filter { !$0.isEmpty } }
    static func isWebAddress(_ text: String) -> Bool { URL(string: text).map { ["http", "https"].contains($0.scheme?.lowercased()) && $0.host()?.isEmpty == false } ?? false }

    static func problem(files: [Upload], alreadyThere: Int = 0, links: [String], linksThere: Int = 0) -> String? {
        if files.count + alreadyThere > Self.files { return "A task can have up to 10 files." }
        if files.contains(where: { $0.data.count > fileSize }) { return "Each file must be 50 MB or smaller." }
        let links = Self.links(links)
        if links.count + linksThere > Self.links { return "A task can have up to 20 links." }
        if let wrong = links.first(where: { !isWebAddress($0) }) { return "\(wrong) is not a web address. It has to start with https://" }
        return nil
    }
}

/// New work for one client: one or several tasks for one person or for everyone with a role.
public struct WorkPlan: Sendable {
    public enum Assignee: Sendable, Hashable { case person(Int), role(Int) }

    public struct Row: Sendable, Identifiable {
        public let id = UUID()
        public var workTypeId: Int?
        public var days: WorkDays
        public var notes = ""
        public var files: [Upload] = []
        public var links: [String] = [""]
        /// 1 is Sunday, as in ``Day/weekday``. The task is then planned on each of these days of its month.
        public var weekdays: Set<Int> = []
        public init(_ day: Day, workTypeId: Int? = nil) { (days, self.workTypeId) = (WorkDays(day), workTypeId) }

        public var canRepeat: Bool { days.single != nil }

        /// Every day this row stands for, in order.
        public var planned: [WorkDays] {
            guard let day = days.single, !weekdays.isEmpty else { return [days] }
            let first = Day(days[keyPath: day].year, days[keyPath: day].month, 1)
            return (0 ..< 31).map { first.adding(days: $0) }.filter { $0.month == first.month && weekdays.contains($0.weekday) }.map { date in
                var copy = days
                copy[keyPath: day] = date
                return copy
            }
        }
    }

    public var clientId: Int?
    public var assignee: Assignee?
    public var rows: [Row]
    public init(on day: Day, clientId: Int? = nil, workTypeId: Int? = nil) { (self.clientId, rows) = (clientId, [Row(day, workTypeId: workTypeId)]) }

    public var count: Int { rows.reduce(0) { $0 + $1.planned.count } }

    /// What still keeps it from being sent, in words for the person. Nil when it can go.
    public var problem: String? {
        if clientId == nil { return "Choose a client." }
        if assignee == nil { return "Choose a person or a role." }
        if rows.contains(where: { $0.workTypeId == nil }) { return "Choose what kind of work it is." }
        if rows.contains(where: { $0.planned.isEmpty }) { return "This month has none of the chosen weekdays." }
        if count > WorkLimits.tasks { return "At most 50 tasks at once. Choose fewer weekdays." }
        if rows.contains(where: { $0.notes.count > WorkLimits.notes }) { return "A note can have up to 1000 letters." }
        for row in rows { if let problem = WorkLimits.problem(files: row.files, links: row.links) { return problem } }
        // A repeated task sends its files again for each of its days.
        let all = rows.flatMap { row in row.planned.flatMap { _ in row.files } }
        if all.count > 50 || all.reduce(0, { $0 + $1.data.count }) > WorkLimits.together { return "At most 50 files and 200 MB together." }
        return nil
    }

    func form() -> FormBody {
        var form = FormBody()
        if let clientId { form.add("client_id", "\(clientId)") }
        switch assignee {
        case .person(let id): form.add("user_id", "\(id)")
        case .role(let id): form.add("role_id", "\(id)")
        case nil: break
        }
        for (place, (row, days)) in rows.flatMap({ row in row.planned.map { (row, $0) } }).enumerated() {
            func name(_ field: String) -> String { "tasks[\(place)][\(field)]" }
            if let type = row.workTypeId { form.add(name("work_type_id"), "\(type)") }
            for (field, value) in days.fields { form.add(name(field), value) }
            form.add(name("notes"), row.notes.trimmingCharacters(in: .whitespacesAndNewlines))
            for (index, file) in row.files.enumerated() { form.add("\(name("files"))[\(index)]", file: file.data, named: file.name, type: file.type) }
            for (index, link) in WorkLimits.links(row.links).enumerated() { form.add("\(name("links"))[\(index)]", link) }
        }
        return form
    }
}

/// A change to one task. It starts as the task is.
public struct WorkEdit: Sendable {
    public let task: WorkspaceTask
    public var personId: Int?
    public var clientId: Int?
    public var workTypeId: Int?
    public var days: WorkDays
    public var notes: String
    public var files: [Upload] = []
    public var links: [String] = [""]
    public var removed: Set<Int> = []
    /// The notes of the task's cards on a Space, by the card's id.
    public var spaceNotes: [Int: String]

    public init(_ task: WorkspaceTask, today: Day) {
        self.task = task
        (personId, clientId, workTypeId, notes) = (task.userId, task.clientId, task.workType?.id, task.notes ?? "")
        let any = task.scheduledDay ?? task.prepareDay ?? task.productionDay ?? today
        days = WorkDays(any, mode: task.mode == .cgi ? .post : task.mode)
        days.prepare = task.prepareDay ?? any
        days.production = task.productionDay ?? any
        spaceNotes = Dictionary(task.spaceNodes.filter(\.isText).map { ($0.id, $0.content ?? "") }) { first, _ in first }
    }

    public var remaining: [TaskReference] { task.references.filter { !removed.contains($0.id) } }

    public var problem: String? {
        if clientId == nil { return "Choose a client." }
        if personId == nil { return "Choose a person." }
        if notes.count > WorkLimits.notes { return "A note can have up to 1000 letters." }
        return WorkLimits.problem(
            files: files, alreadyThere: remaining.count { $0.kind == "file" }, links: links, linksThere: remaining.count { $0.kind == "link" }
        )
    }

    func form() -> FormBody {
        var form = FormBody()
        // PHP reads the files of a form only in a POST, so the real method travels inside.
        form.add("_method", "put")
        for (name, id) in [("user_id", personId), ("client_id", clientId), ("work_type_id", workTypeId)] { if let id { form.add(name, "\(id)") } }
        for (field, value) in days.fields { form.add(field, value) }
        form.add("notes", notes.trimmingCharacters(in: .whitespacesAndNewlines))
        for (index, file) in files.enumerated() { form.add("files[\(index)]", file: file.data, named: file.name, type: file.type) }
        for (index, link) in WorkLimits.links(links).enumerated() { form.add("links[\(index)]", link) }
        for (index, id) in removed.sorted().enumerated() { form.add("removed_references[\(index)]", "\(id)") }
        // Only notes that changed: the server refuses the whole edit when someone else's note comes back different.
        let changed = task.spaceNodes.filter { node in spaceNotes[node.id].map { $0 != node.content ?? "" } ?? false }
        for (index, node) in changed.enumerated() {
            form.add("space_notes[\(index)][id]", "\(node.id)")
            form.add("space_notes[\(index)][content]", spaceNotes[node.id] ?? "")
        }
        return form
    }
}

/// Work outside a client's package, or for someone who is not a client yet. Everyone may add it, a client for their own business.
public struct ExtraWork: Sendable {
    public var clientId: Int?
    /// Instead of a client: any name.
    public var name = ""
    public var isReel = false
    public var day: Day
    public var notes = ""
    /// Pictures only: JPEG, PNG or WebP of at most 10 MB each.
    public var pictures: [Upload] = []
    public init(on day: Day, clientId: Int? = nil) { (self.day, self.clientId) = (day, clientId) }

    public var problem: String? {
        if clientId == nil, name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return "Choose a client or type a name." }
        if notes.count > WorkLimits.notes { return "A note can have up to 1000 letters." }
        if pictures.count > WorkLimits.files { return "Up to 10 pictures." }
        return pictures.contains { $0.data.count > 10 << 20 } ? "Each picture must be 10 MB or smaller." : nil
    }

    func form() -> FormBody {
        var form = FormBody()
        if let clientId { form.add("client_id", "\(clientId)") } else { form.add("external_name", name.trimmingCharacters(in: .whitespacesAndNewlines)) }
        form.add("kind", isReel ? "reel" : "post")
        form.add("date", day.description)
        form.add("notes", notes.trimmingCharacters(in: .whitespacesAndNewlines))
        for (index, picture) in pictures.enumerated() { form.add("images[\(index)]", file: picture.data, named: picture.name, type: picture.type) }
        return form
    }
}

/// A new reminder, or a change to one.
public struct ReminderPlan: Sendable, Equatable {
    /// Nil makes a new one.
    public var id: Int?
    public var clientId: Int?
    /// Instead of a client: a person or a place.
    public var subject = ""
    public var note = ""
    public var at: Date
    /// Only for those who may remind others. Everyone else reminds themselves.
    public var people: Set<Int> = []
    private var before: Date?

    public init(at: Date, clientId: Int? = nil) { (self.at, self.clientId) = (at, clientId) }

    public func problem(at now: Date, canAssign: Bool) -> String? {
        if clientId == nil, subject.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return "Choose a client or type a name or place." }
        if canAssign, people.isEmpty { return "Choose who to remind." }
        if people.count > 50 { return "At most 50 people." }
        if note.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return "Write what it is about." }
        if note.count > WorkLimits.notes { return "A note can have up to 1000 letters." }
        // An old reminder can be corrected without moving it.
        return at <= now && at != before ? "Choose a time that is still to come." : nil
    }

    func body(canAssign: Bool) -> [String: JSON] {
        let parts = ErbilTime.calendar.dateComponents([.hour, .minute], from: at)
        var body: [String: JSON] = [
            "client_id": clientId.map(JSON.int) ?? .null, "subject_name": clientId == nil ? .string(subject.trimmingCharacters(in: .whitespacesAndNewlines)) : .null,
            "note": .string(note.trimmingCharacters(in: .whitespacesAndNewlines)), "date": .string(Day(at: at).description),
            "time": .string("\(Day.two(parts.hour ?? 0)):\(Day.two(parts.minute ?? 0))"),
        ]
        if canAssign { body["user_ids"] = .list(people.sorted().map(JSON.int)) }
        return body
    }

    fileprivate init(_ saved: ReminderDraft.Saved) {
        let at = ErbilTime.moment("\(saved.date) \(saved.time):00") ?? .distantPast
        (id, clientId, subject, note, self.at, people, before) = (saved.id, saved.clientId, saved.subject ?? "", saved.note, at, Set(saved.people), at)
    }
}

/// `GET /calendar/reminders/{id}`: a reminder ready to be changed, with the lists its form needs.
public struct ReminderDraft: Decodable, Sendable {
    fileprivate struct Saved: Decodable, Sendable {
        var id: Int
        var clientId: Int?
        var subject: String?
        @Fallback<Blank> var note: String
        var date: String
        var time: String
        @Fallback<Empty<Int>> var people: [Int]
        enum CodingKeys: String, CodingKey { case id, clientId = "client_id", subject = "subject_name", note, date, time, people = "user_ids" }
    }

    private var reminder: Saved
    @Fallback<Empty<ClientRef>> public var clients: [ClientRef]
    @Fallback<Empty<Member>> public var employees: [Member]
    @Fallback<No> public var canAssign: Bool
    enum CodingKeys: String, CodingKey { case reminder, clients, employees, canAssign = "can_assign" }
    public var plan: ReminderPlan { ReminderPlan(reminder) }
}

public extension Access {
    private var managesAllTasks: Bool { isAdmin || (!isClient && account.roles.contains("viola-staff")) }
    /// The task's own `canEdit` says whether it can be changed at all.
    var canReassignTasks: Bool { managesAllTasks }
    func canDelete(_ task: WorkspaceTask) -> Bool { managesAllTasks || (!isClient && can("delete-tasks") && task.isFor(account.id)) }
    /// The website offers these two to the team only. The server also lets a client add extra work for their own business.
    var canAddExtraWork: Bool { true }
    var canAddReminders: Bool { !isClient }
    /// The server drops the note of a designer or of someone who is only in production, so they are not asked for one.
    var canNoteWhenFinishing: Bool { isAdmin || !(isProductionOnly || account.roles.contains("designer") || account.roles == ["production-team"]) }
    /// Notes that belong to a Space are the content writer's.
    var canEditSpaceNotes: Bool { isAdmin || account.roles.contains("content-writer") }
}

public extension Workspace {
    func add(_ plan: WorkPlan) async throws { try await http.post("tasks/batch", form: plan.form()) }
    func save(_ edit: WorkEdit) async throws { try await http.post("tasks/\(edit.task.id)", form: edit.form()) }
    func delete(_ task: WorkspaceTask) async throws { try await http.delete("tasks/\(task.id)") }
    func add(_ extra: ExtraWork) async throws { try await http.post("workspace/over-tasks", form: extra.form()) }

    func reminderDraft(_ reminder: Reminder) async throws -> ReminderDraft { try await http.get("calendar/reminders/\(reminder.id)") }
    func save(_ plan: ReminderPlan, canAssign: Bool) async throws {
        let body = plan.body(canAssign: canAssign)
        if let id = plan.id { try await http.put("calendar/reminders/\(id)", body) } else { try await http.post("calendar/reminders", body) }
    }
}
