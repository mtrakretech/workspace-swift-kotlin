import Foundation

/// The Monthly Report as its own service keeps it: one saved document with every client and every post in it.
/// What this app does not know in it stays as it was when it is saved again.
public struct ReportStudio: Sendable, Equatable {
    public enum Channel: String, CaseIterable, Identifiable, Sendable {
        case instagram, tiktok, facebook
        public var id: String { rawValue }
        public var title: String {
            switch self {
            case .instagram: "Instagram";
            case .tiktok: "TikTok";
            case .facebook: "Facebook"
            }
        }
        var hosts: [String] {
            switch self {
            case .instagram: ["instagram.com"];
            case .tiktok: ["tiktok.com"];
            case .facebook: ["facebook.com", "fb.com"]
            }
        }
        public var usualSource: String {
            switch self {
            case .instagram: "apify/instagram-scraper";
            case .tiktok: "clockworks/tiktok-scraper";
            case .facebook: "apify/facebook-posts-scraper"
            }
        }

        /// The address of a profile or a post on this channel.
        public func owns(_ address: String) -> Bool {
            guard let host = URL(string: address)?.host()?.lowercased() else { return false }
            return hosts.contains { host == $0 || host.hasSuffix("." + $0) }
        }
    }

    public enum Kind: String, CaseIterable, Sendable { case image = "Image", carousel = "Carousel", reel = "Reel" }

    /// One published post.
    public struct Post: Identifiable, Sendable, Equatable {
        var raw: [String: JSON]
        public var id: String { key.isEmpty ? "\(channel?.rawValue ?? "")-\(raw["code"].words)-\(raw["date"].words)" : key }
        public var channel: Channel? { Channel(rawValue: raw["platform"].words.lowercased()) }
        public var moment: Date? { ErbilTime.moment(raw["date"].words) }
        public var day: Day? { moment.map(Day.init(at:)) }
        public var address: String { raw["url"].words }
        public var kind: Kind {
            let type = raw["type"].words.lowercased()
            return type.contains("carousel") || type.contains("sidecar") ? .carousel : type.contains("reel") || type.contains("video") ? .reel : .image
        }
        /// The places its picture can be read from, the best one first.
        public var pictures: [String] {
            var seen = Set<String>()
            return ([raw["image"].words] + raw["imageAlternatives"].items.map(\.words)).filter { isMedia($0) && seen.insert($0).inserted }
        }
        var key: String { ReportStudio.key(address) }
    }

    public struct Counts: Sendable, Equatable, Decodable {
        public var designs = 0, reels = 0
        public init(designs: Int = 0, reels: Int = 0) { (self.designs, self.reels) = (designs, reels) }
        private enum Keys: String, CodingKey { case designs, reels }
        public init(from decoder: any Decoder) throws {
            let box = try decoder.container(keyedBy: Keys.self)
            func number(_ key: Keys) -> Int { (try? box.decode(Int.self, forKey: key)) ?? (try? box.decode(String.self, forKey: key)).flatMap(Int.init) ?? 0 }
            self.init(designs: number(.designs), reels: number(.reels))
        }
        init?(_ json: JSON?) {
            guard case .object(let raw)? = json else { return nil }
            self.init(designs: raw["designs"].number ?? 0, reels: raw["reels"].number ?? 0)
        }
        var json: JSON { .object(["designs": .int(designs), "reels": .int(reels)]) }
    }

    public struct Client: Identifiable, Sendable, Equatable {
        public internal(set) var raw: [String: JSON]
        public var id: String { raw["id"].words }
        public var name: String {
            get { raw["name"].words.isEmpty ? "Unnamed client" : raw["name"].words }
            set { raw["name"] = .string(newValue) }
        }
        public var handle: String {
            get { raw["handle"].words }
            set { raw["handle"] = .string(newValue) }
        }
        /// The client in the calendar that this report belongs to.
        public var calendarId: String { raw["calendarId"].words }
        public var posts: [Post] {
            get { raw["posts"].items.compactMap(\.object).map(Post.init(raw:)) }
            set { raw["posts"] = .list(newValue.map { .object($0.raw) }) }
        }
        public var recovery: [String] {
            get { raw["extraPostUrls"].items.map(\.words) }
            set { raw["extraPostUrls"] = .list(newValue.map(JSON.string)) }
        }
        public var excluded: [String] {
            get { raw["excludedPostUrls"].items.map(\.words) }
            set { raw["excludedPostUrls"] = .list(newValue.map(JSON.string)) }
        }
        public var fetched: Date? { ErbilTime.moment(raw["lastSynced"].words) }
        public var problem: String? { raw["syncStatus"].words == "error" ? raw["syncError"].words : nil }
        /// Words for the first page, written on the website.
        public var note: String? {
            raw["showReportNote"] == .bool(true) && !raw["reportNote"].words.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? raw["reportNote"].words : nil
        }

