import Foundation

// Viola AI's administration: people, models, their use, the provider, the plugin and everybody's notes.

public struct AssistantAccount: Decodable, Identifiable, Sendable, Equatable {
    public enum Status: String, Decodable, CaseIterable, Identifiable, Sendable {
        case pending = "PENDING", approved = "APPROVED", suspended = "SUSPENDED"; public var id: String { rawValue };
        public var title: String {
            switch self {
            case .pending: "Waiting";
            case .approved: "Can use it";
            case .suspended: "Stopped"
            }
        }
    }
    struct Count: Decodable, Sendable, Equatable { var conversations: Int?, memoryFiles: Int? }
    public var id: String, email: String, displayName: String, role: String, status: Status
    var _count: Count?
    public var isAdmin: Bool { role == "SUPER_ADMIN" }
    public var talks: Int { _count?.conversations ?? 0 }
    public var notes: Int { _count?.memoryFiles ?? 0 }
}

public struct AssistantBrain: Decodable, Identifiable, Sendable, Equatable {
    public var id: String, name: String?, contextSize: Int?, isActive: Bool, used: Int?
    public var title: String { name.flatMap { $0.isEmpty ? nil : $0 } ?? id }
    public var maker: String { id.contains("/") ? String(id.prefix { $0 != "/" }) : "Other" }
}

/// Which model answers whom: a person's own first, then their role's, then everybody's.
public struct AssistantChoices: Sendable, Equatable {
    public struct Part: Sendable, Equatable { public var everyone = "", roles: [String: String] = [:], people: [String: String] = [:] }
    public var chat = Part(), work = Part(), backup = ""
    public init() {}
    init(_ raw: [String: JSON]) {
        func part(_ raw: [String: JSON]) -> Part {
            Part(everyone: raw["global"].words, roles: raw["roles"].fields.mapValues { Optional($0).words }, people: raw["users"].fields.mapValues { Optional($0).words })
        }
        (chat, work, backup) = (part(raw), part(raw["work"].fields), raw["backup"].words)
    }
    public var used: Set<String> { Set([chat.everyone, work.everyone, backup] + [chat, work].flatMap { Array($0.roles.values) + Array($0.people.values) }).subtracting([""]) }
    var json: JSON {
        func words(_ all: [String: String]) -> JSON { .object(all.filter { !$0.value.isEmpty }.mapValues(JSON.string)) }
        var inWork: [String: JSON] = ["roles": words(work.roles), "users": words(work.people)]
        if !work.everyone.isEmpty { inWork["global"] = .string(work.everyone) }
        var all: [String: JSON] = ["global": .string(chat.everyone), "roles": words(chat.roles), "users": words(chat.people), "work": .object(inWork)]
        if !backup.isEmpty { all["backup"] = .string(backup) }
        return .object(all)
    }
}

public struct AssistantProvider: Sendable, Equatable {
    public var address: String, hint: String, choices: AssistantChoices, mostMegabytes: Int
    init(_ raw: [String: JSON]) {
        (address, hint, choices, mostMegabytes) = (
            raw["ninerouterBaseUrl"].words, raw["maskedKey"].words, AssistantChoices(raw["modelDefaults"].fields), raw["maxUploadMb"].number ?? 40
        )
    }
}

public struct AssistantDirectory: Decodable, Sendable {
    public struct Role: Decodable, Identifiable, Sendable, Equatable { public var slug: String, name: String; public var id: String { slug } }
    public struct Person: Decodable, Sendable, Equatable { public var email: String, name: String; var avatar_url: String?; public var photo: String? { avatar_url } }
    public var roles: [Role], users: [Person]
    static let order = ["super-admin", "manager", "content-writer", "designer", "production-team", "viola-staff", "employee", "client"]
    /// Somebody with several roles gets the first of these.
    public var ranked: [Role] {
        roles.filter { $0.slug != "ai-no-client-info" }.sorted { (Self.order.firstIndex(of: $0.slug) ?? 99, $0.name) < (Self.order.firstIndex(of: $1.slug) ?? 99, $1.name) }
    }
}

