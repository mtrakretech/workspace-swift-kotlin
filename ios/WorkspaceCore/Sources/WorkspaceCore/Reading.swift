import Foundation

/// The workspace runs on Erbil time, whatever the phone is set to.
public enum ErbilTime {
    public static let zone = TimeZone(identifier: "Asia/Baghdad") ?? TimeZone(secondsFromGMT: 3 * 3600)!

    public static let calendar: Calendar = {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = zone
        calendar.locale = Locale(identifier: "en_US_POSIX")
        return calendar
    }()

    /// A moment. Times without a zone, such as `2026-12-28 15:00:00`, are Erbil times.
    public static func moment(_ text: String?) -> Date? {
        guard let text, let time = Pieces(text) else { return nil }
        var parts = DateComponents()
        (parts.year, parts.month, parts.day) = (time.year, time.month, time.day)
        (parts.hour, parts.minute, parts.second) = (time.hour, time.minute, time.second)
        parts.timeZone = time.offset.flatMap(TimeZone.init(secondsFromGMT:)) ?? zone
        return calendar.date(from: parts)
    }

    /// `2026-12-28T15:00` in Erbil, as the website's date fields send it.
    public static func minute(_ date: Date) -> String {
        let parts = calendar.dateComponents([.year, .month, .day, .hour, .minute], from: date)
        func two(_ number: Int?) -> String { let number = number ?? 0; return number < 10 ? "0\(number)" : "\(number)" }
        return "\(parts.year ?? 0)-\(two(parts.month))-\(two(parts.day))T\(two(parts.hour)):\(two(parts.minute))"
    }

    /// Reads `2026-12-28`, `2026-12-28 15:00[:00]` and `2026-12-28T12:00:00[.000000][Z|+03:00|+0300]`.
    private struct Pieces {
        var year = 0, month = 0, day = 0, hour = 0, minute = 0, second = 0
        var offset: Int?

        init?(_ text: String) {
            let digits = Array(text.utf8)
            func number(_ from: Int, _ count: Int) -> Int? {
                guard digits.count >= from + count else { return nil }
                var value = 0
                for digit in digits[from ..< from + count] {
                    guard (48 ... 57).contains(digit) else { return nil }
                    value = value * 10 + Int(digit - 48)
                }
                return value
            }
            guard let year = number(0, 4), let month = number(5, 2), let day = number(8, 2), digits[4] == 45, digits[7] == 45,
                (1 ... 12).contains(month), (1 ... 31).contains(day)
            else { return nil }
            (self.year, self.month, self.day) = (year, month, day)
            guard digits.count > 10 else { return }
            guard let hour = number(11, 2), let minute = number(14, 2), hour < 24, minute < 60 else { return nil }
            (self.hour, self.minute, second) = (hour, minute, number(17, 2) ?? 0)
            let tail = text.dropFirst(16)
            if tail.hasSuffix("Z") {
                offset = 0
            } else if let sign = tail.lastIndex(where: { $0 == "+" || $0 == "-" }) {
                // Meta writes +0300, everybody else +03:00.
                let zone = tail[tail.index(after: sign)...].filter { $0 != ":" }
                guard zone.count == 4, let number = Int(zone) else { return nil }
                offset = (tail[sign] == "-" ? -1 : 1) * (number / 100 * 3600 + number % 100 * 60)
            }
        }
    }
}

/// A day of the calendar, without a time and without a zone.
public struct Day: Hashable, Comparable, Sendable, CustomStringConvertible {
    public let year: Int, month: Int, day: Int

    public init(_ year: Int, _ month: Int, _ day: Int) { (self.year, self.month, self.day) = (year, month, day) }

    /// The day in Erbil at this moment.
    public init(at moment: Date) {
        let parts = ErbilTime.calendar.dateComponents([.year, .month, .day], from: moment)
        self.init(parts.year ?? 0, parts.month ?? 1, parts.day ?? 1)
    }

    /// The calendar sends `2026-12-28`; Home sends the same day as the moment it starts in Erbil, written in UTC
    /// (`2026-12-27T21:00:00.000000Z`). Cutting the text would give the wrong day.
    public init?(_ text: String?) {
        guard let moment = ErbilTime.moment(text) else { return nil }
        self.init(at: moment)
    }

