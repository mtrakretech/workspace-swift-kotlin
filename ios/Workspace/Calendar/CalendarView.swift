import SwiftUI
import WorkspaceCore

enum WorkFilter: String, CaseIterable {
    case designs = "Designs", reels = "Reels", stories = "Stories"

    func fits(_ type: WorkType?) -> Bool {
        let slugs = switch self {
        case .designs: ["post", "over-post"]
        case .reels: ["reel", "over-reel"]
        case .stories: ["story", "over-story"]
        }
        return slugs.contains(type?.slug ?? "")
    }

    var color: Color {
        switch self {
        case .designs: Look.design
        case .reels: Look.reel
        case .stories: .white
        }
    }

    func count(_ summary: CalendarSummary) -> Int {
        switch self {
        case .designs: summary.designs
        case .reels: summary.reels
        case .stories: summary.stories
        }
    }
}

extension Day: @retroactive Identifiable {
    public var id: String { description }
}

struct CalendarView: View {
    @Environment(SignedIn.self) private var person
    @State private var day: Day?
    @State private var kind: WorkFilter?
    @State private var isFiltering = false
    @State private var adding: Adding?
    @State private var goesForward = true

    var body: some View {
        let model = person.calendar!
        let remote = model.page(model.shown)
        ScrollView {
            VStack(spacing: 14) {
                Sections()
                if let problem = remote?.error, remote?.value != nil { OldNews(problem: problem) }
                MonthGrid(month: model.shown, page: remote?.value, kind: kind) { day = $0 }
                    .id(model.shown)
                    .transition(.asymmetric(insertion: .move(edge: goesForward ? .trailing : .leading), removal: .move(edge: goesForward ? .leading : .trailing)).combined(with: .opacity))
                    .gesture(DragGesture(minimumDistance: 30).onEnded { drag in
                        guard abs(drag.translation.width) > 60, abs(drag.translation.width) > abs(drag.translation.height) * 1.5 else { return }
                        go(drag.translation.width < 0 ? 1 : -1)
                    })
                if let page = remote?.value {
                    SummaryTiles(summary: page.summary, kind: $kind)
                } else if let problem = remote?.error {
                    Quiet(icon: "wifi.slash", title: "This month could not be loaded", words: problem, retry: remote?.refreshSoon)
                } else {
                    ProgressView().controlSize(.large).frame(minHeight: 120)
                }
            }
            .padding(.horizontal, 12).padding(.vertical, 8).frame(maxWidth: 860).frame(maxWidth: .infinity)
        }
        .refreshable { await model.refresh() }
        .navigationTitle(Clock.month(model.shown.first.start))
        .toolbar {
            if model.shown != .now {
                ToolbarItem(placement: .topBarLeading) { Button("Today") { go(to: .now) }.font(.strong) }
            }
            if remote?.value?.canFilterOverview == true {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("Filter", systemImage: "line.3.horizontal.decrease") { isFiltering = true }.tint(model.filter.isEmpty ? .white : Look.cream)
                }
                ToolbarSpacer(.fixed, placement: .topBarTrailing)
            }
            ToolbarItem(placement: .topBarTrailing) { AddMenu(day: Day(at: .now), adding: $adding) }
            ToolbarSpacer(.fixed, placement: .topBarTrailing)
            ToolbarItemGroup(placement: .topBarTrailing) {
                Button("Month before", systemImage: "chevron.left") { go(-1) }
                Button("Next month", systemImage: "chevron.right") { go(1) }
            }
        }
        .sheet(item: $day) { DaySheet(day: $0) }
        .sheet(item: $adding) { $0.form(person.calendar.lists) }
        .sheet(isPresented: $isFiltering) { if let page = remote?.value { FilterSheet(page: page) } }
        .onChange(of: model.dayToOpen, initial: true) {
            guard let wanted = model.dayToOpen else { return }
            model.dayToOpen = nil
            day = wanted
        }
        .sensoryFeedback(.selection, trigger: model.shown)
    }

    private func go(_ months: Int) { go(to: person.calendar.shown.adding(months)) }
    private func go(to month: Month) {
        goesForward = month.first > person.calendar.shown.first
        withAnimation(.smooth(duration: 0.35)) { person.calendar.show(month) }
    }
}

