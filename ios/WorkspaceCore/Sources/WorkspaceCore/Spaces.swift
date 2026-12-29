import Foundation

// Spaces: boards where ideas, references and calendar tasks are joined by lines.

public struct SpaceEntry: Decodable, Identifiable, Sendable, Equatable {
    public var id: Int, name: String
    private var updated_at: String?
    public var changed: Date? { updated_at.flatMap(ErbilTime.moment) }
}
public struct SpacesPage: Decodable, Sendable { public var spaces: [SpaceEntry]; public var canEdit: Bool }

public struct SpacePoint: Codable, Hashable, Sendable {
    public var x: Int, y: Int
    public init(x: Int, y: Int) { (self.x, self.y) = (Self.fitting(x), Self.fitting(y)) }
    public init(_ x: Double, _ y: Double) { self.init(x: Int(max(-2e9, min(2e9, x.rounded()))), y: Int(max(-2e9, min(2e9, y.rounded())))) }
    private static func fitting(_ value: Int) -> Int { max(-2_147_483_000, min(2_147_483_000, value)) }
}

public struct SpaceCard: Decodable, Identifiable, Sendable, Equatable {
    public enum Kind: String, Decodable, CaseIterable, Sendable {
        case text, note, comment, list, reference, link, file, task
        public var title: String {
            switch self {
            case .text: "Text";
            case .note: "Note";
            case .comment: "Comment";
            case .list: "List";
            case .reference: "Reference";
            case .link: "Link";
            case .file: "File";
            case .task: "Task"
            }
        }
        public var isWritten: Bool { [.text, .note, .comment, .list].contains(self) }
    }
    public struct Asset: Decodable, Identifiable, Sendable, Equatable {
        public var id: Int, kind: String, name: String, url: String
        public var isFile: Bool { kind == "file" }
        public var isPicture: Bool { isFile && ["png", "jpg", "jpeg", "gif", "webp"].contains((name as NSString).pathExtension.lowercased()) }
        public var isVideo: Bool { isFile && ["mp4", "webm", "mov"].contains((name as NSString).pathExtension.lowercased()) }
    }
    public var id: Int, kind: Kind, title: String?, content: String?, fileName: String?, task: Int?, x: Int, y: Int
    @Fallback<Empty<Asset>> public private(set) var assets: [Asset]
    private var wire_color: String?
    enum CodingKeys: String, CodingKey { case id, kind, title, content, fileName = "file_name", task = "task_id", x, y, assets, wire_color }
    public var place: SpacePoint {
        get { SpacePoint(x: x, y: y) }
        set { (x, y) = (newValue.x, newValue.y) }
    }
    public var colour: String {
        get { wire_color ?? "#c2c2c2" }
        set { wire_color = newValue }
    }
    public var name: String { title.flatMap { $0.isEmpty ? nil : $0 } ?? kind.title }
}

public struct SpaceTask: Decodable, Identifiable, Sendable, Equatable {
    public struct Business: Decodable, Sendable, Equatable {
        public var name: String; var main_logo_path: String?; public var logo: String? { main_logo_path.map { $0.isEmpty ? nil : "/clients-calendar/storage/\($0)" } ?? nil }
    }
    public struct Person: Decodable, Sendable, Equatable { public var name: String; var avatar_url: String?; public var photo: String? { avatar_url } }
    public struct Kind: Decodable, Sendable, Equatable { public var name: String }
    public var id: Int, client: Business?, user: Person?, clientId: Int, userId: Int?, workTypeId: Int?
    var work_type: Kind?, scheduled_date: String?, prepare_date: String?, production_date: String?
    enum CodingKeys: String, CodingKey {
        case id, client, user, work_type, clientId = "client_id", userId = "user_id", workTypeId = "work_type_id", scheduled_date, prepare_date, production_date
    }
    public var typeName: String { work_type?.name ?? "Task" }
    public var day: Day? { (scheduled_date ?? prepare_date ?? production_date).flatMap { Day($0) } }
}

public struct SpaceLine: Decodable, Identifiable, Sendable, Equatable {
    public var id: Int, from: Int, to: Int
    enum CodingKeys: String, CodingKey { case id, from = "source_id", to = "target_id" }
    public init(id: Int, from: Int, to: Int) { (self.id, self.from, self.to) = (id, from, to) }
}

