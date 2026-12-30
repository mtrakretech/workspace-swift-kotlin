import SwiftUI
import WorkspaceCore

/// Every task that is not done. Only a Super Admin opens it.
struct LateWorkView: View {
    @Environment(SignedIn.self) private var person
    @State private var isLateOnly = true
    @State private var who: Int?
    @State private var client: Int?
    @State private var chosen: Set<Int> = []
    @State private var isFinishing = false
    @State private var isGiving = false
    @State private var isBusy = false

    var body: some View {
        let late = person.reports.late
        let shown = late.value?.shown(lateOnly: isLateOnly, person: who, client: client) ?? []
        // Only what is on screen can be changed, so a filter also takes tasks out of the choice.
        let picked = shown.map(\.id).filter(chosen.contains)
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 8) {
                if let page = late.value {
                    if let problem = late.error { OldNews(problem: problem) }
                    filters(page)
                    if shown.isEmpty {
                        Quiet(icon: "checkmark.circle", title: who == nil && client == nil ? "Nothing is late" : "No tasks for this choice").padding(.top, 40)
                    } else {
                        GroupTitle(title: "Select all", tasks: shown.map(\.id), chosen: $chosen)
                        ForEach(months(shown), id: \.title) { month in
                            GroupTitle(title: month.title, tasks: month.tasks.map(\.id), chosen: $chosen).padding(.top, 8)
                            ForEach(month.tasks) { task in LateRow(task: task, isChosen: chosen.contains(task.id)) { chosen.formSymmetricDifference([task.id]) } }
                        }
                    }
                } else if let problem = late.error {
                    Quiet(icon: "wifi.slash", title: "Late work could not be loaded", words: problem, retry: late.refreshSoon)
                } else {
                    ProgressView().controlSize(.large).frame(maxWidth: .infinity, minHeight: 260)
                }
            }
            .padding(.horizontal, 16).padding(.vertical, 8).frame(maxWidth: 720).frame(maxWidth: .infinity)
        }
        .safeAreaInset(edge: .bottom) { if !picked.isEmpty { actions(picked).transition(.move(edge: .bottom).combined(with: .opacity)) } }
        .animation(.snappy(duration: 0.3), value: picked.isEmpty)
        .refreshable { await late.refresh() }
        .navigationTitle("Late work")
        .task { await late.refresh() }
        .sensoryFeedback(.selection, trigger: chosen)
        .confirmationDialog(
            "Mark \(count(picked)) done? They count as finished in Reports for the people on them. Nobody gets a notification.", isPresented: $isFinishing,
            titleVisibility: .visible
        ) {
            Button("Mark done") { send { await person.reports.finish(picked) } }
        }
        .appSheet(isPresented: $isGiving) {
            GiveSheet(
                title: "Give \(count(picked)) to", from: late.value?.people.first { $0.id == who }, people: (late.value?.employees ?? []).filter { $0.id != who }, isBusy: isBusy
            ) { one in
                send { await person.reports.give(picked, to: one, from: who) }
            }
        }
    }

    private func count(_ tasks: [Int]) -> String { tasks.count == 1 ? "1 task" : "\(tasks.count) tasks" }

    private func send(_ work: @escaping () async -> Bool) {
        isBusy = true
        Task {
            if await work() { (chosen, isGiving) = ([], false) }
            isBusy = false
        }
    }

    private func months(_ tasks: [LateWorkPage.Item]) -> [(title: String, tasks: [LateWorkPage.Item])] {
        var groups: [(title: String, tasks: [LateWorkPage.Item])] = []
        for task in tasks {
            let title = task.due.map { Clock.month($0.start) } ?? "No date"
            if let place = groups.firstIndex(where: { $0.title == title }) { groups[place].tasks.append(task) } else { groups.append((title, [task])) }
        }
        return groups
    }

    private func filters(_ page: LateWorkPage) -> some View {
        VStack(spacing: 10) {
            Picker("Show", selection: $isLateOnly) {
                Text("Late \(page.tasks.count(where: \.isLate))").tag(true)
                Text("All open \(page.tasks.count)").tag(false)
            }
            .pickerStyle(.segmented)
            HStack(spacing: 10) {
                menu("Everyone", page.people, $who)
                menu("All clients", page.clients, $client)
            }
        }
    }

    private func menu(_ all: String, _ faces: [LateWorkPage.Face], _ choice: Binding<Int?>) -> some View {
        Menu {
            Picker(all, selection: choice) {
                Text(all).tag(Int?.none)
                ForEach(faces) { Text($0.name).tag(Int?.some($0.id)) }
            }
        } label: {
            HStack(spacing: 6) {
                Words(faces.first { $0.id == choice.wrappedValue }?.name ?? all).font(.strong).lineLimit(1)
                Spacer(minLength: 0)
                Image(systemName: "chevron.up.chevron.down").font(.system(size: 12)).foregroundStyle(Look.quiet)
            }
            .foregroundStyle(choice.wrappedValue == nil ? .white : Look.cream).padding(.horizontal, 14).frame(minHeight: 44).background(Look.raised, in: .capsule).overlay {
                Capsule().strokeBorder(Look.line)
            }
        }
    }

    private func actions(_ picked: [Int]) -> some View {
        HStack(spacing: 10) {
            Button("Choose none", systemImage: "xmark") { chosen = [] }.labelStyle(.iconOnly).buttonStyle(.glass).buttonBorderShape(.circle).controlSize(.large)
            Text("\(picked.count)").font(.title).monospacedDigit().contentTransition(.numericText())
            QuietButton(title: "Give to", icon: "person.badge.plus") { isGiving = true }
            MainButton(title: "Done", icon: "checkmark", isBusy: isBusy) { isFinishing = true }
        }
        .padding(.horizontal, 16).padding(.vertical, 8).frame(maxWidth: 520)
    }
}

