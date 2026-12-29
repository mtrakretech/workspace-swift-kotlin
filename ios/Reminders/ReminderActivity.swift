import ActivityKit
import SwiftUI
import WidgetKit

@main
struct ViolaExtras: WidgetBundle {
    var body: some Widget { ReminderActivity() }
}

/// A reminder on the Lock Screen and in the Dynamic Island.
struct ReminderActivity: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: ViolaReminderAttributes.self) { context in
            let reminder = CardReminder(context.attributes, context.state, isStale: context.isStale)
            ReminderCard(reminder: reminder).activityBackgroundTint(reminder.from).activitySystemActionForegroundColor(reminder.ink).widgetURL(reminder.link)
        } dynamicIsland: { context in
            let reminder = CardReminder(context.attributes, context.state, isStale: context.isStale)
            return DynamicIsland {
                DynamicIslandExpandedRegion(.leading) { CardLogo(reminder: reminder, size: 48).padding(.leading, 4) }
                DynamicIslandExpandedRegion(.trailing) {
                    VStack(alignment: .trailing, spacing: 1) {
                        CardCountdown(reminder: reminder).font(.system(size: 24, weight: .bold, design: .rounded))
                        if reminder.isLate { Text("overdue").font(.caption2.weight(.semibold)).foregroundStyle(CardReminder.alarm) }
                    }
                    .frame(width: 92, alignment: .trailing).padding(.trailing, 4)
                }
                DynamicIslandExpandedRegion(.center) { Text(reminder.state.name).font(.subheadline.weight(.semibold)).foregroundStyle(.white.opacity(0.75)).lineLimit(1) }
                DynamicIslandExpandedRegion(.bottom) {
                    VStack(alignment: .leading, spacing: 5) {
                        Text(reminder.words).font(.headline).foregroundStyle(.white).lineLimit(2).minimumScaleFactor(0.85).fixedSize(horizontal: false, vertical: true).frame(
                            maxWidth: .infinity, alignment: .leading)
                        HStack {
                            CardTime(reminder: reminder)
                            Spacer(minLength: 8)
                            Text(reminder.people).foregroundStyle(.white.opacity(0.6)).lineLimit(1)
                        }
                        .font(.caption.weight(.medium))
                    }
                    .padding(.horizontal, 6)
                }
            } compactLeading: {
                CardLogo(reminder: reminder, size: 24)
            } compactTrailing: {
                // A running time takes all the width it can get, so it has one of its own.
                CardCountdown(reminder: reminder).font(.system(size: 14, weight: .semibold)).frame(width: 54, alignment: .trailing)
            } minimal: {
                CardLogo(reminder: reminder, size: 22)
            }
            .keylineTint(reminder.color).widgetURL(reminder.link)
        }
    }
}
