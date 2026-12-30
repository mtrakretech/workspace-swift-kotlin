import SwiftUI
import WorkspaceCore

struct ReportsView: View {
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    @State private var isChoosing = false
    @State private var high: CGFloat = 0
    #if DEBUG
    @State private var place = ScrollPosition()
    #endif

    var body: some View {
        let model = person.reports!
        let showsTeam = !person.access.isClient
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 12) {
                Filters(model: model, hasClients: showsTeam && model.clients.count > 1) { isChoosing = true }
                if let page = model.page.value, !model.isStale || model.page.error == nil {
                    if let problem = model.page.error { OldNews(problem: problem) }
                    numbers(page, model, showsTeam).opacity(model.isStale ? 0.6 : 1).animation(.smooth, value: model.isStale)
                } else if let problem = model.page.error {
                    Quiet(icon: "wifi.slash", title: "The report could not be loaded", words: problem, retry: { Task { await model.open() } })
                } else {
                    ProgressView().controlSize(.large).frame(maxWidth: .infinity, minHeight: 260)
                }
            }
            .padding(.horizontal, 16).padding(.vertical, 8).frame(maxWidth: 760).frame(maxWidth: .infinity)
        }
        .environment(\.arrivalHeight, high)
        .background {
            Color.clear.onGeometryChange(for: CGFloat.self) {
                $0.frame(in: .global).maxY
            } action: {
                high = $0
            }.ignoresSafeArea()
        }
        .refreshable { await model.open() }
        #if DEBUG
        .scrollPosition($place)
        .task(id: Demo.cards.reports) { await Demo.walk(model) { y in withAnimation(.smooth(duration: 0.8)) { place.scrollTo(y: y) } } }
        #endif
        .navigationTitle("Reports")
        .toolbar {
            if let page = model.page.value { ToolbarItem(placement: .topBarTrailing) { PaperMenu(page: page, model: model).disabled(model.isStale) } }
        }
        .appSheet(isPresented: $isChoosing) { DaysSheet(range: model.range, choose: model.choose) }
        .task { await model.open() }
        .sensoryFeedback(.selection, trigger: model.range)
    }

    @ViewBuilder private func numbers(_ page: ReportPage, _ model: ReportsModel, _ showsTeam: Bool) -> some View {
        WorkCard(
            title: "Designs", icon: WorkKind.design.icon, color: Look.designBar, planned: page.designs.planned, completed: page.designs.completed, pending: page.designs.pending)
        WorkCard(
            title: "Reels", icon: "video", color: Look.reelBar, planned: page.reels.planned, completed: page.reels.completed, edited: page.reels.edited,
            pending: page.reels.pending, extra: page.reels.extra)
        if let late = page.lateWork { LateRow(count: late) { navigator.open(.lateWork) } }
        if page.timeline.count > 1 {
            heading("Day by day")
            ChartPanel(title: "Timeline") {
                TimelineChart(points: page.timeline)
                Legend(parts: [Part(name: "Design tasks", color: Look.designBar), Part(name: "Reel tasks", color: Look.reelBar)]).padding(.top, 14)
            }
        }
        if !page.people.isEmpty {
            heading("Team")
            TeamCard(people: page.people)
        }
        if !page.recordings.isEmpty || !page.byType.isEmpty || page.phases.designs + page.phases.reels + page.phases.both > 0 { heading("Work") }
        if !page.recordings.isEmpty { RecordingsCard(rows: page.recordings) }
        PhasesCard(phases: page.phases)
        if !page.byType.isEmpty { KindsCard(types: page.byType) }
        let hasTop = showsTeam && !page.topClients.isEmpty && model.clientId == nil, hasShares = !page.byClient.isEmpty && model.clientId == nil
        if hasTop || hasShares || !page.clientPackages.isEmpty { heading("Clients") }
        if hasTop { Podium(top: page.topClients).cardArrives() }
        if !page.clientPackages.isEmpty { Packages(all: page.clientPackages, days: page.packageMonth) }
        if hasShares {
            ChartPanel(title: "Calendar tasks by client") {
                ShareRows(parts: page.byClient.map { Part(name: $0.name, count: $0.count, color: Color(server: $0.brand) ?? Look.quiet) }).padding(.top, 4)
            }
        }
    }

    private func heading(_ name: String) -> some View {
        Text(name).font(.viola(20, .semibold, .title3)).padding(.horizontal, 4).padding(.top, 16).accessibilityAddTraits(.isHeader)
    }
}

