import Foundation

/// One question of a brief. The answers keep the shapes the website gives them, so both read each other's.
public struct Question: Sendable, Identifiable, Equatable {
    public enum Kind: Sendable, Equatable {
        case line, paragraph, url, phone, email
        case one([String]), many([String])
        /// Three answers in their order.
        case three
        /// As many lines as wanted.
        case list
        /// Accounts, each with its platform.
        case links
        /// One to five for each.
        case ratings([String])
        /// First, second, third and so on.
        case ranking([String])
        /// Files that go to the server on their own.
        case files
        /// Pictures that travel inside the answer.
        case pictures
        case confirm
    }
    public var key: String
    public var label: String
    public var hint: String
    public var kind: Kind
    public var isRequired: Bool
    public var id: String { key }

    public init(_ key: String, _ label: String, _ kind: Kind = .line, hint: String = "", isRequired: Bool = false) {
        (self.key, self.label, self.kind, self.hint, self.isRequired) = (key, label, kind, hint, isRequired)
    }
}

public struct QuestionPart: Sendable, Identifiable, Equatable {
    public var title: String
    public var words: String
    public var questions: [Question]
    public var id: String { title + (questions.first?.key ?? "") }
    public init(_ title: String, _ words: String = "", _ questions: [Question]) { (self.title, self.words, self.questions) = (title, words, questions) }
}

public struct QuestionPage: Sendable, Identifiable, Equatable {
    public var id: String
    public var title: String
    public var words: String
    public var parts: [QuestionPart]
    public init(_ id: String, _ title: String, _ words: String, _ parts: [QuestionPart]) { (self.id, self.title, self.words, self.parts) = (id, title, words, parts) }
    public var questions: [Question] { parts.flatMap(\.questions) }
}

public struct SocialAccount: Sendable, Equatable {
    public static let platforms = ["Instagram", "TikTok", "LinkedIn", "Facebook", "YouTube", "Snapchat", "X/Twitter", "Website", "Other"]
    public var platform: String
    public var address: String
    public init(_ platform: String, _ address: String = "") { (self.platform, self.address) = (platform, address) }
}

public struct BriefPicture: Sendable, Equatable, Identifiable {
    public var id: String
    public var name: String
    public var data: Data
    public init(id: String = UUID().uuidString.lowercased(), name: String, data: Data) { (self.id, self.name, self.data) = (id, name, data) }
}

/// What somebody answered, by question.
public struct BriefAnswers: Codable, Sendable, Equatable {
    public var raw: [String: JSON]
    public init(_ raw: [String: JSON] = [:]) { self.raw = raw }
    public init(from decoder: any Decoder) throws { raw = (try? decoder.singleValueContainer().decode([String: JSON].self)) ?? [:] }
    public func encode(to encoder: any Encoder) throws { try raw.encode(to: encoder) }

