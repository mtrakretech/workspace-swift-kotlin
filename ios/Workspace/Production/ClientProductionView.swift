import SwiftUI
import WorkspaceCore

struct ClientProductionView: View {
    var id: Int
    var month: String?
    @Environment(SignedIn.self) private var person
    @State private var model: ClientProduction?
    @State private var isAsking = false
    @State private var goTo: Int?

    var body: some View {
        ScrollViewReader { reader in
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 12) {
                    if let model, let page = model.month {
                        if let problem = model.error { OldNews(problem: problem) }
                        MonthBar(page: page) { months in Task { await model.step(months) } }
                        if !page.waiting.isEmpty {
                            WaitingPlaces(places: page.waiting) { place in
                                Task {
                                    await model.open(place.month, page: place.page)
                                    goTo = place.position
                                }
                            }
                        }
                        if page.rows.isEmpty { Quiet(icon: "movieclapper", title: "No videos are planned", words: "A client's package, or an extra video, brings rows here.") }
                        ForEach(groups(page), id: \.month) { group in
                            Text(group.month.map { Clock.month($0.first.start) } ?? "Without a recording day").font(.title).foregroundStyle(Look.quiet).padding(.leading, 4)
                                .padding(.top, 8)
                            ForEach(group.rows) { row in
                                if let editor = model.editor(row) { RowCard(editor: editor, canFill: page.canFill).id("\(page.month)-\(row.position)") }
                            }
                        }
                        if page.pageCount > 1 { pages(page, model) }
                    } else if let problem = model?.error {
                        Quiet(icon: "wifi.slash", title: "This client could not be loaded", words: problem) { Task { await model?.refresh() } }
                    } else {
                        ProgressView().controlSize(.large).frame(maxWidth: .infinity, minHeight: 240)
                    }
                }
                .padding(.horizontal, 14).padding(.vertical, 8).frame(maxWidth: 760).frame(maxWidth: .infinity)
            }
            .scrollDismissesKeyboard(.interactively)
            .refreshable { await model?.refresh() }
            .onChange(of: goTo) {
                guard let place = goTo, let page = model?.month else { return }
                withAnimation(.smooth) { reader.scrollTo("\(page.month)-\(place)", anchor: .center) }
                goTo = nil
            }
        }
        .navigationTitle(model?.month?.client.name ?? "").navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if let page = model?.month {
                ToolbarItem(placement: .topBarTrailing) { Portrait(address: page.client.logoUrl, name: page.client.name, size: 34) }.sharedBackgroundVisibility(.hidden)
                if page.canFill { ToolbarItem(placement: .topBarTrailing) { Button("Add an extra video", systemImage: "plus") { isAsking = true } } }
            }
        }
        .alert("Add an extra video?", isPresented: $isAsking, presenting: model?.month) { _ in
            Button("Add extra video") { Task { goTo = await model?.addExtra() } }
            Button("Cancel", role: .cancel) {}
        } message: { page in
            Text(
                "It is counted beyond the \(page.client.monthlyReels) videos of the package, in \(Month(page.month).map { Clock.month($0.first.start) } ?? page.month). The package stays the same."
            )
        }
        .task {
            let opened = model ?? person.production.client(id, month: month)
            model = opened
            await opened.refresh()
        }
    }

    /// The rows stand under the month they were filmed in, the newest first. Those without a day come last.
    private func groups(_ page: ProductionMonth) -> [(month: Month?, rows: [ProductionRow])] {
        Dictionary(grouping: page.rows) { $0.day.map(Month.init(of:)) }.map { (month: $0.key, rows: $0.value) }
            .sorted { left, right in left.month.map { one in right.month.map { one.first > $0.first } ?? true } ?? false }
    }

    private func pages(_ page: ProductionMonth, _ model: ClientProduction) -> some View {
        HStack(spacing: 16) {
            Button("Rows before", systemImage: "chevron.left") { Task { await model.open(page.month, page: page.page - 1) } }.disabled(page.page <= 1)
            Text("Page \(page.page) of \(page.pageCount)").font(.strong)
            Button("Next rows", systemImage: "chevron.right") { Task { await model.open(page.month, page: page.page + 1) } }.disabled(page.page >= page.pageCount)
        }
        .labelStyle(.iconOnly).buttonStyle(.glass).buttonBorderShape(.circle).controlSize(.large).frame(maxWidth: .infinity).padding(.top, 8)
    }
}

