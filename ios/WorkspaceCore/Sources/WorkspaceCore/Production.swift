import Foundation

/// How far one video has come. The same four steps as on the website.
public enum VideoStep: Int, CaseIterable, Comparable, Sendable {
    case named, registered, edited, posted
    public static func < (left: VideoStep, right: VideoStep) -> Bool { left.rawValue < right.rawValue }
}

/// The columns every list of videos shares.
public protocol Video {
    var recordingName: String { get }
    var day: Day? { get }
    var editing: Bool { get }
    var posted: Bool { get }
    var cancelled: Bool { get }
}

public extension Video {
    func has(_ step: VideoStep) -> Bool {
        switch step {
        case .named: !recordingName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        case .registered: day != nil
        case .edited: editing
        case .posted: posted || cancelled
        }
    }
}

/// A video that waits for its editor or for its post.
public struct WaitingVideo: Decodable, Sendable, Identifiable, Video {
    public var clientId: Int
    @Fallback<Blank> public var clientName: String
    public var logoUrl: String?
    @Fallback<Blank> public var month: String
    public var position: Int
    private var date: String?
    @Fallback<Blank> public var recordingName: String
    public var notes: String?
    @Fallback<No> public var editing: Bool
    public var editorName: String?
    public var recordedBy: Credit?
    enum CodingKeys: String, CodingKey {
        case clientId = "client_id", clientName = "client_name", logoUrl = "logo_url", month, position, date, recordingName = "recording_name", notes, editing
        case editorName = "editor_name", recordedBy = "recorded_by"
    }
    public var id: String { "\(clientId)-\(month)-\(position)" }
    public var day: Day? { Day(date) }
    public var posted: Bool { false }
    public var cancelled: Bool { false }
}

public struct Credit: Decodable, Sendable, Equatable {
    @Fallback<Blank> public var name: String
    public var avatar: String?
    public static func == (left: Credit, right: Credit) -> Bool { left.name == right.name && left.avatar == right.avatar }
}

/// `GET /production-team`: what waits, and a card for each client.
public struct ProductionBoard: Decodable, Sendable {
    public struct Client: Decodable, Sendable, Identifiable {
        public var id: Int
        @Fallback<Blank> public var name: String
        @Fallback<Yes> public var isActive: Bool
        public var logoUrl: String?
        public var primaryColor: String?
        /// The videos of the client's package.
        @Fallback<Zero> public var packageCount: Int
        /// Planned, extra ones included.
        @Fallback<Zero> public var rowCount: Int
        @Fallback<Zero> public var extraCount: Int
        /// With a recording day.
        @Fallback<Zero> public var savedCount: Int
        @Fallback<Zero> public var postedCount: Int
        @Fallback<Empty<Recording>> private var recordings: [Recording]
        enum CodingKeys: String, CodingKey {
            case id, name, isActive = "is_active", logoUrl = "logo_url", primaryColor = "primary_color", packageCount = "reel_target", rowCount = "row_count", extraCount =
                "extra_count"
            case savedCount = "saved_count", postedCount = "posted_count", recordings
        }
        public var editedCount: Int { recordings.count { $0.editing && !$0.archived && !$0.cancelled } }
        public var isComplete: Bool { rowCount > 0 && postedCount == rowCount }

        fileprivate struct Recording: Decodable, Sendable {
            @Fallback<No> var editing: Bool
            @Fallback<No> var archived: Bool
            @Fallback<No> var cancelled: Bool
        }
    }

    @Fallback<Empty<Client>> public var clients: [Client]
    @Fallback<Empty<WaitingVideo>> public var pendingEditing: [WaitingVideo]
    @Fallback<Empty<WaitingVideo>> public var pendingPosting: [WaitingVideo]
}

/// One line of a client's month.
public struct ProductionRow: Decodable, Sendable, Identifiable, Video {
    public struct Change: Decodable, Sendable {
        public var actorId: Int?
        @Fallback<Blank> public var actor: String
        public var avatar: String?
        private var changes: PhpMap<Values>?
        enum CodingKeys: String, CodingKey { case actorId = "actor_id", actor, avatar, changes }

        fileprivate struct Values: Decodable, Sendable {
            var before = false, after = false
            private enum CodingKeys: CodingKey { case before, after }
            init(from decoder: any Decoder) throws {
                let box = try decoder.container(keyedBy: CodingKeys.self)
                // A name and a day are texts, a step is true or false. Only "is there something" matters here.
                func filled(_ key: CodingKeys) -> Bool { (try? box.decode(Bool.self, forKey: key)) ?? (try? box.decode(String.self, forKey: key)).map { !$0.isEmpty } ?? false }
                (before, after) = (filled(.before), filled(.after))
            }
        }

