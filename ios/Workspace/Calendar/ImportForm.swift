import PDFKit
import SwiftUI
import UniformTypeIdentifiers
import WorkspaceCore

/// The team's schedule from a PDF. Everything it says can be changed before it goes into the calendar.
struct ImportForm: View {
    var lists: CalendarPage
    var month: Month
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var schedule: Schedule?
    @State private var plan: ScheduleImport?
    @State private var problem: String?
    @State private var isChoosing = false
    @State private var undoing: PastImport?

    var body: some View {
        FormSheet(
            title: "Import PDF", action: (plan?.count).map { $0 > 0 ? "Add \($0)" : "Add" } ?? "Add",
            problem: { plan == nil ? "Choose the PDF of the schedule first." : plan?.problem },
            send: { if let plan { try await person.workspace.addSchedule(plan); person.tell("\(plan.count) tasks are planned.") } }
        ) {
            Section {
                if let plan { LabeledContent("File", value: plan.fileName).lineLimit(1) }
                if let problem { Text(problem).foregroundStyle(Look.late) }
                Button(plan == nil ? "Choose a PDF" : "Another PDF", systemImage: "doc") { isChoosing = true }
            } footer: {
                Text("A PDF with a date, a day and a column of clients for each of two people. Nothing is added until you confirm. The file stays on this phone.")
            }
            if let now = plan {
                let bind = Binding {
                    plan ?? now
                } set: {
                    plan = $0
                }
                Section {
                    Stepper(Clock.month(now.month.first.start), onIncrement: { plan?.move(to: now.month.adding(1)) }, onDecrement: { plan?.move(to: now.month.adding(-1)) })
                    let people = lists.employees.map { ChoiceRow<Int>.Option(id: $0.id, name: $0.name, picture: $0.avatarUrl) }
                    ChoiceRow(title: first, options: people, one: bind.firstPerson)
                    ChoiceRow(title: second, options: people, one: bind.secondPerson)
                    LabeledContent("\(now.rows.count) days, \(now.count) tasks") {
                        Text(now.unmatched == 0 ? "All clients found" : "\(now.unmatched) without a client").foregroundStyle(now.unmatched == 0 ? Look.done : Look.late)
                    }
                }
                ForEach(bind.rows) { $row in
                    Section {
                        if row.date != nil {
                            DayRow(
                                title: "Day",
                                day: Binding {
                                    row.date ?? now.month.first
                                } set: {
                                    (row.date, row.day) = ($0, $0.day)
                                })
                        } else {
                            Button("Day \(row.day) is not in this month. Set one.") { (row.date, row.day) = (now.month.last, now.month.last.day) }.foregroundStyle(Look.late)
                        }
                        column(first, $row.first)
                        column(second, $row.second)
                        Button("Remove this day", role: .destructive) { plan?.rows.removeAll { $0.id == row.id } }
                    }
                }
                Section { Button("Add a day", systemImage: "plus") { plan?.addDay() } }
            }
            if !lists.recentScheduleImports.isEmpty {
                Section("Before") {
                    ForEach(lists.recentScheduleImports) { one in
                        HStack {
                            VStack(alignment: .leading, spacing: 3) {
                                Words(one.fileName).lineLimit(1);
                                Text(
                                    "\(Month(String(one.month.prefix(7))).map { Clock.month($0.first.start) } ?? one.month), \(one.created) added\(one.skipped > 0 ? ", \(one.skipped) were there already" : "")"
                                ).font(.small).foregroundStyle(Look.quiet)
                            }
                            Spacer()
                            if one.isRemoved { Text("Taken back").font(.small).foregroundStyle(Look.faint) } else { Button("Undo") { undoing = one }.foregroundStyle(Look.cream) }
                        }
                    }
                }
            }
        }
        .fileImporter(isPresented: $isChoosing, allowedContentTypes: [.pdf]) { if case .success(let place) = $0 { read(place) } }
        .confirmationDialog(
            "Take this import back?",
            isPresented: Binding {
                undoing != nil
            } set: {
                if !$0 { undoing = nil }
            }, titleVisibility: .visible, presenting: undoing
        ) { one in
            Button("Take it back", role: .destructive) {
                Task { if await person.change("The import is taken back.", { try await person.workspace.removeSchedule(one.id) }) { dismiss() } }
            }
        } message: {
            Text("The \($0.created) tasks that came from \($0.fileName) leave the calendar.")
        }
    }
    private var first: String { schedule?.firstName.ifEmpty("First column") ?? "First column" }
    private var second: String { schedule?.secondName.ifEmpty("Second column") ?? "Second column" }

