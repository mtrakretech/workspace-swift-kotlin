import Foundation

/// A link page of a client, as the server keeps it: one document that is saved whole. What this app does not know in it
/// stays as it was.
public struct BioPage: Sendable, Equatable {
    var raw: [String: JSON]
    init(raw: [String: JSON]) { self.raw = raw }
    public static let empty = BioPage(raw: [:])

    /// A backup that somebody saved here or on the website.
    public init?(backup: Data) {
        guard backup.count < 1 << 20, let all = try? JSONDecoder().decode(JSON.self, from: backup).object, all["format"] == "viola-profile", all["version"].number == 1,
            let page = all["profile"]?.object,
            case .string? = page["title"], case .list? = page["links"], page["theme"]?.object != nil, page["seo"]?.object != nil
        else { return nil }
        raw = page
    }
    public var backup: Data {
        let writer = JSONEncoder()
        writer.outputFormatting = [.prettyPrinted, .sortedKeys, .withoutEscapingSlashes]
        return (try? writer.encode(JSON.object(["format": "viola-profile", "version": 1, "profile": .object(raw)]))) ?? Data()
    }

    /// A backup of another page keeps the address and the client of the page that it replaces.
    public func at(_ address: BioAddress?, clientId: String?) -> BioPage {
        var page = self
        page.raw["address"] = address.map { .object(["name": .string($0.name), "ready": .bool($0.isReady)]) }
        page.clientId = clientId
        return page
    }

    // MARK: What it says

    public enum Language: String, CaseIterable, Identifiable, Sendable {
        case english = "en", kurdish = "ckb", arabic = "ar"
        public var id: String { rawValue }
        public var title: String {
            switch self {
            case .english: "English";
            case .kurdish: "کوردی";
            case .arabic: "العربية"
            }
        }
        public var readsFromRight: Bool { self != .english }
    }
    /// A part of the page that can be switched off.
    public enum Part: String, CaseIterable, Identifiable, Sendable {
        case avatar, title, bio, shareButton, links, brand, brandTag, kicker, linksHeading, linkCount, emptyLinks, footer, footerRule, footerBrand, madeBy, hoursWeek, contactStats,
            monthlySummary
        public var id: String { rawValue }
        public static let onPage: [Part] = [
            .avatar, .title, .bio, .shareButton, .links, .brand, .brandTag, .kicker, .linksHeading, .linkCount, .emptyLinks, .footer, .footerRule, .footerBrand, .madeBy
        ]
        public var name: String {
            switch self {
            case .avatar: "Photo";
            case .title: "Name";
            case .bio: "Bio";
            case .shareButton: "Share button";
            case .links: "Links";
            case .brand: "Top corner";
            case .brandTag: "Top tagline";
            case .kicker: "Welcome label"
            case .linksHeading: "Heading over the links";
            case .linkCount: "Link counter";
            case .emptyLinks: "Message without links";
            case .footer: "Footer";
            case .footerRule: "Footer line";
            case .footerBrand: "Footer name"
            case .madeBy: "Developed by Viola Agency";
            case .hoursWeek: "Tap to see the whole week";
            case .contactStats: "Calls and WhatsApp on their own";
            case .monthlySummary: "Monthly summary"
            }
        }
        /// The text that belongs to it, with its longest length.
        public var copy: (key: Copy, most: Int)? {
            switch self {
            case .brand: (.brandName, 120);
            case .brandTag: (.brandTag, 100);
            case .kicker: (.kicker, 100);
            case .linksHeading: (.sectionTitle, 100);
            case .linkCount: (.linkCountSuffix, 32);
            case .emptyLinks: (.emptyLinks, 160)
            case .footerBrand: (.footerBrand, 120);
            case .footer: (.footerText, 160);
            default: nil
            }
        }
    }
    public enum Copy: String, Sendable { case brandName, brandTag, kicker, sectionTitle, linkCountSuffix, footerText, footerBrand, bottomLine, emptyLinks }
    public enum Search: String, Sendable { case title, description, image, favicon, keywords }

