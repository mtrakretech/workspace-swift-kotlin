import Foundation

/// One saved picture or link on the inspiration board. Fields the app does not know stay as they were.
public struct Idea: Sendable, Identifiable, Equatable {
    var raw: [String: JSON]
    init?(_ value: JSON) {
        guard case .object(let raw) = value, case .string? = raw["id"] else { return nil }
        self.raw = raw
    }
    init(link: String, picture: String?, note: String, in category: IdeaCategory, now: Date = .now) {
        let time = JSON.string(now.formatted(Date.ISO8601FormatStyle(includingFractionalSeconds: true)))
        raw = [
            "id": .string("insp_" + UUID().uuidString.lowercased()), "title": .string("Web Resource"), "category": .string(category.name), "clientId": .string(category.id),
            "industryType": .string(category.id),
            "note": .string(note), "sourceUrl": .string(link), "images": .list(picture.map { [.string($0)] } ?? []), "isPinned": .bool(false), "linkPreview": .bool(true),
            "viewerLiked": .bool(false), "likeCount": .int(0),
            "createdAt": time, "updatedAt": time
        ]
    }

    private func text(_ field: String) -> String { if case .string(let text)? = raw[field] { text.trimmingCharacters(in: .whitespacesAndNewlines) } else { "" } }
    public var id: String { text("id") }
    public var title: String { text("title") }
    public var categoryId: String { text("clientId") }
    public var created: Date { ErbilTime.moment(text("createdAt").isEmpty ? text("updatedAt") : text("createdAt")) ?? .distantPast }
    public var picture: String? {
        if case .list(let all)? = raw["images"], case .string(let first)? = all.first, !first.isEmpty { return first }
        let one = text("imageUrl")
        return one.isEmpty ? nil : one
    }
    /// The board's own pictures have a small copy.
    public var thumbnail: String? { picture.map { $0.hasPrefix("/clients-calendar/workspace/inspiration/images/") ? $0 + ($0.contains("?") ? "&" : "?") + "thumbnail=1" : $0 } }

    private static func isLink(_ text: String) -> Bool { ["http://", "https://", "www."].contains { text.lowercased().hasPrefix($0) } }
    /// Older ideas have their link in the note, so a note that is only a link counts as the link.
    public var link: URL? {
        URL(string: linkText.lowercased().hasPrefix("www.") ? "https://" + linkText : linkText).flatMap {
            ["https", "http"].contains($0.scheme?.lowercased()) && $0.host() != nil ? $0 : nil
        }
    }
    public var linkText: String { text("sourceUrl").isEmpty && Self.isLink(text("note")) ? text("note") : text("sourceUrl") }
    public var note: String { text("note") == linkText ? "" : text("note") }
    public var platform: Platform? { link?.host().flatMap(Platform.init(host:)) }
    /// A post saved from Instagram, TikTok and so on opens there. An uploaded picture opens large.
    public var opensSource: Bool {
        guard platform != nil else { return false }
        if case .bool(true)? = raw["linkPreview"] { return true }
        return picture?.hasPrefix("/clients-calendar/workspace/inspiration/images/") != true
    }

    private func author(_ field: String) -> String? {
        guard case .object(let one)? = raw["author"], case .string(let text)? = one[field], !text.isEmpty else { return nil }
        return text
    }
    public var authorName: String { author("name") ?? "Unknown" }
    public var authorPhoto: String? { author("avatar") }

    mutating func write(note: String, link: String) {
        raw["note"] = .string(note.trimmingCharacters(in: .whitespacesAndNewlines))
        let link = link.trimmingCharacters(in: .whitespacesAndNewlines)
        raw["sourceUrl"] = link.isEmpty ? .null : .string(link)
        raw["updatedAt"] = .string(Date.now.formatted(Date.ISO8601FormatStyle(includingFractionalSeconds: true)))
    }

    public enum Platform: String, Sendable, CaseIterable {
        case instagram = "Instagram", facebook = "Facebook", tiktok = "TikTok", pinterest = "Pinterest", x = "X"
        init?(host: String) {
            let sites: [Platform: [String]] = [
                .instagram: ["instagram.com"], .facebook: ["facebook.com", "fb.watch", "fb.com"], .tiktok: ["tiktok.com"], .pinterest: ["pinterest.com", "pin.it"],
                .x: ["x.com", "twitter.com"]
            ]
            let host = host.lowercased()
            guard let found = sites.first(where: { $0.value.contains { host == $0 || host.hasSuffix("." + $0) } })?.key else { return nil }
            self = found
        }
    }
}

