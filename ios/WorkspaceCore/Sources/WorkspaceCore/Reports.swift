import Foundation

/// `GET /reports`: the numbers between two days, for all clients or for one. A client sees only their own businesses.
public struct ReportPage: Decodable, Sendable {
    public struct Designs: Decodable, Sendable, Equatable {
        @Fallback<Zero> public var planned: Int
        @Fallback<Zero> public var completed: Int
        @Fallback<Zero> public var pending: Int
        enum CodingKeys: String, CodingKey { case planned = "scheduled", completed, pending }
        public static func == (left: Self, right: Self) -> Bool { (left.planned, left.completed, left.pending) == (right.planned, right.completed, right.pending) }
    }

    public struct Reels: Decodable, Sendable {
        @Fallback<Zero> public var planned: Int
        @Fallback<Zero> public var extra: Int
        @Fallback<Zero> public var completed: Int
        /// Edited, and not posted yet.
        @Fallback<Zero> public var edited: Int
        @Fallback<Zero> public var pending: Int
        enum CodingKeys: String, CodingKey { case planned = "scheduled", extra, completed, edited, pending }
    }

    public struct Choice: Decodable, Sendable, Identifiable {
        public var id: Int
        @Fallback<Blank> public var name: String
        public var logoUrl: String?
        enum CodingKeys: String, CodingKey { case id, name, logoUrl = "logo_url" }
    }

    /// How much of a client's package is planned.
    public struct Package: Decodable, Sendable, Identifiable {
        public struct Count: Decodable, Sendable, Equatable {
            public var scheduled: Int
            public var quota: Int
        }

        public var id: Int
        @Fallback<Blank> public var name: String
        public var logo: String?
        @PhpMap private var counts: [String: Count]
        /// 0 to 100.
        @Fallback<Zero> public var progress: Int
        @Fallback<No> public var hasPackage: Bool
        enum CodingKeys: CodingKey { case id, name, logo, counts, progress, hasPackage }

        public var designs: Count { counts["posts"] ?? Count(scheduled: 0, quota: 0) }
        public var reels: Count { counts["reels"] ?? Count(scheduled: 0, quota: 0) }
        public var stories: Count { counts["stories"] ?? Count(scheduled: 0, quota: 0) }
        public var isCovered: Bool { hasPackage && progress == 100 }
    }

    public struct TopClient: Decodable, Sendable, Identifiable {
        public var id: Int
        @Fallback<Blank> public var name: String
        public var logo: String?
        @Fallback<Zero> public var designs: Int
        @Fallback<Zero> public var reels: Int
        @Fallback<Zero> public var stories: Int
        enum CodingKeys: String, CodingKey { case id, name, logo, designs = "posts", reels, stories }
    }

    public struct Amount: Decodable, Sendable {
        @Fallback<Blank> public var name: String
        @Fallback<Zero> public var count: Int
        @Fallback<Zero> public var design: Int
        @Fallback<Zero> public var reel: Int
        public var color: String?
        /// A client's own colour.
        public var brand: String?
        fileprivate var avatar: String?
        enum CodingKeys: String, CodingKey { case name, count, design, reel = "video", color, brand = "primary_color", avatar = "avatar_url" }
    }

    public struct Point: Decodable, Sendable {
        public var day: Day
        @Fallback<Zero> public var designs: Int
        @Fallback<Zero> public var reels: Int
        enum CodingKeys: String, CodingKey { case day = "raw_date", designs = "posts", reels = "productions" }

        public init(from decoder: any Decoder) throws {
            let box = try decoder.container(keyedBy: CodingKeys.self)
            guard let day = Day(try box.decode(String.self, forKey: .day)) else { throw DecodingError.dataCorruptedError(forKey: .day, in: box, debugDescription: "not a day") }
            self.day = day
            _designs = try box.decode(Fallback<Zero>.self, forKey: .designs)
            _reels = try box.decode(Fallback<Zero>.self, forKey: .reels)
        }
    }

    /// The named videos of a client: how many were filmed, and how far they are.
    public struct Recordings: Decodable, Sendable {
        @Fallback<Blank> public var name: String
        @Fallback<Zero> public var filmed: Int
        @Fallback<Zero> public var edited: Int
        @Fallback<Zero> public var posted: Int
        enum CodingKeys: String, CodingKey { case name, filmed = "total", edited, posted }
    }

    /// Someone's tasks in these days, and how many of them are done.
    public struct Person: Sendable, Equatable {
        public var name: String, avatar: String?, designs: Int, reels: Int, total: Int, done: Int
        /// Work that is neither a design nor a reel.
        public var other: Int { max(0, total - designs - reels) }
    }

    private struct Completion: Decodable, Sendable { @Fallback<Zero> var completed: Int }

    private struct Stats: Decodable, Sendable {
        @Fallback<Empty<Amount>> var employees: [Amount]
        @Fallback<Empty<Amount>> var clients: [Amount]
        @Fallback<Empty<Amount>> var workTypes: [Amount]
        @Fallback<Empty<Amount>> var phases: [Amount]
        @Fallback<Empty<Completion>> var completion: [Completion]
        @Fallback<Empty<Point>> var timeline: [Point]
        @Fallback<Empty<Recordings>> var recordings: [Recordings]
    }

    private struct Production: Decodable, Sendable {
        struct Filters: Decodable, Sendable {
            var clientId: Int?
            enum CodingKeys: String, CodingKey { case clientId = "client_id" }
            /// It comes as a number, as a text, or as an empty text when no client is chosen.
            init(from decoder: any Decoder) throws {
                let box = try decoder.container(keyedBy: CodingKeys.self)
                clientId = (try? box.decode(Int.self, forKey: .clientId)) ?? (try? box.decode(String.self, forKey: .clientId)).flatMap { Int($0) }
            }
        }

