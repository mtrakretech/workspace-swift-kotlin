import Foundation

// Viola AI: talks, their files, what it remembers, and the keys for other programs.

public struct AssistantTalk: Decodable, Identifiable, Sendable, Equatable {
    public var id: String, title: String, workspaceClientId: String?
    var updatedAt: String?
    public var changed: Date? { updatedAt.flatMap(ErbilTime.moment) }
}

public struct AssistantFile: Codable, Identifiable, Sendable, Equatable {
    public var id: String, originalName: String, mimeType: String
    public var width: Int?, height: Int?, processing: Bool?, processingError: Bool?
    public init(id: String, originalName: String, mimeType: String) { (self.id, self.originalName, self.mimeType) = (id, originalName, mimeType) }
    public var isPicture: Bool { mimeType.hasPrefix("image/") }
    public var address: String { "/api/uploads/\(id)" }
    /// A file that could not be read is no use in a question. A picture is, because the picture itself is sent.
    public var isReady: Bool { processing != true && (processingError != true || isPicture) }
}

public struct AssistantMessage: Codable, Identifiable, Sendable, Equatable {
    public enum Role: String, Codable, Sendable {
        case user, assistant, system, tool; public init(from decoder: any Decoder) throws { self = Role(rawValue: try decoder.singleValueContainer().decode(String.self)) ?? .tool }
    }
    /// Given by the phone, so a line stays the same line when the server gives it a number.
    public var key: String
    public var number: String?, role: Role, content: String, files: [AssistantFile], seconds: Int?
    public var id: String { key }
    public init(_ role: Role, _ content: String, files: [AssistantFile] = [], number: String? = nil, key: String = UUID().uuidString) {
        (self.role, self.content, self.files, self.number, self.key) = (role, content, files, number, key)
    }
    enum Key: String, CodingKey { case id, role, content, attachments, seconds }
    public init(from decoder: any Decoder) throws {
        let raw = try decoder.container(keyedBy: Key.self)
        let id = try raw.decode(String.self, forKey: .id)
        (key, number, role) = (id, id, try raw.decode(Role.self, forKey: .role))
        content = try raw.decodeIfPresent(String.self, forKey: .content) ?? ""
        files = try raw.decodeIfPresent([AssistantFile].self, forKey: .attachments) ?? []
        seconds = try raw.decodeIfPresent(Int.self, forKey: .seconds)
    }
    public func encode(to encoder: any Encoder) throws {
        var raw = encoder.container(keyedBy: Key.self)
        try raw.encode(number ?? key, forKey: .id); try raw.encode(role, forKey: .role); try raw.encode(content, forKey: .content); try raw.encode(files, forKey: .attachments);
        try raw.encodeIfPresent(seconds, forKey: .seconds)
    }
    public var isShown: Bool { role == .user || (role == .assistant && !(content.isEmpty && files.isEmpty)) }
}

public struct AssistantHistory: Sendable, Equatable { public var talk: AssistantTalk, messages: [AssistantMessage], before: String? }
public struct AssistantAlternative: Decodable, Identifiable, Sendable, Equatable {
    public var id: String, label: String; var createdAt: String?; public var date: Date? { createdAt.flatMap(ErbilTime.moment) }
}
public struct AssistantPaper: Decodable, Identifiable, Sendable, Equatable {
    public var name: String, content: String?
    public var id: String { name }
    public var kind: String { (name as NSString).pathExtension.lowercased() }
    /// A PDF, Word or Excel file is made from its text. Everything else is that text.
    public var isMade: Bool { ["pdf", "docx", "xlsx"].contains(kind) }
    public init(name: String, content: String? = nil) { (self.name, self.content) = (name, content) }
}
public struct AssistantClient: Decodable, Identifiable, Sendable, Equatable {
    public var id: String, name: String, logo: String?, description: String?
    public init(id: String, name: String) { (self.id, self.name) = (id, name) }
}

/// What it is doing before its words come.
public enum AssistantActivity: String, Sendable {
    case thinking, picture, file, memory
    public var title: String {
        switch self {
        case .thinking: "Thinking";
        case .picture: "Making a picture";
        case .file: "Making a file";
        case .memory: "Looking in its notes"
        }
    }
}

public struct AssistantQuestion: Sendable, Equatable {
    public enum Making: String, Sendable { case picture, pdf }
    public var talk: String?, text: String, files: [String] = [], client: AssistantClient?, isWork = false, making: Making?, edited: String?
    public init(_ text: String, talk: String? = nil) { (self.text, self.talk) = (text, talk) }

