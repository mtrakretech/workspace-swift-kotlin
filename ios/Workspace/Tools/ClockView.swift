import SwiftUI
import UniformTypeIdentifiers
import WorkspaceCore

/// Everybody's punches on any day, their corrections, their leave, and for an administrator the device itself.
struct ClockView: View {
    enum Part: String, CaseIterable { case days = "Attendance", corrections = "Corrections", leave = "Leave & overtime", device = "Import & sync" }
    @Environment(SignedIn.self) private var person
    @State private var part = Part.days
    @State private var day = Day(at: .now)
    @State private var who: String?
    @State private var adding: Adding?
    @State private var isImporting = false
    @State private var isBusy = false

    private enum Adding: Identifiable {
        case correction, leave, edit(ClockBook.Correction), cancel(ClockBook.Correction)
        var id: String { "\(self)" }
    }

    var body: some View {
        Loaded(day, areas: ["attendance"]) {
            try await person.workspace.clockBook(on: day)
        } content: { book, remote in
            Choices(all: Part.allCases.filter { $0 != .device || person.access.isAdmin }.map { ($0, $0.rawValue) }, chosen: $part)
                .sheet(item: $adding) { what in
                    Group {
                        switch what {
                        case .correction: CorrectionForm(plan: ClockCorrection(day: day, employee: who), people: book.employees)
                        case .leave: LeaveForm(people: book.employees, day: day, who: who)
                        case .edit(let one): CorrectionEdit(one: one, name: name(one.employeeId, book))
                        case .cancel(let one): CorrectionCancel(one: one, name: name(one.employeeId, book))
                        }
                    }
                    .onDisappear { remote.refreshSoon() }
                }
            if part != .device { filters(book) }
            switch part {
            case .days: days(book)
            case .corrections:
                MainButton(title: "Add a correction", icon: "plus") { adding = .correction }
                let list = book.corrections.filter { who == nil || $0.employeeId == who }
                if list.isEmpty { Quiet(icon: "clock.badge.checkmark", title: "No corrections on this day") }
                ForEach(list) { correction($0, book) }
            case .leave:
                MainButton(title: "Add leave or overtime", icon: "plus") { adding = .leave }
                let list = book.statuses.filter { who == nil || $0.employeeId == who }
                if list.isEmpty { Quiet(icon: "beach.umbrella", title: "Nobody on this day") }
                ForEach(list) { one in
                    Inset {
                        HStack {
                            Words(name(one.employeeId, book)).font(.strong); Spacer(); Text("\(one.type) · \(one.minutes) min").font(.note).foregroundStyle(Look.quiet)
                        }
                    }
                }
            case .device: device(book, remote)
            }
        }
        .animation(.smooth(duration: 0.25), value: part)
        .navigationTitle("Manage attendance").navigationBarTitleDisplayMode(.inline)
    }

    private func name(_ id: String, _ book: ClockBook) -> String { book.employees.first { $0.id == id }?.name ?? "Somebody" }

    private func filters(_ book: ClockBook) -> some View {
        HStack(spacing: 10) {
            DatePicker(
                "Day",
                selection: Binding {
                    day.start
                } set: {
                    day = Day(at: $0)
                }, displayedComponents: .date
            ).labelsHidden().environment(\.timeZone, ErbilTime.zone)
            Menu {
                Picker("Who", selection: $who) {
                    Text("Everyone").tag(String?.none); ForEach(book.employees) { Text($0.name).tag(String?.some($0.id)) }
                }
            } label: {
                HStack {
                    Words(who.map { name($0, book) } ?? "Everyone").lineLimit(1); Spacer(); Image(systemName: "chevron.up.chevron.down").font(.system(size: 11))
                }.font(.strong).foregroundStyle(who == nil ? .white : Look.cream).padding(.horizontal, 14).frame(minHeight: 40).background(Look.inset, in: .rect(cornerRadius: 12))
            }
        }
    }

