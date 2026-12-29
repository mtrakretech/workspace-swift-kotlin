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
                    let items = inbox.items.filter { kind == .all || $0.isReminder == (kind == .reminders) }
                    if items.isEmpty { Quiet(icon: "bell", title: "Nothing here yet").padding(.top, 60) }
                    ForEach(items) { item in
                        Button {
                            open(item)
                        } label: {
                            InboxRow(item: item)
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

private struct InboxRow: View {
    var item: InboxItem

    var body: some View {
        Panel(padding: 14) {
            HStack(alignment: .top, spacing: 12) {
                if let logo = item.logoUrl {
                    Portrait(address: logo, name: item.title, size: 42)
                } else {
                    Image(systemName: item.isReminder ? "alarm" : "bell").foregroundStyle(Look.cream).frame(width: 42, height: 42).background(Look.cream.opacity(0.1), in: .circle)
                }
                VStack(alignment: .leading, spacing: 4) {
                    Words(item.title).font(.strong).foregroundStyle(item.isUnread ? .white : Look.quiet)
                    if !item.body.isEmpty { Words(item.body).font(.note).foregroundStyle(Look.quiet).lineLimit(6) }
                    if let at = ErbilTime.moment(item.createdRaw) {
                        TimelineView(.everyMinute) { Text(Clock.distance(from: $0.date, to: at)).font(.small).foregroundStyle(Look.faint) }
                    }
                }
                Spacer(minLength: 0)
                if item.isUnread { Circle().fill(Look.reel).frame(width: 9, height: 9).padding(.top, 6).accessibilityLabel("Unread") }
            }
        }
    }
}

struct SearchView: View {
    @Environment(AppModel.self) private var app
    @Environment(SignedIn.self) private var person
    @State private var text = ""
    @State private var isOpen = true
    @State private var found: [Finding]?
    @State private var problem: String?

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 10) {
                if let problem {
                    Quiet(icon: "wifi.slash", title: "Search did not work", words: problem)
                } else if let found {
                    if found.isEmpty { Quiet(icon: "magnifyingglass", title: "Nothing found") }
                    let groups = Dictionary(grouping: found, by: \.category)
                    ForEach(found.map(\.category).uniqued(), id: \.self) { category in
                        SectionTitle(text: category, count: groups[category]?.count).padding(.top, 8)
                        ForEach(groups[category] ?? []) { one in
                            Button {
                                app.open(link: one.url)
                            } label: {
                                Panel(padding: 14) {
                                    Words(one.title).font(.strong).foregroundStyle(.white).lineLimit(2)
                                    if !one.subtitle.isEmpty { Words(one.subtitle).font(.note).foregroundStyle(Look.quiet).lineLimit(2).padding(.top, 3) }
                                }
                            }
                            .buttonStyle(.press)
                        }
                    }
                } else {
                    Quiet(icon: "magnifyingglass", title: "Find anything", words: "Type at least two letters.")
                }
            }
            .padding(.horizontal, 16).padding(.vertical, 8).frame(maxWidth: 760).frame(maxWidth: .infinity)
        }
        .scrollDismissesKeyboard(.immediately)
        .navigationTitle("Search").navigationBarTitleDisplayMode(.inline)
        .searchable(text: $text, isPresented: $isOpen, placement: .navigationBarDrawer(displayMode: .always), prompt: "Clients, tasks, files")
        .task(id: text) { await search() }
    }

    private func search() async {
        problem = nil
        let wanted = text.trimmingCharacters(in: .whitespaces)
        guard wanted.count >= 2 else {
            found = nil
            return
        }
        // Waits for a pause in the typing. A new letter cancels this and starts again.
        do {
            try await Task.sleep(for: .milliseconds(300))
            found = try await person.workspace.search(String(wanted.prefix(100)))
        } catch is CancellationError {
        } catch WorkspaceError.signedOut {
            app.expired()
        } catch {
            if !Task.isCancelled { problem = error.localizedDescription }
        }
    }
}

nonisolated extension Sequence where Element: Hashable {
    /// Each element once, where it first stood.
    func uniqued() -> [Element] {
        var seen = Set<Element>()
        return filter { seen.insert($0).inserted }
    }
}