/// Production, Spaces and Reports stand beside the calendar, for those who may open them.
private struct Sections: View {
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    private static let all: [(area: Area, title: String, icon: String)] = [
        (.production, "Production", "movieclapper"), (.spaces, "Spaces", "square.split.2x1"), (.reports, "Reports", "chart.bar"), (.lateWork, "Late work", "clock.badge.exclamationmark"),
    ]

    var body: some View {
        let shown = Self.all.filter { person.access.canOpen($0.area) }
        if !shown.isEmpty {
            ScrollView(.horizontal) {
                HStack(spacing: 8) {
                    ForEach(shown, id: \.area) { one in
                        Button { navigator.open(one.area, person.access) } label: {
                            HStack(spacing: 8) {
                                Image(systemName: one.icon).foregroundStyle(Look.cream)
                                Text(one.title)
                                if one.area == .production { Unread(count: person.updates.value?.production ?? 0) }
                            }
                            .font(.strong).foregroundStyle(.white).padding(.horizontal, 4).frame(minHeight: 28)
                        }
                        .buttonStyle(.glass).buttonBorderShape(.capsule)
                    }
                }
                .padding(.vertical, 4)
            }
            .scrollIndicators(.hidden).scrollClipDisabled()
        }
    }
}

struct MonthGrid: View {
    var month: Month
    var page: CalendarPage?
    var kind: WorkFilter?
    var open: (Day) -> Void
    private static let week = ["Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"]

    var body: some View {
        let lead = month.first.weekday - 1
        let days = (0 ..< (lead + month.count + 6) / 7 * 7).map { month.first.adding(days: $0 - lead) }
        let today = Day(at: .now)
        let reminders = Dictionary(grouping: page?.calendarReminders ?? [], by: \.day).mapValues(\.count)
        Panel(padding: 8) {
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 4), count: 7), spacing: 4) {
                ForEach(Self.week, id: \.self) { name in
                    Text(name).font(.small).foregroundStyle(name == "Fri" ? Look.reel : Look.quiet).padding(.vertical, 6).lineLimit(1).minimumScaleFactor(0.6)
                }
                ForEach(days) { day in
                    let entries = page?.entries(on: day).filter { $0.phase == .post && (kind?.fits($0.workType) ?? true) } ?? []
                    Button { open(day) } label: { DayCell(day: day, isInMonth: day.month == month.month, isToday: day == today, entries: entries, reminders: reminders[day] ?? 0) }.buttonStyle(.press)
                }
            }
        }
    }
}

private struct DayCell: View {
    var day: Day
    var isInMonth: Bool
    var isToday: Bool
    var entries: [CalendarEntry]
    var reminders: Int

    var body: some View {
        VStack(spacing: 4) {
            HStack(spacing: 3) {
                Text("\(day.day)").font(.viola(13, isToday ? .bold : .medium, .caption1)).foregroundStyle(color)
                if reminders > 0 { Circle().fill(Look.cream).frame(width: 5, height: 5) }
            }
            // Two by two logos. A fourth place says how many more there are.
            let shown = entries.count > 4 ? Array(entries.prefix(3)) : entries
            LazyVGrid(columns: [GridItem(.fixed(19), spacing: 2), GridItem(.fixed(19), spacing: 2)], spacing: 2) {
                ForEach(shown) { entry in
                    Portrait(address: entry.logoUrl ?? entry.client?.mainLogoUrl, name: entry.client?.name ?? "", size: 19, ring: entry.workType?.kind.color ?? Look.line)
                        .opacity(entry.status == .completed ? 0.45 : 1)
                }
                if entries.count > 4 { Text("+\(entries.count - 3)").font(.system(size: 9, weight: .bold)).frame(width: 19, height: 19).background(Look.line, in: .circle) }
            }
            Spacer(minLength: 0)
        }
        .padding(.top, 5).frame(maxWidth: .infinity, minHeight: 74, maxHeight: 74)
        .background(isToday ? Look.cream.opacity(0.12) : isInMonth ? Look.inset : .clear, in: .rect(cornerRadius: 14))
        .overlay { if isToday { RoundedRectangle(cornerRadius: 14).strokeBorder(Look.cream) } }
        .contentShape(.rect(cornerRadius: 14))
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(Clock.day(day.start)), \(entries.count) tasks" + (reminders > 0 ? ", \(reminders) reminders" : ""))
    }

