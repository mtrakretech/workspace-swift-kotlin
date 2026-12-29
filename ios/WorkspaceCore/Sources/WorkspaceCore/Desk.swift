import Foundation

// MARK: Password Manager

/// An account the team shares. Only an administrator changes one.
public struct Login: Decodable, Sendable, Identifiable, Equatable {
    public var id: Int?
    @Fallback<Blank> public var name: String
    @Fallback<Blank> public var url: String
    @Fallback<Blank> public var email: String
    @Fallback<Blank> public var password: String
    @Fallback<Blank> public var codes: String
    @Fallback<Blank> public var twoFactor: String
    public var createdBy: String?
    public var createdByAvatar: String?

    public init() {}
    public static func == (left: Login, right: Login) -> Bool { left.id == right.id && left.body == right.body }

    /// The icon of the service's own website.
    public var icon: String? {
        guard let site = URL(string: url), let host = site.host(), ["https", "http"].contains(site.scheme) else { return nil }
        return "https://\(host)/favicon.ico"
    }

    var body: [String: JSON] {
        func value(_ text: String) -> JSON { text.isEmpty ? .null : .string(text) }
        return [
            "id": id.map(JSON.int) ?? .null, "name": .string(name.trimmingCharacters(in: .whitespacesAndNewlines)), "url": value(address), "email": value(email),
            "password": value(password), "codes": value(codes), "twoFactor": value(twoFactor)
        ]
    }

    /// The server only takes whole addresses.
    private var address: String {
        let text = url.trimmingCharacters(in: .whitespacesAndNewlines)
        return text.isEmpty || text.contains("://") ? text : "https://\(text)"
    }
}

// MARK: Support

public struct SupportThread: Decodable, Sendable, Identifiable {
    public var id: String
    @Fallback<Blank> public var topic: String
    @Fallback<LooseNo> var approved: LooseBool
    @Fallback<Blank> var updatedAt: String
    enum CodingKeys: String, CodingKey { case id, topic, approved, updatedAt = "updated_at" }
    public var isApproved: Bool { approved.isTrue }
    public var updated: Date? { ErbilTime.moment(updatedAt) }
    public var title: String { SupportTopic(rawValue: topic)?.title(.english) ?? "Direct conversation" }
}

public enum SupportLanguage: String, CaseIterable, Sendable {
    case kurdish = "ckb", arabic = "ar", english = "en"
    public var name: String {
        switch self {
        case .kurdish: "کوردی"
        case .arabic: "العربية"
        case .english: "English"
        }
    }
    public var question: String {
        switch self {
        case .kurdish: "پرسیارەکەت دەربارەی چییە؟"
        case .arabic: "ما موضوع سؤالك؟"
        case .english: "What is your question about?"
        }
    }
    public var message: String {
        switch self {
        case .kurdish: "پەیامەکەت"
        case .arabic: "رسالتك"
        case .english: "Your message"
        }
    }
    public var send: String {
        switch self {
        case .kurdish: "ناردن"
        case .arabic: "إرسال"
        case .english: "Send"
        }
    }
}

public enum SupportTopic: String, CaseIterable, Sendable {
    case post, video, sponsor, content, other
    public func title(_ language: SupportLanguage) -> String {
        let place = Self.allCases.firstIndex(of: self)!
        return switch language {
        case .kurdish: ["پۆست و دیزاین", "ڤیدیۆ و ڕیل", "سپۆنسەر", "ناوەڕۆک", "بابەتێکی تر"][place]
        case .arabic: ["منشور وتصميم", "فيديو أو ريل", "إعلان ممول", "المحتوى", "موضوع آخر"][place]
        case .english: ["Post or design", "Video or reel", "Sponsorship", "Content", "Something else"][place]
        }
    }
}

public struct SupportDesk: Decodable, Sendable {
    @Fallback<Empty<SupportThread>> public var threads: [SupportThread]
    @Fallback<No> public var manager: Bool
    public var phone: String?
    public var email: String?

    public var call: URL? {
        guard let number = phone?.filter({ $0.isNumber || $0 == "+" }), (6 ... 16).contains(number.count) else { return nil }
        return URL(string: "tel:\(number)")
    }
    public var mail: URL? { email.flatMap { $0.contains("@") && !$0.contains { $0.isWhitespace || "?:".contains($0) } ? URL(string: "mailto:\($0)") : nil } }
}

