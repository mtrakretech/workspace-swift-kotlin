import Foundation

/// The seven folders that every client has.
public enum ClientSection: String, CaseIterable, Sendable, Identifiable {
    case brief = "Brief", logos = "Logos", fonts = "Fonts", brandAssets = "Brand Assets", videoOutro = "Video Outro", notes = "Notes", links = "Links"
    public var id: String { rawValue }
    /// Written here, instead of files.
    public var holdsEntries: Bool { self == .notes || self == .links }
}

/// What the server can show inside a page. Everything else is only downloaded.
public enum MediaKind: Sendable {
    case image, video, audio, pdf

    public init?(_ fileName: String) {
        switch fileName.ending.lowercased() {
        case "jpg", "jpeg", "png", "gif", "webp", "avif", "svg": self = .image
        case "mp4", "m4v", "mov", "webm", "ogv": self = .video
        case "mp3", "m4a", "aac", "wav", "ogg", "oga", "flac": self = .audio
        case "pdf": self = .pdf
        default: return nil
        }
    }
}

private extension String {
    var ending: String { lastIndex(of: ".").map { String(self[index(after: $0)...]) } ?? "" }
}

public struct ClientAsset: Decodable, Sendable, Identifiable, Hashable {
    public var id: Int
    @Fallback<Blank> public var category: String
    @Fallback<Blank> public var name: String
    /// Its place inside a folder that was uploaded whole, such as `Logos/print/black.pdf`.
    public var relativePath: String?
    @Fallback<LooseNo> private var entry: LooseBool
    /// The text of a note, or the address of a link.
    public var content: String?
    enum CodingKeys: String, CodingKey { case id, category, name, relativePath = "relative_path", entry = "is_entry", content }

    public static func == (left: Self, right: Self) -> Bool { left.id == right.id && left.name == right.name && left.content == right.content }
    public func hash(into hasher: inout Hasher) { hasher.combine(id) }

    public var isEntry: Bool { entry.isTrue }
    public var section: ClientSection? { ClientSection(rawValue: category) }
    public var shownName: String { relativePath.flatMap { $0.isEmpty ? nil : $0 } ?? name }
    public var kind: MediaKind? { isEntry ? nil : MediaKind(name) }
    public var ending: String { name.ending.isEmpty ? "FILE" : String(name.ending.uppercased().prefix(5)) }

    /// Finds part of a name, and also an ending written as `.png`.
    public func fits(_ search: String) -> Bool {
        var wanted = search.trimmingCharacters(in: .whitespacesAndNewlines)
        if wanted.hasPrefix(".") { wanted.removeFirst() }
        return wanted.isEmpty || "\(name) \(relativePath ?? "")".localizedCaseInsensitiveContains(wanted)
    }
}

public struct Client: Decodable, Sendable, Identifiable {
    public var id: Int
    @Fallback<Blank> public var name: String
    public var description: String?
    @Fallback<LooseYes> private var active: LooseBool
    @Fallback<Zero> public var monthlyReels: Int
    @Fallback<Zero> public var monthlyPosts: Int
    @Fallback<Zero> public var monthlyStories: Int
    public var logoUrl: String?
    public var logoPath: String?
    public var primaryColor: String?
    public var accentColor: String?
    public var reelColor: String?
    public var textColor: String?
    enum CodingKeys: String, CodingKey {
        case id, name, description, active = "is_active", monthlyReels = "monthly_reels", monthlyPosts = "monthly_posts", monthlyStories = "monthly_stories"
        case logoUrl = "main_logo_url", logoPath = "main_logo_path"
        case primaryColor = "print_primary_color", accentColor = "print_accent_color", reelColor = "print_reel_color", textColor = "print_text_color"
    }
    public var isActive: Bool { active.isTrue }
}

/// `GET /clients`: a folder for each client.
public struct ClientsPage: Decodable, Sendable {
    @Fallback<Empty<Client>> public var clients: [Client]
    @PhpMap public var folderAssets: [String: [ClientAsset]]
    @Fallback<No> public var canDownload: Bool
    enum CodingKeys: String, CodingKey { case clients, folderAssets, canDownload = "canDownloadFolderAssets" }