    public subscript(text key: String) -> String {
        get {
            switch raw[key] {
            case .string(let text)?: text
            case .int(let number)?: "\(number)"
            default: ""
            }
        }
        set { raw[key] = .string(newValue) }
    }
    public subscript(list key: String) -> [String] {
        get {
            switch raw[key] {
            case .list(let all)?: all.compactMap { if case .string(let one) = $0 { one } else { nil } }
            case .string(let one)? where !one.isEmpty: [one]
            default: []
            }
        }
        set { raw[key] = .list(newValue.map(JSON.string)) }
    }
    public subscript(numbers key: String) -> [String: Int] {
        get {
            guard case .object(let all)? = raw[key] else { return [:] }
            return all.compactMapValues { value in
                switch value {
                case .int(let number): number
                case .string(let text): Int(text)
                default: nil
                }
            }
        }
        set { raw[key] = .object(newValue.mapValues(JSON.int)) }
    }
    public subscript(accounts key: String) -> [SocialAccount] {
        get {
            guard case .list(let all)? = raw[key] else { return [] }
            return all.compactMap { value in
                switch value {
                case .string(let text): return SocialAccount("Other", text)
                case .object(let fields):
                    guard case .string(let platform)? = fields["platform"] else { return nil }
                    for name in ["url", "value"] { if case .string(let address)? = fields[name] { return SocialAccount(platform, address) } }
                    return SocialAccount(platform)
                default: return nil
                }
            }
        }
        set { raw[key] = .list(newValue.map { .object(["platform": .string($0.platform), "url": .string($0.address)]) }) }
    }
    public subscript(pictures key: String) -> [BriefPicture] {
        get {
            guard case .list(let all)? = raw[key] else { return [] }
            return all.compactMap { value in
                guard case .object(let fields) = value, case .string(let address)? = fields["dataUrl"], let start = address.range(of: ";base64,"),
                    let data = Data(base64Encoded: String(address[start.upperBound...]))
                else { return nil }
                func text(_ field: String) -> String? { if case .string(let text)? = fields[field] { text } else { nil } }
                return BriefPicture(id: text("id") ?? String(address.hashValue), name: text("name") ?? "Picture", data: data)
            }
        }
        set {
            raw[key] = .list(
                newValue.map {
                    .object([
                        "id": .string($0.id), "name": .string($0.name), "dataUrl": .string("data:image/jpeg;base64," + $0.data.base64EncodedString()), "size": .int($0.data.count)
                    ])
                })
        }
    }
    public subscript(yes key: String) -> Bool {
        get { raw[key] == .bool(true) || raw[key] == .int(1) }
        set { raw[key] = .bool(newValue) }
    }

    public func isAnswered(_ question: Question) -> Bool {
        switch question.kind {
        case .line, .paragraph, .url, .phone, .email, .one: !self[text: question.key].trimmed.isEmpty
        case .many, .three, .list: self[list: question.key].contains { !$0.trimmed.isEmpty }
        case .links: self[accounts: question.key].contains { !$0.address.trimmed.isEmpty }
        case .ratings, .ranking: !self[numbers: question.key].isEmpty
        case .pictures: !self[pictures: question.key].isEmpty
        case .files: false
        case .confirm: self[yes: question.key]
        }
    }

    /// Without spaces around the words, and without empty lines in lists.
    public var tidy: BriefAnswers {
        BriefAnswers(
            raw.mapValues { value in
                switch value {
                case .string(let text): .string(text.trimmed)
                case .list(let all):
                    .list(
                        all.compactMap { one in
                            switch one {
                            case .string(let text): return text.trimmed.isEmpty ? nil : .string(text.trimmed)
                            case .object(let fields):
                                if case .string(let address)? = fields["url"], address.trimmed.isEmpty { return nil }
                                return .object(fields.mapValues { if case .string(let text) = $0 { .string(text.trimmed) } else { $0 } })
                            default: return one
                            }
                        })
                default: value
                }
            })
    }

    /// The answer in plain words, for sharing a brief as text.
    public func words(_ question: Question) -> String {
        switch question.kind {
        case .line, .paragraph, .url, .phone, .email, .one: self[text: question.key].trimmed
        case .many, .list: self[list: question.key].map(\.trimmed).filter { !$0.isEmpty }.joined(separator: ", ")
        case .three: self[list: question.key].map(\.trimmed).filter { !$0.isEmpty }.enumerated().map { "\($0 + 1). \($1)" }.joined(separator: "\n")
        case .links: self[accounts: question.key].filter { !$0.address.trimmed.isEmpty }.map { "\($0.platform): \($0.address.trimmed)" }.joined(separator: "\n")
        case .ratings(let options): options.compactMap { option in self[numbers: question.key][option].map { "\(option): \($0) of 5" } }.joined(separator: "\n")
        case .ranking: self[numbers: question.key].sorted { ($0.value, $0.key) < ($1.value, $1.key) }.map { "\($0.value). \($0.key)" }.joined(separator: "\n")
        case .pictures: self[pictures: question.key].map(\.name).joined(separator: ", ")
        case .files: ""
        case .confirm: self[yes: question.key] ? "Yes" : ""
        }
    }
}

