import Foundation

/// The questions of the Social Media Brief with their texts in three languages, from the file inside the app.
public struct SocialBriefForm: Decodable, Sendable {
    private struct Page: Decodable, Sendable { var id: String; var questions: [Item] }
    private struct Item: Decodable, Sendable { var key: String; var kind: String; var options: [String]?; var isRequired: Bool? }
    public struct Language: Decodable, Sendable {
        public var name: String
        public var fromRight: Bool
        public var words: [String: String]
        public var pages: [String: [String]]
        public var questions: [String: [String]]
        public var options: [String: String]
    }
    private var pages: [Page]
    public var languages: [String: Language]
    public static let order = ["en", "ku", "ar"]

    public func pages(in code: String) -> [QuestionPage] {
        let text = languages[code], english = languages["en"]
        return pages.map { page in
            let title = text?.pages[page.id] ?? english?.pages[page.id] ?? []
            let questions = page.questions.map { item in
                let words = text?.questions[item.key] ?? english?.questions[item.key] ?? [], options = item.options ?? []
                let kind: Question.Kind =
                    switch item.kind {
                    case "paragraph": .paragraph
                    case "url": .url
                    case "phone": .phone
                    case "email": .email
                    case "links": .links
                    case "three": .three
                    case "many": .many(options)
                    case "one": .one(options)
                    case "ratings": .ratings(options)
                    case "ranking": .ranking(options)
                    case "list": .list
                    case "files": .files
                    case "confirm": .confirm
                    default: .line
                    }
                return Question(item.key, words.first ?? item.key, kind, hint: words.dropFirst().first ?? "", isRequired: item.isRequired ?? false)
            }
            return QuestionPage(page.id, title.first ?? "", title.dropFirst().first ?? "", [QuestionPart("", "", questions)])
        }
    }

    /// What the server asks for before it takes the brief. Its last page also wants the confirmation.
    public func problem(_ answers: BriefAnswers, on page: QuestionPage, in code: String) -> (key: String, words: String)? {
        if let missing = page.questions.first(where: { $0.isRequired && !answers.isAnswered($0) }) { return (missing.key, missing.label) }
        let email = answers[text: "email"].trimmed
        if page.questions.contains(where: { $0.key == "email" }) {
            if !email.isEmpty, email.wholeMatch(of: #/\S+@\S+\.\S+/#) == nil { return ("email", languages[code]?.questions["email"]?.first ?? "Email") }
            if email.isEmpty, answers[text: "phone"].trimmed.isEmpty, !answers[accounts: "social_media_accounts"].contains(where: { !$0.address.trimmed.isEmpty }) {
                return ("phone", languages[code]?.words["contactNote"] ?? "")
            }
        }
        if let confirm = page.questions.first(where: { $0.kind == .confirm }), !answers[yes: confirm.key] { return (confirm.key, confirm.label) }
        return nil
    }
}

/// A brief on its way: the server keeps it from the first answer on, under a secret of its own.
public struct SocialDraft: Codable, Sendable, Equatable {
    public struct File: Codable, Sendable, Equatable, Identifiable {
        public var id: Int
        public var question: String
        public var name: String
    }
    public var token: String?
    public var answers = BriefAnswers()
    public var files: [File] = []
    public var page = 0
    public init() {}
}

public struct SubmittedSocialBrief: Decodable, Sendable, Identifiable {
    public struct File: Decodable, Sendable, Identifiable {
        public var id: Int
        @Fallback<Blank> public var question: String
        @Fallback<Blank> public var name: String
        public var type: String?
        @Fallback<Zero> public var size: Int
        enum CodingKeys: String, CodingKey { case id, question = "field_key", name = "original_name", type = "mime_type", size }
    }
    public var id: Int
    @Fallback<Blank> var status: String
    public var businessName: String?
    public var industry: String?
    public var email: String?
    public var phone: String?
    public var website: String?
    public var clientId: Int?
    var createdAt: String?
    var submittedAt: String?
    @Fallback<Zero> public var fileCount: Int
    public var data: BriefAnswers?
    @Fallback<Empty<File>> public var files: [File]
    enum CodingKeys: String, CodingKey {
        case id, status, businessName = "business_name", industry, email, phone, website, clientId = "client_id", createdAt = "created_at", submittedAt = "submitted_at",
            fileCount = "attachments_count", data, files = "attachments"
    }
    public var isSubmitted: Bool { status == "submitted" }
    public var name: String { businessName.flatMap { $0.isEmpty ? nil : $0 } ?? "Untitled brief" }
    public var date: Date? { ErbilTime.moment(submittedAt ?? createdAt) }
}

public struct BriefInvitation: Decodable, Sendable, Identifiable {
    public enum Lock: String, Sendable, CaseIterable { case none, pin, password }
    public var id: Int
    @Fallback<Blank> public var label: String
    @Fallback<Blank> public var url: String
    public var slug: String?
    @Fallback<Blank> var mode: String
    var expiresAt: String?
    @Fallback<No> public var showsCountdown: Bool
    @Fallback<No> public var staysOpen: Bool
    @Fallback<No> public var isRevoked: Bool
    enum CodingKeys: String, CodingKey {
        case id, label, url, slug = "custom_slug", mode = "access_mode", expiresAt = "expires_at", showsCountdown = "show_expiry_countdown", staysOpen = "allow_edit_after_submit",
            isRevoked = "is_revoked"
    }
    public var lock: Lock { Lock(rawValue: mode) ?? .none }
    public var expires: Date? { ErbilTime.moment(expiresAt) }
}

public extension Workspace {
    private struct List: Decodable, Sendable { @Fallback<Empty<SubmittedSocialBrief>> var briefs: [SubmittedSocialBrief] }
    private struct One: Decodable, Sendable { var brief: SubmittedSocialBrief; @Fallback<Empty<BriefInvitation>> var links: [BriefInvitation] }

