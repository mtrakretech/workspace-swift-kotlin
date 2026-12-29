import SwiftUI
import WorkspaceCore

enum WorkFilter: String, CaseIterable {
    case designs, reels, stories

    func fits(_ type: WorkType?) -> Bool {
        let slugs =
            switch self {
            case .designs: ["post", "over-post"]
            case .reels: ["reel", "over-reel"]
            case .stories: ["story", "over-story"]
            }
        return slugs.contains(type?.slug ?? "")
    }
}

extension Day: @retroactive Identifiable {
    public var id: String { description }
}

struct CalendarView: View {
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    @State private var day: Day?
    @State private var kind: WorkFilter?
    @State private var choosing: Narrowing?
    @State private var adding: Adding?
    @State private var printing: Printing?
    @State private var isImporting = false
    @State private var goesForward = true

    var body: some View {
        let model = person.calendar!
        let remote = model.page(model.shown)
        ScrollView {
            VStack(spacing: 14) {
                CalendarHead(page: remote?.value, choosing: $choosing, adding: $adding, isImporting: $isImporting, go: go, print: print)
                if let problem = remote?.error, remote?.value != nil { OldNews(problem: problem) }
                MonthGrid(month: model.shown, page: remote?.value, kind: kind) { day = $0 }
                    .id(model.shown)
                    .transition(
                        .asymmetric(insertion: .move(edge: goesForward ? .trailing : .leading), removal: .move(edge: goesForward ? .leading : .trailing)).combined(with: .opacity)
                    )
                    .gesture(
                        DragGesture(minimumDistance: 30).onEnded { drag in
                            guard abs(drag.translation.width) > 60, abs(drag.translation.width) > abs(drag.translation.height) * 1.5 else { return }
                            go(to: model.shown.adding(drag.translation.width < 0 ? 1 : -1))
                        })
                if let page = remote?.value {
                    Summary(page: page, kind: $kind)
                } else if let problem = remote?.error {
                    Quiet(icon: "wifi.slash", title: "This month could not be loaded", words: problem, retry: remote?.refreshSoon)
                } else {
                    ProgressView().controlSize(.large).frame(minHeight: 120)
                }
            }
            .padding(.horizontal, 14).padding(.vertical, 8).frame(maxWidth: 860).frame(maxWidth: .infinity)
        }
        .refreshable { await model.refresh() }
        .navigationTitle("Calendar")
        .sheet(item: $printing) { PrintSheet(page: $0.page, client: $0.client) }
        .sheet(isPresented: $isImporting) { if let lists = model.lists { ImportForm(lists: lists, month: model.shown) } }
        .sheet(item: $day) { DaySheet(day: $0) }
        // A link or a notification led somewhere else, so nothing of this page stays open over it.
        .onChange(of: navigator.tab) { if navigator.tab != .calendar { (day, adding, choosing, printing, isImporting) = (nil, nil, nil, nil, false) } }
        .onChange(of: navigator.stacks[.calendar]?.count) { if navigator.stacks[.calendar]?.isEmpty == false { day = nil } }
        .sheet(item: $adding) { $0.form(person.calendar.lists) }
        .sheet(item: $choosing) { what in if let page = remote?.value { FilterSheet(page: page, what: what) } }
        .onChange(of: model.dayToOpen, initial: true) {
            guard let wanted = model.dayToOpen else { return }
            model.dayToOpen = nil
            day = wanted
        }
        .sensoryFeedback(.selection, trigger: model.shown)
    }

    private func print(_ page: CalendarPage) {
        if let client = page.clientToPrint(isClient: person.access.isClient) {
            printing = Printing(page: page, client: client)
        } else {
            Task { if !(await PrintSheet.out(page, nil, isPortrait: false)) { person.tell("No client has work to print in this month.", isProblem: true) } }
        }
    }

    private func go(to month: Month) {
        goesForward = month.first > person.calendar.shown.first
        withAnimation(.smooth(duration: 0.35)) { person.calendar.show(month) }
    }
}