extension String { var trimmed: String { trimmingCharacters(in: .whitespacesAndNewlines) } }

// MARK: The logo brief

public enum LogoBrief {
    public static let pages: [QuestionPage] = [
        QuestionPage(
            "business", "Business Info", "Define your brand name, languages, and core business model.",
            [
                QuestionPart(
                    "Business Information", "",
                    [
                        Question("brandNameEnglish", "Brand Name (English)", hint: "e.g., Viola Agency", isRequired: true),
                        Question("brandNameKurdish", "Brand Name (Kurdish)", hint: "e.g., ڤیۆلا"), Question("brandNameArabic", "Brand Name (Arabic)", hint: "e.g., وكالة فيولا"),
                        Question("languages", "Which language(s) should appear in the logo?", .many(["English", "Kurdish", "Arabic"]), isRequired: true),
                        Question("industry", "Industry", hint: "Restaurant, Construction, Medical, Technology, Automotive, etc.", isRequired: true),
                        Question("aboutBusiness", "Tell us about your business", .paragraph, hint: "Describe your company, main products, or services offered...", isRequired: true)
                    ])
            ]),
        QuestionPage(
            "persona", "Brand Persona", "Tell us about your personality and audience.",
            [
                QuestionPart(
                    "Brand Personality", "If your brand were a person, how would you describe it? Select all that apply.",
                    [
                        Question(
                            "personalityTraits", "Personality",
                            .many([
                                "Modern", "Luxury", "Premium", "Minimal", "Professional", "Friendly", "Creative", "Bold", "Elegant", "Innovative", "Corporate", "Traditional",
                                "Powerful", "Fun", "Youthful"
                            ]))
                    ]),
                QuestionPart(
                    "Target Audience", "Who are your customers? Complete as many as fit.",
                    [
                        Question("audienceAge", "Age Group", hint: "e.g., 25-45, Teenagers, Seniors, etc."), Question("audienceGender", "Gender", .one(["Male", "Female", "Both"])),
                        Question("audienceLocation", "Location", hint: "e.g., Erbil, Sulaymaniyah, National, Global"),
                        Question("audienceProfession", "Profession", hint: "e.g., Students, Business owners, Medical experts"),
                        Question("audienceIncome", "Income Level", hint: "e.g., Premium, Middle, Economical, All levels"),
                        Question("audienceOther", "Other Audience Information", hint: "Tech-savvy individuals, active social media users, etc.")
                    ])
            ]),
        QuestionPage(
            "direction", "Art Direction", "Tell us what kind of logo you have in mind.",
            [
                QuestionPart(
                    "Logo Preferences", "",
                    [
                        Question(
                            "logoType", "What type of logo do you prefer?",
                            .one([
                                "Wordmark", "Lettermark", "Monogram", "Icon", "Symbol", "Abstract", "Emblem", "Combination Mark", "Mascot", "I'm not sure (Designer Recommendation)"
                            ]), isRequired: true),
                        Question(
                            "logoStyle", "Which logo style do you like most?",
                            .many(["Minimal", "Luxury", "Geometric", "Modern", "Vintage", "Corporate", "Futuristic", "Elegant", "Handcrafted", "Simple", "Bold"]))
                    ]),
                QuestionPart(
                    "Logo Concept", "Let us know if you already have some ideas in mind.",
                    [Question("logoIdea", "Do you already have an idea for your logo?", .paragraph, hint: "Please describe your vision in your own words...")])
            ]),
        QuestionPage(
            "colors", "Colors & Inspo", "Share the colors and references you like.",
            [
                QuestionPart(
                    "Colors & Vibe", "",
                    [
                        Question("preferredColors", "Do you have preferred colors?", hint: "Color names or codes, like Gold & Emerald Green, #f4e8be"),
                        Question("avoidedColors", "Are there any colors that should NOT be used?", hint: "e.g., No neon pink, avoid harsh black")
                    ]),
                QuestionPart(
                    "Inspirations & Logo Uploads", "Upload logos you like. Two to ten examples help the most.",
                    [
                        Question("uploadedLogos", "Your examples", .pictures),
                        Question("logoLikes", "What do you like about these logos?", .many(["Typography", "Simplicity", "Colors", "Layout", "Icon", "Luxury feel", "Minimalism"])),
                        Question("customLogoLikes", "Other details you like about those logos", hint: "e.g. Elegant contrast, custom gold gradients"),
                        Question("inspiringBrands", "Are there brands whose visual identity inspires you?", hint: "Their names, like Apple, Rolex, Zara, Airbnb")
                    ])
            ]),
        QuestionPage(
            "contact", "Finalize & Contact", "Add competitors, slogans, and your contact details.",
            [
                QuestionPart(
                    "Brand Differentiation & Competitors", "",
                    [
                        Question("competitorNames", "Who are your main competitors?", hint: "Please list their names..."),
                        Question("competitorLinks", "Links to their websites or pages", hint: "e.g., www.competitor-a.com, instagram.com/competitor-b"),
                        Question(
                            "competitorLikesDislikes", "What do you like or dislike about their logos?", .paragraph,
                            hint: "e.g. I like competitor A's simple icon but dislike their colors."),
                        Question("slogan", "Slogan or Tagline", hint: "If you have one, write it exactly as it should appear."),
                        Question("additionalInfo", "Additional Information", .paragraph, hint: "Is there anything else our design team should know?")
                    ]),
                QuestionPart(
                    "Contact Information", "",
                    [
                        Question("fullName", "Full Name", hint: "e.g., Dara Karim", isRequired: true),
                        Question("companyName", "Company Name", hint: "If different from Brand Name"),
                        Question("phoneWhatsApp", "Phone / WhatsApp", .phone, hint: "e.g., +964 750 123 4567", isRequired: true),
                        Question("email", "Email", .email, hint: "e.g., contact@example.com", isRequired: true),
                        Question("preferredContact", "Preferred Contact Method", .one(["WhatsApp", "Email", "Phone Call"]))
                    ])
            ])
    ]