    /// The folders of a client that hold something.
    public func filled(_ client: Client) -> [ClientSection] {
        let assets = folderAssets["\(client.id)"] ?? []
        return ClientSection.allCases.filter { section in
            assets.contains { $0.section == section } || (section == .brief && !(client.description ?? "").isEmpty) || (section == .logos && canDownload && client.logoUrl != nil)
        }
    }
}

/// `GET /clients/{client}`: everything in one client's folders.
public struct ClientPage: Decodable, Sendable {
    public var client: Client
    @Fallback<Empty<ClientAsset>> public var assets: [ClientAsset]
    @Fallback<No> public var canDownload: Bool
    enum CodingKeys: String, CodingKey { case client, assets, canDownload = "canDownloadAssets" }
    public func inside(_ section: ClientSection) -> [ClientAsset] { assets.filter { $0.section == section } }
}

/// A client as an administrator writes it.
public struct ClientDraft: Sendable {
    public var id: Int?
    public var name = ""
    public var description = ""
    public var isActive = true
    public var reels = 0
    public var designs = 0
    public var stories = 0
    public var primaryColor = "#0F3F35"
    public var accentColor = "#FFD22E"
    public var reelColor = "#FF3366"
    public var textColor = "#FFFFFF"
    public var logo: Upload?

    public init() {}
    public init(_ client: Client) {
        (id, name, description, isActive) = (client.id, client.name, client.description ?? "", client.isActive)
        (reels, designs, stories) = (client.monthlyReels, client.monthlyPosts, client.monthlyStories)
        (primaryColor, accentColor) = (client.primaryColor ?? primaryColor, client.accentColor ?? accentColor)
        (reelColor, textColor) = (client.reelColor ?? reelColor, client.textColor ?? textColor)
    }

