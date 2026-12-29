import Foundation

/// A presentation for a client in the list.
public struct Presentation: Decodable, Identifiable, Sendable, Equatable {
    var raw: [String: JSON]
    public init(from decoder: any Decoder) throws { raw = try [String: JSON](from: decoder) }
    public var id: String { raw["id"].words }
    public var title: String { raw["title"].words }
    public var client: String { raw["client"].words }
    /// Notes for the studio. Clients never see them.
    public var notes: String { raw["description"].words }
    public var soundId: String? { raw["soundtrack_id"].words.isEmpty ? nil : raw["soundtrack_id"].words }
    public var files: Int { raw["asset_count"].number ?? 0 }
    public var openLinks: Int { raw["active_links"].number ?? 0 }
    public var views: Int { raw["views"].number ?? 0 }
}

public struct PresentationFile: Decodable, Identifiable, Sendable, Equatable {
    public enum Kind: String, Sendable { case pdf, image, audio }
    var raw: [String: JSON]
    public init(from decoder: any Decoder) throws { raw = try [String: JSON](from: decoder) }
    public var id: String { raw["id"].words }
    public var name: String { raw["name"].words }
    public var type: String { raw["mime"].words }
    public var kind: Kind { Kind(rawValue: raw["kind"].words) ?? .image }
    public var size: Int { raw["size"].number ?? 0 }
    /// The PDF that this picture is a page of.
    public var pageOf: String? { raw["preview_for"].words.isEmpty ? nil : raw["preview_for"].words }
}

/// A link that a client opens.
public struct PresentationLink: Decodable, Identifiable, Sendable, Equatable {
    var raw: [String: JSON]
    public init(from decoder: any Decoder) throws { raw = try [String: JSON](from: decoder) }
    public var id: String { raw["id"].words }
    public var presentationId: String { raw["presentation_id"].words }
    public var presentation: String { raw["presentation_title"].words }
    public var label: String { raw["label"].words }
    public var slug: String { raw["slug"].words }
    public var url: URL? { URL(string: raw["url"].words) }
    public var views: Int { raw["views"].number ?? 0 }
    public var ends: Date? { raw["expires_at"].number.map { Date(timeIntervalSince1970: Double($0)) } }
    public var isPublic: Bool { raw["is_public"].number == 1 }
    public var canDownload: Bool { raw["allow_download"].number == 1 }
    public enum State: Sendable { case active, ended, revoked }
    public func state(_ now: Date) -> State { raw["revoked"].number == 1 ? .revoked : ends.map { $0 <= now } == true ? .ended : .active }

    /// Letters that a link's name can have, made from a title.
    public static func name(_ title: String) -> String {
        let plain = title.lowercased().map { $0.isASCII && ($0.isLetter || $0.isNumber) ? $0 : "-" }
        let words = String(plain).split(separator: "-").joined(separator: "-")
        return words.isEmpty ? "presentation" : String(words.prefix(70)).trimmingCharacters(in: CharacterSet(charactersIn: "-"))
    }
}

public struct PresentationPage: Decodable, Sendable, Equatable {
    public var presentation: Presentation
    public var assets: [PresentationFile]
    public var links: [PresentationLink]
    /// Everything that a client looks at, in its order.
    public var pages: [PresentationFile] { assets.filter { $0.kind != .audio } }
    public var sounds: [PresentationFile] { assets.filter { $0.kind == .audio } }
    /// What the client's screen shows: a PDF with pictures of its pages shows those.
    public var shown: [PresentationFile] {
        let pdfs = Set(assets.filter { $0.kind == .pdf }.map(\.id)),
            pictures = Dictionary(grouping: assets.filter { $0.kind == .image && pdfs.contains($0.pageOf ?? "") }) { $0.pageOf ?? "" }
        return pages.filter { !pdfs.contains($0.pageOf ?? "") }.flatMap { file in file.kind == .pdf ? pictures[file.id] ?? [file] : [file] }
    }
}

