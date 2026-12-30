import QuickLook
import SwiftUI
import WorkspaceCore

/// One piece of work on its day, in the colour of its state, with the two marks a person can set on it.
struct TaskRow: View {
    var task: WorkspaceTask
    var phase: TaskPhase
    var showsPeople: Bool
    /// The colour of a kind of work without one.
    var plain: Color
    var finish: () -> Void
    var open: () -> Void
    @State private var isPublishing = false
    @Environment(SignedIn.self) private var person

    var body: some View {
        let state = task.state(phase), isPublished = task.isPublished
        HStack(spacing: 6) {
            Button(action: open) {
                HStack(spacing: 12) {
                    Logo(address: task.client?.mainLogoUrl, name: task.clientName, size: 42)
                    VStack(alignment: .leading, spacing: 6) {
                        Words(task.clientName).font(.strong).foregroundStyle(.white).lineLimit(1)
                        HStack(spacing: 7) {
                            KindTag(type: task.workType, plain: plain)
                            if showsPeople, !task.people.isEmpty {
                                Faces(people: task.people.map { ($0.name, $0.avatarUrl) }, size: 24)
                                if task.people.count == 1 { Words(task.people[0].name).font(.small).foregroundStyle(Look.quiet).lineLimit(1) }
                            }
                        }
                    }
                    Spacer(minLength: 0)
                }
                .padding(.leading, 12).padding(.vertical, 12).contentShape(.rect).accessibilityElement(children: .combine).accessibilityValue(state.words)
            }
            .buttonStyle(.press)
            HStack(spacing: 0) {
                if phase == .post, task.canPublish {
                    Mark(icon: isPublished ? "checkmark" : "paperplane", color: Color(hex: 0x20D997), isSet: isPublished) {
                        guard !isPublishing else { return }
                        isPublishing = true
                        Task {
                            await person.publish(task, !isPublished)
                            isPublishing = false
                        }
                    }
                    .opacity(isPublishing ? 0.5 : 1).accessibilityLabel(isPublished ? "Published. Mark as not published" : "Mark as published")
                }
                if task.openSteps.contains(phase) { Mark(icon: "checkmark", color: Look.design, action: finish).accessibilityLabel("Mark as done") }
            }
            .padding(.trailing, 8)
        }
        .surface(of: state, radius: 18)
    }

    private struct Mark: View {
        var icon: String
        var color: Color
        var isSet = false
        var action: () -> Void

        var body: some View {
            Button(action: action) {
                Image(systemName: icon).font(.system(size: 14, weight: .semibold)).contentTransition(.symbolEffect(.replace)).foregroundStyle(color).frame(width: 36, height: 36)
                    .background(color.opacity(isSet ? 0.19 : 0.1), in: .circle).overlay { Circle().strokeBorder(color.opacity(isSet ? 0.53 : 0.33)) }
                    .frame(width: 44, height: 44).contentShape(.circle)
            }
            .buttonStyle(.press)
        }
    }
}

/// Asks once before a step is finished, with a note and, on the day of posting, a word to the content writers.
struct FinishSheet: View {
    var task: WorkspaceTask
    var phase: TaskPhase
    @State private var note: String
    @State private var tellsWriters = false
    @State private var isBusy = false
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss

    init(task: WorkspaceTask, phase: TaskPhase) {
        (self.task, self.phase) = (task, phase)
        note = task.notes ?? ""
    }

    var body: some View {
        FittedSheet {
            HStack(spacing: 14) {
                Logo(address: task.client?.mainLogoUrl, name: task.clientName, size: 50)
                VStack(alignment: .leading, spacing: 4) {
                    Text(phase == .prepare ? "Preparing is done" : phase == .production ? "Production is done" : "Mark as done").font(.heading)
                    Words(task.clientName).font(.note).foregroundStyle(Look.quiet).lineLimit(1)
                }
            }
            Inset { TextField("Add a note…", text: $note, axis: .vertical).sided(like: note).font(.text).lineLimit(3 ... 8).named("Note, if you like") }
            if phase == .post { Inset { Toggle("Notify content writers", isOn: $tellsWriters).font(.text).tint(Look.done) } }
            MainButton(title: "Confirm", icon: "checkmark", isBusy: isBusy) {
                isBusy = true
                Task {
                    if await person.finish(task, phase, notes: note, tellTeam: phase == .post && tellsWriters) { dismiss() }
                    isBusy = false
                }
            }
        }
        .interactiveDismissDisabled(isBusy)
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
                        Logo(address: reminder.clientLogo, name: reminder.client ?? "Reminder", size: 46)
                        VStack(alignment: .leading, spacing: 3) {
                            Words(reminder.client ?? "Reminder").font(.title).lineLimit(1)
                            if !reminder.note.isEmpty { Paragraph(reminder.note).font(.note).foregroundStyle(Look.quiet).lineLimit(2) }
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
                .onGeometryChange(for: CGFloat.self) {
                    $0.size.height
                } action: {
                    height = $0
                }
        }
        .environment(\.fieldFill, .white.opacity(0.07))
        .scrollBounceBehavior(.basedOnSize).presentationDetents([.height(height), .large]).presentationDragIndicator(.visible)
    }
}

/// One task in full, with every step this person can take on it.
struct TaskSheet: View {
    var opened: WorkspaceTask
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    @State private var busy: TaskPhase?
    @State private var isEditing = false
    @State private var isAsking = false
    @State private var previewed: URL?

    init(task: WorkspaceTask) { opened = task }