    @ViewBuilder private func days(_ book: ClockBook) -> some View {
        ForEach(book.employees.filter { who == nil || $0.id == who }) { one in
            let record = book.records.first { $0.employeeId == one.id }
            Panel(padding: 14, radius: 18) {
                HStack {
                    VStack(alignment: .leading, spacing: 4) {
                        Words(one.name).font(.strong)
                        Text(record?.status ?? "No record").font(.small).foregroundStyle(record == nil ? Look.faint : Look.quiet)
                    }
                    Spacer()
                    if let record {
                        VStack(alignment: .trailing, spacing: 4) {
                            Text("\(record.seconds / 3600) h \(record.seconds / 60 % 60) min").font(.strong).monospacedDigit()
                            HStack(spacing: 6) {
                                Text(ClockBook.Record.time(record.arrival) ?? "–").foregroundStyle(Look.done); Text("to");
                                Text(ClockBook.Record.time(record.departure) ?? "–").foregroundStyle(Color(hex: 0xFF8790))
                            }.font(.small).foregroundStyle(Look.quiet)
                        }
                    }
                }
            }
        }
    }

    private func correction(_ one: ClockBook.Correction, _ book: ClockBook) -> some View {
        Panel(padding: 14, radius: 18) {
            VStack(alignment: .leading, spacing: 6) {
                Words(name(one.employeeId, book)).font(.strong)
                Text("\(ClockCorrection.Kind(rawValue: one.kind)?.title ?? one.kind) · \(one.start == one.end || one.end.isEmpty ? one.start : "\(one.start) to \(one.end)")").font(
                    .note
                ).foregroundStyle(Look.quiet)
                let times = [one.checkIn, one.checkOut].filter { !$0.isEmpty }.map { String($0.prefix(5)) }
                if !times.isEmpty { Text(times.joined(separator: " to ")).font(.note).monospacedDigit() }
                if !one.reason.isEmpty { Paragraph(one.reason).font(.note) }
                if let at = one.cancelledAt {
                    Text("Cancelled \(at)").font(.small).foregroundStyle(Look.late)
                } else {
                    HStack(spacing: 8) {
                        if one.canBeEdited { QuietButton(title: "Edit", icon: "pencil") { adding = .edit(one) } }
                        QuietButton(title: "Cancel it", icon: "xmark", tint: Look.late) { adding = .cancel(one) }
                    }
                    .padding(.top, 4)
                }
            }
        }
    }

    @ViewBuilder private func device(_ book: ClockBook, _ remote: Remote<ClockBook>) -> some View {
        Panel(padding: 18) {
            VStack(alignment: .leading, spacing: 12) {
                Text("The clock").font(.title)
                Text(book.sync?.queued == true ? "A sync is on its way." : "State: \(book.sync?.state ?? "unavailable")").font(.note).foregroundStyle(Look.quiet)
                if let last = book.sync?.lastSuccess { Text("Last success \(last.replacingOccurrences(of: "T", with: " "))").font(.note).foregroundStyle(Look.quiet) }
                QuietButton(title: "Sync now", icon: "arrow.triangle.2.circlepath") {
                    Task { await work("The sync is on its way.", remote) { try await person.workspace.syncClock() } }
                }.disabled(isBusy || book.sync?.queued == true)
            }
        }
        Panel(padding: 18) {
            VStack(alignment: .leading, spacing: 12) {
                Text("Import a file").font(.title)
                Text("CSV, TSV, XLS or XLSX from the clock, up to 7.5 MB.").font(.note).foregroundStyle(Look.quiet)
                QuietButton(title: "Choose the file", icon: "doc.badge.plus") { isImporting = true }.disabled(isBusy)
            }
        }
        .fileImporter(isPresented: $isImporting, allowedContentTypes: ["csv", "tsv", "xls", "xlsx"].compactMap { UTType(filenameExtension: $0) }) { result in
            guard case .success(let file) = result else { return }
            let isOpen = file.startAccessingSecurityScopedResource()
            defer { if isOpen { file.stopAccessingSecurityScopedResource() } }
            guard let data = try? Data(contentsOf: file) else { return person.tell("This file could not be opened.", isProblem: true) }
            Task { await work(nil, remote) { person.tell("\(try await person.workspace.importScans(data, named: file.lastPathComponent)) scans added.") } }
        }
    }