        public subscript(channel: Channel) -> String {
            get { if case .object(let all)? = raw["platforms"], !all[channel.rawValue].words.isEmpty { all[channel.rawValue].words } else { raw[channel.rawValue].words } }
            set {
                var all: [String: JSON] = if case .object(let all)? = raw["platforms"] { all } else { [:] }
                all[channel.rawValue] = .string(newValue)
                raw["platforms"] = .object(all)
            }
        }
        /// The channels to read posts from. Without an Instagram profile nothing is read, as on the website.
        public func sources(_ channels: [Channel]) -> [(channel: Channel, address: String)] {
            guard Channel.instagram.owns(self[.instagram]) else { return [] }
            return channels.compactMap { one in one.owns(self[one]) ? (one, self[one]) : nil }
        }
        func target(_ month: String) -> Counts? {
            if case .object(let months)? = raw["packageMonths"], let own = Counts(months[month]) { return own }
            return Counts(raw["package"])
        }
    }

    public struct Settings: Sendable, Equatable {
        public internal(set) var raw: [String: JSON]
        public var agency: String {
            get { raw["agency"].words.isEmpty ? "VIOLA AGENCY" : raw["agency"].words }
            set { raw["agency"] = .string(newValue.isEmpty ? "VIOLA AGENCY" : newValue) }
        }
        public var isWeekly: Bool {
            get { raw["reportFrequency"] == .string("weekly") }
            set { raw["reportFrequency"] = .string(newValue ? "weekly" : "monthly") }
        }
        public var channels: [Channel] {
            get { let chosen = raw["reportPlatforms"].items.compactMap { Channel(rawValue: $0.words) }; return chosen.isEmpty ? Channel.allCases : chosen }
            set { raw["reportPlatforms"] = .list(newValue.map { .string($0.rawValue) }) }
        }
        public var most: Int {
            get { min(1000, max(1, raw["resultsLimit"].number ?? 1000)) }
            set { raw["resultsLimit"] = .int(min(1000, max(1, newValue))) }
        }
        /// The day the posts were read last, as the report prints it.
        public var checked: String {
            get { raw["checked"].words }
            set { raw["checked"] = .string(newValue) }
        }
        public var from: Day? { Day(raw["dateFrom"].words) }
        public var to: Day? { Day(raw["dateTo"].words) }

        public subscript(source channel: Channel) -> String {
            get { if case .object(let all)? = raw["apifyActors"], !all[channel.rawValue].words.isEmpty { all[channel.rawValue].words } else { channel.usualSource } }
            set {
                var all: [String: JSON] = if case .object(let all)? = raw["apifyActors"] { all } else { [:] }
                all[channel.rawValue] = .string(newValue.isEmpty ? channel.usualSource : newValue)
                raw["apifyActors"] = .object(all)
            }
        }

        public mutating func choose(from: Day?, to: Day?, isWholeMonth: Bool = false) {
            (raw["dateFrom"], raw["dateTo"]) = (.string(from?.description ?? ""), .string(to?.description ?? ""))
            raw["month"] = .string((from ?? to).map { String($0.description.prefix(7)) } ?? "")
            raw["dateRangeAuto"] = .bool(isWholeMonth)
        }
        public mutating func choose(month: Month) { choose(from: month.first, to: month.last, isWholeMonth: true) }
        /// The agency's reporting week goes from Saturday to Friday.
        public mutating func choose(weekOf day: Day) { let first = day.adding(days: -(day.weekday % 7)); choose(from: first, to: first.adding(days: 6)) }

