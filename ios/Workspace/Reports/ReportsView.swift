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
                months(model)
                if showsTeam, model.clients.count > 1 { clientPicker(model) }
                if let page = model.page.value, !model.isStale || model.page.error == nil {
                    if let problem = model.page.error { OldNews(problem: problem) }
                    if let late = page.lateWork { LateRow(count: late) { navigator.open(.lateWork) } }
                    PaperButtons(page: page, model: model).disabled(model.isStale)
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
        .toolbar { ToolbarItem(placement: .topBarTrailing) { Button("Choose the days", systemImage: "calendar") { isChoosing = true } } }
        .sheet(isPresented: $isChoosing) { DaysSheet(range: model.range, choose: model.choose) }
        .task { await model.open() }
        .sensoryFeedback(.selection, trigger: model.range)
    }

    @ViewBuilder private func numbers(_ page: ReportPage, _ model: ReportsModel, _ showsTeam: Bool) -> some View {
        ToneTiles(
            kind: .design,
            tiles: [("Total designs", page.designs.planned, .design), ("Completed designs", page.designs.completed, .done), ("Pending designs", page.designs.pending, .pending)])
        ToneTiles(
            kind: .reel,
            tiles: [
                ("Total reels", page.reels.planned, .reel), ("Completed reels", page.reels.completed, .done), ("Edited, not posted", page.reels.edited, .edited),
                ("Pending reels", page.reels.pending, .pending)
            ])
        if page.reels.extra > 0 {
            HStack(spacing: 0) {
                CountUp(value: page.reels.extra)
                Text(" more \(page.reels.extra == 1 ? "reel" : "reels") than planned")
            }
            .font(.note).foregroundStyle(Look.quiet).padding(.horizontal, 4).accessibilityElement(children: .combine)
        }
        if showsTeam, !page.topClients.isEmpty, model.clientId == nil { Podium(top: page.topClients).cardArrives().padding(.top, 8) }
        if !page.recordings.isEmpty { RecordingsCard(rows: page.recordings) }
        if !page.people.isEmpty { PeopleCard(people: page.people) }
        if page.timeline.count > 1 {
            ChartPanel(title: "Daily timeline") {
                TimelineChart(points: page.timeline)
                Legend(parts: [Part(name: "Design tasks", color: Look.design), Part(name: "Reel tasks", color: Look.reelBar)]).padding(.top, 14)
            }
        }
        PhasesCard(phases: page.phases)
        if !page.byType.isEmpty { KindsCard(types: page.byType) }
        if !page.byClient.isEmpty, model.clientId == nil {
            let parts = page.byClient.map { Part(name: $0.name, count: $0.count, color: Color(server: $0.brand) ?? Color(hex: 0x737373)) }
            ChartPanel(title: "Calendar tasks by client") {
                Slices(kind: .pie, parts: parts)
                Legend(parts: parts, hasCounts: true).padding(.top, 14)
            }
        }
        if !page.people.isEmpty { RatioCard(people: page.people) }
        if !page.clientPackages.isEmpty { Packages(all: page.clientPackages, days: page.packageMonth) }
    }

    /// The month between its two arrows. A tap on it chooses the days.
    private func months(_ model: ReportsModel) -> some View {
        GlassEffectContainer(spacing: 8) {
            HStack(spacing: 8) {
                arrow("Month before", "chevron.left") { model.choose(model.range.step(-1)) }
                Button {
                    isChoosing = true
                } label: {
                    Text(model.range.words).font(.title).foregroundStyle(Look.cream).lineLimit(2).minimumScaleFactor(0.7).multilineTextAlignment(.center)
                        .contentTransition(.numericText()).animation(.snappy, value: model.range).padding(.horizontal, 14).frame(maxWidth: .infinity, minHeight: 46)
                        .contentShape(.capsule)
                }
                .buttonStyle(.plain).glassEffect(.regular.interactive(), in: .capsule).accessibilityHint("Chooses the days")
                arrow("Next month", "chevron.right") { model.choose(model.range.step(1)) }
            }
        }
    }

    private func arrow(_ name: String, _ icon: String, _ action: @escaping () -> Void) -> some View {
        Button(name, systemImage: icon, action: action).labelStyle(.iconOnly).font(.system(size: 16, weight: .semibold)).foregroundStyle(.white)
            .frame(width: 46, height: 46).contentShape(.circle).buttonStyle(.plain).glassEffect(.regular.interactive(), in: .circle)
    }

    private func clientPicker(_ model: ReportsModel) -> some View {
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
            .foregroundStyle(.white).padding(.horizontal, 16).frame(minHeight: 50).background(Look.raised, in: .capsule).overlay { Capsule().strokeBorder(Look.line) }
        }
    }
}

private struct LateRow: View {
    var count: Int
    var open: () -> Void

    var body: some View {
        Button(action: open) {
            Panel {
                HStack(spacing: 12) {
                    Image(systemName: "clock.badge.exclamationmark").font(.system(size: 21)).foregroundStyle(count > 0 ? Look.late : Look.done)
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Late work").font(.title)
                        HStack(spacing: 0) {
                            if count > 0 { CountUp(value: count) }
                            Text(count == 0 ? "Nothing is late" : count == 1 ? " task is not marked done" : " tasks are not marked done")
                        }
                        .font(.small).foregroundStyle(Look.quiet)
                    }
                    Spacer()
                    Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Look.faint)
                }
            }
            .foregroundStyle(.white)
        }
        .buttonStyle(.press)
    }
}

