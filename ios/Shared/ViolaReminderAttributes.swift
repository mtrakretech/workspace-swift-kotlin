import ActivityKit
import Foundation

/// One reminder on the Lock Screen and in the Dynamic Island. The app and its extension both hold it.
/// The server starts these cards by push, so the names and the kinds of every value here must match its message exactly.
nonisolated struct ViolaReminderAttributes: ActivityAttributes {
    struct ContentState: Codable, Hashable {
        var name: String
        var note: String
        /// Seconds since 1970.
        var due: Double
        /// Empty when the person set it for themselves.
        var by: String
        /// How many colleagues have the same reminder.
        var others: Int
        var late: Bool
        /// On the next reminder's card only: how many more there are today than the phone can show.
        var more: Int?
    }

    /// The server's number for this card, a dot, and the proof that this phone answers for it.
    var ticket: String
    /// `r12` is a calendar reminder and `t5` a task's.
    var reminder: String
    /// A small picture on black, as text: a card cannot load anything itself. It may be empty.
    var logo: String
    /// The client's colours: "from,to,text,accent", without #.
    var colors: String?

    var id: String { String(ticket.prefix { $0 != "." }) }
}