    /// What one person has on one day: each name with its client, and a way to add one.
    @ViewBuilder private func column(_ title: String, _ names: Binding<[String]>) -> some View {
        let clients = lists.clients.compactMap { one in one.id.map { ChoiceRow<Int>.Option(id: $0, name: one.name, picture: one.mainLogoUrl, isClient: true) } }
        Text(title).font(.note).foregroundStyle(Look.cream)
        ForEach(Array(names.wrappedValue.enumerated()), id: \.offset) { place, name in
            HStack {
                ChoiceRow(
                    title: name, options: clients,
                    one: Binding {
                        plan?.client(name)?.id
                    } set: {
                        plan?.chosen[Schedule.key(name)] = $0
                    })
                Button("Remove \(name)", systemImage: "xmark") { if names.wrappedValue.indices.contains(place) { names.wrappedValue.remove(at: place) } }.labelStyle(.iconOnly).foregroundStyle(Look.quiet).buttonStyle(.borderless)
            }
        }
        ChoiceRow(
            title: "Add a client", options: clients,
            one: Binding {
                Int?.none
            } set: { id in
                if let one = lists.clients.first(where: { $0.id == id && id != nil }) { names.wrappedValue.append(one.name) }
            })
    }

    private func read(_ place: URL) {
        let isOpen = place.startAccessingSecurityScopedResource()
        defer { if isOpen { place.stopAccessingSecurityScopedResource() } }
        problem = nil
        do {
            guard let data = try? Data(contentsOf: place), data.count <= 10 << 20 else { throw UnreadableSchedule("Choose a PDF file smaller than 10 MB.") }
            guard let document = PDFDocument(data: data) else { throw UnreadableSchedule("This file could not be read as a PDF.") }
            if document.isLocked { throw UnreadableSchedule("This PDF is locked. Save it without a password first.") }
            if document.pageCount > 10 { throw UnreadableSchedule("This PDF has \(document.pageCount) pages. A schedule can have up to 10.") }
            let found = try Schedule(reading: (0 ..< document.pageCount).compactMap(document.page).map(Self.words))
            schedule = found
            plan = ScheduleImport(found, fileName: place.lastPathComponent, month: month, lists: lists)
        } catch { problem = error.localizedDescription }
    }
    /// The words of a page with their places, counted from its top.
    private static func words(_ page: PDFPage) -> [PlacedWord] {
        guard let text = page.string as NSString? else { return [] }
        let top = page.bounds(for: .mediaBox).maxY
        var words: [PlacedWord] = [], letters = "", place = CGRect.null
        func close() {
            if !letters.isEmpty, !place.isNull { words.append(PlacedWord(letters, x: place.minX, y: top - place.midY, height: place.height, width: place.width)) }
            (letters, place) = ("", .null)
        }
        for index in 0 ..< text.length {
            let letter = text.substring(with: NSRange(location: index, length: 1))
            if letter.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { close(); continue }
            let box = page.characterBounds(at: index)
            // Without a space between them, two cells can still stand far apart.
            if !place.isNull, box.minX - place.maxX > place.height || abs(box.midY - place.midY) > place.height * 0.6 { close() }
            letters += letter
            place = place.union(box)
        }
        close()
        return words
    }
}
