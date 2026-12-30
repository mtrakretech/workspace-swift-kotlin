import SwiftUI
import WorkspaceCore

/// A day, a time or both in the app's own letters. A press opens the calendar or the wheels over it. The system's small
/// date picker brings a box of its own, which stood inside ours.
private struct DateButton<Label: View>: View {
    var title: String
    @Binding var date: Date
    var from: Date?
    var parts: DatePickerComponents
    @ViewBuilder var label: (String) -> Label
    @State private var isOpen = false

    var body: some View {
        let words = Self.words(date, parts)
        Button {
            // The keyboard would leave no room for the calendar.
            UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
            isOpen = true
        } label: {
            label(words).contentShape(.rect)
        }
        .buttonStyle(.plain).accessibilityLabel(title).accessibilityValue(words)
        .popover(isPresented: $isOpen) {
            Group { if parts == .hourAndMinute { picker.datePickerStyle(.wheel) } else { picker.datePickerStyle(.graphical) } }
                .labelsHidden().tint(Look.gold).environment(\.timeZone, ErbilTime.zone).environment(\.calendar, ErbilTime.calendar)
                // Morning and afternoon as in the words of the field.
                .environment(\.locale, Locale(identifier: "en_US"))
                .frame(width: 320).padding(12).presentationCompactAdaptation(.popover)
        }
        .sensoryFeedback(.selection, trigger: date)
        #if DEBUG
        .task(id: Demo.cards.picks) {
            // The sheet that holds it comes up first.
            try? await Task.sleep(for: .seconds(1.5))
            isOpen = Demo.cards.picks == title
        }
        #endif
    }

    private var picker: some View { DatePicker(title, selection: $date, in: (from ?? .distantPast)..., displayedComponents: parts) }

    private static func words(_ date: Date, _ parts: DatePickerComponents) -> String {
        if parts == .hourAndMinute { return Clock.time(date) }
        let day = date.formatted(Date.FormatStyle(locale: Locale(identifier: "en_US"), calendar: ErbilTime.calendar, timeZone: ErbilTime.zone).day().month(.abbreviated).year())
        return parts == .date ? day : "\(day), \(Clock.time(date))"
    }
}

/// In one of our own boxes, beside the text fields.
struct DateField: View {
    /// Without a name over it, as in a row of filters.
    var isNamed = true
    var title: String
    @Binding var date: Date
    var from: Date?
    var parts: DatePickerComponents = .date

    var body: some View {
        if isNamed { Field(label: title) { button } } else { button.padding(.horizontal, 14).frame(minHeight: 44).background(Look.inset, in: .rect(cornerRadius: 12)) }
    }

    private var button: some View {
        DateButton(title: title, date: $date, from: from, parts: parts) { words in
            HStack(spacing: 10) {
                Image(systemName: parts == .hourAndMinute ? "clock" : "calendar").font(.system(size: 15, weight: .medium)).foregroundStyle(Look.cream)
                Text(words).font(isNamed ? .text : .strong).monospacedDigit().lineLimit(1).minimumScaleFactor(0.7).contentTransition(.numericText())
                if isNamed { Spacer(minLength: 0) }
            }
            .frame(minHeight: isNamed ? 54 : 44)
        }
    }
}

/// A row of a form: the name, and the date at its end without another box.
struct DateRow: View {
    var title: String
    @Binding var date: Date
    var from: Date?
    var parts: DatePickerComponents = .date

    var body: some View {
        DateButton(title: title, date: $date, from: from, parts: parts) { words in
            // Large letters get a line of their own.
            ViewThatFits(in: .horizontal) {
                HStack(spacing: 12) {
                    Text(title); Spacer(minLength: 12); value(words)
                }
                VStack(alignment: .leading, spacing: 4) {
                    Text(title); value(words)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .font(.text).frame(minHeight: 30)
        }
    }

    private func value(_ words: String) -> some View { Text(words).foregroundStyle(Look.cream).monospacedDigit().contentTransition(.numericText()) }
}

/// Only the words, for two times in one row.
struct DateWords: View {
    var title: String
    @Binding var date: Date
    var parts: DatePickerComponents = .date
    var body: some View {
        DateButton(title: title, date: $date, parts: parts) {
            Text($0).font(.text).foregroundStyle(Look.cream).monospacedDigit().padding(.horizontal, 4).frame(minWidth: 44, minHeight: 44)
        }
    }
}

extension Binding where Value == Day {
    /// The workspace's days are Erbil's, wherever the phone is.
    var moment: Binding<Date> {
        Binding<Date> {
            wrappedValue.start
        } set: {
            wrappedValue = Day(at: $0)
        }
    }
}