        /// `December 2026`, `Weekly · Dec 26, 2026 – Jan 1, 2027`, or the two days.
        public var period: String {
            if isWeekly { return "Weekly · " + range }
            guard let from, let to else { return from == nil && to == nil ? "All fetched dates" : range }
            return Month(of: from) == Month(of: to) ? "\(Self.monthNames[from.month - 1]) \(from.year)" : range
        }
        public var range: String {
            switch (from, to) {
            case (let from?, let to?): "\(Self.words(from)) – \(Self.words(to))"
            case (let from?, nil): "From \(Self.words(from))"
            case (nil, let to?): "Through \(Self.words(to))"
            default: "All fetched dates"
            }
        }
        /// The month in the name of the finished file.
        var shortPeriod: String { isWeekly ? period : (from ?? to).map { Self.monthNames[$0.month - 1] } ?? "All dates" }
        static let monthNames = ["January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December"]
        static func words(_ day: Day) -> String { "\(monthNames[day.month - 1].prefix(3)) \(day.day), \(day.year)" }
    }

    var raw: [String: JSON]
    public var clients: [Client]
    public var settings: Settings

    /// A file that somebody chose. Nil when it is no report.
    public init?(file: Data) {
        guard let json = try? JSONDecoder().decode(JSON.self, from: file), case .object(let all) = json, all["settings"]?.object != nil, case .list(let clients)? = all["clients"],
            clients.allSatisfy({ !($0.object?["id"].words ?? "").isEmpty })
        else { return nil }
        self.init(json)
    }
    public var file: Data {
        let writer = JSONEncoder()
        writer.outputFormatting = [.prettyPrinted, .sortedKeys, .withoutEscapingSlashes]
        return (try? writer.encode(json)) ?? Data()
    }

    public init(_ json: JSON?) {
        raw = if case .object(let all)? = json { all } else { [:] }
        clients = raw["clients"].items.compactMap(\.object).map(Client.init(raw:))
        settings = Settings(raw: raw["settings"]?.object ?? [:])
        if settings.raw["dateFrom"] == nil, settings.raw["dateTo"] == nil {
            settings.choose(month: Month(settings.raw["month"].words) ?? .now)
        }
        if raw["mode"] == nil { raw["mode"] = .string("multi") }
    }

    public var json: JSON {
        var all = raw
        (all["clients"], all["settings"]) = (.list(clients.map { .object($0.raw) }), .object(settings.raw))
        return .object(all)
    }

    // MARK: The report

    /// The posts of a client that belong in the report: the chosen days and channels, without the ones left out.
    public func posts(of client: Client) -> [Post] {
        let channels = Set(settings.channels), excluded = Set(client.excluded.map(Self.key).filter { !$0.isEmpty }), from = settings.from, to = settings.to
        return client.posts.filter { post in
            guard let day = post.day, let channel = post.channel, channels.contains(channel) else { return false }
            return !excluded.contains(post.key) && (from.map { day >= $0 } ?? true) && (to.map { day <= $0 } ?? true)
        }
    }

    public struct Package: Sendable, Equatable {
        /// A carousel is one published design.
        public var published: Counts
        /// The monthly package, or in a weekly report what the calendar has planned for these days.
        public var target: Counts?
    }

    public func package(of client: Client, posts: [Post], plans: [ReportPlan]) -> Package {
        let reels = posts.count { $0.kind == .reel }
        var target: Counts?
        if settings.isWeekly {
            if let from = settings.from, let to = settings.to, let plan = plans.first(where: { $0.id == client.calendarId }) {
                target = plan.schedule.reduce(into: Counts()) { sum, one in
                    guard let day = Day(one.key), day >= from, day <= to else { return }
                    (sum.designs, sum.reels) = (sum.designs + one.value.designs, sum.reels + one.value.reels)
                }
            }
        } else {
            target = client.target(String((settings.to ?? settings.from ?? Day(at: .now)).description.prefix(7)))
        }
        return Package(published: Counts(designs: posts.count - reels, reels: reels), target: target)
    }

    public func fileName(_ client: Client?) -> String {
        "\(client?.name ?? "Multi Client") and Viola Agency - \(settings.shortPeriod)"
    }