    /// "Make a PDF of this" asks for a file, in the three languages of the team.
    public static func wantsPDF(_ text: String) -> Bool {
        let pattern =
            #"(?:\b(?:create|make|generate|export|download|render|save|give me|send me)\b[^.!?]{0,90}\bpdf\b|\bas (?:an? )?(?:a4 )?pdf\b|^(?:a4 )?pdf(?: file)?[.!]?$|(?:بە|بەشێوەی|بصيغة|ملف)\s*(?:A4\s+)?PDF\b)"#
        return text.range(of: pattern, options: [.regularExpression, .caseInsensitive]) != nil
    }
    var body: [String: JSON] {
        let making = making ?? (Self.wantsPDF(text) ? .pdf : nil)
        var body: [String: JSON] = [
            "message": .string(text), "workMode": .bool(isWork), "generateImage": .bool(making == .picture), "attachmentIds": .list(edited == nil ? files.map(JSON.string) : [])
        ]
        if let talk { body["conversationId"] = .string(talk) }
        if let edited { body["editMessageId"] = .string(edited) }
        if making == .pdf { body["generateFile"] = "pdf" }
        if let client { body["workspaceContext"] = .object(["id": .string(client.id), "name": .string(client.name), "description": client.description.map(JSON.string) ?? .null]) }
        return body
    }
}

/// An answer as it grows, from the pieces that the server sends.
public struct AssistantReply: Sendable, Equatable {
    public private(set) var text = "", files: [AssistantFile] = [], activity: AssistantActivity? = .thinking, talk: String?, question: String?, number: String?, seconds: Int?,
        isDone = false, problem: String?
    public init(making: AssistantQuestion.Making? = nil) { activity = making == .picture ? .picture : making == .pdf ? .file : .thinking }

    public mutating func take(_ line: Data) {
        guard let event = try? JSONDecoder().decode([String: JSON].self, from: line) else { return }
        switch event["type"].words {
        case "init":
            (talk, question) = (
                event["conversationId"].words.isEmpty ? talk : event["conversationId"].words, event["userMessageId"].words.isEmpty ? nil : event["userMessageId"].words
            )
        case "status": activity = event["kind"].words == "image" ? .picture : event["kind"].words == "file" ? .file : .thinking
        case "tool_start":
            let name = event["name"].words
            activity = name == "image_generate" ? .picture : name == "artifact_save" ? .file : name.hasPrefix("memory_") ? .memory : .thinking
        case "tool_end": activity = nil
        case "image":
            activity = nil
            let file = event["attachment"].fields
            if !file["id"].words.isEmpty { files.append(AssistantFile(id: file["id"].words, originalName: file["originalName"].words, mimeType: file["mimeType"].words)) }
        case "content": activity = nil; text += event["delta"].words
        case "error": activity = nil; problem = event["error"].words.isEmpty ? "Viola AI could not answer. Try again." : event["error"].words
        case "done":
            (activity, isDone, number) = (nil, true, event["messageId"].words.isEmpty ? nil : event["messageId"].words)
            seconds = event["durationMs"].decimal.map { max(1, Int(($0 / 1000).rounded())) }
        default: break
        }
    }
}

// MARK: What it remembers

public struct AssistantNote: Decodable, Identifiable, Sendable, Equatable {
    public var path: String, version: String, content: String?
    public var id: String { path }
    public init(path: String, version: String = "new", content: String = "") { (self.path, self.version, self.content) = (path, version, content) }
    public var name: String { String(path.split(separator: "/").last ?? "").replacingOccurrences(of: ".md", with: "").replacingOccurrences(of: "-", with: " ") }
    /// The head of the file is for the machine. A person reads and writes what comes after it.
    public static func split(_ content: String) -> (head: String, text: String) {
        guard let found = content.firstMatch(of: /^---\r?\n[\s\S]*?\r?\n---\r?\n\s*/) else { return ("", content) }
        return (String(content[found.range]), String(content[found.range.upperBound...]))
    }
    /// A name that somebody typed, as a path in the notes. Nil when it can't be one.
    public static func path(_ name: String, client: String?) -> String? {
        var name = name.trimmingCharacters(in: .whitespaces).replacingOccurrences(of: " ", with: "-")
        while name.hasPrefix("/") { name.removeFirst() }
        if !name.hasSuffix(".md") { name += ".md" }
        guard name.wholeMatch(of: /[A-Za-z0-9_.-]+/) != nil, name != ".md", !name.contains("..") else { return nil }
        return client.map { "/clients/\($0)/\(name)" } ?? "/\(name)"
    }
}
public struct AssistantRevision: Decodable, Identifiable, Sendable, Equatable {
    public var id: String, version: String; var createdAt: String?; public var date: Date? { createdAt.flatMap(ErbilTime.moment) }
}
public struct AssistantRules: Codable, Sendable, Equatable { public var behavior = "", custom = ""; public init() {} }
public struct AssistantPerson: Decodable, Identifiable, Sendable, Equatable { public var id: String, displayName: String, email: String }
public struct AssistantSummary: Decodable, Sendable, Equatable { public var summary: String, approval: String? }