    private func work(_ words: String?, _ remote: Remote<ClockBook>, _ act: () async throws -> Void) async {
        isBusy = true
        defer { isBusy = false }
        do {
            try await act()
            if let words { person.tell(words) }
        } catch { person.tell(error.localizedDescription, isProblem: true) }
        await remote.refresh()
    }
}

/// Hours and minutes as the clock service wants them.
private struct TimeRow: View {
    var name: String
    @Binding var time: String

    var body: some View {
        DatePicker(
            name,
            selection: Binding {
                let parts = time.split(separator: ":").compactMap { Int($0) }
                return ErbilTime.calendar.date(bySettingHour: parts.first ?? 10, minute: parts.count > 1 ? parts[1] : 0, second: 0, of: .now) ?? .now
            } set: { date in
                let parts = ErbilTime.calendar.dateComponents([.hour, .minute], from: date)
                time = String(format: "%02d:%02d", parts.hour ?? 0, parts.minute ?? 0)
            }, displayedComponents: .hourAndMinute
        ).environment(\.timeZone, ErbilTime.zone).font(.text)
    }
}

private struct DayPick: View {
    var name: String
    @Binding var day: Day
    var body: some View {
        DatePicker(
            name,
            selection: Binding {
                day.start
            } set: {
                day = Day(at: $0)
            }, displayedComponents: .date
        ).environment(\.timeZone, ErbilTime.zone).font(.text)
    }
}

/// The frame of the small forms here: a title, the fields, and one button that saves.
private struct ClockForm<Rows: View>: View {
    var title: String
    var button = "Save"
    var problem: String?
    var save: () async throws -> Void
    @ViewBuilder var rows: Rows
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var isBusy = false
    @State private var failure: String?

    var body: some View {
        NavigationStack {
            Form {
                rows.listRowBackground(Look.raised)
                Section {
                    MainButton(title: button, isBusy: isBusy) { Task { await run() } }.disabled(problem != nil).listRowInsets(EdgeInsets()).listRowBackground(Color.clear)
                } footer: {
                    if let words = failure ?? problem { Text(words).foregroundStyle(failure == nil ? Look.quiet : Look.late) }
                }
            }
            .scrollContentBackground(.hidden).background(Look.night).navigationTitle(title).navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark", role: .cancel) { dismiss() } } }
        }
        .presentationDetents([.medium, .large])
    }

    private func run() async {
        (isBusy, failure) = (true, nil)
        defer { isBusy = false }
        do {
            try await save()
            person.tell("Saved.")
            dismiss()
        } catch { failure = error.localizedDescription }
    }
}

private struct CorrectionForm: View {
    @State var plan: ClockCorrection
    var people: [ClockBook.Employee]
    @Environment(SignedIn.self) private var person

    var body: some View {
        ClockForm(title: "Correction", problem: plan.problem, save: { try await person.workspace.save(plan) }) {
            Section {
                Picker("For", selection: $plan.employee) {
                    Text("Choose").tag(String?.none); ForEach(people) { Text($0.name).tag(String?.some($0.id)) }
                }
                Picker("Kind", selection: $plan.kind) { ForEach(ClockCorrection.Kind.allCases, id: \.self) { Text($0.title).tag($0) } }
            }
            Section {
                DayPick(name: plan.kind.hasEnd ? "First day" : "Day", day: $plan.start).onChange(of: plan.start) { if plan.end < plan.start { plan.end = plan.start } }
                if plan.kind.hasEnd { DayPick(name: "Last day", day: $plan.end) }
                if plan.kind.hasArrival { TimeRow(name: "Arrival", time: $plan.arrival) }
                if plan.kind.hasDeparture { TimeRow(name: "Departure", time: $plan.departure) }
                if plan.kind == .hours { Stepper("\(plan.hours.formatted()) hours a day", value: $plan.hours, in: 0.5 ... 16, step: 0.5) }
                if plan.kind == .ignore { TextField("2026-12-28T10:07:12", text: $plan.scan).autocorrectionDisabled().monospacedDigit() }
                if plan.kind == .intervals {
                    ForEach($plan.shifts) { $shift in
                        TimeRow(name: "From", time: $shift.start)
                        TimeRow(name: "To", time: $shift.end)
                    }
                    Button("Another shift", systemImage: "plus") { plan.shifts.append(.init()) }
                    if plan.shifts.count > 1 { Button("Remove the last shift", systemImage: "minus", role: .destructive) { plan.shifts.removeLast() } }
                }
                if plan.kind.asksForFriday { Toggle("Friday counts as work", isOn: $plan.worksFriday).tint(Look.done) }
            }
            Section { TextField("Reason", text: $plan.reason, axis: .vertical).sided(like: plan.reason).lineLimit(1 ... 4) }
        }
    }
}