private struct MonthBar: View {
    var page: ProductionMonth
    var step: (Int) -> Void

    var body: some View {
        let done = page.allXams.count { $0.month == page.month && !$0.archived && $0.has(.posted) }
        Panel(padding: 14) {
            HStack {
                Button("Month before", systemImage: "chevron.left") { step(-1) }
                Spacer()
                VStack(spacing: 2) {
                    Text(Month(page.month).map { Clock.month($0.first.start) } ?? page.month).font(.title)
                    Text("\(done) of \(page.rowCount) finished" + (page.extraCount > 0 ? ", \(page.extraCount) extra" : "")).font(.small).foregroundStyle(Look.quiet)
                }
                Spacer()
                Button("Next month", systemImage: "chevron.right") { step(1) }
            }
            .labelStyle(.iconOnly).buttonStyle(.glass).buttonBorderShape(.circle)
            ProgressView(value: page.rowCount == 0 ? 0 : min(1, Double(done) / Double(page.rowCount))).tint(Look.done).padding(.top, 14)
        }
        if !page.canFill { Text("You can look here. An administrator can let you fill the rows.").font(.small).foregroundStyle(Look.quiet).padding(.horizontal, 4) }
    }
}

/// Every video of this client that is not posted yet, from all months. A press goes to its row.
private struct WaitingPlaces: View {
    var places: [ProductionMonth.Place]
    var open: (ProductionMonth.Place) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            SectionTitle(text: "Not posted yet", count: places.count)
            ScrollView(.horizontal) {
                LazyHStack(spacing: 8) {
                    ForEach(places) { place in
                        Button {
                            open(place)
                        } label: {
                            Panel(padding: 12, radius: 20) {
                                Words(place.recordingName).font(.strong).lineLimit(1)
                                Text(place.day.map { Clock.shortDay($0.start) } ?? "No recording day").font(.small).foregroundStyle(Look.quiet)
                                Steps(video: place).padding(.top, 8)
                            }
                            .foregroundStyle(.white).frame(width: 170)
                        }
                        .buttonStyle(.press)
                    }
                }
            }
            .scrollIndicators(.hidden).scrollClipDisabled()
        }
    }
}

private struct RowCard: View {
    var editor: RowEditor
    var canFill: Bool
    @State private var isPicking = false
    @State private var isAsking = false
    @State private var needsName = false
    @FocusState private var isNaming: Bool

    private var row: ProductionRow { editor.row }
    private var draft: RowDraft { editor.draft }
    private var canEdit: Bool { canFill && row.canEdit && !row.archived }