public struct IdeaCategory: Decodable, Sendable, Identifiable, Equatable, Hashable {
    public var id: String
    public var name: String
    public init(name: String) { (id, self.name) = ("custom-" + UUID().uuidString.lowercased(), name) }
}

public struct InspirationBoard: Decodable, Sendable {
    public private(set) var ideas: [Idea] = []
    public private(set) var categories: [IdeaCategory] = []
    var revision = 0
    private enum CodingKeys: String, CodingKey { case items, categories, revision }

    public init(from decoder: any Decoder) throws {
        let box = try decoder.container(keyedBy: CodingKeys.self)
        ideas = try (box.decodeIfPresent([JSON].self, forKey: .items) ?? []).compactMap(Idea.init)
        categories = try box.decodeIfPresent([IdeaCategory].self, forKey: .categories) ?? []
        revision = try box.decodeIfPresent(Int.self, forKey: .revision) ?? 0
    }
    init() {}

    /// Newest first.
    public func ideas(in category: IdeaCategory) -> [Idea] { ideas.filter { $0.categoryId == category.id }.sorted { $0.created > $1.created } }

    // MARK: Changes

    public mutating func add(_ category: IdeaCategory) { categories.append(category) }
    mutating func add(_ idea: Idea) { ideas.insert(idea, at: 0) }
    public mutating func rename(_ category: IdeaCategory, to name: String) {
        for place in categories.indices where categories[place].id == category.id { categories[place].name = name }
        for place in ideas.indices where ideas[place].categoryId == category.id { ideas[place].raw["category"] = .string(name) }
    }
    public mutating func delete(_ category: IdeaCategory) {
        categories.removeAll { $0.id == category.id }
        ideas.removeAll { $0.categoryId == category.id }
    }
    public mutating func delete(_ idea: Idea) { ideas.removeAll { $0.id == idea.id } }
    public mutating func write(_ idea: Idea, note: String, link: String) {
        for place in ideas.indices where ideas[place].id == idea.id { ideas[place].write(note: note, link: link) }
    }

    /// The server puts the authors back itself.
    var body: [String: JSON] {
        [
            "items": .list(ideas.map { idea in .object(idea.raw.filter { $0.key != "author" }) }),
            "categories": .list(categories.map { .object(["id": .string($0.id), "name": .string($0.name)]) }), "revision": .int(revision)
        ]
    }
}

public extension Access {
    /// The board of the whole team. Everybody else who may use Inspiration has a board of their own.
    var sharesInspiration: Bool { isAdmin || isStaff }
}

public extension Workspace {
    private struct BoardAnswer: Decodable, Sendable { var board: InspirationBoard? }

    func inspiration(team: Bool) async throws -> InspirationBoard {
        try await http.get("workspace/inspiration", query: ["team": team ? "1" : nil], as: BoardAnswer.self).board ?? InspirationBoard()
    }

    /// The board is saved as a whole. When a colleague was first, the change is made again on their newer board.
    func changeInspiration(team: Bool, _ change: @Sendable (inout InspirationBoard) -> Void) async throws -> InspirationBoard {
        for _ in 0 ..< 3 {
            var board = try await inspiration(team: team)
            change(&board)
            do {
                _ = try await http.post("workspace/inspiration", board.body.merging(["team": .bool(team)]) { $1 })
                return try await inspiration(team: team)
            } catch WorkspaceError.server(409, _) {}
        }
        throw WorkspaceError.server(409, "The board is changing right now. Try again.")
    }

    /// One picture as a new idea, without sending the board.
    func addIdea(_ picture: Upload, note: String, link: String, to category: IdeaCategory, team: Bool) async throws {
        var form = FormBody()
        if team { form.add("team", "1") }
        form.add("category_id", category.id)
        if !note.isEmpty { form.add("note", note) }
        if !link.isEmpty { form.add("source_url", link) }
        form.add("image", file: picture.data, named: picture.name, type: picture.type)
        try await http.post("workspace/inspiration/items", form: form)
    }

    /// A link on its own. The server looks for the post's cover; many sites do not give one.
    func addIdea(link: String, note: String, to category: IdeaCategory, team: Bool) async throws -> InspirationBoard {
        struct Cover: Decodable { var image: String? }
        let answer = try? await http.post("workspace/inspiration/preview", ["url": .string(link), "team": .bool(team)])
        let idea = Idea(link: link, picture: answer.flatMap { try? JSONDecoder().decode(Cover.self, from: $0) }?.image, note: note, in: category)
        return try await changeInspiration(team: team) { $0.add(idea) }
    }
}