    private var color: Color {
        if !isInMonth { return Look.faint.opacity(0.5) }
        if isToday { return Look.cream }
        return day.weekday == 6 ? Look.reel : .white
    }
}

private struct SummaryTiles: View {
    var summary: CalendarSummary
    @Binding var kind: WorkFilter?

    var body: some View {
        VStack(spacing: 10) {
            HStack(spacing: 10) {
                ForEach(WorkFilter.allCases, id: \.self) { one in
                    let isOn = kind == one
                    Button { withAnimation(.smooth(duration: 0.25)) { kind = isOn ? nil : one } } label: {
                        VStack(alignment: .leading, spacing: 2) {
                            Text("\(one.count(summary))").font(.heading).foregroundStyle(one.color)
                            Text(one.rawValue).font(.note).foregroundStyle(Look.quiet)
                        }
                        .padding(14).frame(maxWidth: .infinity, alignment: .leading)
                        .background(isOn ? one.color.opacity(0.18) : Look.raised, in: .rect(cornerRadius: 20))
                        .overlay { RoundedRectangle(cornerRadius: 20).strokeBorder(isOn ? one.color : .white.opacity(0.08)) }
                    }
                    .buttonStyle(.press).accessibilityAddTraits(isOn ? .isSelected : [])
                }
            }
            Panel {
                HStack {
                    Text("\(summary.completed) of \(summary.total) done").font(.title)
                    Spacer()
                    Text(summary.clients == 1 ? "1 client" : "\(summary.clients) clients").font(.note).foregroundStyle(Look.quiet)
                }
                ProgressView(value: summary.total == 0 ? 0 : Double(summary.completed) / Double(summary.total)).tint(Look.done).padding(.top, 12)
                if summary.extraDesigns + summary.extraReels > 0 {
                    Text("Extra: \(summary.extraDesigns) designs, \(summary.extraReels) reels").font(.note).foregroundStyle(Look.quiet).padding(.top, 10)
                }
            }
        }
    }
}

/// What a person can add to a day.
enum Adding: Identifiable {
    case work(Day), extra(Day), reminder(Day)
    var id: String { "\(self)" }

    @ViewBuilder func form(_ lists: CalendarPage?) -> some View {
        if let lists {
            switch self {
            case .work(let day): PlanForm(day: day, lists: lists)
            case .extra(let day): ExtraForm(day: day, clients: lists.clients)
            case .reminder(let day): ReminderForm(plan: ReminderForm.fresh(on: day), clients: lists.clients, people: lists.employees, canAssign: lists.canCreateTasks)
            }
        }
    }
}

struct AddMenu: View {
    var day: Day
    @Binding var adding: Adding?
    @Environment(SignedIn.self) private var person

    var body: some View {
        if let lists = person.calendar.lists {
            Menu("Add", systemImage: "plus") {
                if lists.canCreateTasks { Button("New work", systemImage: "calendar.badge.plus") { adding = .work(day) } }
                if person.access.canAddReminders { Button("Reminder", systemImage: "alarm") { adding = .reminder(day) } }
                Button("Extra work", systemImage: "sparkles") { adding = .extra(day) }
            }
        }
    }
}

/// One day with all its work, and its reminders.
struct DaySheet: View {
    var day: Day
    @State private var adding: Adding?
    @Environment(SignedIn.self) private var person
    @State private var task: WorkspaceTask?
    @State private var reminder: Reminder?