    // MARK: The calendar's clients

    /// Every client of the calendar has a report. One that was made here before is found again by its link, or by its
    /// name when only one client has that name.
    public mutating func take(_ plans: [ReportPlan]) {
        func name(_ text: String) -> String { text.split(whereSeparator: \.isWhitespace).joined(separator: " ").lowercased() }
        let counts = Dictionary(grouping: plans, by: { name($0.name) }).mapValues(\.count), reserved = Set(plans.compactMap(\.reportId))
        var claimed = Set<String>()
        for plan in plans where !plan.id.isEmpty && plan.id.allSatisfy(\.isNumber) && !plan.name.isEmpty {
            var place =
                clients.firstIndex { plan.reportId != nil && $0.id == plan.reportId } ?? clients.firstIndex { $0.calendarId == plan.id }
                ?? clients.firstIndex { $0.id == "calendar-\(plan.id)" }
            if place == nil, plan.linksItself, plan.reportId == nil, counts[name(plan.name)] == 1 {
                let same = clients.indices.filter {
                    clients[$0].calendarId.isEmpty && !reserved.contains(clients[$0].id) && !claimed.contains(clients[$0].id) && name(clients[$0].name) == name(plan.name)
                }
                if same.count == 1 { place = same[0] }
            }
            if place == nil {
                clients.append(Self.newClient(id: "calendar-\(plan.id)", name: plan.name))
                place = clients.count - 1
            }
            guard let place else { continue }
            clients[place].raw["calendarId"] = .string(plan.id)
            clients[place].raw["package"] = plan.package?.json ?? .null
            clients[place].raw["packageMonths"] = .object(plan.packageMonths.mapValues(\.json))
            claimed.insert(clients[place].id)
        }
    }

    public static func newClient(id: String = UUID().uuidString.lowercased(), name: String) -> Client {
        Client(raw: [
            "id": .string(id), "name": .string(name), "calendarId": .string(""), "handle": .string(""),
            "platforms": .object(["instagram": .string(""), "tiktok": .string(""), "facebook": .string("")]),
            "posts": .list([]), "extraPostUrls": .list([]), "excludedPostUrls": .list([]), "reportNote": .string(""), "showReportNote": .bool(false), "lastSynced": .string(""),
            "syncStatus": .string("never"), "syncError": .string("")
        ])
    }

    // MARK: Addresses

    /// What a post's address says about it, so the same post is known again behind any form of its address.
    public static func key(_ address: String) -> String {
        guard let parts = URLComponents(string: address.trimmingCharacters(in: .whitespacesAndNewlines)), parts.scheme == "https" || parts.scheme == "http",
            let host = parts.host?.lowercased()
        else { return "" }
        let path = parts.path.split(separator: "/").map(String.init), below = { (site: String) in host == site || host.hasSuffix("." + site) }
        if below("instagram.com") {
            // A profile's name can stand in front of it.
            guard let at = path.firstIndex(where: { ["p", "reel", "tv"].contains($0.lowercased()) }), path.indices.contains(at + 1), path.count == at + 2 else { return "" }
            return "instagram:" + path[at + 1].lowercased()
        }
        if below("tiktok.com") {
            guard let at = path.firstIndex(where: { $0.lowercased() == "video" }), at > 0, path[at - 1].hasPrefix("@"), path.indices.contains(at + 1) else { return "" }
            let number = path[at + 1].prefix(while: \.isNumber)
            return number.isEmpty ? "" : "tiktok:\(number)"
        }
        if below("facebook.com") || below("fb.com") {
            let named = ["fbid", "story_fbid", "v", "video_id"].compactMap { name in parts.queryItems?.first { $0.name == name }?.value }.first { !$0.isEmpty }
            if let named { return "facebook:" + named.lowercased() }
            guard let at = path.firstIndex(where: { ["reel", "videos", "posts", "v", "p"].contains($0.lowercased()) }), path.indices.contains(at + 1) else { return "" }
            return "facebook:" + path[at + 1].lowercased()
        }
        return ""
    }

    public static func isInstagramPost(_ address: String) -> Bool { key(address).hasPrefix("instagram:") }