public struct AssistantUse: Decodable, Sendable, Equatable {
    public struct Row: Identifiable, Sendable, Equatable { public var id: String, title: String, about: String, questions: Int, tokens: Int, cost: Double }
    public struct Event: Identifiable, Sendable, Equatable { public var id: String, person: String, model: String, tokens: Int, cost: Double, date: Date? }
    public var questions: Int, tokens: Int, cost: Double, people: [Row], models: [Row], recent: [Event]
    enum Key: String, CodingKey { case summary, byUser, byModel, recentEvents }
    public init(from decoder: any Decoder) throws {
        let raw = try decoder.container(keyedBy: Key.self), sum = try raw.decode([String: JSON].self, forKey: .summary)
        (questions, tokens, cost) = (sum["totalRequests"].number ?? 0, sum["totalTokens"].number ?? 0, sum["totalCost"].decimal ?? 0)
        func rows(_ key: Key, _ id: String) throws -> [Row] {
            try raw.decode([[String: JSON]].self, forKey: key).map { one in
                let user = one["user"].fields
                return Row(
                    id: one[id].words, title: user["displayName"].words.isEmpty ? one[id].words : user["displayName"].words, about: user["email"].words,
                    questions: one["requestCount"].number ?? 0, tokens: one["totalTokens"].number ?? 0, cost: one["costEstimate"].decimal ?? 0)
            }.sorted { ($0.tokens, $0.title) > ($1.tokens, $1.title) }
        }
        (people, models) = (try rows(.byUser, "userId"), try rows(.byModel, "modelId"))
        recent = try raw.decode([[String: JSON]].self, forKey: .recentEvents).map {
            Event(
                id: $0["id"].words, person: $0["user"].fields["displayName"].words, model: $0["modelId"].words,
                tokens: ($0["promptTokens"].number ?? 0) + ($0["completionTokens"].number ?? 0), cost: $0["costEstimate"].decimal ?? 0,
                date: ErbilTime.moment($0["createdAt"].words))
        }
    }
}

public struct AssistantPlugin: Sendable, Equatable {
    public struct Key: Identifiable, Sendable, Equatable {
        public var id: String, token: String; public init(id: String, token: String = "") { (self.id, self.token) = (id, token) }
    }
    public var isOn: Bool, roles: Set<String>, keys: [Key]
    init(_ raw: [String: JSON]) {
        (isOn, roles, keys) = (raw["enabled"].isOn ?? false, Set(raw["roles"].items.map { Optional($0).words }), raw["keys"].items.map { Key(id: Optional($0).fields["id"].words) })
    }
    public var problem: String? {
        keys.contains { $0.id.wholeMatch(of: /[A-Za-z0-9_-]{1,64}/) == nil }
            ? "A key's name has letters, numbers, - or _." : Set(keys.map(\.id)).count != keys.count ? "Two keys have the same name." : nil
    }
    var body: [String: JSON] {
        [
            "enabled": .bool(isOn), "roles": .list(roles.sorted().map(JSON.string)),
            "keys": .list(keys.map { key in .object(key.token.isEmpty ? ["id": .string(key.id)] : ["id": .string(key.id), "token": .string(key.token)]) })
        ]
    }
}

public struct AssistantFolder: Decodable, Identifiable, Sendable, Equatable { public var id: String, name: String, slug: String, isShared: Bool }
public struct AssistantAudit: Decodable, Identifiable, Sendable, Equatable {
    public var id: String, path: String, action: String, actor: String; var createdAt: String?; public var date: Date? { createdAt.flatMap(ErbilTime.moment) }
}
public struct AssistantOwnedNote: Decodable, Identifiable, Sendable, Equatable {
    public var path: String, version: String, isShared: Bool?, sizeBytes: Int?; public var id: String { path };
    public var note: AssistantNote { AssistantNote(path: path, version: version) }
}

public extension Workspace {
    private func ask<Value: Decodable & Sendable>(_ path: String, _ query: [String: String?] = [:], as type: Value.Type) async throws -> Value {
        try await http.read(.assistant, "admin/\(path)", query: query, as: type)
    }

    func assistantAccounts() async throws -> [AssistantAccount] {
        struct Answer: Decodable, Sendable { var users: [AssistantAccount] }; return try await ask("users", as: Answer.self).users
    }
    func changeAssistantAccounts(_ ids: [String], status: AssistantAccount.Status? = nil, isAdmin: Bool? = nil) async throws {
        var body: [String: JSON] = ids.count == 1 ? ["userId": .string(ids[0])] : ["userIds": .list(ids.map(JSON.string))]
        if let status { body["status"] = .string(status.rawValue) }
        if let isAdmin { body["role"] = .string(isAdmin ? "SUPER_ADMIN" : "STAFF") }
        try await http.send(.assistant, "PATCH", "admin/users", body)
    }
    func deleteAssistantAccount(_ id: String) async throws { try await http.send(.assistant, "DELETE", "admin/users", query: ["userId": id]) }

    func assistantBrains() async throws -> [AssistantBrain] {
        struct Answer: Decodable, Sendable { var models: [AssistantBrain] }; return try await ask("models", as: Answer.self).models
    }
    func turnBrains(_ ids: [String], isOn: Bool) async throws {
        try await http.send(.assistant, "POST", "admin/models", ["action": "bulk", "modelIds": .list(ids.map(JSON.string)), "isActive": .bool(isOn)])
    }
    func renameBrain(_ id: String, _ name: String) async throws { try await http.send(.assistant, "PATCH", "admin/models", ["modelId": .string(id), "name": .string(name)]) }
    func addBrain(_ id: String, _ name: String) async throws {
        try await http.send(.assistant, "POST", "admin/models", ["action": "add", "modelId": .string(id), "name": .string(name)])
    }
    func fetchBrains() async throws { try await http.send(.assistant, "POST", "admin/models", ["action": "sync"]) }
    func assistantDirectory() async throws -> AssistantDirectory { try await http.get("workspace/ai-directory") }