    var body: some View {
        Panel {
            HStack(spacing: 8) {
                Text("\(row.extra ? "Extra video" : "Row") \(row.position < 10 ? "0" : "")\(row.position)").font(.title).monospacedDigit()
                if editor.failed {
                    Button(editor.state) { editor.save() }.font(.small).foregroundStyle(Look.late)
                } else {
                    Text(row.archived ? "Outside the plan" : editor.state).font(.small).foregroundStyle(Look.quiet)
                }
                Spacer()
                if canEdit, draft.has(.named) || draft.cancelled {
                    Button(draft.cancelled ? "Not cancelled" : "Cancel video") { if draft.cancelled { editor.change { $0.cancelled = false } } else { isAsking = true } }
                        .font(.small).foregroundStyle(draft.cancelled ? Look.cream : Look.quiet)
                }
            }
            if canEdit {
                TextField(
                    "What the video is about",
                    text: Binding {
                        draft.recordingName
                    } set: { typed in
                        needsName = false
                        editor.change { $0.recordingName = String(typed.prefix(255)) }
                    }
                )
                .font(.text).focused($isNaming).submitLabel(.done).padding(.horizontal, 14).frame(minHeight: 48)
                .background(Look.inset, in: .rect(cornerRadius: 16))
                .overlay { RoundedRectangle(cornerRadius: 16).strokeBorder(needsName ? Look.late : isNaming ? Look.cream : Look.line) }
                .padding(.top, 10)
                if needsName { Text("Give the video a name first.").font(.small).foregroundStyle(Look.late).padding(.top, 6) }
            } else {
                Paragraph(draft.has(.named) ? draft.recordingName : "No name yet").font(.text).foregroundStyle(draft.has(.named) ? .white : Look.faint).padding(.top, 8)
            }
            HStack(alignment: .top, spacing: 0) {
                step("movieclapper", "XAM", .named) { isNaming = true }
                step("calendar", draft.day.map { Clock.shortDay($0.start) } ?? "Registered", .registered) { named { isPicking = true } }
                step("scissors", "Edited", .edited) { named { editor.change { $0.toggle(.edited) } } }
                step(draft.cancelled ? "xmark" : "checkmark", draft.cancelled ? "Cancelled" : "Posted", .posted) { named { editor.change { $0.toggle(.posted) } } }
            }
            .padding(.top, 14)
            let people = row.people
            if !people.isEmpty {
                VStack(alignment: .leading, spacing: 8) {
                    ForEach(Array(people.enumerated()), id: \.offset) { _, one in
                        HStack(spacing: 8) {
                            Portrait(address: one.avatar, name: one.name, size: 24)
                            Words("\(one.name): \(one.steps.joined(separator: ", ").lowercased())").font(.small).foregroundStyle(Look.quiet).lineLimit(1)
                        }
                    }
                }
                .padding(.top, 14)
            }
            if let saved = ErbilTime.moment(row.savedAt) {
                Text("Last saved by \(row.editorName ?? "somebody who left"), \(Clock.shortDay(saved)) \(Clock.time(saved))").font(.small).foregroundStyle(Look.faint).padding(
                    .top, 12)
            }
        }
        .overlay { RoundedRectangle(cornerRadius: 22).strokeBorder(draft.cancelled ? Look.reel.opacity(0.5) : draft.posted ? Look.done.opacity(0.5) : .clear) }
        .animation(.smooth(duration: 0.25), value: draft)
        .sensoryFeedback(.success, trigger: draft.posted) { _, posted in posted }
        .sheet(isPresented: $isPicking) { DaySheet(day: draft.day) { day in editor.change { $0.day = day } } }
        .confirmationDialog("Cancel this video?", isPresented: $isAsking, titleVisibility: .visible) {
            Button("Cancel the video", role: .destructive) { editor.change { $0.cancelled = true } }
            Button("Keep it", role: .cancel) {}
        } message: {
            Text(draft.recordingName)
        }
    }

    /// Every step after the first needs the video to have a name, as the server does.
    private func named(_ then: () -> Void) {
        needsName = !draft.has(.named)
        if needsName { isNaming = true } else { then() }
    }

    private func step(_ icon: String, _ title: String, _ step: VideoStep, _ action: @escaping () -> Void) -> some View {
        let on = draft.has(step)
        return Button(action: action) {
            VStack(spacing: 6) {
                Image(systemName: icon).font(.system(size: 17, weight: .semibold)).foregroundStyle(on ? Look.night : Look.quiet).contentTransition(.symbolEffect(.replace))
                    .frame(width: 44, height: 44)
                    .background(!on ? Look.inset : step == .posted && draft.cancelled ? Look.reel : Look.done, in: .circle)
                    .overlay { if !on { Circle().strokeBorder(Look.line) } }
                Text(title).font(.small).foregroundStyle(on ? .white : Look.quiet).lineLimit(1).minimumScaleFactor(0.8)
            }
            .frame(maxWidth: .infinity).contentShape(.rect)
        }
        .buttonStyle(.press).disabled(!canEdit).accessibilityValue(on ? "Done" : "Not done")
    }

    private struct DaySheet: View {
        @State private var day: Day
        private var hadDay: Bool
        private var choose: (Day?) -> Void
        @Environment(\.dismiss) private var dismiss

        init(day: Day?, choose: @escaping (Day?) -> Void) {
            (self.day, hadDay, self.choose) = (day ?? Day(at: .now), day != nil, choose)
        }

        var body: some View {
            NavigationStack {
                DatePicker(
                    "Recording day",
                    selection: Binding {
                        day.start
                    } set: {
                        day = Day(at: $0)
                    }, displayedComponents: .date
                )
                .datePickerStyle(.graphical).tint(Look.cream).environment(\.timeZone, ErbilTime.zone).environment(\.calendar, ErbilTime.calendar).padding(.horizontal)
                .navigationTitle("Recording day").navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button(hadDay ? "Remove the day" : "Cancel", systemImage: hadDay ? "trash" : "xmark", role: .cancel) {
                            if hadDay { choose(nil) }; dismiss()
                        }
                    }
                    ToolbarItem(placement: .confirmationAction) {
                        Button("Choose", systemImage: "checkmark", role: .confirm) {
                            choose(day); dismiss()
                        }
                    }
                }
            }
            .presentationDetents([.medium, .large])
        }
    }
}