    /// What still stands in the way of saving, or nil.
    public var problem: String? {
        if name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return "Write the client's name." }
        if [reels, designs, stories].contains(where: { !(0 ... 10_000).contains($0) }) { return "A number is too large." }
        if [primaryColor, accentColor, reelColor, textColor].contains(where: { $0.wholeMatch(of: /#[0-9A-Fa-f]{6}/) == nil }) { return "A color is written like #0F3F35." }
        if (logo?.data.count ?? 0) > 2 << 20 { return "The logo can be 2 MB at most." }
        return nil
    }

    var form: FormBody {
        var form = FormBody()
        // PHP reads files only from a POST, so a change to a client says what it is in a field.
        if id != nil { form.add("_method", "PUT") }
        for (field, value) in [
            ("name", name.trimmingCharacters(in: .whitespacesAndNewlines)), ("description", description.trimmingCharacters(in: .whitespacesAndNewlines)),
            ("is_active", isActive ? "1" : "0"),
            ("monthly_reels", "\(reels)"), ("monthly_posts", "\(designs)"), ("monthly_stories", "\(stories)"),
            ("print_primary_color", primaryColor), ("print_accent_color", accentColor), ("print_reel_color", reelColor), ("print_text_color", textColor)
        ] { form.add(field, value) }
        if let logo { form.add("main_logo", file: logo.data, named: logo.name, type: logo.type) }
        return form
    }
}

/// A file on its way to a client's folder. It is read in pieces, so a film never has to fit in the memory.
public struct AssetFile: Sendable, Identifiable {
    public let id = UUID()
    public var name: String
    public var relativePath: String?
    public var size: Int
    var read: @Sendable (_ from: Int, _ count: Int) throws -> Data

    public init(_ upload: Upload) {
        (name, size) = (upload.name, upload.data.count)
        read = { [data = upload.data] from, count in data.dropFirst(from).prefix(count) }
    }

    /// Nil when it cannot be opened.
    public init?(_ url: URL, relativePath: String? = nil) {
        guard let size = try? url.resourceValues(forKeys: [.fileSizeKey]).fileSize else { return nil }
        (name, self.relativePath, self.size) = (url.lastPathComponent, relativePath, size)
        read = { from, count in
            let file = try FileHandle(forReadingFrom: url)
            defer { try? file.close() }
            try file.seek(toOffset: UInt64(from))
            return try file.read(upToCount: count) ?? Data()
        }
    }
}

public extension Access {
    var canUploadAssets: Bool { isAdmin || can("workspace-assets-upload") }
}

public extension Workspace {
    func clients() async throws -> ClientsPage { try await http.page("clients", keep: "clients") }
    var keptClients: ClientsPage? { http.keptPage("clients") }

    /// Reading a client's page also takes its red number off.
    func client(_ id: Int) async throws -> ClientPage { try await http.page("clients/\(id)") }

    nonisolated func assetFile(_ asset: ClientAsset, of client: Int) -> String { "/clients-calendar/clients/\(client)/assets/\(asset.id)" }
    /// For looking at it inside the app. A small picture is made by the server; a film becomes one that every phone can play.
    nonisolated func assetMedia(_ asset: ClientAsset, of client: Int, small: Bool = false) -> String { assetFile(asset, of: client) + "/media" + (small ? "?preview=1" : "") }
    nonisolated func originalLogo(of client: Int) -> String { "/clients-calendar/clients/\(client)/assets/original-logo" }

    private struct Receipt: Decodable, Sendable {
        struct Saved: Decodable, Sendable { var id: Int }
        var received: Int
        var asset: Saved?
    }

    /// Sends a file in parts of one megabyte. The server knows each part by its place, so a part whose answer got lost is
    /// sent again without harm, and a weak connection does not cost the whole file.
    @discardableResult
    func upload(_ file: AssetFile, to client: Int, section: ClientSection, onProgress: @Sendable (Double) -> Void = { _ in }) async throws -> Int {
        guard file.size > 0 else { throw WorkspaceError.invalid("This file is empty.", fields: [:]) }
        let transfer = UUID().uuidString.lowercased()
        var sent = 0
        var saved: Int?
        while sent < file.size {
            try Task.checkCancellation()
            let part = (try? file.read(sent, min(1 << 20, file.size - sent))) ?? Data()
            guard !part.isEmpty else { throw WorkspaceError.invalid("This file changed while it was sent.", fields: [:]) }
            var form = FormBody()
            for (field, value) in [("transfer", transfer), ("category", section.rawValue), ("name", String(file.name.prefix(255))), ("size", "\(file.size)"), ("offset", "\(sent)")]
            { form.add(field, value) }
            if let path = file.relativePath { form.add("relative_path", path) }
            form.add("file", file: part, named: "part.bin", type: "application/octet-stream")
            let ready = form
            let answer = try await again { try await http.post("clients/\(client)/assets", form: ready) }
            sent += part.count
            guard let receipt = try? JSONDecoder().decode(Receipt.self, from: answer), receipt.received == sent else { throw WorkspaceError.unreadable }
            saved = receipt.asset?.id
            onProgress(Double(sent) / Double(file.size))
        }
        guard let saved else { throw WorkspaceError.unreadable }
        return saved
    }

    /// Three tries for something that may be sent twice.
    private func again<Value: Sendable>(_ work: () async throws -> Value) async throws -> Value {
        for wait in [500, 1500] {
            do { return try await work() } catch let problem as WorkspaceError {
                switch problem {
                case .offline, .browserCheck, .tooMany: break
                case .server(let status, _) where [408, 500, 502, 503, 504].contains(status): break
                default: throw problem
                }
                try await Task.sleep(for: .milliseconds(wait))
                // Only a read gets past the host's check, so one goes ahead of the next try.
                if problem == .browserCheck { _ = try? await liveMarks() }
            }
        }
        return try await work()
    }

    /// A note with a title, or a link whose title is optional.
    func addEntry(_ name: String, content: String, to client: Int, section: ClientSection) async throws {
        func tidy(_ text: String) -> JSON { .string(text.trimmingCharacters(in: .whitespacesAndNewlines)) }
        try await http.post("clients/\(client)/assets/entries", ["category": .string(section.rawValue), "name": tidy(name), "content": tidy(content)])
    }

    func delete(_ asset: ClientAsset, of client: Int) async throws { try await http.delete("clients/\(client)/assets/\(asset.id)") }

    func save(_ client: ClientDraft) async throws { try await http.post(client.id.map { "clients/\($0)" } ?? "clients", form: client.form) }

    /// The server answers a refusal the same way as a success here, so the list says which one it was.
    @discardableResult
    func delete(_ client: Client) async throws -> ClientsPage {
        try await http.delete("clients/\(client.id)")
        let page = try await clients()
        if page.clients.contains(where: { $0.id == client.id }) { throw WorkspaceError.notAllowed("This client still has sign-in accounts. Take those away first.") }
        return page
    }
}
