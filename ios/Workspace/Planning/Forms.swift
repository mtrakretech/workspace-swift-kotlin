import SwiftUI
import WorkspaceCore

private func options(_ clients: [ClientRef]) -> [ChoiceRow<Int>.Option] { clients.compactMap { one in one.id.map { .init(id: $0, name: one.name, picture: one.mainLogoUrl, isClient: true) } } }
private func options(_ people: [Member]) -> [ChoiceRow<Int>.Option] { people.map { .init(id: $0.id, name: $0.name, picture: $0.avatarUrl) } }

private struct WorkTypePicker: View {
    var types: [WorkType]
    @Binding var chosen: Int?

    var body: some View {
        Picker("Work", selection: $chosen) {
            if chosen == nil { Text("Choose").tag(Int?.none) }
            ForEach(types) { Text($0.shownName).tag(Int?.some($0.id)) }
        }
        .font(.text)
    }
}

/// New work for a client: one or several tasks, also repeated on weekdays of the month.
struct PlanForm: View {
    var lists: CalendarPage
    @State private var plan: WorkPlan
    @Environment(SignedIn.self) private var person

    init(day: Day, lists: CalendarPage) {
        self.lists = lists
        let clients = lists.clients.compactMap(\.id)
        plan = WorkPlan(on: day, clientId: lists.selectedClientId ?? (clients.count == 1 ? clients.first : nil), workTypeId: lists.workTypes.first { $0.slug == "post" }?.id)
    }

    var body: some View {
        FormSheet(title: "New work", action: plan.count == 1 ? "Add" : "Add \(plan.count)", problem: { plan.problem }) {
            let count = plan.count
            try await person.workspace.add(plan)
            person.added(count == 1 ? "The task is planned." : "\(count) tasks are planned.")
        } content: {
            Section {
                ChoiceRow(title: "Client", options: options(lists.clients), one: $plan.clientId)
                ChoiceRow(
                    title: "Person", options: options(lists.employees),
                    one: Binding {
                        if case .person(let id) = plan.assignee { id } else { nil }
                    } set: {
                        plan.assignee = $0.map(WorkPlan.Assignee.person)
                    })
                if !lists.assignmentRoles.isEmpty {
                    Picker(
                        "Or a whole role",
                        selection: Binding {
                            if case .role(let id) = plan.assignee { id } else { Int?.none }
                        } set: {
                            if let id = $0 { plan.assignee = .role(id) } else if case .role = plan.assignee { plan.assignee = nil }
                        }
                    ) {
                        Text("Nobody").tag(Int?.none)
                        ForEach(lists.assignmentRoles) { Text($0.name).tag(Int?.some($0.id)) }
                    }
                    .font(.text)
                }
            } footer: {
                if case .role = plan.assignee { Text("One shared task for everyone with this role.").font(.small) }
            }
            ForEach($plan.rows) { $row in
                Section(plan.rows.count > 1 ? "Task \((plan.rows.firstIndex { $0.id == row.id } ?? 0) + 1)" : "Task") {
                    WorkTypePicker(types: lists.workTypes, chosen: $row.workTypeId)
                    DaysRows(days: $row.days)
                    if row.canRepeat {
                        VStack(alignment: .leading, spacing: 10) {
                            Text("Repeat this month on").font(.note).foregroundStyle(Look.quiet)
                            WeekdayRow(chosen: $row.weekdays)
                            if !row.weekdays.isEmpty { Text(row.planned.count == 1 ? "1 task" : "\(row.planned.count) tasks").font(.small).foregroundStyle(Look.cream) }
                        }
                    }
                    TextField("Note", text: $row.notes, axis: .vertical).sided(like: row.notes).font(.text).lineLimit(1 ... 6)
                    UploadRows(files: $row.files)
                    LinkRows(links: $row.links)
                    if plan.rows.count > 1 {
                        Button("Remove this task", systemImage: "trash", role: .destructive) { withAnimation { plan.rows.removeAll { $0.id == row.id } } }.font(.text)
                            .foregroundStyle(Look.late)
                    }
                }
            }
            Section {
                Button("Another task for this client", systemImage: "plus") {
                    guard let last = plan.rows.last else { return }
                    withAnimation { plan.rows.append(WorkPlan.Row(last.days.post, workTypeId: last.workTypeId)) }
                }
                .font(.text)
            }
        }
    }
}

struct EditForm: View {
    var lists: CalendarPage?
    @State private var edit: WorkEdit
    @Environment(SignedIn.self) private var person

    init(task: WorkspaceTask, lists: CalendarPage?) {
        self.lists = lists
        edit = WorkEdit(task, today: Day(at: .now))
    }