    public var title: String {
        get { raw["title"].words }
        set { raw["title"] = .string(newValue) }
    }
    public var words: String {
        get { raw["description"].words }
        set { raw["description"] = .string(newValue) }
    }
    /// Where the photo is, on this server or somewhere else.
    public var photo: String {
        get { raw["avatar"].words }
        set {
            raw["avatar"] = .string(newValue)
            // A photo fills its frame; a logo without a background keeps a little room.
            theme["avatarFit"] = .string(newValue.lowercased().contains(#/\.(png|svg)(\?|#|$)/#) ? "contain" : "cover")
        }
    }
    public var language: Language {
        get { Language(rawValue: raw["language"].words) ?? .english }
        set { raw["language"] = .string(newValue.rawValue) }
    }
    public var clientId: String? {
        get { raw["clientId"].words.isEmpty ? nil : raw["clientId"].words }
        set { raw["clientId"] = newValue.map(JSON.string) }
    }
    public var address: BioAddress? { BioAddress(raw["address"]) }
    public subscript(_ part: Part) -> Bool {
        get { raw["visibility"].fields[part.rawValue].isOn ?? (part != .monthlySummary) }
        set { set("visibility", part.rawValue, .bool(newValue)) }
    }
    public subscript(_ copy: Copy) -> String {
        get { raw["copy"].fields[copy.rawValue].words }
        set { set("copy", copy.rawValue, .string(newValue)) }
    }
    public subscript(_ search: Search) -> String {
        get { raw["seo"].fields[search.rawValue].words }
        set { set("seo", search.rawValue, .string(newValue)) }
    }

    private mutating func set(_ group: String, _ key: String, _ value: JSON) {
        var all = raw[group].fields
        all[key] = value
        raw[group] = .object(all)
    }

    // MARK: How it looks

    var theme: [String: JSON] {
        get { raw["theme"].fields }
        set { raw["theme"] = .object(newValue) }
    }
    public subscript(_ colour: BioLook.Colour) -> String {
        get { let now = theme[colour.rawValue].words; return BioLook.isHex(now) ? now : colour.usual }
        set { theme[colour.rawValue] = .string(newValue) }
    }

    /// A choice between a few words, such as the shape of the photo.
    public enum Choice: String, Sendable {
        case cardStyle, brandStyle, linkLayout, linkAction, avatarShape, avatarFit
        public var options: [(value: String, title: String)] {
            switch self {
            case .cardStyle: [("sheet", "Full height"), ("floating", "Floating")]
            case .brandStyle: [("logo", "Page photo"), ("viola", "Viola mark"), ("name", "Brand name")]
            case .linkLayout: [("center", "Centred"), ("classic", "Left"), ("grid", "Tiles"), ("text", "Text only")]
            case .linkAction: [("menu", "3 dots"), ("arrow", "Arrow"), ("none", "Hidden")]
            case .avatarShape: [("circle", "Circle"), ("rounded", "Rounded"), ("square", "Square")]
            case .avatarFit: [("cover", "Fill"), ("contain", "Whole")]
            }
        }
        var usual: String {
            switch self {
            case .cardStyle: "floating";
            case .brandStyle: "name";
            case .linkLayout: "classic";
            case .linkAction: "arrow";
            case .avatarShape: "circle";
            case .avatarFit: "contain"
            }
        }
    }
    public enum Size: String, Sendable {
        case linkHeight, linkGap, linkRadius, iconSize, avatarSize, width, radius, shadow
        public var name: String {
            switch self {
            case .linkHeight: "Button height";
            case .linkGap: "Space between";
            case .linkRadius: "Corner roundness";
            case .iconSize: "Icon size";
            case .avatarSize: "Size";
            case .width: "Card width";
            case .radius: "Card corners";
            case .shadow: "Shadow"
            }
        }
        public var range: ClosedRange<Int> {
            switch self {
            case .linkHeight: 44 ... 160;
            case .linkGap: 0 ... 40;
            case .linkRadius: 0 ... 48;
            case .iconSize: 24 ... 96;
            case .avatarSize: 48 ... 220;
            case .width: 300 ... 900;
            case .radius: 0 ... 64;
            case .shadow: 0 ... 100
            }
        }
        var usual: Int {
            switch self {
            case .linkHeight: 70;
            case .linkGap: 10;
            case .linkRadius: 17;
            case .iconSize: 44;
            case .avatarSize: 112;
            case .width: 537;
            case .radius: 38;
            case .shadow: 42
            }
        }
    }
    public enum Switch: String, Sendable {
        case glow, deco, linkBorder, iconTile, avatarRing
        public var name: String {
            switch self {
            case .glow: "Soft light in the background";
            case .deco: "Rings in the background";
            case .linkBorder: "Outline around buttons";
            case .iconTile: "Tile behind icons";
            case .avatarRing: "Ring around the photo"
            }
        }
    }
    public subscript(_ choice: Choice) -> String {
        get { let now = theme[choice.rawValue].words; return choice.options.contains { $0.value == now } ? now : choice.usual }
        set { theme[choice.rawValue] = .string(newValue) }
    }
    public subscript(_ size: Size) -> Int {
        get { theme[size.rawValue].number ?? size.usual }
        set { theme[size.rawValue] = .int(newValue) }
    }
    public subscript(_ choice: Switch) -> Bool {
        get { theme[choice.rawValue].isOn ?? true }
        set { theme[choice.rawValue] = .bool(newValue) }
    }

    public func wears(_ look: BioLook.Theme) -> Bool { look.colours.allSatisfy { self[$0.key].lowercased() == $0.value } }
    public mutating func wear(_ look: BioLook.Theme) { for (colour, value) in look.colours { self[colour] = value } }
    public func has(_ style: BioLook.Style) -> Bool { style.theme.allSatisfy { theme[$0.key] == $0.value } }
    public mutating func take(_ style: BioLook.Style) {
        theme.merge(style.theme) { $1 }
        for (part, isShown) in style.shows { self[part] = isShown }
        for text in Text.allCases { var own = self[text]; own.font = style.font; self[text] = own }
    }

    // MARK: Fonts

    public enum Text: String, CaseIterable, Identifiable, Sendable {
        case brand, brandTag, footerBrand, title, kicker, bio, sectionTitle, linkCount, linkTitle, linkSubtitle, footer, emptyLinks
        public var id: String { rawValue }
        public var name: String {
            switch self {
            case .brand: "Brand name";
            case .brandTag: "Brand tagline";
            case .footerBrand: "Footer brand";
            case .title: "Profile title";
            case .kicker: "Welcome label";
            case .bio: "Bio";
            case .sectionTitle: "Section heading"
            case .linkCount: "Link counter";
            case .linkTitle: "Link title";
            case .linkSubtitle: "Link description";
            case .footer: "Footer text";
            case .emptyLinks: "Message without links"
            }
        }
    }
    /// Zero means the page's own size, weight or space.
    public struct TextStyle: Sendable, Equatable {
        public var font = "sans", size = 0.0, weight = 0, spacing = 0.0, line = 0.0, isUpper = false
    }
    public subscript(_ text: Text) -> TextStyle {
        get {
            let one = theme["typography"].fields[text.rawValue].fields
            return TextStyle(
                font: one["font"].words.isEmpty ? "sans" : one["font"].words, size: one["size"].decimal ?? 0, weight: one["weight"].number ?? 0,
                spacing: one["letterSpacing"].decimal ?? 0, line: one["lineHeight"].decimal ?? 0, isUpper: one["uppercase"].isOn ?? false)
        }
        set {
            var all = theme["typography"].fields, one = all[text.rawValue].fields
            (one["font"], one["size"], one["weight"]) = (.string(newValue.font), .number(newValue.size), .int(newValue.weight))
            (one["letterSpacing"], one["lineHeight"], one["uppercase"]) = (.number(newValue.spacing), .number(newValue.line), .bool(newValue.isUpper))
            all[text.rawValue] = .object(one)
            theme["typography"] = .object(all)
        }
    }
    public static let builtInFonts: [(id: String, title: String)] = [("sans", "DM Sans"), ("albert", "Albert Sans"), ("serif", "Playfair Display")]
    public struct OwnFont: Sendable, Equatable, Identifiable {
        var raw: [String: JSON]
        public var id: String { raw["id"].words }
        public var family: String {
            get { raw["family"].words }
            set { raw["family"] = .string(newValue) }
        }
        public var file: String { raw["src"].words }
        public var weight: String {
            get { raw["weight"].words.isEmpty ? "400" : raw["weight"].words }
            set { raw["weight"] = .string(newValue) }
        }
        public var isItalic: Bool {
            get { raw["style"].words == "italic" }
            set { raw["style"] = newValue ? "italic" : "normal" }
        }
        public init(family: String, file: String, format: String) {
            raw = ["id": .string(UUID().uuidString.lowercased()), "family": .string(family), "src": .string(file), "format": .string(format), "weight": "400", "style": "normal"]
        }
        init(raw: [String: JSON]) { self.raw = raw }
    }
    public var fonts: [OwnFont] {
        get { theme["customFonts"].items.compactMap(\.object).map(OwnFont.init(raw:)) }
        set { theme["customFonts"] = .list(newValue.map { .object($0.raw) }) }
    }
    public mutating func remove(_ font: OwnFont) {
        fonts.removeAll { $0.id == font.id }
        for text in Text.allCases where self[text].font == font.family { self[text].font = "sans" }
    }

    // MARK: Links and hours

    public var links: [BioLink] {
        get { raw["links"].items.compactMap(\.object).map(BioLink.init(raw:)) }
        set { raw["links"] = .list(newValue.map { .object($0.raw) }) }
    }
    /// The links a visitor sees.
    public var shownLinks: [BioLink] { self[.links] ? links.filter { $0.isOn && !$0.address.isEmpty } : [] }

    /// Seven days, Sunday first. A closed day is nil. Nil for the whole week shows no hours at all.
    public var hours: [BioHours?]? {
        get { if case .list(let days)? = raw["hours"], days.count == 7 { days.map(BioHours.init) } else { nil } }
        set { raw["hours"] = newValue.map { .list($0.map { $0?.json ?? .null }) } }
    }
    public var specialDays: [SpecialDay] {
        get { raw["specialDays"].items.compactMap(SpecialDay.init) }
        set { raw["specialDays"] = .list(newValue.map(\.json)) }
    }
}

public struct BioHours: Sendable, Equatable {
    public var open = "09:00", close = "23:00"
    public init(open: String = "09:00", close: String = "23:00") { (self.open, self.close) = (open, close) }
    init?(_ json: JSON?) {
        let open = json.fields["open"].words, close = json.fields["close"].words
        guard open.count == 5, close.count == 5 else { return nil }
        self.init(open: open, close: close)
    }
    var json: JSON { .object(["open": .string(open), "close": .string(close)]) }
    static func minutes(_ time: String) -> Int { (Int(time.prefix(2)) ?? 0) * 60 + (Int(time.suffix(2)) ?? 0) }

    /// "Open now · until 23:00", in the page's language. Nil when no day has hours.
    public static func now(_ week: [BioHours?], _ special: [SpecialDay], _ date: Date, _ language: BioPage.Language) -> (isOpen: Bool, words: String)? {
        guard week.contains(where: { $0 != nil }) else { return nil }
        let say = Say(language), today = Day(at: date), parts = ErbilTime.calendar.dateComponents([.hour, .minute], from: date), now = (parts.hour ?? 0) * 60 + (parts.minute ?? 0)
        func own(_ offset: Int) -> (day: Day, special: SpecialDay?, hours: BioHours?) {
            let day = today.adding(days: offset), special = special.first { $0.from <= day && day <= $0.to }
            return (day, special, special.map(\.hours) ?? week[day.weekday - 1])
        }
        // Yesterday counts too: its evening may run past midnight. Far enough ahead for a long holiday.
        let times = (-1 ... 60).compactMap { offset -> (offset: Int, day: Day, start: Int, end: Int, opens: String)? in
            let one = own(offset)
            guard let hours = one.hours else { return nil }
            let start = offset * 1440 + minutes(hours.open), length = minutes(hours.close) - minutes(hours.open)
            return (offset, one.day, start, start + (length > 0 ? length : length + 1440), hours.open)
        }
        if var end = times.filter({ $0.start <= now && now < $0.end }).map(\.end).max() {
            for time in times where time.start <= end && time.end > end { end = time.end }
            if end - now >= 1440 { return (true, say.open) }
            return (true, "\(say.open) · \(say.until(clock(end % 1440)))")
        }
        let closed = [say.closed, own(0).hours == nil ? own(0).special?.name ?? "" : ""].filter { !$0.isEmpty }.joined(separator: " · ")
        guard let next = times.first(where: { $0.start > now }) else { return (false, closed) }
        let day = next.offset == 0 ? "" : next.offset == 1 ? say.tomorrow : next.offset <= 7 ? say.days[next.day.weekday - 1] : "\(next.day.day)/\(next.day.month)"
        return (false, "\(closed) · \(say.opens(next.opens, day))")
    }

    /// The next seven days, today first.
    public static func week(_ week: [BioHours?], _ special: [SpecialDay], from date: Date, _ language: BioPage.Language) -> [(day: String, name: String, time: String)] {
        let say = Say(language), today = Day(at: date)
        return (0 ..< 7).map { offset in
            let day = today.adding(days: offset), special = special.first { $0.from <= day && day <= $0.to }, hours = special.map(\.hours) ?? week[day.weekday - 1]
            return (say.days[day.weekday - 1], special?.name ?? "", hours.map { $0.open == $0.close ? say.allDay : "\($0.open) – \($0.close)" } ?? say.closed)
        }
    }

    private static func clock(_ minutes: Int) -> String { "\(minutes / 60 < 10 ? "0" : "")\(minutes / 60):\(minutes % 60 < 10 ? "0" : "")\(minutes % 60)" }

    private struct Say {
        var language: BioPage.Language
        init(_ language: BioPage.Language) { self.language = language }
        var open: String {
            switch language {
            case .english: "Open now";
            case .kurdish: "ئێستا کراوەیە";
            case .arabic: "مفتوح الآن"
            }
        }
        var closed: String {
            switch language {
            case .english: "Closed";
            case .kurdish: "داخراوە";
            case .arabic: "مغلق"
            }
        }
        var allDay: String {
            switch language {
            case .english: "Open 24 hours";
            case .kurdish: "٢٤ کاتژمێر";
            case .arabic: "٢٤ ساعة"
            }
        }
        var tomorrow: String {
            switch language {
            case .english: "tomorrow";
            case .kurdish: "سبەی";
            case .arabic: "غداً"
            }
        }
        func until(_ time: String) -> String {
            switch language {
            case .english: "until \(time)";
            case .kurdish: "تا \(time)";
            case .arabic: "حتى \(time)"
            }
        }
        func opens(_ time: String, _ day: String) -> String {
            let day = day.isEmpty ? "" : day + " "
            return switch language {
            case .english: "opens \(day)\(time)";
            case .kurdish: "\(day)\(time) دەکرێتەوە";
            case .arabic: "يفتح \(day)\(time)"
            }
        }
        var days: [String] {
            switch language {
            case .english: ["Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday"]
            case .kurdish: ["یەکشەممە", "دووشەممە", "سێشەممە", "چوارشەممە", "پێنجشەممە", "هەینی", "شەممە"]
            case .arabic: ["الأحد", "الاثنين", "الثلاثاء", "الأربعاء", "الخميس", "الجمعة", "السبت"]
            }
        }
    }
}

/// Dates with other hours, like Eid.
public struct SpecialDay: Sendable, Equatable {
    public var from: Day, to: Day, name: String, hours: BioHours?
    public init(from: Day, to: Day, name: String, hours: BioHours?) { (self.from, self.to, self.name, self.hours) = (from, to, name, hours) }
    init?(_ json: JSON) {
        guard let from = Day(json.object?["from"].words) else { return nil }
        self.init(from: from, to: Day(json.object?["to"].words) ?? from, name: json.object?["name"].words ?? "", hours: BioHours(json.object?["hours"]))
    }
    var json: JSON { .object(["from": .string(from.description), "to": .string(to.description), "name": .string(name), "hours": hours?.json ?? .null]) }
}

public struct BioLink: Identifiable, Sendable, Equatable {
    var raw: [String: JSON]
    public var id: String { raw["id"].words }
    public var title: String {
        get { raw["title"].words }
        set { raw["title"] = .string(newValue) }
    }
    public var words: String {
        get { raw["subtitle"].words }
        set { raw["subtitle"] = .string(newValue) }
    }
    public var icon: String {
        get { raw["icon"].words }
        set { raw["icon"] = .string(newValue) }
    }
    public var isOn: Bool {
        get { raw["enabled"].isOn ?? true }
        set { raw["enabled"] = .bool(newValue) }
    }
    public var isSmall: Bool {
        get { raw["place"].words == "icon" }
        set { raw["place"] = newValue ? "icon" : "button" }
    }
    /// The old value no longer fits another kind. An icon that somebody chose stays.
    public var kind: Kind {
        get { Kind(rawValue: raw["kind"].words) ?? .link }
        set {
            guard newValue != kind else { return }
            if icon == kind.icon { icon = newValue.icon }
            (raw["kind"], raw["value"], raw["url"]) = (.string(newValue.rawValue), "", "")
        }
    }
    /// What the person types: a number, a name or an address. A known site brings its own icon and name.
    public var value: String {
        get { raw["value"].words }
        set {
            if kind == .link {
                let before = Self.guess(address), after = Self.guess(Kind.link.address(newValue))
                if let after {
                    if icon == "website" || icon == before?.icon { icon = after.icon }
                    if title.isEmpty || title == Self.newTitle || title == before?.title { title = after.title }
                }
            }
            (raw["value"], raw["url"]) = (.string(newValue), .string(kind.address(newValue)))
        }
    }
    /// Where a tap goes. Empty when the value makes no usable address, and then the page hides the link.
    public var address: String { kind.address(value) }
    public static let newTitle = "New link"

    init(raw: [String: JSON]) { self.raw = raw }
    public init(_ kind: Kind = .link, title: String = BioLink.newTitle) {
        raw = [
            "id": .string(UUID().uuidString.lowercased()), "title": .string(title), "kind": .string(kind.rawValue), "value": "", "url": "", "icon": .string(kind.icon),
            "enabled": true, "place": "button"
        ]
    }

    public enum Kind: String, CaseIterable, Identifiable, Sendable {
        case link, phone, whatsapp, email, sms, telegram, maps
        public var id: String { rawValue }
        public var title: String {
            switch self {
            case .link: "Website or link";
            case .phone: "Phone number";
            case .whatsapp: "WhatsApp";
            case .email: "Email address";
            case .sms: "Text message";
            case .telegram: "Telegram";
            case .maps: "Map location"
            }
        }
        public var ask: String {
            switch self {
            case .link: "Link";
            case .phone: "Phone number";
            case .whatsapp: "WhatsApp number";
            case .email: "Email address";
            case .sms: "Mobile number";
            case .telegram: "Telegram username";
            case .maps: "Address or place"
            }
        }
        public var example: String {
            switch self {
            case .link: "instagram.com/name";
            case .phone, .whatsapp, .sms: "0750 000 0000";
            case .email: "hello@example.com";
            case .telegram: "yourname";
            case .maps: "Business name, street, city"
            }
        }
        public var icon: String {
            switch self {
            case .link: "website";
            case .phone: "phone";
            case .whatsapp: "whatsapp";
            case .email: "mail";
            case .sms: "chat";
            case .telegram: "telegram";
            case .maps: "location"
            }
        }

        public func address(_ value: String) -> String {
            let text = value.trimmingCharacters(in: .whitespacesAndNewlines), digits = String(text.compactMap { $0.wholeNumberValue.map { Character(String($0)) } })
            guard !text.isEmpty else { return "" }
            switch self {
            case .phone: return digits.count >= 4 ? "tel:\(text.hasPrefix("+") ? "+" : "")\(digits)" : ""
            case .sms: return digits.count >= 4 ? "sms:\(text.hasPrefix("+") ? "+" : "")\(digits)" : ""
            case .whatsapp:
                // An Iraqi mobile number written the local way gets 964 in front.
                var number = digits.hasPrefix("00") ? String(digits.dropFirst(2)) : digits
                if let local = number.wholeMatch(of: /(?:964)?0?(7[3-9]\d{8})/) { number = "964" + local.1 }
                return number.count >= 8 ? "https://wa.me/\(number)" : ""
            case .email:
                let mail = text.lowercased().hasPrefix("mailto:") ? String(text.dropFirst(7)) : text
                return mail.wholeMatch(of: /[^\s@]+@[^\s@]+\.[^\s@]{2,}/) != nil ? "mailto:\(mail)" : ""
            case .telegram:
                let name = text.replacing(#/^(https?:\/\/)?(t\.me|telegram\.me)\//#, with: "").drop { $0 == "@" }.prefix { $0 != "/" }
                return String(name).wholeMatch(of: /[A-Za-z0-9_]{4,32}/) != nil ? "https://t.me/\(name)" : ""
            case .maps:
                if text.lowercased().hasPrefix("http") { return Self.safe(text) }
                return text.count >= 2
                    ? "https://www.google.com/maps/search/?api=1&query=\(text.addingPercentEncoding(withAllowedCharacters: .alphanumerics.union(CharacterSet(charactersIn: "-_.!~*'()"))) ?? "")"
                    : ""
            case .link: return Self.safe(text.lowercased().contains(#/^[a-z0-9-]+(\.[a-z0-9-]+)+([\/?#]|$)/#) ? "https://\(text)" : text)
            }
        }
        /// Never an address that would run something on the visitor's phone.
        private static func safe(_ text: String) -> String {
            if text.hasPrefix("/"), !text.hasPrefix("//") { return text }
            guard let url = URL(string: text), let scheme = url.scheme?.lowercased(), ["http", "https", "mailto", "tel"].contains(scheme),
                scheme.hasPrefix("http") ? url.host() != nil : true
            else { return "" }
            return text
        }
    }

    private static let sites: [(hosts: [String], icon: String, title: String)] = [
        (["instagram.com"], "instagram", "Instagram"), (["tiktok.com"], "tiktok", "TikTok"), (["facebook.com", "fb.com", "fb.me"], "facebook", "Facebook"),
        (["wa.me", "whatsapp.com"], "whatsapp", "WhatsApp"), (["t.me", "telegram.me"], "telegram", "Telegram"),
        (["x.com", "twitter.com"], "x", "X"), (["youtube.com", "youtu.be"], "youtube", "YouTube"), (["spotify.com"], "spotify", "Spotify"),
        (["linkedin.com"], "linkedin", "LinkedIn"), (["snapchat.com"], "snapchat", "Snapchat"),
        (["threads.net", "threads.com"], "threads", "Threads"), (["pinterest.com"], "pinterest", "Pinterest"), (["m.me", "messenger.com"], "messenger", "Messenger"),
        (["maps.app.goo.gl", "maps.google.com"], "location", "Location"), (["drive.google.com"], "folder", "Google Drive")
    ]
    static func guess(_ address: String) -> (icon: String, title: String)? {
        guard let host = URL(string: address)?.host()?.lowercased() else { return nil }
        return sites.first { $0.hosts.contains { host == $0 || host.hasSuffix("." + $0) } }.map { ($0.icon, $0.title) }
    }
    public static let icons = [
        "location", "instagram", "tiktok", "facebook", "whatsapp", "telegram", "x", "youtube", "spotify", "github", "linkedin", "discord", "snapchat", "threads", "pinterest",
        "reddit", "apple", "google", "website", "mail", "phone", "link", "star", "heart",
        "cart", "calendar", "music", "video", "download", "chat", "menu", "coffee", "food", "sticker", "gift", "camera", "image", "clock", "ticket", "delivery", "store", "book",
        "briefcase", "messenger", "folder", "home"
    ]
}

/// A short address like name.violakrd.com. It opens the page once it is switched on.
public struct BioAddress: Sendable, Equatable {
    public var name: String, isReady: Bool
    init?(_ json: JSON?) {
        guard let raw = json?.object, !raw["name"].words.isEmpty else { return nil }
        (name, isReady) = (raw["name"].words, raw["ready"].isOn ?? false)
    }
    public static let domain = "violakrd.com"
    public var host: String { "\(name).\(Self.domain)" }
    /// The letters an address can have, as somebody types.
    public static func clean(_ text: String) -> String {
        let plain = text.lowercased().folding(options: .diacriticInsensitive, locale: nil).map { $0.isASCII && ($0.isLetter || $0.isNumber) ? $0 : "-" }
        return String(String(plain).split(separator: "-", omittingEmptySubsequences: true).joined(separator: "-").prefix(40))
    }
}

/// A page in the list, with its numbers of the last 30 days.
public struct BioSummary: Identifiable, Sendable, Equatable, Decodable {
    var raw: [String: JSON]
    public init(from decoder: any Decoder) throws { raw = try [String: JSON](from: decoder) }
    public var id: String { slug }
    public var slug: String { raw["slug"].words }
    public var clientId: String? { raw["clientId"].words.isEmpty ? nil : raw["clientId"].words }
    public var title: String { raw["title"].words }
    public var photo: String { raw["avatar"].words }
    public var links: Int { raw["links"].number ?? 0 }
    public var views: Int { raw["views"].number ?? 0 }
    public var taps: Int { raw["clicks"].number ?? 0 }
    public var changed: Date? { ErbilTime.moment(raw["updatedAt"].words) }
    public var address: BioAddress? { BioAddress(raw["address"]) }
    public var isAgency: Bool { slug == "default" }
    public func colour(_ colour: BioLook.Colour) -> String { let now = raw["look"].fields[colour.rawValue].words; return BioLook.isHex(now) ? now : colour.usual }
    public var radius: Int { raw["look"].fields["radius"].number ?? 16 }
    public var isRound: Bool { raw["look"].fields["photo"].words == "circle" }
    public var firstLinks: [String] { raw["look"].fields["links"].items.map(\.words) }
    /// Where visitors find it: its short address when that works, or its place on the workspace's site.
    public func link(_ site: URL) -> URL { Self.link(slug, address, site) }
    public static func link(_ slug: String, _ address: BioAddress?, _ site: URL) -> URL {
        if let address, address.isReady, let own = URL(string: "https://\(address.host)") { return own }
        let base = site.appending(path: "bio-link")
        return slug == "default" ? base : base.appending(path: slug)
    }
}

public struct BioClient: Decodable, Identifiable, Sendable, Equatable {
    public struct Colours: Decodable, Sendable, Equatable { public var main: String; public var accent: String? }
    public var id: String, name: String
    @Fallback<Blank> public private(set) var logo: String
    public var colors: Colours?
    public var accounts: Int?
    public var themes: [BioLook.Theme] { colors.map { BioLook.brand(main: $0.main, accent: $0.accent) } ?? [] }
    /// The page's own client: the saved one, or one with a matching name.
    public func owns(title: String, clientId: String?) -> Bool {
        if let clientId { return clientId == id }
        let one = title.lowercased().filter { $0.isLetter || $0.isNumber }, two = name.lowercased().filter { $0.isLetter || $0.isNumber }
        return one.count > 2 && two.count > 2 && (one.contains(two) || two.contains(one))
    }
}

public struct BioStats: Decodable, Sendable, Equatable {
    public struct Totals: Decodable, Sendable, Equatable { @Fallback<Zero> public private(set) var views: Int; @Fallback<Zero> public private(set) var clicks: Int }
    public struct Contacts: Decodable, Sendable, Equatable { @Fallback<Zero> public private(set) var calls: Int; @Fallback<Zero> public private(set) var whatsapp: Int }
    public struct Line: Decodable, Sendable, Equatable { @Fallback<Blank> public private(set) var key: String; @Fallback<Zero> public private(set) var clicks: Int }
    public var totals: Totals
    public var contacts: Contacts?
    @Fallback<Empty<Line>> public private(set) var links: [Line]
    public func taps(_ link: BioLink) -> Int {
        links.filter { $0.key == "id-\(link.id)" || (link.id.hasPrefix("legacy-") && $0.key == "link-\(link.id.dropFirst(7))") }.reduce(0) { $0 + $1.clicks }
    }
}

public struct BioMessage: Decodable, Sendable, Equatable { public var title: String; public var body: String; @Fallback<Zero> public private(set) var views: Int }

public extension Workspace {
    /// The website that this app belongs to.
    nonisolated var site: URL { http.site }

    func bioPages() async throws -> [BioSummary] {
        struct Answer: Decodable, Sendable { var profiles: [BioSummary] }
        let answer: Answer = try await http.read(.bioLink, "admin/profiles")
        return answer.profiles
    }

    func bioClients() async throws -> [BioClient] {
        struct Answer: Decodable, Sendable { var clients: [BioClient] }
        let answer: Answer = try await http.read(.bioLink, "admin/client-logos")
        return answer.clients
    }

    func bioPage(_ slug: String) async throws -> BioPage { BioPage(raw: try await http.read(.bioLink, "profile", query: ["profile": slug])) }

    /// The server puts every value in its limits and answers with what it kept.
    func saveBioPage(_ page: BioPage, _ slug: String) async throws -> BioPage {
        struct Answer: Decodable { var profile: [String: JSON] }
        let answer = try await http.send(.bioLink, "PUT", "profile", query: ["profile": slug], page.raw)
        return BioPage(raw: try JSONDecoder().decode(Answer.self, from: answer).profile)
    }

    /// Makes a page and gives its place back.
    func addBioPage(title: String, slug: String, client: BioClient?, photo: String?, icon: String?) async throws -> String {
        struct Answer: Decodable { var slug: String }
        var body: [String: JSON] = ["title": .string(title), "slug": .string(slug)]
        if let client {
            let look = client.themes.first ?? BioLook.themes.first { $0.id == "white" }
            body["clientId"] = .string(client.id)
            body["theme"] = .object(Dictionary(uniqueKeysWithValues: (look?.colours ?? [:]).map { ($0.key.rawValue, .string($0.value)) }))
            if let photo { body["avatar"] = .string(photo) }
            if let icon { body["favicon"] = .string(icon) }
        }
        return try JSONDecoder().decode(Answer.self, from: await http.send(.bioLink, "POST", "admin/profiles", body)).slug
    }

    func moveBioPage(_ slug: String, to next: String) async throws { try await http.send(.bioLink, "PATCH", "admin/profiles", ["from": .string(slug), "to": .string(next)]) }
    func deleteBioPage(_ slug: String) async throws { try await http.send(.bioLink, "DELETE", "admin/profiles", ["slug": .string(slug)]) }

    /// A name gives the page a short address, an empty one takes it away, and none asks again whether it works.
    func bioAddress(_ slug: String, name: String?) async throws -> BioAddress? {
        struct Answer: Decodable { var address: JSON? }
        var body: [String: JSON] = ["slug": .string(slug)]
        if let name { body["name"] = .string(name) }
        return BioAddress(try JSONDecoder().decode(Answer.self, from: await http.send(.bioLink, "POST", "admin/address", body)).address)
    }

    func bioStats(_ slug: String, days: Int) async throws -> BioStats { try await http.read(.bioLink, "admin/stats", query: ["days": "\(days)", "profile": slug]) }
    func bioMessage(_ slug: String) async throws -> BioMessage { try await http.read(.bioLink, "admin/summary", query: ["profile": slug]) }

    /// Sends a picture and gives the place where the server keeps it.
    func addBioPicture(_ data: Data, named name: String, type: String) async throws -> String {
        struct Answer: Decodable { var src: String }
        var form = FormBody()
        form.add("file", file: data, named: name, type: type)
        return try JSONDecoder().decode(Answer.self, from: await http.send(.bioLink, "admin/assets", form: form)).src
    }

    func addBioFont(_ data: Data, named name: String) async throws -> (file: String, format: String) {
        struct Answer: Decodable { var src: String; var format: String }
        var form = FormBody()
        form.add("file", file: data, named: name, type: "application/octet-stream")
        let answer = try JSONDecoder().decode(Answer.self, from: await http.send(.bioLink, "admin/fonts", form: form))
        return (answer.src, answer.format)
    }

    /// The full address of a picture on a bio page.
    nonisolated func bioPicture(_ place: String) -> String? {
        if place.hasPrefix("/uploads/") { return http.resolve("/bio-link" + place)?.absoluteString }
        return place.isEmpty || place.hasPrefix("data:") ? nil : http.resolve(place)?.absoluteString
    }
    /// A client's logo as the file it is.
    func bioLogoFile(_ client: BioClient) async throws -> Data { try await http.call(.bioLink, "GET", "admin/client-logos", query: ["id": client.id]) }
    nonisolated func bioLogo(_ client: BioClient) -> String {
        http.site.appending(path: "bio-link/api/admin/client-logos").appending(queryItems: [URLQueryItem(name: "id", value: client.id)]).absoluteString
    }
}
