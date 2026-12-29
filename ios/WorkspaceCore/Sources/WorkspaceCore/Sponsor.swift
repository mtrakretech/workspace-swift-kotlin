import Foundation

/// A paid campaign and what it brought in the chosen days.
public struct Campaign: Decodable, Sendable, Identifiable {
    public enum State: String, Sendable, CaseIterable {
        case running, inReview = "in_review", notDelivering = "not_delivering", error, paused, finished
        public var words: String {
            switch self {
            case .running: "Running"
            case .inReview: "In review"
            case .notDelivering: "Not delivering"
            case .error: "Error"
            case .paused: "Paused"
            case .finished: "Finished"
            }
        }
    }
    public struct Owner: Decodable, Sendable { @Fallback<Blank> public var name: String; public var logo: String? }
    public struct Budget: Decodable, Sendable {
        @Fallback<Blank> public var type: String
        public var amount: Double?
        public var plannedTotal: Double?
        var source: String?
        var fetchedAt: String?
        enum CodingKeys: String, CodingKey { case type, amount, plannedTotal = "planned_total", source, fetchedAt = "fetched_at" }
        /// Not checked just now, but the last value that was saved.
        public var isSaved: Bool { source == "saved_snapshot" }
        public var saved: Date? { ErbilTime.moment(fetchedAt) }
    }
    public struct Issue: Decodable, Sendable { public var summary: String?; public var message: String? }

    public var id: String
    @Fallback<Blank> public var name: String
    @Fallback<Blank> var status: String
    public var spend: Double?
    public var impressions: Double?
    public var clicks: Double?
    public var results: Double?
    public var resultType: String?
    public var costPerResult: Double?
    var start: String?
    var end: String?
    public var client: Owner?
    public var budget: Budget?
    @Fallback<Empty<Issue>> public var issues: [Issue]
    public var reach: Double?
    public var linkClicks: Double?
    public var messages: Double?
    public var engagement: Double?
    public var objective: String?
    public var business: String?
    public var page: String?
    public var instagram: String?
    public var adAccount: String?
    enum CodingKeys: String, CodingKey {
        case id, name, status, spend, impressions, clicks, results, resultType = "result_type", costPerResult = "cost_per_result", start, end, client, budget, issues, reach,
            linkClicks = "link_clicks", messages, engagement = "post_engagement", objective, business, page, instagram, adAccount = "ad_account_id"
    }

    public var state: State? { State(rawValue: status) }
    public var starts: Date? { ErbilTime.moment(start) }
    public var ends: Date? { ErbilTime.moment(end) }
    public var problem: String {
        issues.map { [$0.summary, $0.message].compactMap(\.self).filter { !$0.isEmpty }.joined(separator: " ") }.filter { !$0.isEmpty }.joined(separator: " · ")
    }

    /// How much of its time has passed, while it runs.
    public func part(_ now: Date) -> Double? {
        guard state == .running, let starts, let ends, ends > starts, ends > now else { return nil }
        return min(1, max(0, now.timeIntervalSince(starts) / ends.timeIntervalSince(starts)))
    }
}

/// `link_clicks` becomes "link clicks", and one of them a "link click".
public enum ResultWords {
    public static func many(_ type: String?) -> String { (type.flatMap { $0.isEmpty ? nil : $0 } ?? "results").replacingOccurrences(of: "_", with: " ") }
    public static func one(_ type: String?) -> String { let words = many(type); return words.hasSuffix("s") ? String(words.dropLast()) : words }
}

public struct CampaignPage: Decodable, Sendable {
    @Fallback<Empty<Campaign>> public var campaigns: [Campaign]
    var fetchedAt: String?
    @Fallback<No> public var stale: Bool
    enum CodingKeys: String, CodingKey { case campaigns, fetchedAt = "fetched_at", stale }
    public var fetched: Date? { ErbilTime.moment(fetchedAt) }

    public struct Client: Sendable, Hashable, Identifiable { public var name: String; public var logo: String?; public var id: String { name } }
    public var clients: [Client] {
        var known: [String: Client] = [:]
        for one in campaigns {
            if let client = one.client, !client.name.isEmpty, known[client.name]?.logo == nil { known[client.name] = Client(name: client.name, logo: client.logo) }
        }
        return known.values.sorted { $0.name.localizedStandardCompare($1.name) == .orderedAscending }
    }
}

public enum CampaignOrder: String, CaseIterable, Sendable, Identifiable {
    case newest = "Newest", ending = "Ending soon", spend = "Most spend", results = "Most results", cheap = "Lowest cost", costly = "Highest cost", seen = "Most seen", name =
        "Name A–Z"
    public var id: String { rawValue }

    /// Campaigns without a value always go last.
    public func sort(_ all: [Campaign], now: Date = .now) -> [Campaign] {
        if self == .name { return all.sorted { $0.name.localizedStandardCompare($1.name) == .orderedAscending } }
        func value(_ one: Campaign) -> Double? {
            switch self {
            case .newest: one.starts?.timeIntervalSince1970
            case .ending: one.ends.flatMap { $0 > now ? $0.timeIntervalSince1970 : nil }
            case .spend: one.spend
            case .results: one.results
            case .cheap, .costly: one.costPerResult
            case .seen: one.impressions
            case .name: nil
            }
        }
        let isRising = self == .ending || self == .cheap
        return all.enumerated().sorted { left, right in
            switch (value(left.element), value(right.element)) {
            case (nil, nil): left.offset < right.offset
            case (nil, _): false
            case (_, nil): true
            case (let one?, let two?): one == two ? left.offset < right.offset : (one < two) == isRising
            }
        }.map(\.element)
    }
}