    var body: some View {
        let remote = person.calendar.page(Month(of: day))
        NavigationStack {
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 10) {
                    if let page = remote?.value { list(page) }
                    else if let problem = remote?.error { Quiet(icon: "wifi.slash", title: "This day could not be loaded", words: problem, retry: remote?.refreshSoon) }
                    else { ProgressView().controlSize(.large).frame(maxWidth: .infinity, minHeight: 200) }
                }
                .padding(.horizontal, 16).padding(.bottom, 24)
            }
            .navigationTitle(Clock.day(day.start)).navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .topBarTrailing) { AddMenu(day: day, adding: $adding) } }
        }
        .sheet(item: $adding) { $0.form(person.calendar.lists) }
        .presentationDetents([.medium, .large]).presentationDragIndicator(.visible)
        .sheet(item: $task) { TaskSheet(task: $0) }
        .sheet(item: $reminder) { ReminderSheet(reminder: $0) }
        .task {
            // A day at the edge of the grid belongs to another month.
            if remote == nil { person.calendar.show(Month(of: day)) }
        }
    }

    @ViewBuilder private func list(_ page: CalendarPage) -> some View {
        let tasks = page.tasks(on: day)
        let reminders = page.calendarReminders.filter { $0.day == day }.sorted { $0.at < $1.at }
        if tasks.isEmpty, reminders.isEmpty { Quiet(icon: "calendar", title: "Nothing on this day") }
        ForEach([(TaskPhase.post, tasks.post), (.prepare, tasks.prepare), (.production, tasks.production)], id: \.0) { phase, list in
            if !list.isEmpty {
                SectionTitle(text: phase.label, count: list.count).padding(.top, 8)
                ForEach(list) { one in TaskRow(task: one, showsPeople: person.access.seesTeamDetails, status: one.status(phase)) { task = one } }
            }
        }
        if !reminders.isEmpty {
            SectionTitle(text: "Reminders", count: reminders.count).padding(.top, 8)
            ForEach(reminders) { one in ReminderRow(reminder: one) { reminder = one } }
        }
    }
}

private struct FilterSheet: View {
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    // The list of a filtered month can be shorter, so the first full one stays while the sheet is open.
    @State private var clients: [ClientRef]
    @State private var people: [Member]
    @State private var search = ""

    init(page: CalendarPage) {
        clients = page.clientPreviewClients.isEmpty ? page.clients : page.clientPreviewClients
        people = page.employees
    }

    private func fits(_ name: String) -> Bool { search.isEmpty || name.localizedStandardContains(search) }

    var body: some View {
        let model = person.calendar!
        NavigationStack {
            List {
                let clients = clients.filter { fits($0.name) }
                if !clients.isEmpty {
                    Section("Client") {
                        ForEach(clients, id: \.id) { one in
                            choice(one.name, one.mainLogoUrl, one.id == model.filter.clientId) {
                                var filter = model.filter
                                filter.clientId = one.id == filter.clientId ? nil : one.id
                                model.choose(filter)
                            }
                        }
                    }
                }
                let people = people.filter { fits($0.name) }
                if !people.isEmpty {
                    Section("Person") {
                        ForEach(people) { one in
                            choice(one.name, one.avatarUrl, one.id == model.filter.personId) {
                                var filter = model.filter
                                filter.personId = one.id == filter.personId ? nil : one.id
                                model.choose(filter)
                            }
                        }
                    }
                }
            }
            .searchable(text: $search, prompt: "Name").navigationTitle("Show only").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                if !model.filter.isEmpty {
                    ToolbarItem(placement: .topBarLeading) { Button("Show all") { model.choose(.init()); dismiss() } }
                }
                ToolbarItem(placement: .topBarTrailing) { Button("Done", systemImage: "checkmark", role: .confirm) { dismiss() } }
            }
        }
        .presentationDetents([.medium, .large])
    }

    private func choice(_ name: String, _ picture: String?, _ isChosen: Bool, _ choose: @escaping () -> Void) -> some View {
        Button(action: choose) {
            HStack(spacing: 12) {
                Portrait(address: picture, name: name, size: 36)
                Words(name).font(.text).foregroundStyle(.white).lineLimit(1)
                Spacer()
                if isChosen { Image(systemName: "checkmark").foregroundStyle(Look.cream) }
            }
        }
        .accessibilityAddTraits(isChosen ? .isSelected : [])
    }
}
