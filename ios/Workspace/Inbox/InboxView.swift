import SwiftUI
import WorkspaceCore

struct InboxView: View {
    enum Kind: String, CaseIterable { case all = "All", news = "News", reminders = "Reminders" }
    @Environment(AppModel.self) private var app
    @Environment(SignedIn.self) private var person
    @State private var kind = Kind.all

    var body: some View {
        ScrollView {
            LazyVStack(spacing: 10) {
                Picker("Show", selection: $kind) { ForEach(Kind.allCases, id: \.self) { Text($0.rawValue) } }.pickerStyle(.segmented).padding(.bottom, 4)
                if let inbox = person.inbox.value {
                    let items = inbox.items.filter { kind == .all || $0.isReminder == (kind == .reminders) }, logos = person.clientLogos
                    if items.isEmpty { Quiet(icon: "bell", title: "Nothing here yet").padding(.top, 60) }
                    ForEach(items) { item in
                        Button {
                            open(item)
                        } label: {
                            InboxRow(item: item, logo: item.logoUrl ?? logos.logo(in: [item.title, item.body]))
                        }.buttonStyle(.press)
                    }
                } else if let problem = person.inbox.error {
                    Quiet(icon: "wifi.slash", title: "Could not load your notifications", words: problem, retry: person.inbox.refreshSoon)
                } else {
                    ProgressView().controlSize(.large).frame(minHeight: 260)
                }
            }
            .padding(.horizontal, 16).padding(.vertical, 8).frame(maxWidth: 760).frame(maxWidth: .infinity)
        }
        .animation(.smooth(duration: 0.25), value: kind)
        .refreshable { await person.inbox.refresh() }
        .task { await person.inbox.refresh() }
        .navigationTitle("Notifications").navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if (person.inbox.value?.unreadCount ?? 0) > 0 {
                ToolbarItem(placement: .topBarTrailing) { Button("Mark all as read", systemImage: "checkmark.circle") { person.readAll() } }
            }
        }
    }

    private func open(_ item: InboxItem) {
        person.read(item)
        app.open(link: item.actionUrl)
    }
}

/// A new one is bright with a cream edge. One that was read is gray as a whole, its logo too.
private struct InboxRow: View {
    var item: InboxItem
    /// The client that the notification is about.
    var logo: String?

    var body: some View {
        // A Kurdish notification stands on the right as a whole, its time too.
        let isRight = (item.body.isEmpty ? item.title : item.body).readsFromRight, isNew = item.isUnread
        Panel(padding: 14, fill: isNew ? Self.bright : AnyShapeStyle(Color(hex: 0x101011)), line: isNew ? Look.cream.opacity(0.38) : .white.opacity(0.05)) {
            HStack(alignment: .top, spacing: 12) {
                Group {
                    if let logo {
                        Logo(address: logo, name: item.title, size: 42)
                    } else {
                        Image(systemName: item.isReminder ? "alarm" : isNew ? "bell.badge" : "bell").foregroundStyle(isNew ? Look.cream : Look.faint).frame(width: 42, height: 42)
                    }
                }
                .grayscale(isNew ? 0 : 1).opacity(isNew ? 1 : 0.5)
                VStack(alignment: isRight ? .trailing : .leading, spacing: 4) {
                    Words(item.title).font(isNew ? .viola(15, .bold, .subheadline) : .viola(15, .medium, .subheadline)).foregroundStyle(isNew ? .white : Color(hex: 0x8E8E92))
                    if !item.body.isEmpty { Words(item.body).font(.note).foregroundStyle(isNew ? Color(hex: 0xE2E0D8) : Look.faint).lineLimit(6) }
                    if let at = ErbilTime.moment(item.createdRaw) {
                        TimelineView(.everyMinute) { Text(Clock.distance(from: $0.date, to: at)).font(.small).foregroundStyle(isNew ? Look.cream : Look.faint) }
                    }
                }
                .frame(maxWidth: .infinity, alignment: isRight ? .trailing : .leading)
                if isNew { Circle().fill(Look.reel).frame(width: 10, height: 10).padding(.top, 5).accessibilityLabel("Unread") }
            }
        }
        .animation(.smooth(duration: 0.3), value: isNew)
    }

    private static var bright: AnyShapeStyle { AnyShapeStyle(LinearGradient(colors: [Color(hex: 0x37342A), Color(hex: 0x262521)], startPoint: .topLeading, endPoint: .bottomTrailing)) }
}

nonisolated extension Sequence where Element: Hashable {
    /// Each element once, where it first stood.
    func uniqued() -> [Element] {
        var seen = Set<Element>()
        return filter { seen.insert($0).inserted }
    }
}