    /// `@name` from a profile's address.
    public static func handle(_ address: String, name: String) -> String {
        guard let path = URL(string: address)?.path().split(separator: "/").map(String.init), URL(string: address)?.host() != nil else {
            return name.isEmpty ? "" : "@" + name.lowercased()
        }
        let value = (path.first { $0.hasPrefix("@") } ?? path.first ?? name.split(whereSeparator: \.isWhitespace).joined(separator: "_")).drop { $0 == "@" }
        return value.isEmpty ? "" : "@\(value)"
    }

    // MARK: What the source answered

    /// The question for one profile, or for one post that the profile's list leaves out.
    static func question(_ channel: Channel, _ address: String, most: Int, from: Day?, isPost: Bool = false) -> [String: JSON] {
        switch channel {
        case .instagram:
            var all: [String: JSON] = ["directUrls": .list([.string(address)]), "resultsType": .string("posts"), "resultsLimit": .int(isPost ? 1 : most)]
            if let from, !isPost { all["onlyPostsNewerThan"] = .string(from.description) }
            return all
        case .tiktok:
            let profile = URL(string: address)?.path().split(separator: "/").first { $0.hasPrefix("@") }?.dropFirst() ?? ""
            return [
                "profiles": .list([.string(String(profile))]), "startUrls": .list([.object(["url": .string(address)])]), "resultsPerPage": .int(most),
                "shouldDownloadVideos": .bool(false), "shouldDownloadCovers": .bool(true)
            ]
        case .facebook: return ["startUrls": .list([.object(["url": .string(address)])]), "resultsLimit": .int(most)]
        }
    }

    /// Turns the items of a source into posts. Every source names the same things differently.
    static func posts(from items: [JSON], channel: Channel) -> [Post] {
        var all: [[String: JSON]] = []
        for case .object(let item) in items {
            let inner = [item["latestPosts"], item["posts"]].compactMap { if case .list(let list)? = $0 { list } else { nil } }.first
            if let inner { for case .object(let post) in inner { all.append(post) } } else { all.append(item) }
        }
        return all.compactMap { item in
            func first(_ names: String...) -> JSON? { names.lazy.compactMap { item[$0] }.first { !$0.isNothing } }
            func inside(_ name: String, _ key: String) -> JSON? { if case .object(let one)? = item[name] { one[key] } else { nil } }
            guard let date = moment(first("timestamp", "createTimeISO", "createTime", "created_time", "publishedAt", "date", "time")) else { return nil }
            var candidates: [JSON?]
            if channel == .tiktok {
                candidates = ["coverUrl", "cover", "originCover", "dynamicCover"].map { item[$0] }
                candidates += [inside("videoMeta", "coverUrl"), inside("videoMeta", "cover"), inside("video", "coverUrl"), inside("video", "originCover")]
                candidates += ["thumbnailUrl", "videoThumbnail", "imageUrl", "displayUrl"].map { item[$0] }
            } else {
                candidates = ["displayUrl", "permalink_url", "full_picture", "fullPicture", "image", "imageUrl", "thumbnail", "thumbnailUrl", "coverUrl", "cover"].map { item[$0] }
                candidates += [inside("videoMeta", "coverUrl"), item["picture"]]
                candidates += item["images"].items.map(Optional.some)
                candidates += item["carouselImages"].items.map(Optional.some)
                candidates += buried(.object(item.filter { $0.key != "profile" }), under: "", depth: 0)
            }
            let addresses = candidates.compactMap { $0.map(place) }.filter { !$0.isEmpty }
            var seen = Set<String>()
            let pictures = addresses.filter { isMedia($0) && seen.insert($0).inserted }
            let page = addresses.first { Channel.facebook.owns($0) && !key($0).isEmpty } ?? ""
            let link = first("url", "postUrl", "permalink", "permalinkUrl", "permalink_url", "link", "webVideoUrl").map(place) ?? page
            let type = first("type", "contentType", "mediaType").words.lowercased(), product = item["productType"].words
            let kind: Kind =
                type.contains("sidecar") || type.contains("carousel") || product == "carousel_container" ? .carousel : type.contains("video") || product == "clips" ? .reel : .image
            var raw: [String: JSON] = [
                "id": first("id", "postId", "post_id", "awemeId") ?? .string(""), "platform": .string(channel.rawValue), "date": .string(iso(date)), "type": .string(kind.rawValue),
                "carouselSlideCount": kind == .carousel ? slides(item) : .null,
                "likes": .int(first("likesCount", "likes_count", "diggCount", "likes").number ?? 0),
                "comments": .int(first("commentsCount", "comments_count", "commentCount", "comments").number ?? 0),
                "code": first("shortCode", "shortcode", "code", "id", "postId", "post_id") ?? .string(""), "image": .string(pictures.first ?? ""),
                "imageAlternatives": .list(pictures.prefix(8).map(JSON.string)),
                "url": .string(link)
            ]
            raw["mediaStatus"] = .string(!pictures.isEmpty ? "direct" : page.isEmpty ? "unavailable" : "facebook-post")
            return Post(raw: raw)
        }
    }

