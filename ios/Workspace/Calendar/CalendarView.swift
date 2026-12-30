import SwiftUI
import WorkspaceCore

extension Day: @retroactive Identifiable {
    public var id: String { description }
}

struct CalendarView: View {
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    @State private var day: Day?
    @State private var focus: CalendarFocus?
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
                CalendarHead(page: remote?.value, choosing: $choosing, adding: $adding, isImporting: $isImporting, focus: $focus, go: go, print: print)
                if let problem = remote?.error, remote?.value != nil { OldNews(problem: problem) }
                MonthGrid(month: model.shown, page: remote?.value, focus: focus) { day = $0 }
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
                    Summary(page: page, focus: $focus)
                } else if let problem = remote?.error {
                    Quiet(icon: "wifi.slash", title: "This month could not be loaded", words: problem, retry: remote?.refreshSoon)
                } else {
                    ProgressView().controlSize(.large).frame(minHeight: 120)
                }
            }
            .padding(.horizontal, 14).padding(.vertical, 8).frame(maxWidth: 860).frame(maxWidth: .infinity)
        }
        #if DEBUG
        .defaultScrollAnchor(Demo.cards.focus == nil ? nil : .bottom).onChange(of: Demo.cards.focus, initial: true) { if let one = Demo.cards.focus { focus = one } }
        #endif
        .refreshable { await model.refresh() }
        .navigationTitle("Calendar")
        .appSheet(item: $printing) { PrintSheet(page: $0.page, client: $0.client) }
        .appSheet(isPresented: $isImporting) { if let lists = model.lists { ImportForm(lists: lists, month: model.shown) } }
        .appSheet(item: $day) { DaySheet(day: $0) }
        // A link or a notification led somewhere else, so nothing of this page stays open over it.
        .onChange(of: navigator.tab) { if navigator.tab != .calendar { (day, adding, choosing, printing, isImporting) = (nil, nil, nil, nil, false) } }
        .onChange(of: navigator.stacks[.calendar]?.count) { if navigator.stacks[.calendar]?.isEmpty == false { day = nil } }
        .appSheet(item: $adding) { $0.form(person.calendar.lists) }
        .appSheet(item: $choosing) { what in if let page = remote?.value { FilterSheet(page: page, what: what) } }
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
    @Binding var focus: CalendarFocus?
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
                    VStack(spacing: 0) {
                        Button {
                            go(.now)
                        } label: {
                            Text("\(Text(month.first ?? "").font(.heading).foregroundStyle(Look.cream)) \(Text(month.last ?? "").font(.text).foregroundStyle(Look.quiet))")
                                .contentTransition(.numericText())
                        }
                        .buttonStyle(.plain).allowsHitTesting(model.shown != .now).accessibilityHint("Goes back to this month")
                        // The figures are far below, so the month says itself that it is narrowed.
                        if let focus, focus != .total {
                            Button {
                                withAnimation(.smooth(duration: 0.3)) { self.focus = nil }
                            } label: {
                                Label("Only \(focus.name.lowercased())", systemImage: "xmark.circle.fill").labelStyle(TightLabel()).font(.small).foregroundStyle(focus.tint)
                                    .padding(.vertical, 6).contentShape(.rect)
                            }
                            .buttonStyle(.plain).padding(.vertical, -4).transition(.opacity.combined(with: .scale(0.9))).accessibilityHint("Shows all work again")
                        }
                    }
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
    var focus: CalendarFocus?
    var open: (Day) -> Void
    private static let week = ["SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT"]

    var body: some View {
        let lead = month.first.weekday - 1
        let today = Day(at: .now)
        let posts = page?.posts(focus) ?? [:]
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
                Button {
                    open(day)
                } label: {
                    DayCell(day: day, isToday: day == today, entries: posts[day] ?? [], reminders: reminders[day] ?? 0)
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
        .overlay { RoundedRectangle(cornerRadius: 9).strokeBorder(isToday ? Look.cream : isFriday ? Color(hex: 0xF87171).opacity(0.28) : .white.opacity(0.09)) }
        .aspectRatio(1, contentMode: .fit)
        .overlay { GeometryReader { space in logos(space.size.width) } }
        .overlay(alignment: .topLeading) {
            Text("\(day.day)").font(.viola(9, .bold, .caption2)).monospacedDigit().foregroundStyle(isToday ? Look.onCream : isFriday ? Color(hex: 0xFCA5A5) : .white)
                .frame(width: 17, height: 17).background(isToday ? Look.cream : isFriday ? Color(hex: 0x4A2024) : Color(hex: 0x333333), in: .circle).padding(3)
        }
        .overlay(alignment: .topTrailing) { if reminders > 0 { Circle().fill(Color(hex: 0xFF8790)).frame(width: 5, height: 5).padding(6) } }
        .contentShape(.rect)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(
            "\(Clock.day(day.start)), \(entries.count) tasks, \(entries.count { $0.status == .completed }) done" + (reminders > 0 ? ", \(reminders) reminders" : "")
        ).accessibilityAddTraits(
            isToday ? .isSelected : [])
    }

    /// The clients' logos in a square of as many columns as they need, below the number of the day.
    private func logos(_ side: CGFloat) -> some View {
        let columns = max(1, Int(Double(entries.count).squareRoot().rounded(.up))), rows = max(1, (entries.count + columns - 1) / columns)
        let top: CGFloat = entries.count == 1 ? 8 : 20, size = min((side - 6) / CGFloat(columns), (side - top - 4) / CGFloat(rows)) - 1.5
        return VStack(spacing: 1.5) {
            ForEach(0 ..< rows, id: \.self) { row in
                HStack(spacing: columns == 2 ? side * 0.1 : 1.5) {
                    ForEach(entries.dropFirst(row * columns).prefix(columns)) { MonthLogo(entry: $0, size: max(4, size)).transition(.scale(0.5).combined(with: .opacity)) }
                }
            }
        }
        .frame(width: side, height: side - top - 2).padding(.top, top)
    }
}