    /// Fields of older briefs that the form no longer asks for, shown when a brief has them.
    static let older = [
        Question("uniqueProposition", "Unique Selling Point"), Question("otherPersonality", "Other Personality"), Question("keywords", "Core Keywords"),
        Question("businessType", "Business Focus (B2B/B2C)"), Question("logoInclusion", "Logo Elements"), Question("symbolsIncluded", "Symbols to Include", .many([])),
        Question("customSymbols", "Other Symbols"), Question("symbolsAvoided", "Symbols to Avoid"), Question("colorFeelings", "Brand Feeling", .many([])),
        Question("usagePlacements", "Logo Placement", .many([])), Question("otherUsage", "Other Placement")
    ]

    /// The first thing that is missing on a page, in the website's words.
    public static func problem(_ answers: BriefAnswers, on page: QuestionPage) -> (key: String, words: String)? {
        let words = [
            "brandNameEnglish": "Enter the brand name in English, exactly as it should appear in the logo.", "languages": "Choose at least one language for the logo.",
            "industry": "Tell us your industry, like Restaurant, Medical or Tech.", "aboutBusiness": "Describe your business in a few words.",
            "logoType": "Choose the type of logo, or “I'm not sure”.", "fullName": "Enter your full name.", "phoneWhatsApp": "Enter your phone or WhatsApp number.",
            "email": "Enter your email address."
        ]
        if let missing = page.questions.first(where: { $0.isRequired && !answers.isAnswered($0) }) { return (missing.key, words[missing.key] ?? "Answer “\(missing.label)”.") }
        if page.questions.contains(where: { $0.key == "email" }), answers[text: "email"].trimmed.wholeMatch(of: #/\S+@\S+\.\S+/#) == nil {
            return ("email", "Enter a valid email address.")
        }
        return nil
    }

