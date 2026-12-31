import SwiftUI
import WorkspaceCore

/// The days of a chat. A day with messages can be chosen, and the chat goes to its first message.
struct ChatCalendar: View {
    var chat: String
    /// The day that is being read.
    var shown: Date?
    var go: (ChatDay) -> Void
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var days: [ChatDay] = []
    @State private var isWhole = false
    @State private var isAsked = false

    var body: some View {
        VStack(spacing: 6) {
            ChatSheetHead(title: "Go to a day", words: words) { dismiss() }
            if days.isEmpty { Spacer(); if isAsked { Text("No messages yet").font(.text).foregroundStyle(ChatLook.soft) } else { ProgressView().tint(.white) }; Spacer() } else {
                DayPicker(days: days, shown: shown) { one in dismiss(); go(one) }.padding(.horizontal, 14)
            }
            Spacer(minLength: 0)
            HStack(spacing: 10) {
                key("First message", "arrow.up.to.line", days.first)
                key("Today", "calendar", days.last.flatMap { ErbilTime.calendar.isDateInToday($0.day) ? $0 : nil })
            }.padding(.horizontal, 18).padding(.bottom, 10)
        }
        .chatSheet().presentationDetents([.height(610)]).presentationDragIndicator(.hidden)
        .task {
            days = person.chats.daysHere(chat)
            let all = await person.chats.days(chat)
            if let all { days = all }
            (isWhole, isAsked) = (all != nil || person.chats.isSample, true)
        }
    }

    private var words: String { !isAsked ? "Looking for the days with messages" : isWhole ? "Days with messages are bright" : "Only the days on this phone" }

    /// "First message" only when the first day of the whole chat is known.
    private func key(_ title: String, _ icon: String, _ day: ChatDay?) -> some View {
        Button { if let day { dismiss(); go(day) } } label: {
            Label(title, systemImage: icon).labelStyle(TightLabel()).font(.viola(16, .semibold)).foregroundStyle(.white).opacity(day == nil ? 0.4 : 1).frame(maxWidth: .infinity).frame(height: 48).contentShape(.capsule)
        }
        .buttonStyle(.plain).glassEffect(.regular.interactive(), in: .capsule).disabled(day == nil)
    }
}

/// The phone's own calendar.
private struct DayPicker: UIViewRepresentable {
    var days: [ChatDay]
    var shown: Date?
    var choose: (ChatDay) -> Void

    final class Helper: NSObject, UICalendarSelectionSingleDateDelegate {
        var days: [DateComponents: ChatDay] = [:]
        var choose: (ChatDay) -> Void = { _ in }
        static func key(_ day: DateComponents) -> DateComponents { DateComponents(year: day.year, month: day.month, day: day.day) }
        func dateSelection(_ selection: UICalendarSelectionSingleDate, canSelectDate day: DateComponents?) -> Bool { day.map { days[Self.key($0)] != nil } ?? false }
        func dateSelection(_ selection: UICalendarSelectionSingleDate, didSelectDate day: DateComponents?) {
            guard let one = day.flatMap({ days[Self.key($0)] }) else { return }
            UISelectionFeedbackGenerator().selectionChanged()
            choose(one)
        }
    }
    func makeCoordinator() -> Helper { Helper() }

    func makeUIView(context: Context) -> UICalendarView {
        let view = UICalendarView()
        // The words of the chats are English, and its days are those of Erbil.
        var calendar = ErbilTime.calendar
        calendar.locale = Locale(identifier: "en_US")
        (view.calendar, view.locale, view.timeZone, view.tintColor, view.overrideUserInterfaceStyle, view.fontDesign) = (calendar, Locale(identifier: "en_US"), ErbilTime.zone, UIColor(Look.cream), .dark, .rounded)
        fill(view, context.coordinator)
        let choice = UICalendarSelectionSingleDate(delegate: context.coordinator)
        view.selectionBehavior = choice
        if let shown, days.contains(where: { $0.day == shown }) { choice.setSelected(ErbilTime.calendar.dateComponents([.year, .month, .day], from: shown), animated: false) }
        view.setVisibleDateComponents(ErbilTime.calendar.dateComponents([.year, .month], from: shown ?? days.last?.day ?? .now), animated: false)
        view.setContentCompressionResistancePriority(.defaultLow, for: .horizontal)
        return view
    }
    func updateUIView(_ view: UICalendarView, context: Context) {
        guard context.coordinator.days.count != days.count else { return }
        fill(view, context.coordinator)
        (view.selectionBehavior as? UICalendarSelectionSingleDate)?.updateSelectableDates()
    }
    private func fill(_ view: UICalendarView, _ helper: Helper) {
        helper.choose = choose
        helper.days = Dictionary(days.map { (Helper.key(ErbilTime.calendar.dateComponents([.year, .month, .day], from: $0.day)), $0) }) { $1 }
        let first = days.first?.day ?? .now
        view.availableDateRange = DateInterval(start: min(first, .now), end: max(.now, days.last?.day ?? .now))
    }
}