    /// After a change the sheet shows the server's fresh copy of the same task.
    private var task: WorkspaceTask {
        let home = person.home.value.map { $0.yesterdayTasks + $0.todayTasks + $0.tomorrowTasks } ?? []
        return home.first { $0.id == opened.id } ?? person.calendar.task(opened.id) ?? opened
    }

    var body: some View {
        FittedSheet {
            HStack(spacing: 14) {
                Logo(address: task.client?.mainLogoUrl, name: task.clientName, size: 58)
                VStack(alignment: .leading, spacing: 6) {
                    Words(task.clientName).font(.heading).lineLimit(2)
                    KindTag(type: task.workType)
                }
            }
            days
            if person.access.seesTeamDetails { team }
            if task.canPublish {
                Inset {
                    Toggle(
                        "Published",
                        isOn: Binding {
                            task.isPublished
                        } set: { now in
                            Task { await person.publish(task, now) }
                        }
                    ).font(.text).tint(Look.done)
                }
            }
            if !task.openSteps.isEmpty { finish }
            if task.canEdit || person.access.canDelete(task) {
                HStack(spacing: 10) {
                    if task.canEdit { QuietButton(title: "Edit", icon: "pencil") { isEditing = true } }
                    if person.access.canDelete(task) { QuietButton(title: "Delete", icon: "trash", tint: Look.late) { isAsking = true } }
                }
                .disabled(busy != nil)
            }
        }
        .interactiveDismissDisabled(busy != nil)
        .quickLookPreview($previewed)
        .appSheet(isPresented: $isEditing) { EditForm(task: task, lists: person.calendar.lists) }
        .confirmationDialog("Delete this task with its files? This cannot be undone.", isPresented: $isAsking, titleVisibility: .visible) {
            Button("Delete the task", role: .destructive) { Task { if await person.delete(task) { dismiss() } } }
        }
    }

    private var days: some View {
        VStack(spacing: 8) {
            ForEach([(TaskPhase.prepare, task.prepareDay), (.production, task.productionDay), (.post, task.scheduledDay)], id: \.0) { phase, day in
                if let day, phase != .post || ![.prepare, .production].contains(task.mode) {
                    let isDone = task.status(phase) == .completed
                    Inset {
                        HStack(spacing: 12) {
                            Image(systemName: isDone ? "checkmark.circle.fill" : "calendar").foregroundStyle(isDone ? Look.done : Look.quiet).accessibilityLabel(
                                isDone ? "Done" : "")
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
        if let note = task.notes, !note.isEmpty { said("Note", note) }
        ForEach(task.spaceNodes) { node in
            if node.isText, let words = node.content, !words.isEmpty { said(node.title.flatMap { $0.isEmpty ? nil : $0 } ?? "From the Space", words) }
            if let url = node.url, !url.isEmpty { opener(node.fileName ?? url, url, isFile: node.fileName != nil) }
            ForEach(node.assets) { opener($0.name, $0.url, isFile: $0.kind == "file") }
        }
        ForEach(task.references) { opener($0.name, $0.url, isFile: $0.kind == "file") }
    }

    private func said(_ title: String, _ words: String) -> some View {
        Inset {
            Text(title).font(.small).foregroundStyle(Look.quiet)
            Paragraph(words).font(.text).textSelection(.enabled)
        }
    }

    private func opener(_ name: String, _ address: String, isFile: Bool) -> some View {
        QuietButton(title: name.isEmpty ? "Link" : name, icon: isFile ? "doc" : "link") {
            // A file is on our own site and needs the session. A link that someone typed can lead anywhere, so only web addresses open.
            if isFile, let file = person.workspace.http.resolve(address), file.host() == AppModel.site.host() {
                Task { await preview(file, name) }
            } else if let target = URL(string: address), ["https", "http"].contains(target.scheme) {
                openURL(target)
            }
        }
    }

    private func preview(_ file: URL, _ name: String) async {
        do { previewed = try await Downloads.file(file, named: name) } catch { person.tell("This file could not be opened.", isProblem: true) }
    }

    private var finish: some View {
        VStack(spacing: 14) {
            ForEach(task.openSteps, id: \.self) { phase in
                MainButton(title: phase == .prepare ? "Preparing is done" : phase == .production ? "Production is done" : "Mark as done", icon: "checkmark", isBusy: busy == phase)
                {
                    // Finishing sends the note back in place of the old one, so the task keeps its own.
                    run(phase) { if await person.finish(task, phase, notes: task.notes ?? "", tellTeam: false) { dismiss() } }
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
    @State private var isEditing = false

    var body: some View {
        FittedSheet {
            TimelineView(.periodic(from: .now, by: 5)) { time in
                let isLate = reminder.isOverdue(at: time.date)
                VStack(alignment: .leading, spacing: 18) {
                    HStack(spacing: 14) {
                        Logo(address: reminder.clientLogo, name: reminder.client ?? "Reminder", size: 58)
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
                        if !isLate {
                            Text("You can finish it \(Clock.distance(from: time.date, to: reminder.at)), when its time has come.").font(.note).foregroundStyle(Look.quiet)
                        }
                    }
                }
            }
            if reminder.canEdit {
                HStack(spacing: 10) {
                    QuietButton(title: "Edit", icon: "pencil") { isEditing = true }
                    QuietButton(title: "Delete", icon: "trash", tint: Look.late) { isAsking = true }
                }
                .disabled(isBusy)
                .appSheet(isPresented: $isEditing) { ReminderEditor(reminder: reminder) }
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