public struct SpaceBoard: Decodable, Sendable {
    public struct Choice: Decodable, Identifiable, Sendable, Equatable {
        public var id: Int, name: String
        var main_logo_path: String?, avatar_url: String?
        public var picture: String? { avatar_url ?? main_logo_path.map { "/clients-calendar/storage/\($0)" } }
    }
    public struct Piece: Decodable, Identifiable, Sendable, Equatable { public var id: Int, title: String, kind: String }
    public var space: SpaceEntry
    public var cards: [SpaceCard], lines: [SpaceLine], library: [Piece], tasks: [SpaceTask], clients: [Choice], employees: [Choice], workTypes: [Choice], canEdit: Bool,
        canCreateTask: Bool
    enum CodingKeys: String, CodingKey { case space = "client", cards = "nodes", lines = "connections", library, tasks, clients, employees, workTypes, canEdit, canCreateTask }

    public func card(_ id: Int) -> SpaceCard? { cards.first { $0.id == id } }
    /// The card that stands for a calendar task on this board.
    public func taskCard(_ task: Int) -> SpaceCard? { cards.first { $0.kind == .task && $0.task == task } }

    /// Every card that is drawn. A task's card without a task that this person may see is left out.
    public var shown: [SpaceCard] {
        let known = Set(tasks.map(\.id)), waiting = cards.filter { $0.kind == .task && $0.place == SpaceMap.newTask }.map(\.id)
        return cards.compactMap { card in
            guard card.kind == .task else { return card }
            guard let task = card.task, known.contains(task) else { return nil }
            // The website keeps a task's place on the computer. One that nobody moved here stands in the column where the website starts it.
            guard let row = waiting.firstIndex(of: card.id) else { return card }
            var card = card
            card.place = SpacePoint(x: 740, y: 65 + row * 170)
            return card
        }
    }

    public struct Wire: Identifiable, Sendable, Equatable {
        public enum Kind: Hashable, Sendable { case line(Int), task(card: Int) }; public var id: Kind, from: Int, to: Int, colour: String
    }
    public var wires: [Wire] {
        let shown = Set(shown.map(\.id))
        return
            (cards.compactMap { card in
                guard card.kind != .task, let task = card.task, let to = taskCard(task), shown.contains(to.id) else { return nil }
                return Wire(id: .task(card: card.id), from: card.id, to: to.id, colour: card.colour)
            }
            + lines.compactMap { line in
                guard let from = card(line.from), shown.contains(line.from), shown.contains(line.to) else { return nil }
                return Wire(id: .line(line.id), from: line.from, to: line.to, colour: from.colour)
            })
    }
}

/// Where things are on a board, and how the board is looked at.
public enum SpaceMap {
    public static let cardWidth = 260.0, zooms = 0.05 ... 2.0
    static let newTask = SpacePoint(x: 740, y: 100)

    public struct Size: Hashable, Sendable { public var width: Double, height: Double; public init(width: Double, height: Double) { (self.width, self.height) = (width, height) } }
    public struct Look: Codable, Equatable, Sendable {
        public var x = 0.0, y = 0.0, zoom = 1.0
        public init(x: Double = 0, y: Double = 0, zoom: Double = 1) { (self.x, self.y, self.zoom) = (x, y, zoom) }
        /// The same look after two fingers moved: what was under them stays under them.
        public func pinched(by amount: Double, from: (x: Double, y: Double), to: (x: Double, y: Double)) -> Look {
            let next = min(zooms.upperBound, max(zooms.lowerBound, zoom * amount))
            return Look(x: to.x - (from.x - x) * next / zoom, y: to.y - (from.y - y) * next / zoom, zoom: next)
        }
        public func board(_ x: Double, _ y: Double) -> (x: Double, y: Double) { ((x - self.x) / zoom, (y - self.y) / zoom) }
    }