extension CalendarFocus {
    var name: String {
        switch self {
        case .clients: "Clients scheduled"
        case .total: "Total scheduled"
        case .designs: "Designs"
        case .reels: "Reels"
        case .stories: "Stories"
        case .extraDesigns: "Extra Design"
        case .extraReels: "Extra Reel"
        case .completed: "Completed"
        case .pending: "Pending"
        }
    }

    fileprivate var icon: String {
        switch self {
        case .clients: "person"
        case .total: "calendar"
        case .designs, .extraDesigns: "paintpalette"
        case .reels, .extraReels: "video"
        case .stories: "square.3.layers.3d"
        case .completed: "checkmark"
        case .pending: "clock"
        }
    }

    fileprivate var tint: Color {
        switch self {
        case .designs: Look.design
        case .reels: Look.reel
        case .completed: Color(hex: 0x72B88A)
        case .pending: Color(hex: 0xE08B92)
        default: Color(hex: 0xE9DFBD)
        }
    }

    /// The surface and the line of the tile, from the website.
    fileprivate var ground: (colors: [Color], line: Color) {
        switch self {
        case .designs, .reels: ([tint.opacity(0.08), tint.opacity(0.08)], tint.opacity(0.25))
        case .completed: ([Color(hex: 0x234231), Color(hex: 0x151D18)], Color(hex: 0x72B88A).opacity(0.2))
        case .pending: ([Color(hex: 0x43262A), Color(hex: 0x201619)], Color(hex: 0xCC7A80).opacity(0.2))
        default: ([.white.opacity(0.03), .white.opacity(0.03)], .white.opacity(0.06))
        }
    }
}

/// The figures of the month in two columns of small boxes. A press on one narrows the month to what it counts, a second press ends that.
private struct Summary: View {
    var page: CalendarPage
    @Binding var focus: CalendarFocus?
    @Environment(SignedIn.self) private var person