    /// The new posts and the ones from before: a public list can leave out older posts that were there last time.
    static func joined(_ new: [Post], _ old: [Post]) -> [Post] {
        var seen = Set<String>()
        return (new + old).filter { seen.insert($0.address.isEmpty ? $0.id : $0.address).inserted }.sorted { ($0.moment ?? .distantPast) > ($1.moment ?? .distantPast) }
    }

    private static func moment(_ value: JSON?) -> Date? {
        switch value {
        case .int(let number)?: Date(timeIntervalSince1970: Double(number < 100_000_000_000 ? number : number / 1000))
        case .number(let number)?: Date(timeIntervalSince1970: number < 100_000_000_000 ? number : number / 1000)
        case .string(let text)?: ErbilTime.moment(text)
        default: nil
        }
    }
    static func iso(_ date: Date) -> String { date.formatted(Date.ISO8601FormatStyle(includingFractionalSeconds: true)) }
    private static func place(_ value: JSON) -> String {
        if case .object(let one) = value { return ["url", "src", "source", "uri"].lazy.map { one[$0].words }.first { !$0.isEmpty } ?? "" }
        return value.words.trimmingCharacters(in: .whitespacesAndNewlines)
    }
    private static let pictureNames = ["image", "photo", "picture", "thumbnail", "cover", "media", "attachment", "display"]
    private static func buried(_ value: JSON, under name: String, depth: Int) -> [JSON?] {
        guard depth <= 6 else { return [] }
        return switch value {
        case .string: pictureNames.contains { name.lowercased().contains($0) } ? [value] : []
        case .list(let all): all.flatMap { buried($0, under: name, depth: depth + 1) }
        case .object(let all): all.sorted { $0.key < $1.key }.flatMap { buried($0.value, under: name.isEmpty ? $0.key : "\(name).\($0.key)", depth: depth + 1) }
        default: []
        }
    }
    private static func slides(_ item: [String: JSON]) -> JSON {
        if let count = ["carouselSlideCount", "childPostsCount", "carouselMediaCount", "media_count"].lazy.compactMap({ item[$0].number }).first(where: { $0 > 0 }) {
            return .int(count)
        }
        return ["childPosts", "carouselMedia", "carouselImages", "children"].lazy.map { item[$0].items.count }.first { $0 > 0 }.map(JSON.int) ?? .null
    }
}

/// A picture's own address, not the page it is on.
private func isMedia(_ address: String) -> Bool {
    guard let url = URL(string: address), url.scheme == "https" || url.scheme == "http", url.host()?.isEmpty == false else { return false }
    return !ReportStudio.Channel.allCases.contains { $0.owns(address) }
}

/// A client of the calendar with its package and what is planned for each day.
public struct ReportPlan: Decodable, Identifiable, Sendable {
    public private(set) var id: String
    @Fallback<Blank> public private(set) var name: String
    public var reportId: String?
    private var autoLink: Bool?
    public var package: ReportStudio.Counts?
    @PhpMap public private(set) var schedule: [String: ReportStudio.Counts]
    @PhpMap public private(set) var packageMonths: [String: ReportStudio.Counts]
    var linksItself: Bool { autoLink ?? true }
}