/// The days and the client of the whole page, on one card.
private struct Filters: View {
    var model: ReportsModel
    var hasClients: Bool
    var chooseDays: () -> Void

    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 0) {
                step("Month before", "chevron.left", -1)
                Button(action: chooseDays) {
                    HStack(spacing: 6) {
                        Text(model.range.words).font(.title).foregroundStyle(.white).lineLimit(2).minimumScaleFactor(0.7).multilineTextAlignment(.center)
                            .contentTransition(.numericText())
                        Image(systemName: "chevron.down").font(.system(size: 10, weight: .bold)).foregroundStyle(Look.cream)
                    }
                    .frame(maxWidth: .infinity, minHeight: 54).contentShape(.rect)
                }
                .buttonStyle(.plain).accessibilityHint("Chooses the days")
                step("Next month", "chevron.right", 1)
            }
            .padding(.horizontal, 4)
            if hasClients {
                Rectangle().fill(.white.opacity(0.08)).frame(height: 1).padding(.horizontal, 18)
                clients
            }
        }
        .glassEffect(.regular, in: .rect(cornerRadius: 27)).animation(.snappy, value: model.range)
    }

    private func step(_ name: String, _ icon: String, _ months: Int) -> some View {
        Button(name, systemImage: icon) { model.choose(model.range.step(months)) }.labelStyle(.iconOnly).font(.system(size: 16, weight: .semibold))
            .foregroundStyle(Look.cream).frame(width: 50, height: 50).contentShape(.circle).buttonStyle(.press)
    }

    private var clients: some View {
        Menu {
            Picker(
                "Client",
                selection: Binding {
                    model.clientId
                } set: {
                    model.choose(client: $0)
                }
            ) {
                Text("All clients").tag(Int?.none)
                ForEach(model.clients) { Text($0.name).tag(Int?.some($0.id)) }
            }
        } label: {
            HStack(spacing: 10) {
                let chosen = model.clients.first { $0.id == model.clientId }
                if let chosen { Logo(address: chosen.logoUrl, name: chosen.name, size: 28) } else { Image(systemName: "person.2").foregroundStyle(Look.cream) }
                Words(chosen?.name ?? "All clients").font(.strong)
                Spacer()
                Image(systemName: "chevron.up.chevron.down").font(.system(size: 13)).foregroundStyle(Look.quiet)
            }
            .foregroundStyle(.white).padding(.horizontal, 20).frame(minHeight: 50).contentShape(.rect)
        }
    }
}

private struct LateRow: View {
    var count: Int
    var open: () -> Void

    var body: some View {
        let color = count > 0 ? Look.reelBar : Look.doneBar
        Button(action: open) {
            Panel(padding: 14, fill: AnyShapeStyle(color.opacity(0.11)), line: color.opacity(0.3)) {
                HStack(spacing: 12) {
                    Image(systemName: count > 0 ? "clock.badge.exclamationmark" : "checkmark.circle").font(.system(size: 21)).foregroundStyle(color)
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Late work").font(.strong)
                        HStack(spacing: 0) {
                            if count > 0 { CountUp(value: count) }
                            Text(count == 0 ? "Nothing is late" : count == 1 ? " task is not marked done" : " tasks are not marked done")
                        }
                        .font(.small).foregroundStyle(Color(hex: 0xC9C9CE))
                    }
                    Spacer()
                    Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(color)
                }
            }
            .foregroundStyle(.white)
        }
        .buttonStyle(.press)
    }
}

/// Designs or reels at one look: how far they are, and what is done and what is open.
private struct WorkCard: View {
    var title: String
    var icon: String
    var color: Color
    var planned: Int
    var completed: Int
    /// A part of what is pending: edited, and not posted yet.
    var edited: Int?
    var pending: Int
    var extra = 0

    var body: some View {
        Panel {
            HStack(spacing: 16) {
                VStack(alignment: .leading, spacing: 6) {
                    HStack(spacing: 8) {
                        Image(systemName: icon).foregroundStyle(color).accessibilityHidden(true)
                        Text(title).accessibilityAddTraits(.isHeader)
                    }
                    .font(.title)
                    HStack(alignment: .firstTextBaseline, spacing: 7) {
                        CountUp(value: planned).font(.viola(38, .bold, .largeTitle))
                        Text("planned").font(.note).foregroundStyle(Look.quiet)
                    }
                    if extra > 0 {
                        Text("\(extra) more \(extra == 1 ? "reel" : "reels") than planned").font(.small).foregroundStyle(color)
                    }
                }
                Spacer(minLength: 0)
                DoneRing(done: completed, whole: planned, color: color, size: 86)
            }
            PartBar(parts: [Part(name: "Completed", count: completed, color: Look.doneBar), Part(name: "Edited", count: min(edited ?? 0, pending), color: Look.edited)], whole: planned)
                .padding(.top, 16)
            HStack(alignment: .top, spacing: 8) {
                figure("Completed", completed, Look.doneBar)
                if let edited { figure("Edited, not posted", edited, Look.edited) }
                figure("Pending", pending, Color(hex: 0x77777F))
            }
            .padding(.top, 14)
        }
        .cardArrives()
    }