    var body: some View {
        FormSheet(title: "Edit work", action: "Save", problem: { edit.problem }) {
            try await person.workspace.save(edit)
            person.added("The task is changed.")
        } content: {
            if let lists, person.access.canReassignTasks {
                Section {
                    ChoiceRow(title: "Client", options: options(lists.clients), one: $edit.clientId)
                    ChoiceRow(title: "Person", options: options(lists.employees), one: $edit.personId)
                }
            }
            Section("Plan") {
                if let types = lists?.workTypes, types.contains(where: { $0.id == edit.workTypeId }) { WorkTypePicker(types: types, chosen: $edit.workTypeId) }
                DaysRows(days: $edit.days)
            }
            Section("Note") { TextField("Note", text: $edit.notes, axis: .vertical).sided(like: edit.notes).font(.text).lineLimit(2 ... 10) }
            if person.access.canEditSpaceNotes {
                ForEach(edit.task.spaceNodes.filter(\.isText)) { node in
                    Section(node.title.flatMap { $0.isEmpty ? nil : $0 } ?? "Space note") {
                        TextField(
                            "Note",
                            text: Binding {
                                edit.spaceNotes[node.id] ?? ""
                            } set: {
                                edit.spaceNotes[node.id] = $0
                            }, axis: .vertical
                        ).font(.text).lineLimit(2 ... 10)
                    }
                }
            }
            Section("Files and links") {
                ForEach(edit.remaining) { reference in
                    HStack(spacing: 12) {
                        Image(systemName: reference.kind == "file" ? "doc" : "link").foregroundStyle(Look.cream).frame(width: 36)
                        Words(reference.name).font(.text).lineLimit(1)
                        Spacer()
                        Button("Remove \(reference.name)", systemImage: "xmark.circle.fill") { withAnimation { _ = edit.removed.insert(reference.id) } }.labelStyle(.iconOnly)
                            .buttonStyle(.plain).foregroundStyle(Look.quiet)
                    }
                }
                UploadRows(files: $edit.files, most: max(0, WorkLimits.files - edit.remaining.count { $0.kind == "file" }))
                LinkRows(links: $edit.links)
            }
        }
    }
}

/// Work outside a client's package.
struct ExtraForm: View {
    var clients: [ClientRef]
    @State private var extra: ExtraWork
    @State private var isForName = false
    @Environment(SignedIn.self) private var person

    init(day: Day, clients: [ClientRef]) {
        self.clients = clients
        extra = ExtraWork(on: day, clientId: clients.count == 1 ? clients.first?.id : nil)
    }

    var body: some View {
        FormSheet(title: "Extra work", action: "Add", problem: { extra.problem }) {
            try await person.workspace.add(extra)
            person.added("The extra work is added.")
        } content: {
            Section {
                if !person.access.isClient {
                    Toggle("For someone who is not a client", isOn: $isForName).font(.text).tint(Look.done).onChange(of: isForName) { (extra.clientId, extra.name) = (nil, "") }
                }
                if isForName { TextField("Name", text: $extra.name).font(.text) } else { ChoiceRow(title: "Client", options: options(clients), one: $extra.clientId) }
                Picker("Work", selection: $extra.isReel) {
                    Text("Design").tag(false)
                    Text("Reel").tag(true)
                }
                .pickerStyle(.segmented)
                DayRow(title: "Day", day: $extra.day)
            }
            Section("Note") { TextField("Note", text: $extra.notes, axis: .vertical).sided(like: extra.notes).font(.text).lineLimit(2 ... 8) }
            Section("Pictures") { UploadRows(files: $extra.pictures, picturesOnly: true) }
        }
    }
}

struct ReminderForm: View {
    var clients: [ClientRef]
    var people: [Member]
    var canAssign: Bool
    @State private var plan: ReminderPlan
    @State private var isForName: Bool
    @Environment(SignedIn.self) private var person

    init(plan: ReminderPlan, clients: [ClientRef], people: [Member], canAssign: Bool) {
        (self.clients, self.people, self.canAssign, self.plan) = (clients, people, canAssign, plan)
        isForName = plan.id != nil && plan.clientId == nil
    }

    /// A new one for a day: on the next full hour today, at ten on any other day.
    static func fresh(on day: Day, now: Date = .now) -> ReminderPlan {
        let hour = ErbilTime.calendar.component(.hour, from: now)
        let start = day == Day(at: now) && hour < 23 ? hour + 1 : 10
        return ReminderPlan(at: day.start.addingTimeInterval(Double(start) * 3600))
    }

    var body: some View {
        FormSheet(title: plan.id == nil ? "New reminder" : "Edit reminder", action: plan.id == nil ? "Add" : "Save", problem: { plan.problem(at: .now, canAssign: canAssign) }) {
            try await person.workspace.save(plan, canAssign: canAssign)
            person.added(plan.id == nil ? "The reminder is set." : "The reminder is changed.")
        } content: {
            Section {
                Toggle("For another person or place", isOn: $isForName).font(.text).tint(Look.done).onChange(of: isForName) { (plan.clientId, plan.subject) = (nil, "") }
                if isForName { TextField("Name or place", text: $plan.subject).font(.text) } else { ChoiceRow(title: "Client", options: options(clients), one: $plan.clientId) }
                if canAssign { ChoiceRow(title: "Remind", options: options(people), most: 50, chosen: $plan.people) }
            }
            Section {
                TextField("What is it about?", text: $plan.note, axis: .vertical).sided(like: plan.note).font(.text).lineLimit(2 ... 8)
                DatePicker("When", selection: $plan.at).font(.text).environment(\.timeZone, ErbilTime.zone).environment(\.calendar, ErbilTime.calendar)
            } footer: {
                Text("Erbil time").font(.small)
            }
        }
    }
}

/// Changing a reminder. Its lists come with it, because Home does not have them.
struct ReminderEditor: View {
    var reminder: Reminder
    @Environment(SignedIn.self) private var person
    @Environment(AppModel.self) private var app
    @State private var draft: Remote<ReminderDraft>?

    var body: some View {
        ZStack {
            if let value = draft?.value {
                ReminderForm(plan: value.plan, clients: value.clients, people: value.employees, canAssign: value.canAssign)
            } else if let problem = draft?.error {
                Quiet(icon: "exclamationmark.triangle", title: "This reminder could not be opened", words: problem, retry: draft?.refreshSoon)
            } else {
                ProgressView().controlSize(.large)
            }
        }
        .task {
            let remote = draft ?? Remote(app) { try await person.workspace.reminderDraft(reminder) }
            draft = remote
            if remote.value == nil { await remote.refresh() }
        }
    }
}