    func assistantProvider() async throws -> AssistantProvider { AssistantProvider(try await ask("settings", as: [String: JSON].self)) }
    func saveAssistantChoices(_ choices: AssistantChoices) async throws { try await http.send(.assistant, "POST", "admin/settings", ["modelDefaults": choices.json]) }
    func saveAssistantProvider(_ address: String, key: String, mostMegabytes: Int) async throws {
        var body: [String: JSON] = ["ninerouterBaseUrl": .string(address), "maxUploadMb": .int(mostMegabytes)]
        if !key.isEmpty { body["ninerouterApiKey"] = .string(key) }
        try await http.send(.assistant, "POST", "admin/settings", body)
    }

    func assistantUse(days: Int) async throws -> AssistantUse { try await ask("usage", ["days": "\(days)"], as: AssistantUse.self) }
    func assistantPlugin() async throws -> AssistantPlugin { AssistantPlugin(try await ask("plugins", as: [String: JSON].self)) }
    func saveAssistantPlugin(_ plugin: AssistantPlugin) async throws { try await http.send(.assistant, "PUT", "admin/plugins", plugin.body) }

    func notes(of person: String) async throws -> [AssistantOwnedNote] {
        struct Answer: Decodable, Sendable { var files: [AssistantOwnedNote] }; return try await ask("memory", ["userId": person], as: Answer.self).files
    }
    func note(_ path: String, of person: String) async throws -> AssistantNote {
        struct Answer: Decodable, Sendable { var file: AssistantNote }; return try await ask("memory", ["userId": person, "path": path], as: Answer.self).file
    }
    func revisions(_ path: String, of person: String) async throws -> [AssistantRevision] {
        struct Answer: Decodable, Sendable { var revisions: [AssistantRevision] };
        return try await ask("memory", ["userId": person, "path": path, "revisions": "true"], as: Answer.self).revisions
    }
    func audits(of person: String) async throws -> [AssistantAudit] {
        struct Answer: Decodable, Sendable { var audits: [AssistantAudit] }; return try await ask("memory", ["userId": person, "audits": "true"], as: Answer.self).audits
    }
    private func writeNote(_ action: String?, of person: String, _ body: [String: JSON] = [:]) async throws {
        try await http.send(.assistant, "PUT", "admin/memory", body.merging(["userId": .string(person)]) { $1 }.merging(action.map { ["action": .string($0)] } ?? [:]) { $1 })
    }
    func saveNote(_ note: AssistantNote, _ content: String, of person: String) async throws {
        try await writeNote(nil, of: person, ["path": .string(note.path), "content": .string(content), "if_version": .string(note.version)])
    }
    func restoreNote(_ path: String, _ revision: String, of person: String) async throws {
        try await writeNote("restore_revision", of: person, ["path": .string(path), "revisionId": .string(revision)])
    }
    func shareNote(_ path: String, _ isShared: Bool, of person: String) async throws {
        try await writeNote("set_shared", of: person, ["path": .string(path), "isShared": .bool(isShared)])
    }
    func copyNote(_ path: String, of person: String, to others: [String]) async throws {
        try await writeNote("bulk_copy", of: person, ["path": .string(path), "targetUserIds": .list(others.map(JSON.string))])
    }
    func tidyNotes(of person: String) async throws { try await writeNote("consolidate", of: person) }

    func assistantFolders() async throws -> [AssistantFolder] {
        struct Answer: Decodable, Sendable { var clients: [AssistantFolder] }; return try await http.read(.assistant, "clients", as: Answer.self).clients
    }
    func folderNotes(_ id: String) async throws -> [AssistantNote] {
        struct Answer: Decodable, Sendable { struct Client: Decodable, Sendable { var files: [AssistantNote] }; var client: Client };
        return try await http.read(.assistant, "clients/\(id)", as: Answer.self).client.files
    }
    func addAssistantFolder(_ name: String) async throws { try await http.send(.assistant, "POST", "clients", ["name": .string(name)]) }
    func shareAssistantFolder(_ id: String, _ isShared: Bool) async throws { try await http.send(.assistant, "PATCH", "clients/\(id)", ["isShared": .bool(isShared)]) }
    func saveFolderNote(_ note: AssistantNote, _ content: String, in folder: String) async throws {
        try await http.send(.assistant, "PUT", "clients/\(folder)", ["path": .string(note.path), "content": .string(content), "if_version": .string(note.version)])
    }
}