private struct GroupTitle: View {
    var title: String
    var tasks: [Int]
    @Binding var chosen: Set<Int>

    var body: some View {
        let count = tasks.count(where: chosen.contains)
        Button {
            if count == tasks.count { chosen.subtract(tasks) } else { chosen.formUnion(tasks) }
        } label: {
            HStack(spacing: 12) {
                Box(state: count == 0 ? .off : count == tasks.count ? .on : .some)
                Text(title).font(.title)
                Spacer()
                Text("\(tasks.count)").font(.small).foregroundStyle(Look.quiet)
            }
            .foregroundStyle(.white).padding(.horizontal, 12).frame(minHeight: 44).contentShape(.rect)
        }
        .buttonStyle(.plain).accessibilityValue("\(count) of \(tasks.count) chosen")
    }
}

private struct Box: View {
    enum State { case off, some, on }
    var state: State

    var body: some View {
        Image(systemName: state == .off ? "circle" : state == .on ? "checkmark.circle.fill" : "minus.circle.fill")
            .font(.system(size: 22)).foregroundStyle(state == .off ? Look.faint : Look.cream).contentTransition(.symbolEffect(.replace)).accessibilityHidden(true)
    }
}

private struct LateRow: View {
    var task: LateWorkPage.Item
    var isChosen: Bool
    var choose: () -> Void

    var body: some View {
        Button(action: choose) {
            Panel(padding: 12, radius: 20) {
                HStack(spacing: 12) {
                    Box(state: isChosen ? .on : .off)
                    Logo(address: task.client?.image, name: task.name, size: 38)
                    VStack(alignment: .leading, spacing: 2) {
                        Words(task.name).font(.strong).lineLimit(1)
                        if !task.notes.isEmpty { Paragraph(task.notes).font(.small).foregroundStyle(Look.quiet).lineLimit(1) }
                        HStack(spacing: 6) {
                            if let type = task.type {
                                Circle().fill(Color(server: task.color) ?? Look.quiet).frame(width: 7, height: 7)
                                Text(type).foregroundStyle(Look.quiet)
                            }
                            Words(task.people.map(\.name).joined(separator: ", ")).foregroundStyle(Look.faint)
                        }
                        .font(.small).lineLimit(1)
                    }
                    Spacer(minLength: 0)
                    VStack(alignment: .trailing, spacing: 6) {
                        Text(task.due.map { Clock.shortDay($0.start) } ?? "No date").font(.small).foregroundStyle(task.isLate ? Look.late : Look.quiet)
                        Faces(people: task.people.map { ($0.name, $0.image) }, size: 20, most: 3)
                    }
                }
            }
            .foregroundStyle(.white)
        }
        .buttonStyle(.press).accessibilityAddTraits(isChosen ? .isSelected : [])
    }
}

private struct GiveSheet: View {
    var title: String
    var from: LateWorkPage.Face?
    var people: [LateWorkPage.Face]
    var isBusy: Bool
    var give: (LateWorkPage.Face) -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            List {
                Section {
                    ForEach(people) { one in
                        Button {
                            give(one)
                        } label: {
                            HStack(spacing: 12) {
                                Portrait(address: one.image, name: one.name, size: 40)
                                Words(one.name).font(.text).foregroundStyle(.white)
                            }
                        }
                        .disabled(isBusy)
                    }
                } header: {
                    Text(
                        (from.map { "The new person takes \($0.name)'s place." } ?? "The new person takes the place of each task's owner.")
                            + " Others on a task stay. Nobody gets a notification."
                    ).font(.note).textCase(nil)
                }
            }
            .navigationTitle(title).navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel", systemImage: "xmark", role: .cancel) { dismiss() } } }
        }
    }
}