    /// Nil while the server does not have this list as data yet.
    func socialBriefs() async throws -> [SubmittedSocialBrief]? {
        do { return try await http.get("workspace/social-briefs", as: List.self).briefs } catch WorkspaceError.server(404, _) { return nil }
    }
    func socialBrief(_ id: Int) async throws -> (brief: SubmittedSocialBrief, links: [BriefInvitation]) {
        let answer = try await http.get("workspace/social-briefs/\(id)", as: One.self)
        return (answer.brief, answer.links)
    }
    nonisolated func socialBriefFile(_ file: SubmittedSocialBrief.File, of brief: SubmittedSocialBrief) -> String {
        "/clients-calendar/workspace/social-briefs/\(brief.id)/files/\(file.id)"
    }
    func deleteSocialBrief(_ id: Int) async throws { try await http.delete("social-brief/admin/submissions/\(id)") }
    func linkSocialBrief(_ id: Int, to business: Int?) async throws {
        try await http.put("social-brief/admin/submissions/\(id)/business", ["client_id": business.map(JSON.int) ?? .null])
    }

    /// A new one without an id; without a brief it starts an empty one for somebody.
    func saveInvitation(
        _ id: Int?, of brief: Int?, label: String, slug: String, lock: BriefInvitation.Lock, code: String, expires: Date?, showsCountdown: Bool, staysOpen: Bool,
        isRevoked: Bool = false
    ) async throws {
        var body: [String: JSON] = [
            "label": .string(label), "custom_slug": slug.isEmpty ? .null : .string(slug), "access_mode": .string(lock.rawValue),
            "access_code": code.isEmpty ? .null : .string(code), "expires_at": expires.map { .string(ErbilTime.minute($0)) } ?? .null,
            "allow_edit_after_submit": .bool(staysOpen), "show_expiry_countdown": .bool(showsCountdown)
        ]
        guard let brief else { try await http.post("social-brief/admin/brief-links", body); return }
        guard let id else { try await http.post("social-brief/admin/submissions/\(brief)/links", body); return }
        body["link_state"] = .string(isRevoked ? "revoked" : "active")
        try await http.patch("social-brief/admin/submissions/\(brief)/links/\(id)", body)
    }
    /// The old address stops working and a new one takes its place.
    func renewInvitation(_ id: Int, of brief: Int) async throws { try await http.post("social-brief/admin/submissions/\(brief)/links/\(id)/rotate") }

    // MARK: Filling one in

    func startSocialBrief(isClient: Bool) async throws -> String {
        struct Answer: Decodable { var token: String }
        return try JSONDecoder().decode(Answer.self, from: try await http.post(isClient ? "social-brief/workspace/drafts" : "social-brief/drafts")).token
    }
    func saveSocialBrief(_ token: String, _ answers: BriefAnswers, page: Int) async throws {
        try await http.patch("social-brief/drafts/\(token)", ["current_section": .int(page + 1), "data": .object(answers.tidy.raw)])
    }
    func submitSocialBrief(_ token: String, _ answers: BriefAnswers) async throws {
        try await http.post("social-brief/drafts/\(token)/submit", ["data": .object(answers.tidy.raw)])
    }
    func addSocialBriefFile(_ token: String, _ file: Upload, to question: String) async throws -> SocialDraft.File {
        struct Answer: Decodable { var id: Int; var original_name: String }
        var form = FormBody()
        form.add("field_key", question)
        form.add("file", file: file.data, named: file.name, type: file.type)
        let answer = try JSONDecoder().decode(Answer.self, from: try await http.post("social-brief/drafts/\(token)/attachments", form: form))
        return SocialDraft.File(id: answer.id, question: question, name: answer.original_name)
    }
    func deleteSocialBriefFile(_ token: String, _ id: Int) async throws { try await http.delete("social-brief/drafts/\(token)/attachments/\(id)") }

    func keep(_ draft: SocialDraft?) { http.keep(draft ?? SocialDraft(), as: "draft-social") }
    var keptSocialDraft: SocialDraft? { http.kept("draft-social") }
}