public struct CampaignSums: Sendable, Equatable {
    public struct Kind: Sendable, Equatable, Identifiable { public var type: String; public var count: Double; public var spend: Double; public var id: String { type } }
    public var spend = 0.0
    public var impressions = 0.0
    public var clicks = 0.0
    public var kinds: [Kind] = []
    public init(_ all: [Campaign]) {
        for one in all {
            (spend, impressions, clicks) = (spend + (one.spend ?? 0), impressions + (one.impressions ?? 0), clicks + (one.clicks ?? 0))
            guard let type = one.resultType, let count = one.results else { continue }
            if let place = kinds.firstIndex(where: { $0.type == type }) {
                (kinds[place].count, kinds[place].spend) = (kinds[place].count + count, kinds[place].spend + (one.spend ?? 0))
            } else {
                kinds.append(Kind(type: type, count: count, spend: one.spend ?? 0))
            }
        }
        kinds = kinds.filter { $0.count > 0 }.sorted { $0.spend > $1.spend }
    }
}

public enum SponsorSpan: String, CaseIterable, Sendable, Identifiable {
    case today = "Today", yesterday = "Yesterday", thisWeek = "This week", last7 = "Last 7 days", thisMonth = "This month", last30 = "Last 30 days", all = "Maximum"
    public var id: String { rawValue }
    public func days(_ today: Day) -> (from: Day, to: Day) {
        switch self {
        case .today: (today, today)
        case .yesterday: (today.adding(days: -1), today.adding(days: -1))
        // The week of the reports starts on Monday.
        case .thisWeek: (today.adding(days: -((ErbilTime.calendar.component(.weekday, from: today.start) + 5) % 7)), today)
        case .last7: (today.adding(days: -6), today)
        case .thisMonth: (Day(today.year, today.month, 1), today)
        case .last30: (today.adding(days: -29), today)
        case .all: (Day(2000, 1, 1), today)
        }
    }
}

public struct CampaignReport: Decodable, Sendable {
    public struct Daily: Decodable, Sendable, Identifiable {
        @Fallback<Blank> var date: String
        public var spend: Double?
        public var impressions: Double?
        public var clicks: Double?
        public var linkClicks: Double?
        enum CodingKeys: String, CodingKey { case date, spend, impressions, clicks, linkClicks = "link_clicks" }
        public var id: String { date }
        public var day: Day? { Day(date) }
    }
    public var campaign: Campaign
    @Fallback<Empty<Daily>> public var daily: [Daily]
}

public struct SponsorSettings: Decodable, Sendable {
    @Fallback<Blank> public var address: String
    @Fallback<No> public var hasKey: Bool
    enum CodingKeys: String, CodingKey { case address = "base_url", hasKey = "key_set" }
}
public struct SponsorCheck: Decodable, Sendable {
    public struct Step: Decodable, Sendable, Identifiable {
        @Fallback<Blank> public var step: String; @Fallback<No> public var passed: Bool; public var error: String?; public var count: Int?; public var id: String { step }
    }
    @Fallback<No> public var connected: Bool
    @Fallback<Empty<Step>> public var results: [Step]
}
public struct SponsorClient: Decodable, Sendable, Identifiable {
    public var id: Int
    @Fallback<Blank> public var name: String
    @Fallback<Blank> public var email: String
    public var clientName: String?
    public var logo: String?
    public var avatar: String?
    enum CodingKeys: String, CodingKey { case id, name, email, clientName = "client_name", logo = "logo_url", avatar = "avatar_url" }
}
public struct SponsorPages: Decodable, Sendable {
    public struct Page: Decodable, Sendable, Identifiable {
        @Fallback<Blank> public var id: String; @Fallback<Blank> public var name: String; public var instagram: String?;
        enum CodingKeys: String, CodingKey { case id = "page_id", name = "page", instagram }
    }
    @Fallback<Empty<Page>> public var pages: [Page]
    @Fallback<Empty<String>> public var selected: [String]
}

public extension Workspace {
    func campaigns(from: Day, to: Day, fresh: Bool) async throws -> CampaignPage {
        try await http.get("workspace/meta-ads/campaigns", query: ["since": "\(from)", "until": "\(to)", "fresh": fresh ? "1" : nil])
    }
    func campaign(_ id: String, from: Day, to: Day, fresh: Bool) async throws -> CampaignReport {
        try await http.get("workspace/meta-ads/report", query: ["campaign_id": id, "since": "\(from)", "until": "\(to)", "fresh": fresh ? "1" : nil])
    }
    func sponsorSettings() async throws -> SponsorSettings { try await http.get("workspace/meta-ads/settings") }
    /// Without a new key the saved one stays.
    func saveSponsorSettings(address: String, key: String) async throws {
        try await http.post("workspace/meta-ads/settings", ["base_url": .string(address), "api_key": .string(key)])
    }
    func checkSponsor() async throws -> SponsorCheck { try JSONDecoder().decode(SponsorCheck.self, from: try await http.post("workspace/meta-ads/test")) }
    private struct Clients: Decodable, Sendable { @Fallback<Empty<SponsorClient>> var users: [SponsorClient] }
    func sponsorClients() async throws -> [SponsorClient] { try await http.get("workspace/meta-ads/clients", as: Clients.self).users }
    func sponsorPages(of user: Int) async throws -> SponsorPages { try await http.get("workspace/meta-ads/users/\(user)") }
    func saveSponsorPages(_ pages: [String], of user: Int) async throws { try await http.post("workspace/meta-ads/users/\(user)", ["page_ids": .list(pages.map(JSON.string))]) }
}