/// What people without the whole tool see: the published posts of their own clients.
public struct PublishedReport: Decodable, Identifiable, Sendable {
    public struct Post: Decodable, Sendable, Equatable {
        public var date: String?, platform: String?, type: String?, url: String?
        public var channel: ReportStudio.Channel? { platform.flatMap { ReportStudio.Channel(rawValue: $0.lowercased()) } }
        public var day: Day? { Day(date) }
        public var isReel: Bool { type?.lowercased() == "reel" }
    }
    public private(set) var id: String
    @Fallback<Blank> public private(set) var name: String
    @Fallback<Empty<Post>> public private(set) var posts: [Post]
    @Fallback<Empty<String>> public private(set) var excludedPostUrls: [String]

    public init(id: String, name: String, posts: [Post], excluded: [String]) { (self.id, self.name, self.posts, excludedPostUrls) = (id, name, posts, excluded) }

    public func posts(in month: Month) -> [Post] {
        let excluded = Set(excludedPostUrls)
        return posts.filter { post in post.day.map(Month.init(of:)) == month && !excluded.contains(post.url ?? "") }
    }

    /// The posts as a table for a spreadsheet. A text that a spreadsheet would run as a formula gets a mark in front.
    public static func table(_ posts: [Post]) -> String {
        func cell(_ text: String) -> String {
            let risky = text.first.map { "=+-@\t\r\n".contains($0) } == true
            return "\"\(risky ? "'" : "")\(text.replacingOccurrences(of: "\"", with: "\"\""))\""
        }
        let rows = [["Date", "Platform", "Type", "URL"]] + posts.map { [$0.day?.description ?? "", $0.platform ?? "", $0.type ?? "", $0.url ?? ""] }
        return rows.map { $0.map(cell).joined(separator: ",") }.joined(separator: "\n")
    }
}

extension Workspace {
    private struct StudioAnswer: Decodable, Sendable { var workspace: JSON? }
    private struct Plans: Decodable, Sendable { @Fallback<Empty<ReportPlan>> var clients: [ReportPlan] }
    private struct Published: Decodable, Sendable { @Fallback<Empty<PublishedReport>> var reports: [PublishedReport] }

    public func reportStudio() async throws -> ReportStudio {
        let answer: StudioAnswer = try await http.read(.monthlyReport, "workspace")
        return ReportStudio(answer.workspace)
    }

    public func reportPlans() async throws -> [ReportPlan] {
        let answer: Plans = try await http.get("workspace/report-catalog")
        return answer.clients
    }

    /// The whole report is saved in one piece, so the change is made to what is there at this moment. The calendar's
    /// clients go in with it: a new one is not saved yet.
    @discardableResult
    public func changeReport(_ plans: [ReportPlan], _ change: @Sendable (inout ReportStudio) -> Void) async throws -> ReportStudio {
        var studio = try await reportStudio()
        studio.take(plans)
        change(&studio)
        _ = try await http.call(.monthlyReport, "POST", "workspace", body: JSONEncoder().encode(studio.json), type: "application/json")
        return studio
    }

    /// Puts another whole document in its place.
    public func replaceReport(_ studio: ReportStudio) async throws {
        _ = try await http.call(.monthlyReport, "POST", "workspace", body: JSONEncoder().encode(studio.json), type: "application/json")
    }

    /// The published posts of the clients that this person looks after. For Viola's own staff the server gives the whole
    /// document instead of this list.
    public func publishedReports(_ access: Access) async throws -> [PublishedReport] {
        if access.isAdmin || access.isStaff {
            async let studio = reportStudio(), plans = reportPlans()
            let active = Set(try await plans.map(\.id))
            var all = try await studio
            all.take(try await plans)
            return all.clients.filter { active.contains($0.calendarId) }.map { client in
                PublishedReport(
                    id: client.id, name: client.name,
                    posts: client.posts.map { .init(date: $0.raw["date"].words, platform: $0.raw["platform"].words, type: $0.raw["type"].words, url: $0.address) },
                    excluded: client.excluded)
            }
        }
        let answer: Published = try await http.read(.monthlyReport, "scoped-reports")
        return answer.reports
    }

    private struct Keys: Decodable, Sendable { @Fallback<Zero> var count: Int }

    /// How many keys for the sources the server holds. The keys themselves never leave it.
    public func sourceKeys() async throws -> Int {
        let answer: Keys = try await http.read(.monthlyReport, "keys")
        return answer.count
    }

