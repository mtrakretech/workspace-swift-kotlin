import SwiftUI
import WorkspaceCore

/// Every reminder this person got or set, and what became of it.
struct MyRemindersView: View {
    @Environment(SignedIn.self) private var person
    @State private var who: Int?
    @State private var side = ReminderHistory.Side.own
    @State private var filter = ReminderHistory.Filter.all
    @State private var shown = 30

    var body: some View {
        Loaded(who, areas: ["tasks"]) {
            try await person.workspace.reminderHistory(of: who)
        } content: { page, remote in
            let own = page.list(.own), list = page.list(side, filter)
            if !page.team.isEmpty { choice(page) }
            HStack(spacing: 10) {
                Figure(name: "Upcoming", value: "\(own.count { $0.status == .upcoming })")
                Figure(name: "Not done yet", value: "\(own.count { $0.status == .waiting })", tint: own.contains { $0.status == .waiting } ? Look.late : .white)
                Figure(name: "Done", value: "\(own.count { $0.status == .done })", tint: Look.done)
            }
            Picker("Whose", selection: $side) {
                Text("\(who == nil ? "For me" : "For them") · \(own.count)").tag(ReminderHistory.Side.own)
                Text("Set for others · \(page.list(.set).count)").tag(ReminderHistory.Side.set)
            }
            .pickerStyle(.segmented)
            Choices(all: ReminderHistory.Filter.allCases.map { ($0, $0.rawValue) }, chosen: $filter)
            if list.isEmpty { Quiet(icon: "alarm", title: filter == .all ? "No reminders here yet" : "None with this status").padding(.top, 30) }
            ForEach(list.prefix(shown)) { one in RecordCard(one: one, side: side, me: who == nil ? page.user : nil) { await finish(one, remote) } }
            if list.count > shown { QuietButton(title: "Show more") { shown += 30 } }
        }
        .onChange(of: [side == .own ? 0 : 1, ReminderHistory.Filter.allCases.firstIndex(of: filter) ?? 0, who ?? 0]) { shown = 30 }
        .animation(.smooth(duration: 0.25), value: filter).animation(.smooth(duration: 0.25), value: side)
        .navigationTitle("Reminders").navigationBarTitleDisplayMode(.inline)
    }

    private func choice(_ page: ReminderHistory) -> some View {
        Menu {
            Picker(
                "Reminders of",
                selection: Binding {
                    who ?? page.user
                } set: {
                    who = $0 == person.account.id ? nil : $0
                }
            ) { ForEach(page.team) { Text($0.name).tag($0.id) } }
        } label: {
            Inset {
                HStack {
                    Text("Reminders of").foregroundStyle(Look.quiet); Words(page.team.first { $0.id == (who ?? page.user) }?.name ?? "").foregroundStyle(.white); Spacer();
                    Image(systemName: "chevron.up.chevron.down").font(.system(size: 12)).foregroundStyle(Look.quiet)
                }.font(.text)
            }
        }
    }

    private func finish(_ one: ReminderRecord, _ remote: Remote<ReminderHistory>) async {
        guard let id = one.finish else { return }
        do {
            try await person.workspace.finishReminder(id)
            person.added("Reminder done.")
        } catch { person.tell(error.localizedDescription, isProblem: true) }
        await remote.refresh()
    }
}

private struct RecordCard: View {
    var one: ReminderRecord
    var side: ReminderHistory.Side
    var me: Int?
    var finish: () async -> Void
    @State private var isAsking = false
    @State private var isBusy = false

    var body: some View {
        Panel(padding: 14, radius: 18) {
            HStack(alignment: .top, spacing: 12) {
                Logo(address: one.logo, name: one.title, size: 40).padding(3).background(Look.inset, in: .rect(cornerRadius: 12))
                VStack(alignment: .leading, spacing: 7) {
                    HStack(alignment: .firstTextBaseline) {
                        Words(one.title).font(.strong)
                        Spacer(minLength: 8)
                        Label(status.name, systemImage: status.icon).labelStyle(TightLabel()).font(.small).foregroundStyle(status.color).fixedSize()
                    }
                    if !one.note.isEmpty { Paragraph(one.note).font(.note).foregroundStyle(Look.quiet) }
                    line("Time", Self.when(one.time))
                    if side == .set { line("For", name(one.person)) }
                    line("Set by", [name(one.setBy), one.set.map(Self.when)].compactMap(\.self).joined(separator: " · "))
                    if let closed = one.closed, one.status != .sent {
                        line(one.status == .done ? "Marked done" : "Removed", [name(one.closedBy), Self.when(closed), one.delay].compactMap(\.self).joined(separator: " · "))
                    }
                    if one.finish != nil {
                        QuietButton(title: isBusy ? "Saving…" : "Done", icon: "checkmark", tint: Look.done) { isAsking = true }.disabled(isBusy)
                            .confirmationDialog("Is it finished?", isPresented: $isAsking, titleVisibility: .visible) {
                                Button("Yes, done") {
                                    Task {
                                        isBusy = true; await finish(); isBusy = false
                                    }
                                }
                                Button("Not yet", role: .cancel) {}
                            }
                    }
                }
            }
        }
    }

    private static func when(_ date: Date) -> String { "\(Clock.shortDay(date)), \(Clock.time(date))" }
    private func name(_ who: ReminderRecord.Person?) -> String { who.map { $0.id == me ? "You" : $0.name } ?? "Someone who left" }
    private func line(_ name: String, _ words: String) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 8) {
            Text(name).foregroundStyle(Look.faint).frame(width: 82, alignment: .leading); Words(words).foregroundStyle(.white)
        }.font(.small)
    }

    private var status: (name: String, icon: String, color: Color) {
        switch one.status {
        case .upcoming: ("Upcoming", "clock", Look.cream)
        case .waiting: ("Not done yet", "hourglass", Look.late)
        case .done: ("Done", "checkmark", Look.done)
        case .removed: ("Removed", "trash", Look.quiet)
        case .sent: ("Sent", "bell.badge", Look.quiet)
        }
    }
}