/// The numbers of designs or of reels, each on a colour of its own.
private struct ToneTiles: View {
    enum Tone {
        case design, reel, done, edited, pending
        var colors: (from: UInt32, to: UInt32, line: UInt32, number: UInt32) {
            switch self {
            case .design: (0x574400, 0x292000, 0xFACC15, 0xFFFFFF)
            case .reel: (0x5C1428, 0x2C0A15, 0xFB7185, 0xFFFFFF)
            case .done: (0x064D38, 0x03271E, 0x34D399, 0x9AF0CA)
            case .edited: (0x17407A, 0x10233F, 0x3B82F6, 0xA9CEFF)
            case .pending: (0x43206B, 0x211035, 0xA78BFA, 0xDEC7FF)
            }
        }
    }
    var kind: WorkKind
    var tiles: [(name: String, count: Int, tone: Tone)]
    @Environment(\.horizontalSizeClass) private var width

    var body: some View {
        let across = tiles.count == 4 && width != .regular ? 2 : tiles.count
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 8) {
                Image(systemName: kind == .design ? kind.icon : "video").foregroundStyle(kind == .design ? Look.design : Look.reelBar).accessibilityHidden(true)
                Text(kind == .design ? "Designs" : "Reels")
            }
            .font(.viola(18, .semibold, .title3)).accessibilityElement(children: .combine).accessibilityAddTraits(.isHeader)
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 8), count: across), spacing: 8) {
                ForEach(Array(tiles.enumerated()), id: \.element.name) { place, one in
                    tile(one.name, one.count, one.tone.colors, Double(place) * 0.06).cardArrives(after: Double(place) * 0.06)
                }
            }
        }
        .padding(.top, 10)
    }

    private func tile(_ name: String, _ count: Int, _ colors: (from: UInt32, to: UInt32, line: UInt32, number: UInt32), _ delay: Double) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(name).font(.small).foregroundStyle(Color(hex: 0xE4E4E7)).lineLimit(2, reservesSpace: tiles.count == 3)
            Spacer(minLength: 0)
            CountUp(value: count, delay: delay).font(.viola(26, .bold, .title1)).foregroundStyle(Color(hex: colors.number))
        }
        .padding(12).frame(maxWidth: .infinity, minHeight: 100, alignment: .leading)
        .background(LinearGradient(colors: [Color(hex: colors.from), Color(hex: colors.to)], startPoint: .topLeading, endPoint: .bottomTrailing), in: .rect(cornerRadius: 14))
        .overlay { RoundedRectangle(cornerRadius: 14).strokeBorder(Color(hex: colors.line).opacity(0.6)) }
        .accessibilityElement(children: .ignore).accessibilityLabel("\(name): \(count)")
    }
}

private struct ChartPanel<Content: View>: View {
    var title: String
    var words: String?
    @ViewBuilder var content: Content

    var body: some View {
        Panel {
            Text(title).font(.strong).accessibilityAddTraits(.isHeader)
            if let words { Text(words).font(.small).foregroundStyle(Look.quiet).padding(.top, 3) }
            content.padding(.top, 10)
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
                colors: [Look.reelBar, Look.edited, Look.done])
            Legend(parts: [Part(name: "Recorded", color: Look.reelBar), Part(name: "Edited", color: Look.edited), Part(name: "Posted", color: Look.done)]).padding(.top, 14)
        }
    }
}

private struct PeopleCard: View {
    var people: [ReportPage.Person]

    var body: some View {
        ChartPanel(title: "Design & video tasks by employee") {
            BarGroups(rows: people.map { .init(name: $0.name, counts: [$0.designs, $0.reels], words: words($0)) }, colors: [Look.design, Look.reelBar])
            Legend(parts: [Part(name: "Design tasks", color: Look.design), Part(name: "Reel tasks", color: Look.reelBar)]).padding(.top, 14)
            FlowRow(spacing: 12, line: 8) {
                ForEach(Array(people.enumerated()), id: \.offset) { _, one in
                    HStack(spacing: 5) {
                        Portrait(address: one.avatar, name: one.name, size: 22)
                        Words(one.name).font(.small).lineLimit(1)
                    }
                }
            }
            .padding(.top, 14).accessibilityHidden(true)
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
            Part(name: "Design tasks", count: phases.designs, color: Look.design), Part(name: "Both phases", count: phases.both, color: Look.both),
            Part(name: "Reel tasks", count: phases.reels, color: Look.reelBar)
        ]
        if parts.contains(where: { $0.count > 0 }) {
            ChartPanel(title: "Task distribution by phase") {
                Slices(kind: .ring, parts: parts)
                Legend(parts: parts, hasCounts: true).padding(.top, 14)
            }
        }
    }
}

private struct KindsCard: View {
    var types: [ReportPage.Amount]

    var body: some View {
        let parts = types.map { Part(name: $0.name, count: $0.count, color: color($0)) }
        ChartPanel(title: "Top work types") {
            Slices(kind: .polar, parts: parts)
            Legend(parts: parts, hasCounts: true).padding(.top, 14)
        }
    }

    private func color(_ type: ReportPage.Amount) -> Color {
        let name = type.name.lowercased()
        if name.contains("design") { return Look.design }
        if name.contains("reel") || name.contains("video") { return Look.reelBar }
        return Color(server: type.color) ?? Look.cream
    }
}

private struct RatioCard: View {
    var people: [ReportPage.Person]

    var body: some View {
        let done = people.map(\.done), open = people.map { max(0, $0.total - $0.done) }
        ChartPanel(title: "Completion vs pending ratio") {
            RadarChart(names: people.map(\.name), sets: [(done, Look.done, Look.done.opacity(0.2)), (open, Look.cream, Color(hex: 0xD4A017).opacity(0.2))])
            Legend(
                parts: [Part(name: "Completed", count: done.reduce(0, +), color: Look.done), Part(name: "Pending", count: open.reduce(0, +), color: Look.cream)], hasCounts: true
            ).padding(.top, 14)
        }
    }
}