private struct Printing: Identifiable { var page: CalendarPage, client: ClientRef; var id: Int { client.id ?? 0 } }

/// What the month is narrowed to: one client, or one person.
enum Narrowing: String, Identifiable {
    case clients = "Clients", people = "Team"
    var id: String { rawValue }
}

/// The dark button of the calendar's header.
private struct HeadButton: ButtonStyle {
    var isMain = false

    func makeBody(configuration: Configuration) -> some View {
        configuration.label.font(.small).fontWeight(.semibold).foregroundStyle(isMain ? Look.onCream : .white).frame(maxWidth: .infinity, minHeight: 40)
            .background(
                isMain ? AnyShapeStyle(Look.cream) : AnyShapeStyle(LinearGradient(colors: [Color(hex: 0x323232), Color(hex: 0x1C1C1C)], startPoint: .top, endPoint: .bottom)),
                in: .rect(cornerRadius: 12)
            )
            .overlay { RoundedRectangle(cornerRadius: 12).strokeBorder(.white.opacity(isMain ? 0 : 0.1)) }
            .scaleEffect(configuration.isPressed ? 0.97 : 1).animation(.snappy(duration: 0.2), value: configuration.isPressed)
    }
}

private struct CalendarHead: View {
    var page: CalendarPage?
    @Binding var choosing: Narrowing?
    @Binding var adding: Adding?
    @Binding var isImporting: Bool
    var go: (Month) -> Void
    var print: (CalendarPage) -> Void
    @Environment(SignedIn.self) private var person

    var body: some View {
        let model = person.calendar!
        let month = Clock.month(model.shown.first.start).split(separator: " ")
        Panel(padding: 10, radius: 20) {
            VStack(spacing: 16) {
                HStack {
                    arrow("Month before", "arrow.left") { go(model.shown.adding(-1)) }
                    Spacer()
                    Button {
                        go(.now)
                    } label: {
                        Text("\(Text(month.first ?? "").font(.heading).foregroundStyle(Look.cream)) \(Text(month.last ?? "").font(.text).foregroundStyle(Look.quiet))")
                            .contentTransition(.numericText())
                    }
                    .buttonStyle(.plain).allowsHitTesting(model.shown != .now).accessibilityHint("Goes back to this month")
                    Spacer()
                    arrow("Next month", "arrow.right") { go(model.shown.adding(1)) }
                }
                HStack(spacing: 8) {
                    if let page { Button("Print") { print(page) }.buttonStyle(HeadButton()) }
                    if person.access.isAdmin { Button("Import PDF") { isImporting = true }.buttonStyle(HeadButton()) }
                    if model.lists != nil { AddMenu(day: Day(at: .now), adding: $adding, isWide: true) }
                }
                if let page, page.canFilterOverview {
                    HStack(spacing: 8) {
                        let clients = page.clientPreviewClients.isEmpty ? page.clients : page.clientPreviewClients
                        field(.clients, clients.first { $0.id == model.filter.clientId }?.name)
                        field(.people, page.employees.first { $0.id == model.filter.personId }?.name)
                    }
                }
            }
        }
    }

    private func arrow(_ name: String, _ icon: String, _ press: @escaping () -> Void) -> some View {
        Button(name, systemImage: icon, action: press).labelStyle(.iconOnly).font(.system(size: 14, weight: .semibold)).buttonStyle(HeadButton()).frame(width: 40)
    }

    private func field(_ what: Narrowing, _ chosen: String?) -> some View {
        Button {
            choosing = what
        } label: {
            HStack {
                Words(chosen ?? what.rawValue).lineLimit(1).foregroundStyle(chosen == nil ? .white : Look.cream)
                Spacer(minLength: 4)
                Image(systemName: "chevron.up.chevron.down").font(.system(size: 10)).foregroundStyle(Look.faint)
            }
            .padding(.horizontal, 12)
        }
        .buttonStyle(HeadButton()).accessibilityLabel(what.rawValue).accessibilityValue(chosen ?? "All")
    }
}