public struct AssistantKey: Decodable, Identifiable, Sendable, Equatable {
    public var id: String, name: String, prefix: String, scopes: [String], value: String?
    var expiresAt: String?, revokedAt: String?
    public var ends: Date? { expiresAt.flatMap(ErbilTime.moment) }
    public var isOff: Bool { revokedAt != nil }
    public static let scopes: [(id: String, title: String)] = [
        ("chat:read", "Read chats"), ("chat:write", "Write in chats"), ("memory:read", "Read notes"), ("memory:write", "Change notes"), ("mcp:use", "Use the tools"),
        ("admin:read", "Read administration"), ("admin:write", "Change administration")
    ]
}

public extension Workspace {
    func assistantTalks() async throws -> [AssistantTalk] {
        struct Answer: Decodable, Sendable { var conversations: [AssistantTalk] }
        return try await http.read(.assistant, "conversations", as: Answer.self).conversations
    }
    func assistantHistory(_ id: String, before: String? = nil) async throws -> AssistantHistory {
        struct Answer: Decodable, Sendable { struct Talk: Decodable, Sendable { var messages: [AssistantMessage] }; var conversation: Talk; var before: String? }
        struct Head: Decodable, Sendable { var conversation: AssistantTalk }
        let data = try await http.call(.assistant, "GET", "conversations/\(id)", query: ["history": "recent", "before": before])
        guard let answer = try? JSONDecoder().decode(Answer.self, from: data), let head = try? JSONDecoder().decode(Head.self, from: data) else { throw WorkspaceError.unreadable }
        return AssistantHistory(talk: head.conversation, messages: answer.conversation.messages, before: answer.before)
    }
    func startTalk(_ title: String, client: String? = nil) async throws -> AssistantTalk {
        struct Answer: Decodable { var conversation: AssistantTalk }
        let data = try await http.send(.assistant, "POST", "conversations", ["title": .string(title)].merging(client.map { ["workspaceClientId": .string($0)] } ?? [:]) { $1 })
        return try JSONDecoder().decode(Answer.self, from: data).conversation
    }
    func renameTalk(_ id: String, _ title: String) async throws { try await http.send(.assistant, "PATCH", "conversations/\(id)", ["title": .string(title)]) }
    func deleteTalk(_ id: String) async throws { try await http.send(.assistant, "DELETE", "conversations/\(id)") }
    func ask(_ question: AssistantQuestion) async throws -> AsyncThrowingStream<Data, any Error> { try await http.listen(.assistant, "chat", question.body) }

    func alternatives(of talk: String) async throws -> [AssistantAlternative] {
        struct Answer: Decodable, Sendable { var alternatives: [AssistantAlternative] }
        return try await http.read(.assistant, "conversations/\(talk)/alternatives", as: Answer.self).alternatives
    }
    func useAlternative(_ id: String, in talk: String) async throws { try await http.send(.assistant, "POST", "conversations/\(talk)/alternatives", ["snapshotId": .string(id)]) }
    /// A new talk with everything up to this message.
    func forkTalk(_ talk: String, at message: String) async throws -> String {
        struct Answer: Decodable { var conversationId: String }
        return try JSONDecoder().decode(Answer.self, from: try await http.send(.assistant, "POST", "conversations/\(talk)/fork", ["messageId": .string(message), "edit": false]))
            .conversationId
    }

    func assistantPapers(_ talk: String) async throws -> [AssistantPaper] {
        struct Answer: Decodable, Sendable { var files: [AssistantPaper] }
        return try await http.read(.assistant, "conversations/\(talk)/artifacts", as: Answer.self).files
    }
    func assistantPaper(_ name: String, in talk: String) async throws -> AssistantPaper {
        struct Answer: Decodable, Sendable { var file: AssistantPaper }
        return try await http.read(.assistant, "conversations/\(talk)/artifacts", query: ["name": name], as: Answer.self).file
    }
    func savePaper(_ name: String, _ content: String, in talk: String) async throws {
        try await http.send(.assistant, "PUT", "conversations/\(talk)/artifacts", ["name": .string(name), "content": .string(content)])
    }
    nonisolated func paperAddress(_ name: String, in talk: String) -> URL {
        http.site.appending(path: "api/conversations/\(talk)/artifacts").appending(queryItems: [.init(name: "download", value: "1"), .init(name: "name", value: name)])
    }