    public static func fit(_ cards: [(place: SpacePoint, height: Double)], in room: Size) -> Look {
        guard let first = cards.first else { return Look(x: room.width / 2 - 130, y: room.height / 2 - 160) }
        var (left, top, right, bottom) = (Double(first.place.x), Double(first.place.y), Double(first.place.x), Double(first.place.y))
        for card in cards {
            (left, top) = (min(left, Double(card.place.x) - 52), min(top, Double(card.place.y)))
            (right, bottom) = (max(right, Double(card.place.x) + cardWidth + 52), max(bottom, Double(card.place.y) + card.height))
        }
        let width = max(1, right - left), height = max(1, bottom - top)
        let zoom = max(zooms.lowerBound, min(1, max(1, room.width - 40) / width, max(1, room.height - 60) / height))
        return Look(x: (room.width - width * zoom) / 2 - left * zoom, y: (room.height - height * zoom) / 2 - top * zoom, zoom: zoom)
    }

    /// Joined cards first, in rows. The same for everybody, so a phone does not make one long column of it.
    public static func arranged(_ cards: [(id: Int, height: Double)], wires: [SpaceBoard.Wire]) -> [Int: SpacePoint] {
        guard !cards.isEmpty else { return [:] }
        let joined = Set(wires.flatMap { [$0.from, $0.to] })
        let order = cards.filter { joined.contains($0.id) } + cards.filter { !joined.contains($0.id) }
        let columns = max(1, Int((Double(cards.count) * 1.4).squareRoot().rounded(.up))), width = Int(cardWidth) + 140,
            height = Int((cards.map(\.height).max() ?? 0).rounded(.up)) + 100
        return Dictionary(uniqueKeysWithValues: order.enumerated().map { index, card in (card.id, SpacePoint(x: 100 + index % columns * width, y: 80 + index / columns * height)) })
    }

    /// The bent line between two cards, in the board's own measure.
    public struct Curve: Sendable, Equatable {
        public var x1: Double, y1: Double, x2: Double, y2: Double, x3: Double, y3: Double, x4: Double, y4: Double
        public init(from: SpacePoint, to: SpacePoint) {
            let right = to.x >= from.x, sign = right ? 1.0 : -1.0
            (x1, y1) = (Double(from.x) + (right ? 292 : -32), Double(from.y) + 65)
            (x4, y4) = (Double(to.x) + (right ? -32 : 292), Double(to.y) + 65)
            let bend = max(60, abs(x4 - x1) * 0.45)
            (x2, y2, x3, y3) = (x1 + sign * bend, y1, x4 - sign * bend, y4)
        }
        public func point(_ t: Double) -> (x: Double, y: Double) {
            let u = 1 - t, a = u * u * u, b = 3 * u * u * t, c = 3 * u * t * t, d = t * t * t
            return (a * x1 + b * x2 + c * x3 + d * x4, a * y1 + b * y2 + c * y3 + d * y4)
        }
        public func distance(_ x: Double, _ y: Double) -> Double {
            var nearest = Double.infinity, last = point(0)
            for step in 1 ... 40 {
                let next = point(Double(step) / 40), dx = next.x - last.x, dy = next.y - last.y, length = dx * dx + dy * dy
                let t = length == 0 ? 0 : max(0, min(1, ((x - last.x) * dx + (y - last.y) * dy) / length))
                nearest = min(nearest, hypot(x - last.x - t * dx, y - last.y - t * dy))
                last = next
            }
            return nearest
        }
    }
}

/// One thing somebody did on a board, so it can be taken back and done again.
public enum SpaceStep: Sendable, Equatable {
    case move(card: Int, from: SpacePoint, to: SpacePoint)
    case text(card: Int, from: String, to: String)
    case line(from: Int, to: Int, made: Bool)
    case task(card: Int, from: Int?, to: Int?)

    func request(back: Bool) -> (path: String, body: [String: JSON]) {
        switch self {
        case .move(let card, let from, let to):
            let (now, next) = back ? (to, from) : (from, to)
            return ("nodes/\(card)/history-position", ["expected_x": .int(now.x), "expected_y": .int(now.y), "x": .int(next.x), "y": .int(next.y)])
        case .text(let card, let from, let to): return ("nodes/\(card)/history-content", ["expected": .string(back ? to : from), "content": .string(back ? from : to)])
        case .line(let from, let to, let made): return ("connections/history", ["source_id": .int(from), "target_id": .int(to), "present": .bool(back != made)])
        case .task(let card, let from, let to):
            let (now, next) = back ? (to, from) : (from, to)
            return ("nodes/\(card)/history-task", ["expected": now.map(JSON.int) ?? .null, "task_id": next.map(JSON.int) ?? .null])
        }
    }
}