    public enum Status: String, Sendable, CaseIterable, Identifiable {
        case new, reviewing, contacted, inProgress = "in_progress", awaitingClient = "awaiting_client", approved, completed, archived, rejected
        public var id: String { rawValue }
        public var words: String { rawValue.replacingOccurrences(of: "_", with: " ").capitalized(with: Locale(identifier: "en_US")) }
    }
}

public struct SubmittedLogoBrief: Decodable, Sendable, Identifiable {
    public var id: String
    var status: String?
    var submittedAt: String?
    public var data: BriefAnswers
    public var workspaceClientId: Int?
    public var state: LogoBrief.Status { status.flatMap(LogoBrief.Status.init) ?? .new }
    public var submitted: Date? { ErbilTime.moment(submittedAt) }
    public var brand: String { data[text: "brandNameEnglish"].trimmed.isEmpty ? "Untitled brand" : data[text: "brandNameEnglish"].trimmed }

    public var hasPictures: Bool { if case .list(let files)? = data.raw["uploadedLogos"] { !files.isEmpty } else { false } }

    /// Every part with an answer, the older fields last.
    public var parts: [QuestionPart] {
        let older = LogoBrief.older.filter(data.isAnswered)
        return LogoBrief.pages.flatMap(\.parts) + (older.isEmpty ? [] : [QuestionPart("More", "", older)])
    }
    public var text: String {
        ([brand] + parts.map { part in "\n\(part.title)\n" + part.questions.filter { data.isAnswered($0) }.map { "\($0.label)\n\(data.words($0))" }.joined(separator: "\n\n") })
            .joined(separator: "\n")
    }
}

public struct LogoNote: Decodable, Sendable, Identifiable {
    public var id: Int
    @Fallback<Blank> public var note: String
    var createdAt: String?
    enum CodingKeys: String, CodingKey { case id, note, createdAt = "created_at" }
    public var created: Date? { ErbilTime.moment(createdAt) }
}

/// A private address of the questionnaire for somebody without an account, opened with a PIN.
public struct FormLink: Decodable, Sendable, Identifiable {
    public var token: String
    public var slug: String?
    @Fallback<Blank> public var label: String
    var revokedAt: String?
    var pinExpiresAt: String?
    var linkExpiresAt: String?
    enum CodingKeys: String, CodingKey { case token, slug, label, revokedAt = "revoked_at", pinExpiresAt = "pin_expires_at", linkExpiresAt = "link_expires_at" }
    public var id: String { token }
    public var isRevoked: Bool { revokedAt != nil }
    public var pinEnds: Date? { ErbilTime.moment(pinExpiresAt) }
    public var linkEnds: Date? { ErbilTime.moment(linkExpiresAt) }
    public func state(_ now: Date = .now) -> String {
        if isRevoked { return "Revoked" }
        if let linkEnds, linkEnds <= now { return "Deactivated" }
        if let pinEnds, pinEnds <= now { return "PIN expired" }
        return "Active"
    }
    public func address(on site: URL) -> URL { site.appending(path: "logo-brief/form").appending(path: slug.flatMap { $0.isEmpty ? nil : $0 } ?? token) }
}

public struct Business: Decodable, Sendable, Identifiable, Hashable {
    public var id: Int
    public var name: String
    private enum CodingKeys: CodingKey { case id, name }
    /// The logo service gives the number as text.
    public init(from decoder: any Decoder) throws {
        let box = try decoder.container(keyedBy: CodingKeys.self)
        name = try box.decode(String.self, forKey: .name)
        if let number = try? box.decode(Int.self, forKey: .id) {
            id = number
        } else {
            guard let number = Int(try box.decode(String.self, forKey: .id)) else { throw DecodingError.dataCorruptedError(forKey: .id, in: box, debugDescription: "no number") }
            id = number
        }
    }
}

