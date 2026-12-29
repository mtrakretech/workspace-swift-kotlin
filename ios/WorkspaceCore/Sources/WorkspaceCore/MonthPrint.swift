import Foundation

/// What one day of a printed month shows.
public struct PrintedDay: Sendable, Equatable {
    public enum Mark: Sendable { case reel, design, cgi, production }
    public var designs = 0, reels = 0, production = 0, cgi = 0
    /// The words on the landscape sheet.
    public var labels: [String] { (designs > 0 ? ["POST"] : []) + (reels > 0 ? ["REEL"] : []) }
    /// The one circle on the portrait sheet.
    public var mark: Mark? { reels > 0 ? .reel : designs > 0 ? .design : cgi > 0 ? .cgi : production > 0 ? .production : nil }
}

/// One client's month on paper.
public struct PrintedMonth: Sendable {
    public var client: ClientRef, month: Month, person: String?, days: [Day: PrintedDay]
    public var designs: Int { days.values.reduce(0) { $0 + $1.designs } }
    public var reels: Int { days.values.reduce(0) { $0 + $1.reels } }
    public var monthName: String { ["January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December"][month.month - 1] }
    public var heading: String { "\(monthName) \(month.year)" + (person.map { " - \($0)" } ?? "") }
    /// Whole weeks from Sunday, with the days before and after the month.
    public var weeks: [[Day]] {
        let start = month.first.adding(days: 1 - month.first.weekday)
        return stride(from: 0, through: start.days(to: month.last), by: 7).map { week in (0 ..< 7).map { start.adding(days: week + $0) } }
    }
}

public extension CalendarPage {
    /// The one client this month is about. A client with several businesses prints each of them.
    func clientToPrint(isClient: Bool) -> ClientRef? {
        previewClient ?? (clientPreviewClients + clients).first { $0.id != nil && $0.id == selectedClientId } ?? (isClient && clients.count == 1 ? clients.first : nil)
    }

    /// A sheet for every client with posts in this month, or for one client whether there is work or not.
    func printed(_ only: ClientRef? = nil) -> [PrintedMonth] {
        let month = Month(year, self.month)
        let mine = entries.flatMap { text, all in Day(text).map { day in Month(of: day) == month ? all.map { (day: day, entry: $0) } : [] } ?? [] }.filter {
            $0.entry.client?.id != nil
        }
        let person = canFilterOverview ? employees.first { $0.id == selectedUserId }?.name : nil
        func sheet(_ client: ClientRef) -> PrintedMonth {
            let work = mine.filter { $0.entry.client?.id == client.id }
            // The colours for printing come with the chosen client or with the work, not with the plain list.
            let known = [previewClient?.id == client.id ? previewClient : nil, client].compactMap(\.self) + work.compactMap(\.entry.client)
            var whole = client
            (whole.mainLogoUrl, whole.primaryColor, whole.accentColor, whole.reelColor, whole.textColor) = (
                known.lazy.compactMap(\.mainLogoUrl).first, known.lazy.compactMap(\.primaryColor).first, known.lazy.compactMap(\.accentColor).first,
                known.lazy.compactMap(\.reelColor).first, known.lazy.compactMap(\.textColor).first
            )
            var days: [Day: PrintedDay] = [:]
            for (day, entry) in work {
                var one = days[day] ?? PrintedDay()
                switch entry.phase {
                case .post: if entry.workType?.kind == .reel { one.reels += 1 } else { one.designs += 1 }
                case .production: one.production += 1
                case .cgi: one.cgi += 1
                default: break
                }
                days[day] = one
            }
            return PrintedMonth(client: whole, month: month, person: person, days: days)
        }
        if let only { return [sheet(only)] }
        var seen: Set<Int> = []
        let listed = clients.isEmpty ? mine.compactMap(\.entry.client).filter { $0.id.map { seen.insert($0).inserted } ?? false } : clients
        return listed.map(sheet).filter { $0.designs + $0.reels > 0 }
    }
}