public struct SpaceTaskWish: Sendable, Equatable {
    public enum Phase: String, CaseIterable, Identifiable, Sendable {
        case post, prepare, production; public var id: String { rawValue };
        public var title: String {
            switch self {
            case .post: "Posting";
            case .prepare: "Preparing";
            case .production: "Production"
            }
        }
    }
    public var client: Int?, person: Int?, type: Int?, day: Day, phase = Phase.post
    public init(day: Day) { self.day = day }
    public init(_ task: SpaceTask, today: Day) { (client, person, type, day) = (task.clientId, task.userId, task.workTypeId, task.day ?? today) }
    public var problem: String? { client == nil ? "Choose a client." : person == nil ? "Choose who does it." : type == nil ? "Choose the kind of work." : nil }
    var fields: [String: JSON] { ["client_id": .int(client ?? 0), "user_id": .int(person ?? 0), "work_type_id": .int(type ?? 0), "date": .string(day.description)] }
}

public extension Workspace {
    func spaces() async throws -> SpacesPage { try await http.page("spaces", keep: "spaces") }
    func space(_ id: Int) async throws -> SpaceBoard { try await http.page("spaces/\(id)", keep: "space-\(id)") }
    func addSpace(_ name: String) async throws { try await http.post("spaces", ["name": .string(name)]) }
    func renameSpace(_ id: Int, _ name: String) async throws { try await http.put("spaces/\(id)", ["name": .string(name)]) }
    func deleteSpace(_ id: Int) async throws { try await http.delete("spaces/\(id)") }

    func addCard(_ kind: SpaceCard.Kind, _ content: String? = nil, at place: SpacePoint, in space: Int) async throws {
        try await http.post("spaces/\(space)/nodes", ["kind": .string(kind.rawValue), "content": content.map(JSON.string) ?? .null, "x": .int(place.x), "y": .int(place.y)])
    }
    func changeCard(_ id: Int, _ fields: [String: JSON], in space: Int) async throws { try await http.put("spaces/\(space)/nodes/\(id)", fields) }
    func duplicateCard(_ id: Int, in space: Int) async throws { try await http.post("spaces/\(space)/nodes/\(id)/duplicate") }
    func deleteCard(_ id: Int, in space: Int) async throws { try await http.delete("spaces/\(space)/nodes/\(id)") }
    func keepCard(_ id: Int, as title: String, in space: Int) async throws { try await http.post("spaces/\(space)/nodes/\(id)/library", ["title": .string(title)]) }
    func addPiece(_ piece: Int, at place: SpacePoint, in space: Int) async throws {
        try await http.post("spaces/\(space)/library/\(piece)", ["x": .int(place.x), "y": .int(place.y)])
    }
    func addAssets(_ files: [Upload], link: String? = nil, to card: Int, in space: Int) async throws {
        var form = FormBody()
        if let link { form.add("link", link) }
        for file in files { form.add("files[]", file: file.data, named: file.name, type: file.type) }
        _ = try await http.post("spaces/\(space)/nodes/\(card)/assets", form: form)
    }

    func addSpaceTask(_ wish: SpaceTaskWish, in space: Int) async throws {
        try await http.post("spaces/\(space)/tasks", wish.fields.merging(["phase": .string(wish.phase.rawValue)]) { $1 })
    }
    func changeSpaceTask(_ card: Int, _ wish: SpaceTaskWish, in space: Int) async throws { try await http.put("spaces/\(space)/tasks/\(card)", wish.fields) }

    func connect(_ from: Int, _ to: Int, in space: Int) async throws { try await http.post("spaces/\(space)/connections", ["source_id": .int(from), "target_id": .int(to)]) }
    func disconnect(_ line: Int, in space: Int) async throws { try await http.delete("spaces/\(space)/connections/\(line)") }

    /// Does a step again, or takes it back. The server refuses when somebody changed the same thing since.
    func play(_ step: SpaceStep, back: Bool, in space: Int) async throws {
        let request = step.request(back: back)
        try await http.put("spaces/\(space)/\(request.path)", request.body)
    }
}