    var body: some View {
        let sum = page.summary, filter = person.calendar.filter
        let clients = page.clientPreviewClients.isEmpty ? page.clients : page.clientPreviewClients
        let who = clients.first { $0.id == filter.clientId }?.name ?? page.employees.first { $0.id == filter.personId }?.name
        Panel(padding: 18, radius: 20) {
            Words(who ?? (person.access.isClient ? "This month" : "All clients")).font(.title).padding(.bottom, 14).rising()
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 150), spacing: 8)], spacing: 8) {
                ForEach(Array(boxes.enumerated()), id: \.element) { place, one in
                    box(one, sum.count(one)).rising(after: Double(place + 1) * 0.065, scale: 0.97)
                }
            }
        }
        .sensoryFeedback(.selection, trigger: focus)
    }

    /// A client sees neither the number of clients nor the stories, as on the website.
    private var boxes: [CalendarFocus] { CalendarFocus.allCases.filter { !person.access.isClient || ![.clients, .stories].contains($0) } }

    private func box(_ one: CalendarFocus, _ value: Int) -> some View {
        let isOn = focus == one, tint = one.tint, ground = one.ground
        return Button {
            withAnimation(.smooth(duration: 0.3)) { focus = isOn ? nil : one }
        } label: {
            HStack(spacing: 8) {
                Image(systemName: one.icon).font(.system(size: 13, weight: isOn ? .semibold : .regular)).foregroundStyle(isOn ? Look.onCream : tint).frame(width: 28, height: 28)
                    .background(isOn ? tint : .white.opacity(0.045), in: .rect(cornerRadius: 9)).accessibilityHidden(true)
                Text(one.name).font(.viola(13, isOn ? .medium : .regular, .footnote)).foregroundStyle(isOn ? .white : Color(hex: 0xAAAAB2)).lineLimit(1).minimumScaleFactor(0.7)
                Spacer(minLength: 2)
                CountOnce(value: value).font(.viola(14, .bold, .subheadline)).foregroundStyle([.designs, .reels].contains(one) ? tint : Color(hex: 0xEEEEEE))
            }
            .padding(.horizontal, 10).frame(minHeight: 48)
            .background {
                RoundedRectangle(cornerRadius: 12).fill(LinearGradient(colors: ground.colors, startPoint: .leading, endPoint: .trailing))
                RoundedRectangle(cornerRadius: 12).fill(tint.opacity(isOn ? 0.26 : 0))
            }
            .overlay { RoundedRectangle(cornerRadius: 12).strokeBorder(ground.line) }
            .contentShape(.rect(cornerRadius: 12)).scaleEffect(isOn ? 1.03 : 1).accessibilityElement(children: .combine)
        }
        .buttonStyle(.press).accessibilityAddTraits(isOn ? .isSelected : []).accessibilityHint(isOn ? "Shows all work again" : "Shows only these in the month")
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
    private struct Finishing: Identifiable { var task: WorkspaceTask, phase: TaskPhase; var id: Int { task.id } }

    var day: Day
    @State private var adding: Adding?
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var task: WorkspaceTask?
    @State private var finishing: Finishing?
    @State private var reminder: Reminder?

    var body: some View {
        let remote = person.calendar.page(Month(of: day))
        VStack(spacing: 0) {
            head
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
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
        }
        .appSheet(item: $adding) { $0.form(person.calendar.lists) }
        .presentationDetents([.medium, .large]).presentationDragIndicator(.visible)
        .appSheet(item: $task) { TaskSheet(task: $0) }
        .appSheet(item: $finishing) { FinishSheet(task: $0.task, phase: $0.phase) }
        .appSheet(item: $reminder) { ReminderSheet(reminder: $0) }
        .task {
            // A day at the edge of the grid belongs to another month.
            if remote == nil { person.calendar.show(Month(of: day)) }
            #if DEBUG
            if Demo.cards.isFinishing, let one = remote?.value?.tasks(on: day).post.first { finishing = Finishing(task: one, phase: .post) }
            #endif
        }
    }

    private var head: some View {
        HStack(spacing: 8) {
            VStack(alignment: .leading, spacing: 3) {
                Text("DAY OVERVIEW").font(.viola(10, .bold, .caption2)).tracking(1.5).foregroundStyle(Color(hex: 0xA99A79)).accessibilityHidden(true)
                Text("\(Clock.weekday(day.start)) \(day.day) \(Clock.month(day.start))").font(.viola(20, .bold, .title3)).lineLimit(1).minimumScaleFactor(0.7)
                    .accessibilityAddTraits(.isHeader)
            }
            Spacer(minLength: 4)
            if let lists = person.calendar.lists {
                Menu {
                    if lists.canCreateTasks { Button("New work", systemImage: "calendar.badge.plus") { adding = .work(day) } }
                    Button("Extra work", systemImage: "plus") { adding = .extra(day) }
                } label: {
                    square("calendar.badge.plus", Look.onCream, Look.cream, Look.cream)
                }
                .accessibilityLabel("Add work")
                if person.access.canAddReminders {
                    Button {
                        adding = .reminder(day)
                    } label: {
                        square("alarm", Look.reel, Look.reel.opacity(0.1), Look.reel.opacity(0.38))
                    }
                    .buttonStyle(.press).accessibilityLabel("Add a reminder")
                }
            }
            Button {
                dismiss()
            } label: {
                square("xmark", Color(hex: 0xAAA4B4), .white.opacity(0.04), .white.opacity(0.07))
            }
            .buttonStyle(.press).accessibilityLabel("Close")
        }
        .padding(.horizontal, 20).padding(.top, 26).padding(.bottom, 14)
    }

    private func square(_ icon: String, _ color: Color, _ fill: Color, _ line: Color) -> some View {
        Image(systemName: icon).font(.system(size: 16, weight: .medium)).foregroundStyle(color).frame(width: 44, height: 44).background(fill, in: .rect(cornerRadius: 13))
            .overlay { RoundedRectangle(cornerRadius: 13).strokeBorder(line) }.contentShape(.rect)
    }

    @ViewBuilder private func list(_ page: CalendarPage) -> some View {
        let tasks = page.tasks(on: day)
        let reminders = page.calendarReminders.filter { $0.day == day }.sorted { $0.at < $1.at }
        // The server's own colour for the day of posting, until an administrator chose another.
        let post = Color(server: page.postColor) ?? Color(hex: 0x22C55E)
        if tasks.isEmpty, reminders.isEmpty { Quiet(icon: "calendar", title: "Nothing on this day") }
        if !reminders.isEmpty {
            section("Reminders", reminders.count, Look.reel) { ForEach(reminders) { one in ReminderRow(reminder: one) { reminder = one } } }
        }
        ForEach([(TaskPhase.post, tasks.post), (.prepare, tasks.prepare), (.production, tasks.production)], id: \.0) { phase, list in
            if !list.isEmpty {
                section(phase == .post ? "Tasks Day" : phase.label, list.count, phase == .post ? post : Look.quiet) {
                    ForEach(Array(list.inOrder(for: person.account).enumerated()), id: \.element.id) { place, one in
                        TaskRow(task: one, phase: phase, showsPeople: person.access.seesTeamDetails, plain: post) {
                            finishing = Finishing(task: one, phase: phase)
                        } open: {
                            task = one
                        }
                        .rising(after: Double(min(place, 8)) * 0.025, duration: 0.2, from: 8)
                    }
                }
            }
        }
    }

    private func section(_ name: String, _ count: Int, _ color: Color, @ViewBuilder _ rows: () -> some View) -> some View {
        VStack(spacing: 8) {
            HStack(spacing: 10) {
                Circle().fill(color).frame(width: 8, height: 8)
                Text(name).font(.strong)
                Spacer()
                Text("\(count)").font(.small).foregroundStyle(Color(hex: 0xBEBEBE)).monospacedDigit().frame(minWidth: 32, minHeight: 32).background(
                    .white.opacity(0.05), in: .circle
                )
                .overlay { Circle().strokeBorder(.white.opacity(0.06)) }
            }
            .padding(.horizontal, 2).accessibilityElement(children: .combine).accessibilityAddTraits(.isHeader)
            Rectangle().fill(.white.opacity(0.07)).frame(height: 1).padding(.bottom, 4)
            rows()
        }
        .padding(12).background(.white.opacity(0.016), in: .rect(cornerRadius: 22)).overlay { RoundedRectangle(cornerRadius: 22).strokeBorder(.white.opacity(0.07)) }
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