    private func figure(_ name: String, _ count: Int, _ color: Color) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            CountUp(value: count).font(.viola(20, .semibold, .title3))
            HStack(alignment: .firstTextBaseline, spacing: 5) {
                Circle().fill(color).frame(width: 7, height: 7)
                Text(name).font(.small).foregroundStyle(Look.quiet).lineLimit(2)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading).accessibilityElement(children: .ignore).accessibilityLabel("\(name): \(count)")
    }
}

private struct ChartPanel<Content: View>: View {
    var title: String
    var words: String?
    @ViewBuilder var content: Content

    var body: some View {
        Panel {
            Text(title).font(.title).accessibilityAddTraits(.isHeader)
            if let words { Text(words).font(.small).foregroundStyle(Look.quiet).padding(.top, 3) }
            content.padding(.top, 12)
        }
        .cardArrives()
    }
}

private struct RecordingsCard: View {
    var rows: [ReportPage.Recordings]

    var body: some View {
        ChartPanel(title: "XAM", words: "Saved, named recordings within the selected dates") {
            BarGroups(
                rows: rows.map {
                    .init(name: $0.name, counts: [$0.filmed, $0.edited, $0.posted], words: "\($0.name): \($0.filmed) recorded, \($0.edited) edited, \($0.posted) posted")
                },
                colors: [Look.reelBar, Look.edited, Look.doneBar])
            Legend(parts: [Part(name: "Recorded", color: Look.reelBar), Part(name: "Edited", color: Look.edited), Part(name: "Posted", color: Look.doneBar)]).padding(.top, 14)
        }
    }
}

/// Everybody on a line: their designs and reels, and how much of all their work is done.
private struct TeamCard: View {
    var people: [ReportPage.Person]

    var body: some View {
        let done = people.reduce(0) { $0 + $1.done }, open = people.reduce(0) { $0 + max(0, $1.total - $1.done) }
        ChartPanel(title: "Work by employee", words: "\(done) completed, \(open) pending") {
            VStack(spacing: 18) {
                ForEach(Array(people.enumerated()), id: \.offset) { _, one in
                    HStack(spacing: 12) {
                        Portrait(address: one.avatar, name: one.name, size: 40)
                        VStack(alignment: .leading, spacing: 7) {
                            HStack(spacing: 8) {
                                Words(one.name).font(.strong).lineLimit(1)
                                Spacer(minLength: 0)
                                Text("\(one.done) of \(one.total) done").font(.small).foregroundStyle(Look.quiet).monospacedDigit()
                            }
                            PartBar(parts: [Part(name: "Done", count: one.done, color: Look.doneBar)], whole: one.total, height: 7)
                            FlowRow(spacing: 14, line: 4) {
                                count(one.designs, one.designs == 1 ? "design" : "designs", Look.designBar)
                                count(one.reels, one.reels == 1 ? "reel" : "reels", Look.reelBar)
                                if one.other > 0 { count(one.other, "other", Look.quiet) }
                            }
                        }
                    }
                    .accessibilityElement(children: .ignore).accessibilityLabel(words(one))
                }
            }
            .padding(.top, 4)
        }
    }

    private func count(_ count: Int, _ name: String, _ color: Color) -> some View {
        HStack(spacing: 5) {
            Circle().fill(color).frame(width: 7, height: 7)
            Text("\(count) \(name)").font(.small).foregroundStyle(Color(hex: 0xD0D0D4))
        }
    }

    private func words(_ one: ReportPage.Person) -> String {
        "\(one.name): \(one.designs) designs, \(one.reels) reels" + (one.other > 0 ? ", \(one.other) other" : "") + ", \(one.done) of \(one.total) done"
    }
}

private struct PhasesCard: View {
    var phases: (designs: Int, reels: Int, both: Int)

    var body: some View {
        let parts = [
            Part(name: "Design tasks", count: phases.designs, color: Look.designBar), Part(name: "Both phases", count: phases.both, color: Look.both),
            Part(name: "Reel tasks", count: phases.reels, color: Look.reelBar)
        ]
        if parts.contains(where: { $0.count > 0 }) {
            ChartPanel(title: "Task distribution by phase") {
                PartBar(parts: parts, whole: 0, height: 16).padding(.top, 4)
                Legend(parts: parts, hasCounts: true).padding(.top, 14)
            }
        }
    }
}

private struct KindsCard: View {
    var types: [ReportPage.Amount]

    var body: some View {
        ChartPanel(title: "Top work types") { ShareRows(parts: types.map { Part(name: $0.name, count: $0.count, color: color($0)) }).padding(.top, 4) }
    }

    private func color(_ type: ReportPage.Amount) -> Color {
        let name = type.name.lowercased()
        if name.contains("design") { return Look.designBar }
        if name.contains("reel") || name.contains("video") { return Look.reelBar }
        return Color(server: type.color) ?? Look.cream
    }
}