    func attach(_ file: Upload, to talk: String) async throws -> AssistantFile {
        struct Answer: Decodable { var attachment: AssistantFile }
        var form = FormBody()
        form.add("conversationId", talk)
        form.add("file", file: file.data, named: file.name, type: file.type)
        return try JSONDecoder().decode(Answer.self, from: try await http.send(.assistant, "uploads", form: form)).attachment
    }
    func attachment(_ id: String) async throws -> AssistantFile {
        struct Answer: Decodable, Sendable { var attachment: AssistantFile }
        return try await http.read(.assistant, "uploads/\(id)", query: ["meta": "true"], as: Answer.self).attachment
    }
    func detach(_ id: String) async throws { try await http.send(.assistant, "DELETE", "uploads/\(id)") }

    func assistantClients() async throws -> [AssistantClient] {
        struct Answer: Decodable, Sendable { var clients: [AssistantClient] }
        let answer: Answer = try await http.get("workspace/clients", query: ["for": "ai"])
        return answer.clients
    }
    /// A short version of an answer for a client's notes. It is saved only after somebody has read it.
    func summary(of message: String, for client: String, isWork: Bool) async throws -> AssistantSummary {
        try JSONDecoder().decode(
            AssistantSummary.self,
            from: try await http.send(.assistant, "POST", "clients/workspace:\(client)/save-response", ["messageId": .string(message), "shareWork": .bool(isWork), "preview": true])
        )
    }
    func saveSummary(_ approval: String, of message: String, for client: String, isWork: Bool) async throws {
        try await http.send(
            .assistant, "POST", "clients/workspace:\(client)/save-response", ["messageId": .string(message), "shareWork": .bool(isWork), "approval": .string(approval)])
    }

    func assistantNotes() async throws -> [AssistantNote] {
        struct Answer: Decodable, Sendable { var files: [AssistantNote] }
        return try await http.read(.assistant, "memory", as: Answer.self).files
    }
    func assistantNote(_ path: String) async throws -> AssistantNote {
        struct Answer: Decodable, Sendable { var file: AssistantNote }
        return try await http.read(.assistant, "memory", query: ["path": path], as: Answer.self).file
    }
    func assistantRevisions(_ path: String) async throws -> [AssistantRevision] {
        struct Answer: Decodable, Sendable { var revisions: [AssistantRevision] }
        return try await http.read(.assistant, "memory", query: ["path": path, "revisions": "true"], as: Answer.self).revisions
    }
    func saveNote(_ note: AssistantNote, _ content: String) async throws {
        try await http.send(.assistant, "POST", "memory", ["path": .string(note.path), "content": .string(content), "if_version": .string(note.version)])
    }
    func restoreNote(_ path: String, _ revision: String) async throws {
        try await http.send(.assistant, "POST", "memory", ["action": "restore_revision", "path": .string(path), "revisionId": .string(revision)])
    }
    func deleteNote(_ note: AssistantNote) async throws { try await http.send(.assistant, "DELETE", "memory", query: ["path": note.path, "if_version": note.version]) }

    func assistantRules(of person: String? = nil) async throws -> (rules: AssistantRules, people: [AssistantPerson], me: String) {
        struct Answer: Decodable, Sendable { var instructions: AssistantRules; var users: [AssistantPerson]; var userId: String }
        let answer = try await http.read(.assistant, "user-instructions", query: ["userId": person], as: Answer.self)
        return (answer.instructions, answer.users, answer.userId)
    }
    func saveAssistantRules(_ rules: AssistantRules, of person: String?) async throws {
        try await http.send(
            .assistant, "PUT", "user-instructions",
            ["behavior": .string(rules.behavior), "custom": .string(rules.custom)].merging(person.map { ["userId": .string($0)] } ?? [:]) { $1 })
    }

    func assistantKeys() async throws -> [AssistantKey] {
        struct Answer: Decodable, Sendable { var keys: [AssistantKey] }
        return try await http.read(.assistant, "api-keys", as: Answer.self).keys
    }
    func makeAssistantKey(_ name: String, _ scopes: [String], isForever: Bool) async throws -> AssistantKey {
        struct Answer: Decodable { var key: AssistantKey }
        return try JSONDecoder().decode(
            Answer.self,
            from: try await http.send(.assistant, "POST", "api-keys", ["name": .string(name), "scopes": .list(scopes.map(JSON.string)), "neverExpires": .bool(isForever)])
        ).key
    }
    func endAssistantKey(_ id: String) async throws { try await http.send(.assistant, "DELETE", "api-keys", query: ["id": id]) }
}