private struct CorrectionEdit: View {
    var one: ClockBook.Correction
    var name: String
    @Environment(SignedIn.self) private var person
    @State private var arrival = "10:00"
    @State private var departure = "18:00"
    @State private var reason = ""

    var body: some View {
        let kind = ClockCorrection.Kind(rawValue: one.kind) ?? .times
        ClockForm(
            title: name, problem: reason.trimmingCharacters(in: .whitespaces).isEmpty ? "Write a short reason." : nil,
            save: {
                try await person.workspace.change(correction: one.id, arrival: kind.hasArrival ? arrival : nil, departure: kind.hasDeparture ? departure : nil, reason: reason)
            }
        ) {
            Section {
                if kind.hasArrival { TimeRow(name: "Arrival", time: $arrival) }
                if kind.hasDeparture { TimeRow(name: "Departure", time: $departure) }
                TextField("Reason", text: $reason, axis: .vertical).sided(like: reason)
            }
        }
        .onAppear { (arrival, departure) = (one.checkIn.isEmpty ? arrival : String(one.checkIn.prefix(5)), one.checkOut.isEmpty ? departure : String(one.checkOut.prefix(5))) }
    }
}

private struct CorrectionCancel: View {
    var one: ClockBook.Correction
    var name: String
    @Environment(SignedIn.self) private var person
    @State private var reason = ""

    var body: some View {
        ClockForm(
            title: "Cancel for \(name)", button: "Cancel this correction", problem: reason.trimmingCharacters(in: .whitespaces).isEmpty ? "Write a short reason." : nil,
            save: { try await person.workspace.cancel(correction: one.id, reason: reason) }
        ) {
            Section { TextField("Reason", text: $reason, axis: .vertical).sided(like: reason) }
        }
    }
}

private struct LeaveForm: View {
    var people: [ClockBook.Employee]
    var day: Day
    @State var who: String?
    @Environment(SignedIn.self) private var person
    @State private var type = LeaveKind.all[0]
    @State private var first = Day(at: .now)
    @State private var last = Day(at: .now)
    @State private var minutes = 480
    @State private var note = ""

    var body: some View {
        ClockForm(
            title: "Leave or overtime", problem: who == nil ? "Choose who it is for." : last < first ? "The last day is before the first one." : nil,
            save: {
                try await person.workspace.saveLeave(of: who ?? "", type, from: first, to: last, minutes: minutes, note: note)
            }
        ) {
            Section {
                Picker("For", selection: $who) {
                    Text("Choose").tag(String?.none); ForEach(people) { Text($0.name).tag(String?.some($0.id)) }
                }
                Picker("Kind", selection: $type) { ForEach(LeaveKind.all, id: \.self) { Text($0) } }
            }
            Section {
                DayPick(name: "From", day: $first).onChange(of: first) { if last < first { last = first } }
                DayPick(name: "Through", day: $last)
                Stepper("\(minutes / 60) h \(minutes % 60) min a day", value: $minutes, in: 15 ... 1440, step: 15)
                TextField("Note", text: $note, axis: .vertical).sided(like: note)
            }
        }
        .onAppear { (first, last) = (day, day) }
    }
}