    public var description: String { "\(year)-\(Self.two(month))-\(Self.two(day))" }
    public var start: Date { ErbilTime.calendar.date(from: DateComponents(year: year, month: month, day: day)) ?? .distantPast }
    /// 1 is Sunday and 7 is Saturday.
    public var weekday: Int { ErbilTime.calendar.component(.weekday, from: start) }
    public func days(to other: Day) -> Int { ErbilTime.calendar.dateComponents([.day], from: start, to: other.start).day ?? 0 }
    public func adding(days: Int) -> Day { Day(at: ErbilTime.calendar.date(byAdding: .day, value: days, to: start) ?? start) }

    public static func < (left: Day, right: Day) -> Bool { (left.year, left.month, left.day) < (right.year, right.month, right.day) }
    static func two(_ number: Int) -> String { number < 10 ? "0\(number)" : "\(number)" }
}

public struct Month: Hashable, Sendable {
    public var year: Int, month: Int

    public init(_ year: Int, _ month: Int) { (self.year, self.month) = (year, month) }
    public init(of day: Day) { self.init(day.year, day.month) }
    /// `2026-12`, as the server writes a month.
    public init?(_ text: String) {
        guard let day = Day(text + "-01") else { return nil }
        self.init(of: day)
    }
    public var text: String { String(first.description.prefix(7)) }
    public static var now: Month { Month(of: Day(at: .now)) }

    public var first: Day { Day(year, month, 1) }
    public var last: Day { Day(year, month, count) }
    public var count: Int { ErbilTime.calendar.range(of: .day, in: .month, for: first.start)?.count ?? 30 }
    public func adding(_ months: Int) -> Month {
        let index = year * 12 + month - 1 + months
        return Month(index / 12, index % 12 + 1)
    }
}

/// PHP writes an empty map as `[]`. This reads both forms.
@propertyWrapper
public struct PhpMap<Value: Decodable & Sendable>: Decodable, Sendable {
    public var wrappedValue: [String: Value]
    public init(wrappedValue: [String: Value] = [:]) { self.wrappedValue = wrappedValue }

    public init(from decoder: any Decoder) throws {
        if let list = try? decoder.unkeyedContainer(), list.isAtEnd || list.count == 0 {
            wrappedValue = [:]
        } else {
            wrappedValue = try [String: Value](from: decoder)
        }
    }
}

/// A field that may be missing or null and then has a value of its own.
@propertyWrapper
public struct Fallback<Source: FallbackSource>: Decodable, Sendable where Source.Value: Decodable & Sendable {
    public var wrappedValue: Source.Value
    public init(wrappedValue: Source.Value = Source.value) { self.wrappedValue = wrappedValue }
    public init(from decoder: any Decoder) throws { wrappedValue = (try? Source.Value(from: decoder)) ?? Source.value }
}

extension Fallback: Equatable where Source.Value: Equatable {}

public protocol FallbackSource: Sendable {
    associatedtype Value
    static var value: Value { get }
}

public enum No: FallbackSource { public static var value: Bool { false } }
public enum Yes: FallbackSource { public static var value: Bool { true } }
/// A yes or no that comes straight from the database, where it is a 1 or a 0.
public struct LooseBool: Decodable, Sendable, Equatable {
    public var isTrue: Bool
    public init(_ isTrue: Bool) { self.isTrue = isTrue }
    public init(from decoder: any Decoder) throws {
        let box = try decoder.singleValueContainer()
        isTrue = if let plain = try? box.decode(Bool.self) { plain } else if let number = try? box.decode(Int.self) { number == 1 } else { try box.decode(String.self) == "1" }
    }
}
public enum LooseNo: FallbackSource { public static var value: LooseBool { LooseBool(false) } }
public enum LooseYes: FallbackSource { public static var value: LooseBool { LooseBool(true) } }
public enum Zero: FallbackSource { public static var value: Int { 0 } }
public enum Blank: FallbackSource { public static var value: String { "" } }
public enum Empty<Element: Decodable & Sendable>: FallbackSource { public static var value: [Element] { [] } }

extension KeyedDecodingContainer {
    func decode<Source>(_: Fallback<Source>.Type, forKey key: Key) throws -> Fallback<Source> {
        try decodeIfPresent(Fallback<Source>.self, forKey: key) ?? Fallback()
    }

    func decode<Value>(_: PhpMap<Value>.Type, forKey key: Key) throws -> PhpMap<Value> {
        try decodeIfPresent(PhpMap<Value>.self, forKey: key) ?? PhpMap()
    }
}