public struct SupportTalk: Decodable, Sendable {
    public struct Message: Decodable, Sendable, Identifiable {
        public var id: Int
        @Fallback<Blank> public var name: String
        @Fallback<Blank> public var body: String
        @Fallback<Blank> var createdAt: String
        enum CodingKeys: String, CodingKey { case id, name, body, createdAt = "created_at" }
        public var created: Date? { ErbilTime.moment(createdAt) }
    }
    public var thread: SupportThread
    @Fallback<Empty<Message>> public var messages: [Message]
}

/// Who a manager can write to.
public struct Directory: Decodable, Sendable {
    public struct Role: Decodable, Sendable, Identifiable {
        public var slug: String
        @Fallback<Blank> public var name: String
        public var id: String { slug }
    }
    public struct Person: Decodable, Sendable, Identifiable {
        public var id: Int
        @Fallback<Blank> public var name: String
    }
    @Fallback<Empty<Role>> public var roles: [Role]
    @Fallback<Empty<Person>> public var users: [Person]
}

// MARK: Feedback

public struct FeedbackWall: Decodable, Sendable {
    public struct Item: Decodable, Sendable {
        @Fallback<Zero> public var rating: Int
        @Fallback<Blank> public var message: String
        @Fallback<Blank> public var authorName: String
        public var authorImage: String?
        @Fallback<Blank> public var authorType: String
        @Fallback<Blank> var createdAt: String
        enum CodingKeys: String, CodingKey { case rating, message, authorName = "author_name", authorImage = "author_image", authorType = "author_type", createdAt = "created_at" }
        public var created: Date? { ErbilTime.moment(createdAt) }
    }
    public struct Own: Decodable, Sendable {
        @Fallback<Zero> public var rating: Int
        @Fallback<Blank> public var message: String
    }
    @Fallback<Empty<Item>> public var items: [Item]
    public var own: Own?
    @Fallback<No> public var hasSubmitted: Bool
    enum CodingKeys: String, CodingKey { case items, own = "own_rating", hasSubmitted = "has_submitted" }
}

public extension Workspace {
    private struct Logins: Decodable, Sendable { @Fallback<Empty<Login>> var items: [Login] }
    func logins() async throws -> [Login] { try await http.get("workspace/passwords", as: Logins.self).items }
    func save(_ login: Login) async throws { try await http.post("workspace/passwords", login.body) }
    func deleteLogin(_ id: Int) async throws { try await http.post("workspace/passwords", ["id": .int(id), "delete": .bool(true)]) }

    func supportDesk() async throws -> SupportDesk { try await http.get("workspace/support") }
    func supportTalk(_ id: String) async throws -> SupportTalk { try await http.get("workspace/support/\(id)") }
    func directory() async throws -> Directory { try await http.get("workspace/support/directory") }
    private func people(_ roles: Set<String>, _ users: Set<Int>) -> [String: JSON] {
        ["roles": .list(roles.sorted().map(JSON.string)), "users": .list(users.sorted().map(JSON.int))]
    }
    /// A client asks about a topic; a manager writes to people directly. Returns the new conversation.
    func startSupport(_ words: String, topic: SupportTopic?, language: SupportLanguage, roles: Set<String> = [], users: Set<Int> = []) async throws -> String {
        struct Answer: Decodable { var id: String }
        let body = ["body": JSON.string(words), "language": .string(language.rawValue), "topic": .string(topic?.rawValue ?? "direct")].merging(
            topic == nil ? people(roles, users) : [:]
        ) { old, _ in old }
        return try JSONDecoder().decode(Answer.self, from: try await http.post("workspace/support", body)).id
    }
    func answerSupport(_ id: String, _ words: String) async throws { try await http.post("workspace/support/\(id)/reply", ["body": .string(words)]) }
    /// Without people it goes to the team that looks after the topic.
    func acceptSupport(_ id: String, roles: Set<String>? = nil, users: Set<Int>? = nil) async throws {
        try await http.post("workspace/support/\(id)/approve", roles == nil && users == nil ? [:] : people(roles ?? [], users ?? []))
    }

    func feedback() async throws -> FeedbackWall { try await http.get("workspace/feedback") }
    func sendFeedback(_ rating: Int, _ words: String, isPublic: Bool) async throws {
        try await http.post("workspace/feedback", ["rating": .int(rating), "message": .string(words), "share_publicly": .bool(isPublic)])
    }
    func deleteFeedback() async throws { try await http.post("workspace/feedback/delete") }
}