public extension Workspace {
    private struct Briefs: Decodable, Sendable { @Fallback<Empty<SubmittedLogoBrief>> var submissions: [SubmittedLogoBrief] }
    private struct BriefAnswer: Decodable, Sendable { var submission: SubmittedLogoBrief; @Fallback<Empty<LogoNote>> var notes: [LogoNote] }
    private struct Links: Decodable, Sendable { @Fallback<Empty<FormLink>> var links: [FormLink] }
    private struct Businesses: Decodable, Sendable { @Fallback<Empty<Business>> var clients: [Business] }

    func logoBriefs() async throws -> [SubmittedLogoBrief] { try await http.read(.logoBrief, "admin/submissions", as: Briefs.self).submissions }
    func logoBrief(_ id: String) async throws -> (brief: SubmittedLogoBrief, notes: [LogoNote]) {
        let answer = try await http.read(.logoBrief, "admin/submissions/\(id)", as: BriefAnswer.self)
        return (answer.submission, answer.notes)
    }
    func submitLogoBrief(_ answers: BriefAnswers) async throws { try await http.send(.logoBrief, "POST", "admin/submissions", ["data": .object(answers.tidy.raw)]) }
    func deleteLogoBrief(_ id: String) async throws { try await http.send(.logoBrief, "DELETE", "admin/submissions/\(id)") }
    func setLogoBrief(_ id: String, _ status: LogoBrief.Status) async throws {
        try await http.send(.logoBrief, "PATCH", "admin/submissions/\(id)/status", ["status": .string(status.rawValue)])
    }
    func linkLogoBrief(_ id: String, to business: Int?) async throws {
        try await http.send(.logoBrief, "PUT", "admin/submissions/\(id)/business", ["client_id": business.map(JSON.int) ?? .null])
    }
    func addNote(_ note: String, toLogoBrief id: String) async throws { try await http.send(.logoBrief, "POST", "admin/submissions/\(id)/notes", ["note": .string(note)]) }
    /// An address that shows this brief to whoever knows the password.
    func shareLogoBrief(_ id: String, password: String) async throws -> URL {
        struct Answer: Decodable { var url: String }
        let answer = try JSONDecoder().decode(Answer.self, from: try await http.send(.logoBrief, "POST", "admin/submissions/\(id)/share-link", ["password": .string(password)]))
        guard let url = http.resolve(answer.url) else { throw WorkspaceError.unreadable }
        return url
    }
    func businesses() async throws -> [Business] { try await http.read(.logoBrief, "admin/businesses", as: Businesses.self).clients }

    func formLinks() async throws -> [FormLink] { try await http.read(.logoBrief, "admin/form-links", as: Links.self).links }
    /// A new one without a token.
    func saveFormLink(_ token: String?, label: String, slug: String, pin: String, pinEnds: Date?, linkEnds: Date?) async throws {
        func time(_ date: Date?) -> JSON { date.map { .string($0.formatted(Date.ISO8601FormatStyle(includingFractionalSeconds: true))) } ?? .null }
        let body: [String: JSON] = ["label": .string(label), "slug": .string(slug), "pin": .string(pin), "pinExpiresAt": time(pinEnds), "linkExpiresAt": time(linkEnds)]
        try await http.send(.logoBrief, token == nil ? "POST" : "PATCH", "admin/form-links" + (token.map { "/\($0)" } ?? ""), body)
    }
    func endFormLink(_ link: FormLink, forGood: Bool) async throws { try await http.send(.logoBrief, "DELETE", "admin/form-links/\(link.token)" + (forGood ? "/permanent" : "")) }

    /// A brief that is not sent yet stays on the phone.
    func keepDraft(_ answers: BriefAnswers, of brief: String) { http.keep(answers, as: "draft-" + brief) }
    func draft(of brief: String) -> BriefAnswers? { http.kept("draft-" + brief) }
}
