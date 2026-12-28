import SwiftUI
import WorkspaceCore

struct TaskRow: View {
    var task: WorkspaceTask
    var showsPeople: Bool
    /// On the calendar a task has a state for each of its days.
    var status: TaskStatus?
    var open: () -> Void

    var body: some View {
        let isDone = status.map { $0 == .completed } ?? task.isDone
        Button(action: open) {
            Panel(padding: 12) {
                HStack(spacing: 12) {
                    Portrait(address: task.client?.mainLogoUrl, name: task.clientName, size: 46, ring: Color(server: task.client?.primaryColor) ?? Look.line)
                    VStack(alignment: .leading, spacing: 5) {
                        Words(task.clientName).font(.title).strikethrough(isDone).foregroundStyle(isDone ? Look.quiet : .white).lineLimit(1)
                        if showsPeople, !task.people.isEmpty {
                            HStack(spacing: 8) {
                                Faces(people: task.people.map { ($0.name, $0.avatarUrl) })
                                if task.people.count == 1 { Words(task.people[0].name).font(.small).foregroundStyle(Look.quiet).lineLimit(1) }
                            }
                        }
                    }
                    Spacer(minLength: 0)
                    if isDone { Image(systemName: "checkmark.circle.fill").font(.system(size: 20)).foregroundStyle(Look.done).accessibilityLabel("Done") }
                    KindTag(type: task.workType)
                }
            }
        }
        .buttonStyle(.press)
    }
}

struct ReminderRow: View {
    var reminder: Reminder
    var open: () -> Void

    var body: some View {
        TimelineView(.periodic(from: .now, by: 15)) { time in
            let isLate = reminder.isOverdue(at: time.date)
            Button(action: open) {
                Panel(padding: 12) {
                    HStack(spacing: 12) {
                        Portrait(address: reminder.clientLogo, name: reminder.client ?? "Reminder", size: 46, ring: Color(server: reminder.clientColor) ?? Look.line)
                        VStack(alignment: .leading, spacing: 3) {
                            Words(reminder.client ?? "Reminder").font(.title).lineLimit(1)
                            if !reminder.note.isEmpty { Words(reminder.note).font(.note).foregroundStyle(Look.quiet).lineLimit(2) }
                        }
                        Spacer(minLength: 0)
                        VStack(alignment: .trailing, spacing: 3) {
                            Text(Clock.time(reminder.at)).font(.strong).foregroundStyle(isLate ? Look.late : Look.cream)
                            Text(Clock.distance(from: time.date, to: reminder.at)).font(.small).foregroundStyle(isLate ? Look.late : Look.quiet)
                        }
                        .fixedSize()
                    }
                }
            }
            .buttonStyle(.press)
        }
    }
}

/// A sheet as tall as what it holds, up to the whole screen.
struct FittedSheet<Content: View>: View {
    @ViewBuilder var content: Content
    @State private var height: CGFloat = 420

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) { content }.padding(.horizontal, 22).padding(.top, 30).padding(.bottom, 16).frame(maxWidth: .infinity, alignment: .leading)
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height = $0 }
        }
        .scrollBounceBehavior(.basedOnSize).presentationDetents([.height(height), .large]).presentationDragIndicator(.visible)
    }
}

/// One task in full, with every step this person can take on it.
struct TaskSheet: View {
    var opened: WorkspaceTask
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    @State private var notes = ""
    @State private var busy: TaskPhase?

    init(task: WorkspaceTask) { opened = task }

    /// After a change the sheet shows the server's fresh copy of the same task.
    private var task: WorkspaceTask {
        let home = person.home.value.map { $0.yesterdayTasks + $0.todayTasks + $0.tomorrowTasks } ?? []
        return home.first { $0.id == opened.id } ?? person.calendar.task(opened.id) ?? opened
    }

    var body: some View {
        FittedSheet {
            HStack(spacing: 14) {
                Portrait(address: task.client?.mainLogoUrl, name: task.clientName, size: 58, ring: Color(server: task.client?.primaryColor) ?? Look.line)
                VStack(alignment: .leading, spacing: 6) {
                    Words(task.clientName).font(.heading).lineLimit(2)
                    KindTag(type: task.workType)
                }
            }
            days
            if person.access.seesTeamDetails { team }
            if task.workType?.kind == .design, task.status(.post) == .completed, task.canEdit {
                Inset {
                    Toggle("Published", isOn: Binding { task.isPublished } set: { now in Task { await person.publish(task, now) } }).font(.text).tint(Look.done)
                }
            }
            if !task.openSteps.isEmpty { finish }
        }
        .interactiveDismissDisabled(busy != nil)
    }

