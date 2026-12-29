import Foundation

// Calendar settings: the calendar's words and colours, for the website and both phones.

public struct CalendarSettingsPage: Decodable, Sendable, Equatable {
    public struct Item: Identifiable, Sendable, Equatable { public var id: String, title: String, about: String }
    public struct Group: Identifiable, Sendable, Equatable { public var id: String; public var items: [Item] }
    public var words: [Item], colours: [Group]
    public var values: [String: String], standard: [String: String]

    enum Key: String, CodingKey { case settings, calendarSettingsSchema }
    public init(from decoder: any Decoder) throws {
        let page = try decoder.container(keyedBy: Key.self)
        let schema = try page.decode([String: JSON].self, forKey: .calendarSettingsSchema)
        func item(_ raw: JSON) -> Item { let one = Optional(raw).fields; return Item(id: one["key"].words, title: one["label"].words, about: one["description"].words) }
        words = schema["textFields"].items.map(item)
        colours = schema["colorGroups"].items.map { raw in
            let one = Optional(raw).fields; return Group(id: one["title"].words, items: one["fields"].items.map(item))
        }
        standard = schema["defaults"].fields.mapValues { Optional($0).words }
        // PHP writes an empty list when nothing was ever saved.
        let saved = (try? page.decode([String: JSON].self, forKey: .settings)) ?? [:]
        values = standard.merging(
            saved.compactMapValues { raw in
                let value = Optional(raw).fields["value"].words; return value.isEmpty ? nil : value
            }
        ) { $1 }
    }
    public var opacity: Int {
        get { values["calendar_weekday_opacity"].flatMap(Int.init) ?? 100 }
        set { values["calendar_weekday_opacity"] = String(newValue) }
    }
    public static func isColour(_ text: String) -> Bool { text.wholeMatch(of: /#[0-9A-Fa-f]{6}/) != nil }
}

public extension Workspace {
    func calendarSettings() async throws -> CalendarSettingsPage { try await http.page("settings") }
    /// Only what changed, so two people who change different things don't undo each other.
    func saveCalendarSettings(_ new: [String: String], old: [String: String]) async throws {
        try await http.put("settings", new.filter { old[$0.key] != $0.value }.mapValues(JSON.string))
    }
}