struct MonthGrid: View {
    var month: Month
    var page: CalendarPage?
    var kind: WorkFilter?
    var open: (Day) -> Void
    private static let week = ["SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT"]

    var body: some View {
        let lead = month.first.weekday - 1
        let today = Day(at: .now)
        let reminders = Dictionary(grouping: page?.calendarReminders ?? [], by: \.day).mapValues(\.count)
        LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 5), count: 7), spacing: 6) {
            ForEach(Self.week, id: \.self) { name in
                let isFriday = name == "FRI"
                Text(name).font(.viola(11, .bold, .caption2)).foregroundStyle(isFriday ? Color(hex: 0xFCA5A5) : Look.cream).lineLimit(1).minimumScaleFactor(0.6).frame(
                    maxWidth: .infinity, minHeight: 32
                )
                .background(isFriday ? Color(hex: 0x3A1518) : Look.cream.opacity(0.1), in: .rect(cornerRadius: 11))
                .overlay { RoundedRectangle(cornerRadius: 11).strokeBorder(isFriday ? Color(hex: 0xF87171).opacity(0.35) : Look.cream.opacity(0.4)) }
            }
            ForEach(0 ..< lead, id: \.self) { _ in Color.clear.aspectRatio(1, contentMode: .fit).accessibilityHidden(true) }
            ForEach((0 ..< month.count).map { month.first.adding(days: $0) }) { day in
                let entries = page?.entries(on: day).filter { $0.phase == .post && (kind?.fits($0.workType) ?? true) } ?? []
                Button {
                    open(day)
                } label: {
                    DayCell(day: day, isToday: day == today, entries: entries, reminders: reminders[day] ?? 0)
                }.buttonStyle(.press)
            }
        }
        .padding(.horizontal, 2)
    }
}

private struct DayCell: View {
    var day: Day
    var isToday: Bool
    var entries: [CalendarEntry]
    var reminders: Int

    var body: some View {
        let isFriday = day.weekday == 6
        RoundedRectangle(cornerRadius: 9).fill(
            isToday
                ? AnyShapeStyle(LinearGradient(colors: [Look.cream.opacity(0.34), Look.cream.opacity(0.14)], startPoint: .topLeading, endPoint: .bottomTrailing))
                : AnyShapeStyle(isFriday ? Color(hex: 0x211114) : Color(hex: 0x151515))
        )
        .overlay { RoundedRectangle(cornerRadius: 9).strokeBorder(isToday ? Look.cream.opacity(0.75) : isFriday ? Color(hex: 0xF87171).opacity(0.28) : .white.opacity(0.09)) }
        .aspectRatio(1, contentMode: .fit)
        .overlay { GeometryReader { space in logos(space.size.width) } }
        .overlay(alignment: .topLeading) {
            Text("\(day.day)").font(.viola(9, .bold, .caption2)).monospacedDigit().foregroundStyle(isToday ? Look.onCream : isFriday ? Color(hex: 0xFCA5A5) : .white)
                .frame(width: 17, height: 17).background(isToday ? Look.cream : isFriday ? Color(hex: 0x4A2024) : Color(hex: 0x333333), in: .circle).padding(3)
        }
        .overlay(alignment: .topTrailing) { if reminders > 0 { Circle().fill(Color(hex: 0xFF8790)).frame(width: 5, height: 5).padding(6) } }
        .contentShape(.rect)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(Clock.day(day.start)), \(entries.count) tasks" + (reminders > 0 ? ", \(reminders) reminders" : "")).accessibilityAddTraits(
            isToday ? .isSelected : [])
    }

    /// The clients' logos in as many columns as they need. Finished work is grey.
    private func logos(_ side: CGFloat) -> some View {
        let shown = Array(entries.prefix(9))
        let columns = shown.count <= 1 ? 1 : shown.count <= 4 ? 2 : 3
        let size = shown.count == 1 ? side * 0.5 : (side - 8) / CGFloat(columns) * (columns == 2 ? 0.56 : 0.78)
        return VStack(spacing: 2) {
            ForEach(Array(stride(from: 0, to: shown.count, by: columns)), id: \.self) { start in
                HStack(spacing: columns == 2 ? side * 0.12 : 2) {
                    ForEach(shown[start ..< min(start + columns, shown.count)]) { entry in
                        let isDone = entry.status == .completed
                        Logo(address: entry.logoUrl ?? entry.client?.mainLogoUrl, name: entry.client?.name ?? "", size: size).grayscale(isDone ? 1 : 0).opacity(isDone ? 0.38 : 1)
                    }
                }
            }
        }
        .frame(width: side, height: side).padding(.top, shown.count > 3 ? 4 : 0)
    }
}