        fileprivate func value(_ field: String) -> Values? { changes?.wrappedValue[field] }
        fileprivate var clearsSomething: Bool { changes?.wrappedValue.values.contains { $0.before && !$0.after } ?? false }
    }

    public var position: Int
    @Fallback<Blank> public var recordingName: String
    @Fallback<Blank> private var recordedRaw: String
    @Fallback<No> public var editing: Bool
    @Fallback<No> public var posted: Bool
    @Fallback<No> public var cancelled: Bool
    @Fallback<Blank> public var notes: String
    @Fallback<Zero> public var version: Int
    /// Saved once, and now beyond the plan because the plan became smaller.
    @Fallback<No> public var archived: Bool
    @Fallback<No> public var extra: Bool
    @Fallback<No> public var canEdit: Bool
    public var editorName: String?
    public var savedAt: String?
    @Fallback<Empty<Change>> public var activity: [Change]
    enum CodingKeys: String, CodingKey {
        case position, recordingName = "recording_name", recordedRaw = "recorded_at", editing, posted, cancelled, notes, version, archived, extra, canEdit = "can_edit"
        case editorName = "editor_name", savedAt = "saved_at", activity
    }
    public var id: Int { position }
    public var day: Day? { Day(recordedRaw) }
    public var isBlank: Bool { !has(.named) && day == nil && !editing && !posted && !cancelled }

    /// Who did which of its steps, the newest first. A step that was undone is nobody's.
    public var people: [(name: String, avatar: String?, steps: [String])] {
        let fields = [("recording_name", "XAM"), ("recorded_at", "Date"), ("editing", "Edited"), ("posted", "Posted"), ("cancelled", "Cancelled")]
        var seen = Set<String>(), order: [String] = [], people: [String: (name: String, avatar: String?, steps: [String])] = [:]
        for item in activity {
            let key = item.actorId.map(String.init) ?? "name:\(item.actor)"
            func credit(_ step: String) {
                if people[key] == nil { order.append(key) }
                people[key, default: (item.actor, item.avatar, [])].steps.append(step)
            }
            if isBlank, item.clearsSomething {
                credit("Cleared")
                break
            }
            for (field, name) in fields {
                guard let change = item.value(field), seen.insert(field).inserted, change.after else { continue }
                credit(name)
            }
        }
        return order.compactMap { people[$0] }
    }
}

/// `GET /production-team/{client}`: one client's month, twenty rows on a page.
public struct ProductionMonth: Decodable, Sendable {
    public struct Client: Decodable, Sendable {
        public var id: Int
        @Fallback<Blank> public var name: String
        public var logoUrl: String?
        @Fallback<Zero> public var monthlyReels: Int
        enum CodingKeys: String, CodingKey { case id, name, logoUrl = "logo_url", monthlyReels = "monthly_reels" }
    }

    /// Every named video of this client, whatever its month, with the page it stands on.
    public struct Place: Decodable, Sendable, Identifiable, Video {
        @Fallback<Blank> public var month: String
        public var position: Int
        @Fallback<Zero> public var page: Int
        @Fallback<Blank> public var recordingName: String
        private var recordedRaw: String?
        @Fallback<No> public var editing: Bool
        @Fallback<No> public var posted: Bool
        @Fallback<No> public var cancelled: Bool
        @Fallback<No> public var archived: Bool
        enum CodingKeys: String, CodingKey { case month, position, page, recordingName = "recording_name", recordedRaw = "recorded_at", editing, posted, cancelled, archived }
        public var id: String { "\(month)-\(position)" }
        public var day: Day? { Day(recordedRaw) }
    }

    public var client: Client
    /// `2026-12`. It can be another month than the one asked for, when that one has no rows.
    public var month: String
    @Fallback<Zero> public var rowCount: Int
    public var overrideCount: Int?
    @Fallback<Zero> public var extraCount: Int
    @Fallback<Zero> public var sourceCount: Int
    @Fallback<Empty<ProductionRow>> public var rows: [ProductionRow]
    @Fallback<Empty<Place>> public var allXams: [Place]
    @Fallback<Zero> public var page: Int
    @Fallback<Zero> public var pageCount: Int
    @Fallback<No> public var canFill: Bool

    public var waiting: [Place] { allXams.filter { !$0.archived && !$0.cancelled && !$0.posted && $0.has(.named) } }