    private var days: some View {
        VStack(spacing: 8) {
            ForEach([(TaskPhase.prepare, task.prepareDay), (.production, task.productionDay), (.post, task.scheduledDay)], id: \.0) { phase, day in
                if let day, phase != .post || ![.prepare, .production].contains(task.mode) {
                    let isDone = task.status(phase) == .completed
                    Inset {
                        HStack(spacing: 12) {
                            Image(systemName: isDone ? "checkmark.circle.fill" : "calendar").foregroundStyle(isDone ? Look.done : Look.quiet).accessibilityLabel(isDone ? "Done" : "")
                            Text(phase.label).font(.note)
                            Spacer(minLength: 4)
                            Text(Clock.day(day.start)).font(.strong).multilineTextAlignment(.trailing)
                            if isDone, person.access.isAdmin {
                                Button("Undo") { run(phase) { await person.reopen(task, phase) } }.font(.strong).foregroundStyle(Look.cream).disabled(busy != nil)
                            }
                        }
                    }
                }
            }
        }
    }

    @ViewBuilder private var team: some View {
        if !task.people.isEmpty {
            VStack(alignment: .leading, spacing: 8) {
                Text("For").font(.small).foregroundStyle(Look.quiet)
                ForEach(task.people) { one in
                    HStack(spacing: 10) {
                        Portrait(address: one.avatarUrl, name: one.name, size: 30)
                        Words(one.name).font(.text)
                    }
                }
            }
        }
        if let note = task.notes, !note.isEmpty {
            Inset {
                Text("Note").font(.small).foregroundStyle(Look.quiet)
                Paragraph(note).font(.text).textSelection(.enabled)
            }
        }
        ForEach(task.references) { reference in
            QuietButton(title: reference.name.isEmpty ? "Link" : reference.name, icon: reference.kind == "file" ? "doc" : "link") {
                // A link that someone typed can lead anywhere, so only web addresses open.
                let target = reference.kind == "file" ? person.workspace.http.resolve(reference.url) : URL(string: reference.url)
                if let target, ["https", "http"].contains(target.scheme) { openURL(target) }
            }
        }
    }

    private var finish: some View {
        VStack(spacing: 14) {
            Field(label: "Note when you finish") { TextField("Optional", text: $notes, axis: .vertical).lineLimit(1 ... 5).padding(.vertical, 14) }
            ForEach(task.openSteps, id: \.self) { phase in
                MainButton(title: phase == .prepare ? "Preparing is done" : phase == .production ? "Production is done" : "Mark as done", icon: "checkmark", isBusy: busy == phase) {
                    run(phase) { if await person.finish(task, phase, notes: notes) { dismiss() } }
                }
                .disabled(busy != nil && busy != phase)
            }
        }
    }

    private func run(_ phase: TaskPhase, _ work: @escaping () async -> Void) {
        guard busy == nil else { return }
        busy = phase
        Task {
            await work()
            busy = nil
        }
    }
}

struct ReminderSheet: View {
    var reminder: Reminder
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var isBusy = false
    @State private var isAsking = false

    var body: some View {
        FittedSheet {
            TimelineView(.periodic(from: .now, by: 5)) { time in
                let isLate = reminder.isOverdue(at: time.date)
                VStack(alignment: .leading, spacing: 18) {
                    HStack(spacing: 14) {
                        Portrait(address: reminder.clientLogo, name: reminder.client ?? "Reminder", size: 58, ring: Color(server: reminder.clientColor) ?? Look.line)
                        VStack(alignment: .leading, spacing: 4) {
                            Words(reminder.client ?? "Reminder").font(.heading).lineLimit(2)
                            Text("\(Clock.day(reminder.at)), \(Clock.time(reminder.at))").font(.note).foregroundStyle(isLate ? Look.late : Look.quiet)
                        }
                    }
                    if !reminder.note.isEmpty { Inset { Paragraph(reminder.note).font(.text).textSelection(.enabled) } }
                    if !reminder.employees.isEmpty {
                        HStack(spacing: 10) {
                            Faces(people: reminder.employees.map { ($0.name, $0.avatar) }, size: 30)
                            Words(reminder.employees.map(\.name).joined(separator: ", ")).font(.note).foregroundStyle(Look.quiet).lineLimit(2)
                        }
                    }
                    if reminder.canComplete {
                        MainButton(title: "Done", icon: "checkmark", isBusy: isBusy) { run { await person.finish(reminder) } }.disabled(!reminder.canFinish(at: time.date))
                        if !isLate { Text("You can finish it \(Clock.distance(from: time.date, to: reminder.at)), when its time has come.").font(.note).foregroundStyle(Look.quiet) }
                    }
                }
            }
            if reminder.canEdit {
                QuietButton(title: "Delete", icon: "trash", tint: Look.late) { isAsking = true }.disabled(isBusy)
                    .confirmationDialog("Delete this reminder for everyone?", isPresented: $isAsking, titleVisibility: .visible) {
                        Button("Delete", role: .destructive) { run { await person.delete(reminder) } }
                    }
            }
        }
    }

    private func run(_ work: @escaping () async -> Bool) {
        guard !isBusy else { return }
        isBusy = true
        Task {
            if await work() { dismiss() }
            isBusy = false
        }
    }
}