        @Fallback<Empty<Choice>> var clients: [Choice]
        var filters: Filters?
    }

    /// How many tasks are late. Only a Super Admin gets this number.
    public var lateWork: Int?
    public var designs: Designs
    public var reels: Reels
    private var production: Production
    @Fallback<Empty<Package>> private var packages: [Package]
    @Fallback<Empty<TopClient>> public var topClients: [TopClient]
    @Fallback<Blank> public var packageMonth: String
    @Fallback<Blank> private var start: String
    @Fallback<Blank> private var end: String
    private var stats: Stats
    enum CodingKeys: String, CodingKey {
        case lateWork, designs = "designSummary", reels = "reelSummary", production = "productionReport", packages = "packageProgress", topClients, packageMonth, start =
            "startDate", end = "endDate", stats
    }

    public var from: Day? { Day(start) }
    public var through: Day? { Day(end) }
    public var clients: [Choice] { production.clients }
    public var clientId: Int? { production.filters?.clientId }

    /// In the order of the server, as they are printed.
    public var printedPackages: [Package] { packages }

    /// The full packages first, then the ones nearest to it.
    public var clientPackages: [Package] {
        packages.sorted { left, right in
            if left.isCovered != right.isCovered { return left.isCovered }
            return left.progress == right.progress ? left.name.lowercased() < right.name.lowercased() : left.progress > right.progress
        }
    }

    /// The busiest first. The server counts both lists over the same people in the same order.
    public var people: [Person] {
        stats.employees.enumerated().map { place, one in
            Person(
                name: one.name, avatar: one.avatar, designs: one.design, reels: one.reel, total: one.count,
                done: stats.completion.indices.contains(place) ? stats.completion[place].completed : 0)
        }.sorted { $0.total > $1.total }
    }
    public var byClient: [Amount] { stats.clients.sorted { $0.count > $1.count } }
    public var byType: [Amount] { stats.workTypes.sorted { $0.count > $1.count } }
    public var timeline: [Point] { stats.timeline }
    public var recordings: [Recordings] { stats.recordings.sorted { $0.filmed > $1.filmed } }

    /// Designs, reels, and the tasks that are both.
    public var phases: (designs: Int, reels: Int, both: Int) {
        func count(_ name: String) -> Int { stats.phases.first { $0.name.lowercased() == name }?.count ?? 0 }
        return (count("post only"), count("production only"), count("both phases"))
    }
}

/// `GET /reports/late-work`: every task that is not done, the oldest first. Only a Super Admin can open it.
public struct LateWorkPage: Decodable, Sendable {
    public struct Face: Decodable, Sendable, Identifiable, Hashable {
        public var id: Int
        @Fallback<Blank> public var name: String
        public var image: String?
        public static func == (left: Self, right: Self) -> Bool { left.id == right.id }
        public func hash(into hasher: inout Hasher) { hasher.combine(id) }
    }

    public struct Item: Decodable, Sendable, Identifiable {
        public var id: Int
        private var date: String?
        @Fallback<No> public var isLate: Bool
        public var client: Face?
        @Fallback<Blank> public var name: String
        public var type: String?
        public var color: String?
        @Fallback<Blank> public var notes: String
        @Fallback<Empty<Face>> public var people: [Face]
        enum CodingKeys: String, CodingKey { case id, date = "due", isLate = "late", client, name, type, color, notes, people }
        /// The last of its days.
        public var due: Day? { Day(date) }
    }

    @Fallback<Empty<Item>> public var tasks: [Item]
    @Fallback<Empty<Face>> public var employees: [Face]

    /// Everybody who has an open task, also people who have left.
    public var people: [Face] { Self.unique(tasks.flatMap(\.people)) }
    public var clients: [Face] { Self.unique(tasks.compactMap(\.client)) }

    public func shown(lateOnly: Bool, person: Int?, client: Int?) -> [Item] {
        tasks.filter { task in (task.isLate || !lateOnly) && (person == nil || task.people.contains { $0.id == person }) && (client == nil || task.client?.id == client) }
    }

    private static func unique(_ faces: [Face]) -> [Face] { Set(faces).sorted { $0.name.lowercased() < $1.name.lowercased() } }
}

public extension Workspace {
    func report(from: Day, through: Day, client: Int?) async throws -> ReportPage {
        try await http.page(
            "reports",
            query: [
                "start_date": from.description, "end_date": through.description, "month": String(from.description.prefix(7)), "client_id": client.map(String.init), "status": "all"
            ])
    }

    func lateWork() async throws -> LateWorkPage { try await http.page("reports/late-work") }

    /// They count as finished for the people on them. Nobody is notified.
    func finishLate(_ tasks: [Int]) async throws { try await http.post("reports/late-work/complete", ["tasks": .list(tasks.map(JSON.int))]) }

    /// The new person takes the place of `from`, or of each task's owner. The others on a task stay. Nobody is notified.
    func giveLate(_ tasks: [Int], to person: Int, from: Int?) async throws {
        var body: [String: JSON] = ["tasks": .list(tasks.map(JSON.int)), "to": .int(person)]
        body["from"] = from.map(JSON.int)
        try await http.post("reports/late-work/handover", body)
    }
}

public extension Workspace {
    /// The filmed videos of a month as a CSV file.
    nonisolated func productionTable(_ month: Month, client: Int?) -> URL {
        http.site.appending(path: "clients-calendar/reports/production-team/export").appending(queryItems: [
            .init(name: "month", value: month.text), .init(name: "client_id", value: client.map(String.init) ?? ""), .init(name: "status", value: "all")
        ])
    }
}
public extension Access { var canExportProduction: Bool { !isClient && !isProductionOnly } }