    /// The rows of every page under each other, each once. What stands above them comes from `newest`.
    public static func whole(_ pages: [ProductionMonth], newest: ProductionMonth) -> ProductionMonth {
        var all = newest, seen = Set(newest.rows.map(\.position))
        for page in pages where page.month == newest.month { all.rows += page.rows.filter { seen.insert($0.position).inserted } }
        all.rows.sort { $0.position < $1.position }
        return all
    }
}

/// What a person typed into a row. It is saved a moment after they stop.
public struct RowDraft: Sendable, Equatable, Video {
    public var recordingName: String
    public var day: Day?
    public var editing: Bool
    public var posted: Bool
    public var cancelled: Bool
    public var notes: String
    /// The row's version this draft started from. The server refuses it when somebody else has saved since.
    public var version: Int

    public init(_ row: ProductionRow) {
        (recordingName, day, editing, posted, cancelled, notes, version) = (row.recordingName, row.day, row.editing, row.posted, row.cancelled, row.notes, row.version)
    }

    /// The server takes no day without a name.
    public var canSave: Bool { day == nil || has(.named) }

    /// Taps on a step. A later step does not set the ones before it, as on the website.
    public mutating func toggle(_ step: VideoStep) {
        switch step {
        case .named, .registered: break
        case .edited: editing.toggle()
        case .posted: if cancelled { cancelled = false } else { posted.toggle() }
        }
    }

    func body(month: String) -> [String: JSON] {
        [
            "month": .string(month), "recording_name": .string(recordingName), "recorded_at": day.map { .string($0.description) } ?? .null,
            "editing": .bool(editing), "posted": .bool(posted), "cancelled": .bool(cancelled), "notes": .string(notes), "version": .int(version)
        ]
    }

    /// The row became `new` since this person began at `old`: the new row, with what they changed put on top of it.
    public func rebased(from old: RowDraft, onto new: RowDraft) -> RowDraft {
        var merged = new
        if recordingName != old.recordingName { merged.recordingName = recordingName }
        if day != old.day { merged.day = day }
        if editing != old.editing { merged.editing = editing }
        if posted != old.posted { merged.posted = posted }
        if cancelled != old.cancelled { merged.cancelled = cancelled }
        if notes != old.notes { merged.notes = notes }
        return merged
    }
}

public extension Workspace {
    func production(from: Day, to: Day) async throws -> ProductionBoard {
        try await http.page("production-team", query: ["start_date": from.description, "end_date": to.description], keep: "production")
    }
    var keptProduction: ProductionBoard? { http.keptPage("production") }

    func production(client: Int, month: String, page: Int = 1) async throws -> ProductionMonth {
        try await http.page("production-team/\(client)", query: ["month": month, "page": "\(page)"])
    }

    /// Several pages of a month, asked for at the same time.
    func production(client: Int, month: String, pages: ClosedRange<Int>) async throws -> [ProductionMonth] {
        try await withThrowingTaskGroup(of: ProductionMonth.self) { group in
            for page in pages { group.addTask { try await self.production(client: client, month: month, page: page) } }
            var all: [ProductionMonth] = []
            for try await one in group { all.append(one) }
            return all
        }
    }

    /// Saves what was typed into the row that looked like `from`, and answers the month as it is now. When somebody else
    /// saved that row first, their change stays and this one goes on top of it.
    func save(_ draft: RowDraft, from: RowDraft, position: Int, in month: ProductionMonth) async throws -> ProductionMonth {
        func read() async throws -> ProductionMonth { try await production(client: month.client.id, month: month.month, page: month.page) }
        func write(_ draft: RowDraft) async throws { try await http.put("production-team/\(month.client.id)/entries/\(position)", draft.body(month: month.month)) }
        do {
            try await write(draft)
        } catch let WorkspaceError.invalid(message, fields) {
            guard fields["version"] != nil, let theirs = try await read().rows.first(where: { $0.position == position }) else {
                throw WorkspaceError.invalid(message, fields: fields)
            }
            try await write(draft.rebased(from: from, onto: RowDraft(theirs)))
        }
        return try await read()
    }

    func addExtraVideo(client: Int, month: String) async throws { try await http.post("production-team/\(client)/extra", ["month": .string(month)]) }

    /// Takes the red number off a section. `through` is the last update the person has seen.
    func markSeen(_ section: String, through: Int, clientId: Int? = nil) async throws {
        try await http.post("workspace/section-updates", ["section": .string(section), "through": .int(through)].merging(clientId.map { ["clientId": .int($0)] } ?? [:]) { $1 })
    }
}
