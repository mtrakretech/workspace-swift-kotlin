import ActivityKit
import SwiftUI

/// What the views of a reminder card need.
struct CardReminder {
    let state: ViolaReminderAttributes.ContentState
    let logo: UIImage?
    let isLate: Bool
    let link: URL?
    var from = Color.black, to = Color(red: 0.16, green: 0.14, blue: 0.12), ink = Color.white, accent = Color(red: 0.957, green: 0.91, blue: 0.745)

    /// The system calls a card stale by itself once its time has come, without any message from the server.
    init(_ fixed: ViolaReminderAttributes, _ state: ViolaReminderAttributes.ContentState, isStale: Bool = false) {
        self.state = state
        isLate = state.late || isStale || state.due <= Date.now.timeIntervalSince1970
        logo = Data(base64Encoded: fixed.logo).flatMap(UIImage.init(data:))
        link = URL(string: "viola://reminder/\(fixed.reminder)")
        let colors = (fixed.colors ?? "").split(separator: ",").compactMap { Int($0, radix: 16) }.map {
            Color(red: Double($0 >> 16 & 255) / 255, green: Double($0 >> 8 & 255) / 255, blue: Double($0 & 255) / 255)
        }
        if colors.count == 4 { (from, to, ink, accent) = (colors[0], colors[1], colors[2], colors[3]) }
    }

    static let alarm = Color(red: 1, green: 0.42, blue: 0.36)
    var due: Date { Date(timeIntervalSince1970: state.due) }
    var words: String { state.note.isEmpty ? "Reminder" : state.note }
    /// On the black island. The card itself stands on the client's colours and uses their own text colour.
    var color: Color { isLate ? Self.alarm : accent }
    var people: String {
        [
            state.by.isEmpty ? nil : "From \(state.by)", state.others > 0 ? "+\(state.others) \(state.others == 1 ? "person" : "people")" : nil,
            (state.more ?? 0) > 0 ? "+\(state.more ?? 0) more today" : nil
        ].compactMap(\.self).joined(separator: ", ")
    }
}

struct CardLogo: View {
    var reminder: CardReminder
    var size: CGFloat

    var body: some View {
        let tile = RoundedRectangle(cornerRadius: size * 0.28, style: .continuous)
        ZStack {
            tile.fill(.white.opacity(0.1))
            if let logo = reminder.logo {
                // Screen lets the glass show through the picture's black.
                Image(uiImage: logo).resizable().scaledToFit().frame(width: size * 0.65, height: size * 0.65).blendMode(.screen)
            } else {
                Text(reminder.state.name.prefix(1).uppercased()).font(.system(size: size * 0.55, weight: .bold)).foregroundStyle(reminder.accent)
            }
        }
        .frame(width: size, height: size)
        .overlay { tile.strokeBorder(.white.opacity(0.18), lineWidth: 0.5) }
        .accessibilityLabel(reminder.state.name)
    }
}

/// Runs by itself: down to the time, then up to show how late it is, also when the system does not draw the card again.
struct CardCountdown: View {
    var reminder: CardReminder
    var color: Color?
    var body: some View {
        Text(reminder.due, style: .timer).monospacedDigit().foregroundStyle(color ?? reminder.color).lineLimit(1).minimumScaleFactor(0.6).multilineTextAlignment(.trailing)
            .environment(\.layoutDirection, .leftToRight)
    }
}

struct CardTime: View {
    var reminder: CardReminder
    var color: Color?
    var body: some View {
        Label {
            Text(reminder.due, style: .time)
        } icon: {
            Image(systemName: reminder.isLate ? "exclamationmark.circle.fill" : "alarm.fill")
        }.labelStyle(.titleAndIcon).foregroundStyle(color ?? reminder.color)
    }
}

/// The card on the Lock Screen, and the banner on an iPhone without a Dynamic Island.
struct ReminderCard: View {
    var reminder: CardReminder

    var body: some View {
        VStack(spacing: 10) {
            HStack(spacing: 12) {
                CardLogo(reminder: reminder, size: 50)
                VStack(alignment: .leading, spacing: 3) {
                    Text(reminder.state.name).font(.footnote.weight(.semibold)).lineLimit(1)
                    Text(reminder.words).font(.headline).lineLimit(2).minimumScaleFactor(0.85)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                VStack(alignment: .trailing, spacing: 3) {
                    CardCountdown(reminder: reminder, color: reminder.ink).font(.system(size: 27, weight: .bold, design: .rounded))
                    // Red would disappear on a red client. The text colour turned around can always be read.
                    if reminder.isLate {
                        Text("overdue").font(.caption2.weight(.bold)).foregroundStyle(reminder.from).padding(.horizontal, 8).padding(.vertical, 2).background(
                            reminder.ink, in: .capsule)
                    }
                }
                .frame(width: 104, alignment: .trailing)
            }
            HStack {
                CardTime(reminder: reminder, color: reminder.ink)
                Spacer(minLength: 8)
                Text(reminder.people).lineLimit(1)
            }
            .font(.caption.weight(.medium))
        }
        .foregroundStyle(reminder.ink).padding(.horizontal, 16).padding(.vertical, 14)
        .background(LinearGradient(colors: [reminder.from, reminder.to], startPoint: .topLeading, endPoint: .bottomTrailing))
    }
}