/// The figures of the month in two columns of small boxes. Designs, Reels and Stories also narrow the month to themselves.
private struct Summary: View {
    var page: CalendarPage
    @Binding var kind: WorkFilter?
    @Environment(SignedIn.self) private var person

    var body: some View {
        let sum = page.summary, filter = person.calendar.filter
        let clients = page.clientPreviewClients.isEmpty ? page.clients : page.clientPreviewClients
        let who = clients.first { $0.id == filter.clientId }?.name ?? page.employees.first { $0.id == filter.personId }?.name
        Panel(padding: 18, radius: 20) {
            Words(who ?? (person.access.isClient ? "This month" : "All clients")).font(.title).padding(.bottom, 14)
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 150), spacing: 8)], spacing: 8) {
                box("Clients scheduled", sum.clients, "person")
                box("Total scheduled", sum.total, "calendar")
                box("Designs", sum.designs, "paintpalette", .designs, Look.design)
                box("Reels", sum.reels, "video", .reels, Look.reel)
                box("Stories", sum.stories, "square.stack.3d.up", .stories, .white)
                box("Extra Design", sum.extraDesigns, "plus")
                box("Extra Reel", sum.extraReels, "video.badge.plus")
                box("Completed", sum.completed, "checkmark", tint: Look.done)
                box("Pending", sum.pending, "clock")
            }
        }
    }

    @ViewBuilder private func box(_ name: String, _ value: Int, _ icon: String, _ one: WorkFilter, _ color: Color) -> some View {
        let isOn = kind == one
        Button {
            withAnimation(.smooth(duration: 0.25)) { kind = isOn ? nil : one }
        } label: {
            box(name, value, icon, tint: one == .stories ? nil : color, isOn: isOn)
        }
        .buttonStyle(.press).accessibilityAddTraits(isOn ? .isSelected : []).accessibilityHint("Shows only these in the month")
    }

    private func box(_ name: String, _ value: Int, _ icon: String, tint: Color? = nil, isOn: Bool = false) -> some View {
        HStack(spacing: 8) {
            Image(systemName: icon).font(.system(size: 13)).foregroundStyle(tint ?? Look.cream).frame(width: 28, height: 28).background(
                (tint ?? .white).opacity(0.08), in: .rect(cornerRadius: 9))
            Text(name).font(.viola(13, .regular, .footnote)).foregroundStyle(Color(hex: 0xC5C5CB)).lineLimit(1).minimumScaleFactor(0.75)
            Spacer(minLength: 2)
            Text("\(value)").font(.viola(14, .bold, .subheadline)).foregroundStyle(tint ?? .white).monospacedDigit().contentTransition(.numericText())
        }
        .padding(.horizontal, 10).frame(minHeight: 48).background((tint ?? .white).opacity(tint == nil ? 0.03 : 0.1), in: .rect(cornerRadius: 12))
        .overlay { RoundedRectangle(cornerRadius: 12).strokeBorder(isOn ? (tint ?? .white) : (tint ?? .white).opacity(tint == nil ? 0.08 : 0.28), lineWidth: isOn ? 1.5 : 1) }
        .accessibilityElement(children: .combine)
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
    /// The cream button of the calendar's header instead of a plus.
    var isWide = false
    @Environment(SignedIn.self) private var person

    var body: some View {
        if let lists = person.calendar.lists {
            Menu {
                if lists.canCreateTasks { Button("New work", systemImage: "calendar.badge.plus") { adding = .work(day) } }
                if person.access.canAddReminders { Button("Reminder", systemImage: "alarm") { adding = .reminder(day) } }
                Button("Extra work", systemImage: "plus") { adding = .extra(day) }
            } label: {
                if isWide {
                    Text("+ Add Task").font(.small).fontWeight(.semibold).foregroundStyle(Look.onCream).frame(maxWidth: .infinity, minHeight: 40).background(
                        Look.cream, in: .rect(cornerRadius: 12))
                } else {
                    Label("Add", systemImage: "plus")
                }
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
                    if let page = remote?.value {
                        list(page)
                    } else if let problem = remote?.error {
                        Quiet(icon: "wifi.slash", title: "This day could not be loaded", words: problem, retry: remote?.refreshSoon)
                    } else {
                        ProgressView().controlSize(.large).frame(maxWidth: .infinity, minHeight: 200)
                    }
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

struct FilterSheet: View {
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    // The list of a filtered month can be shorter, so the first full one stays while the sheet is open.
    @State private var clients: [ClientRef]
    @State private var people: [Member]
    @State private var search = ""
    private var what: Narrowing

    init(page: CalendarPage, what: Narrowing) {
        self.what = what
        clients = page.clientPreviewClients.isEmpty ? page.clients : page.clientPreviewClients
        people = page.employees
    }

    private func fits(_ name: String) -> Bool { search.isEmpty || name.localizedStandardContains(search) }

    var body: some View {
        let model = person.calendar!
        NavigationStack {
            List {
                let clients = clients.filter { fits($0.name) }
                if what == .clients {
                    Section {
                        ForEach(clients, id: \.id) { one in
                            choice(one.name, one.mainLogoUrl, one.id == model.filter.clientId) {
                                var filter = model.filter
                                filter.clientId = one.id == filter.clientId ? nil : one.id
                                pick(filter)
                            }
                        }
                    }
                }
                let people = people.filter { fits($0.name) }
                if what == .people {
                    Section {
                        ForEach(people) { one in
                            choice(one.name, one.avatarUrl, one.id == model.filter.personId) {
                                var filter = model.filter
                                filter.personId = one.id == filter.personId ? nil : one.id
                                pick(filter)
                            }
                        }
                    }
                }
            }
            .searchable(text: $search, placement: .navigationBarDrawer(displayMode: .always), prompt: "Name").navigationTitle(what.rawValue).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                if !model.filter.isEmpty {
                    ToolbarItem(placement: .topBarLeading) {
                        Button("Show all") {
                            model.choose(.init()); dismiss()
                        }
                    }
                }
                ToolbarItem(placement: .topBarTrailing) { Button("Close", systemImage: "xmark", role: .close) { dismiss() } }
            }
        }
        .presentationDetents([.medium, .large])
    }

    /// One tap is enough: the month is narrowed and the list closes.
    private func pick(_ filter: CalendarModel.Filter) {
        person.calendar.choose(filter)
        dismiss()
    }

    private func choice(_ name: String, _ picture: String?, _ isChosen: Bool, _ choose: @escaping () -> Void) -> some View {
        Button(action: choose) {
            HStack(spacing: 12) {
                OptionPicture(picture: picture, name: name, isClient: what == .clients, size: 36)
                Words(name).font(.text).foregroundStyle(.white).lineLimit(1)
                Spacer()
                if isChosen { Image(systemName: "checkmark").foregroundStyle(Look.cream) }
            }
        }
        .accessibilityAddTraits(isChosen ? .isSelected : [])
    }
}