    public func saveSourceKeys(_ keys: [String]) async throws { try await http.send(.monthlyReport, "POST", "keys", ["keys": .list(keys.map(JSON.string))]) }

    private struct Run: Decodable, Sendable { var runId: String; var datasetId: String? }
    private struct RunState: Decodable, Sendable { var status: String?; var datasetId: String?; var items: [JSON]? }

    /// Reads one source. It starts there, works for a while, and is asked every two seconds. When this is cancelled, the
    /// source is stopped too, because its work costs money.
    private func run(_ source: String, _ question: [String: JSON]) async throws -> [JSON] {
        let start: Run = try JSONDecoder().decode(Run.self, from: await http.send(.monthlyReport, "POST", "source/start", ["actor": .string(source), "input": .object(question)]))
        do {
            var data = start.datasetId ?? "", misses = 0
            for _ in 0 ..< 150 {
                try await Task.sleep(for: .seconds(2))
                let state: RunState
                do { state = try await http.read(.monthlyReport, "source/status", query: ["run_id": start.runId, "dataset_id": data]) } catch {
                    if error is CancellationError || misses >= 2 { throw error }
                    misses += 1
                    continue
                }
                misses = 0
                data = state.datasetId ?? data
                if state.status == "SUCCEEDED" { return state.items ?? [] }
                if ["FAILED", "ABORTED", "TIMED-OUT"].contains(state.status) { throw WorkspaceError.server(502, "The source could not read the posts. Try again.") }
            }
            throw WorkspaceError.server(504, "The source took too long. Try again.")
        } catch {
            // In a task of its own: this one may be cancelled already, and then nothing more would be sent.
            Task { try? await http.send(.monthlyReport, "POST", "source/stop", ["runId": .string(start.runId)]) }
            throw error
        }
    }

    /// Reads a client's newest posts from its channels and saves them. What was there before stays.
    @discardableResult
    public func fetchPosts(of client: ReportStudio.Client, settings: ReportStudio.Settings, plans: [ReportPlan]) async throws -> ReportStudio {
        do {
            var new: [ReportStudio.Post] = []
            for (channel, address) in client.sources(settings.channels) {
                new += ReportStudio.posts(
                    from: try await run(settings[source: channel], ReportStudio.question(channel, address, most: settings.most, from: settings.from)), channel: channel)
                if channel == .instagram {
                    for post in client.recovery {
                        new += ReportStudio.posts(
                            from: try await run(settings[source: channel], ReportStudio.question(channel, post, most: 1, from: nil, isPost: true)), channel: channel)
                    }
                }
            }
            let found = new.filter { post in post.day.map { day in (settings.from.map { day >= $0 } ?? true) && (settings.to.map { day <= $0 } ?? true) } == true }
            return try await changeReport(plans) { studio in
                guard let place = studio.clients.firstIndex(where: { $0.id == client.id }) else { return }
                studio.clients[place].posts = ReportStudio.joined(found, studio.clients[place].posts)
                studio.clients[place].raw["lastSynced"] = .string(ReportStudio.iso(.now))
                (studio.clients[place].raw["syncStatus"], studio.clients[place].raw["syncError"]) = (.string("ready"), .string(""))
                studio.settings.checked = Day(at: .now).description
            }
        } catch let error where !(error is CancellationError) && !Task.isCancelled {
            let words = error.localizedDescription
            _ = try? await changeReport(plans) { studio in
                guard let place = studio.clients.firstIndex(where: { $0.id == client.id }) else { return }
                (studio.clients[place].raw["syncStatus"], studio.clients[place].raw["syncError"]) = (.string("error"), .string(words))
            }
            throw error
        }
    }

    /// The picture of a post, through the server: the channels do not give it to everyone who asks.
    public nonisolated func postPicture(_ address: String) -> URL {
        http.site.appending(path: "monthly-report/api/media").appending(queryItems: [URLQueryItem(name: "url", value: address)])
    }
    public nonisolated func profilePicture(_ profile: String) -> URL {
        http.site.appending(path: "monthly-report/api/profile-logo").appending(queryItems: [URLQueryItem(name: "profile", value: profile)])
    }
}