/// What a link can do.
public struct LinkWish: Sendable, Equatable {
    public var label = "", slug = "", isPublic = false, canDownload = false, ends: Date?
    public init(label: String = "", slug: String = "", isPublic: Bool = false, canDownload: Bool = false, ends: Date? = nil) {
        (self.label, self.slug, self.isPublic, self.canDownload, self.ends) = (label, slug, isPublic, canDownload, ends)
    }
    public init(_ link: PresentationLink) { self.init(label: link.label, slug: link.slug, isPublic: link.isPublic, canDownload: link.canDownload, ends: link.ends) }
    public var problem: String? {
        if label.trimmingCharacters(in: .whitespaces).isEmpty { return "Give the link a name for the studio." }
        if slug.wholeMatch(of: /[a-z0-9]+(?:-[a-z0-9]+)*/) == nil { return "Use small English letters, numbers and hyphens for the address." }
        if let ends, ends <= .now { return "Choose a day and time that is still to come." }
        return nil
    }
}

public enum BrandingLimits {
    public static func most(_ type: String) -> Int { type == "application/pdf" ? 150 << 20 : type.hasPrefix("audio/") ? 20 << 20 : 25 << 20 }
}

public extension Workspace {
    func presentations() async throws -> [Presentation] {
        struct Answer: Decodable, Sendable { var presentations: [Presentation] }
        let answer: Answer = try await http.read(.branding, "api.php", query: ["action": "list"])
        return answer.presentations
    }

    func presentation(_ id: String) async throws -> PresentationPage { try await http.read(.branding, "api.php", query: ["action": "detail", "id": id]) }

    func presentationLinks() async throws -> [PresentationLink] {
        struct Answer: Decodable, Sendable { var links: [PresentationLink] }
        let answer: Answer = try await http.read(.branding, "api.php", query: ["action": "links"])
        return answer.links
    }

    @discardableResult
    private func branding(_ action: String, _ body: [String: JSON]) async throws -> Data { try await http.sendBranding(action, try JSONEncoder().encode(body)) }

    func addPresentation(title: String, client: String, notes: String) async throws -> String {
        struct Answer: Decodable { var id: String }
        return try JSONDecoder().decode(Answer.self, from: await branding("create", ["title": .string(title), "client": .string(client), "description": .string(notes)])).id
    }
    func savePresentation(_ id: String, title: String, client: String, notes: String) async throws {
        try await branding("update", ["id": .string(id), "title": .string(title), "client": .string(client), "description": .string(notes)])
    }
    /// Puts it away and closes all of its links.
    func archivePresentation(_ id: String) async throws { try await branding("archive", ["id": .string(id)]) }

    func addPresentationFile(_ id: String, _ data: Data, named name: String, type: String) async throws {
        var form = FormBody()
        form.add("id", id)
        form.add("file", file: data, named: name, type: type)
        _ = try await http.sendBranding("upload", form.data, type: "multipart/form-data; boundary=\(form.boundary)")
    }
    func orderPresentation(_ id: String, _ files: [String]) async throws { try await branding("reorder", ["id": .string(id), "assets": .list(files.map(JSON.string))]) }
    func removePresentationFile(_ id: String, _ file: String) async throws { try await branding("remove_asset", ["id": .string(id), "asset_id": .string(file)]) }
    func choosePresentationSound(_ id: String, _ file: String?) async throws { try await branding("soundtrack", ["id": .string(id), "asset_id": .string(file ?? "")]) }

    /// Makes a link, or changes the one with this id. Gives its address back.
    func savePresentationLink(_ id: String, _ wish: LinkWish, changing link: String?) async throws -> URL? {
        struct Answer: Decodable { var url: String }
        var body: [String: JSON] = [
            "id": .string(id), "label": .string(wish.label), "slug": .string(wish.slug), "is_public": .bool(wish.isPublic), "allow_download": .bool(wish.canDownload),
            "expires_at": .string(wish.ends.map { $0.ISO8601Format() } ?? "")
        ]
        if let link { body["link_id"] = .string(link) }
        return URL(string: try JSONDecoder().decode(Answer.self, from: await branding(link == nil ? "create_link" : "update_link", body)).url)
    }
    func revokePresentationLink(_ id: String, _ link: String) async throws { try await branding("revoke_link", ["id": .string(id), "link_id": .string(link)]) }

    /// Where a file is. `width` is for a smaller picture, which only some files have.
    nonisolated func presentationFile(_ file: PresentationFile) -> URL {
        http.site.appending(path: "branding-presentation/media.php").appending(queryItems: [URLQueryItem(name: "id", value: file.id)])
    }
}
