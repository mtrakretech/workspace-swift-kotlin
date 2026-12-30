import Foundation

/// `GET /workspace/attendance/today`: the person's own day at the fingerprint clock.
public struct Attendance: Decodable, Sendable {
    public enum State: String, Decodable, Sendable { case ready, unlinked, missing }
    public var state: State
    public var date: String
    public var arrival: String?
    public var departure: String?
    @Fallback<Zero> public var seconds: Int
    /// Still at work: the total goes on growing between two answers.
    @Fallback<No> public var estimated: Bool
}

/// The attendance card is in Sorani for everyone, so its words live here and not in the translations.
public enum AttendanceWords {
    public static let shift = "کاتی دەوام"
    public static let arrival = "هاتن"
    public static let departure = "ڕۆیشتن"
    public static let from = "10 بەیانی"
    public static let until = "6 ئێوارە"
    public static let unavailable = "کاتی دەوام بەردەست نییە"
    private static let weekdays = ["یەکشەممە", "دووشەممە", "سێشەممە", "چوارشەممە", "پێنجشەممە", "هەینی", "شەممە"]

    public static func headline(_ attendance: Attendance?) -> String {
        switch attendance?.state {
        case nil: return "کاتی دەوام بار دەکرێت…"
        case .unlinked: return "داوا لە بەڕێوەبەر بکە هەژمارەکەت بپەیوەستێنێت"
        case .missing: return "هەژماری دەوامەکەت نەدۆزرایەوە"
        case .ready:
            guard let at = clock(attendance?.arrival) else { return "هێشتا هاتنت تۆمار نەکراوە" }
            if at <= "10:00" { return "لە کاتی خۆیدا هاتیت، دەست خۆش!" }
            return at < "10:11" ? "کەمێک دواکەوتیت، بەهێز دەست پێ بکە!" : "دواکەوتیت، سبەی زووتر وەرە!"
        }
    }

    public static func time(_ timestamp: String?) -> String {
        guard let clock = clock(timestamp), let hour = Int(clock.prefix(2)) else { return "تۆمار نەکراوە" }
        return "\(hour % 12 == 0 ? 12 : hour % 12):\(clock.suffix(2)) \(hour < 12 ? "بەیانی" : "ئێوارە")"
    }

    public static func day(_ day: Day) -> String { "\(weekdays[day.weekday - 1]) \(day.day)/\(day.month)" }

    /// The clock's own time of day. It is already Erbil time and is never moved to the phone's zone.
    private static func clock(_ timestamp: String?) -> String? {
        guard let timestamp, timestamp.count >= 16 else { return nil }
        return String(timestamp.dropFirst(11).prefix(5))
    }
}

public enum City: String, CaseIterable, Sendable { case erbil = "Erbil", duhok = "Duhok", akre = "Akre" }

/// Apple Weather, read through the workspace server. Its logo and legal link have to be shown with it.
public struct Weather: Decodable, Sendable {
    public struct Current: Decodable, Sendable {
        public var temperature: Double
        public var conditionCode: String
        public var daylight: Bool?
    }

    public struct DayForecast: Decodable, Sendable, Identifiable {
        public var forecastStart: String
        public var conditionCode: String
        public var temperatureMax: Double
        public var temperatureMin: Double
        public var precipitationChance: Double?
        public var id: String { forecastStart }
        public var day: Day? { Day(forecastStart) }
    }

    public struct Credit: Decodable, Sendable {
        @Fallback<Blank> public var logo: String
        @Fallback<Blank> public var legal: String
    }

    public var current: Current
    @Fallback<Empty<DayForecast>> public var days: [DayForecast]
    public var attribution: Credit?
}

public enum Sky: Sendable {
    case clear, partlyCloudy, cloudy, fog, drizzle, rain, thunder, snow, wind, unknown

    public init(_ conditionCode: String) {
        let code = conditionCode.lowercased()
        func has(_ words: String...) -> Bool { words.contains(where: code.contains) }
        self =
            if has("thunder", "hurricane", "hail") || (has("storm") && !has("snow")) { .thunder } else if has("snow", "flurr", "blizzard", "frigid", "wintry") {
                .snow
            } else if has("drizzle") { .drizzle } else if has("rain", "shower", "sleet") { .rain } else if has("fog", "haze", "smok", "dust") { .fog } else if has("wind", "breez")
            {
                .wind
            } else if has("partly", "mostlyclear", "mostlysunny") { .partlyCloudy } else if has("cloud", "overcast") { .cloudy } else if has("clear", "sun", "hot") {
                .clear
            } else { .unknown }
    }

    /// `CloudyThenRain` as a person reads it.
    public static func words(_ conditionCode: String) -> String {
        let spaced = conditionCode.reduce(into: "") { text, letter in
            if letter.isUppercase, !text.isEmpty { text += " " }
            text += letter.lowercased()
        }
        return spaced.prefix(1).uppercased() + spaced.dropFirst()
    }
}

public struct InboxItem: Decodable, Sendable, Identifiable {
    public var id: Int
    @Fallback<Blank> public var title: String
    @Fallback<Blank> public var body: String
    public var logoUrl: String?
    public var actionUrl: String?
    public var createdRaw: String?
    public var readRaw: String?
    @Fallback<No> public var isReminder: Bool
    enum CodingKeys: String, CodingKey {
        case id, title, body, logoUrl = "client_logo_url", actionUrl = "action_url", createdRaw = "created_at", readRaw = "read_at", isReminder = "is_reminder"
    }
    public var isUnread: Bool { readRaw == nil }
}

/// `GET /workspace/notifications/inbox?version=`: with the last version it answers `unchanged` and no list.
public struct Inbox: Decodable, Sendable {
    @Fallback<Empty<InboxItem>> public var items: [InboxItem]
    @Fallback<Zero> public var unreadCount: Int
    public var version: String?
    @Fallback<No> public var unchanged: Bool
}

public struct SectionUpdates: Decodable, Sendable {
    @PhpMap public var counts: [String: Int]
    @PhpMap public var through: [String: Int]
    @PhpMap public var clients: [String: Int]
    public func unread(_ tool: Tool) -> Int { counts[tool.id] ?? 0 }
    public var production: Int { counts["production"] ?? 0 }
}
