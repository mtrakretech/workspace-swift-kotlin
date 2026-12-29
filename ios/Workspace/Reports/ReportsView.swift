import SwiftUI
import WorkspaceCore

struct ReportsView: View {
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    @State private var isChoosing = false

    var body: some View {
        let model = person.reports!
        let showsTeam = !person.access.isClient
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 12) {
                Text(model.range.words).font(.title).foregroundStyle(Look.cream).padding(.horizontal, 4)
                if showsTeam, model.clients.count > 1 { clientPicker(model) }
                if let page = model.page.value {
                    if let problem = model.page.error { OldNews(problem: problem) }
                    if let late = page.lateWork { LateRow(count: late) { navigator.open(.lateWork) } }
                    PaperButtons(page: page, model: model)
                    ToneTiles(
                        kind: .design,
                        tiles: [
                            ("Total designs", page.designs.planned, .design), ("Completed designs", page.designs.completed, .done),
                            ("Pending designs", page.designs.pending, .pending)
                        ])
                    ToneTiles(
                        kind: .reel,
                        tiles: [
                            ("Total reels", page.reels.planned, .reel), ("Completed reels", page.reels.completed, .done), ("Edited, not posted", page.reels.edited, .edited),
                            ("Pending reels", page.reels.pending, .pending)
                        ])
                    if page.reels.extra > 0 {
                        Text("\(page.reels.extra) more \(page.reels.extra == 1 ? "reel" : "reels") than planned").font(.note).foregroundStyle(Look.quiet).padding(.horizontal, 4)
                    }
                    if showsTeam, !page.topClients.isEmpty, model.clientId == nil { Podium(top: page.topClients) }
                    if page.timeline.count > 1 {
                        ChartPanel(title: "Day by day") {
                            TimelineChart(points: page.timeline)
                            Legend(parts: [Part(name: "Designs", color: Look.design), Part(name: "Reels", color: Look.reel)]).padding(.top, 12)
                        }
                    }
                    if !page.people.isEmpty { PeopleCard(people: page.people) }
                    if !page.recordings.isEmpty { RecordingsCard(rows: page.recordings) }
                    if !page.byType.isEmpty { KindsCard(page: page) }
                    if !page.byClient.isEmpty, model.clientId == nil {
                        ChartPanel(title: "Calendar tasks by client") {
                            Longest(all: page.byClient) { one in
                                NamedBar(name: one.name, end: "\(one.count)", parts: [Part(name: "tasks", count: one.count, color: Look.cream)], total: page.byClient[0].count)
                            }
                        }
                    }
                    if !page.clientPackages.isEmpty {
                        VStack(alignment: .leading, spacing: 2) {
                            SectionTitle(text: "Packages", count: page.clientPackages.count)
                            Text("Planned work and filmed reels, against each package").font(.small).foregroundStyle(Look.quiet).padding(.leading, 4)
                        }
                        .padding(.top, 8)
                        LazyVGrid(columns: [GridItem(.adaptive(minimum: 320), spacing: 12)], spacing: 12) { ForEach(page.clientPackages) { PackageCard(one: $0) } }
                    }
                } else if let problem = model.page.error {
                    Quiet(icon: "wifi.slash", title: "The report could not be loaded", words: problem, retry: model.page.refreshSoon)
                } else {
                    ProgressView().controlSize(.large).frame(maxWidth: .infinity, minHeight: 260)
                }
            }
            .padding(.horizontal, 16).padding(.vertical, 8).frame(maxWidth: 760).frame(maxWidth: .infinity)
        }
        .refreshable { await model.open() }
        .navigationTitle("Reports")
        .toolbar {
            ToolbarItemGroup(placement: .topBarTrailing) {
                Button("Month before", systemImage: "chevron.left") { model.choose(model.range.step(-1)) }
                Button("Next month", systemImage: "chevron.right") { model.choose(model.range.step(1)) }
            }
            ToolbarSpacer(.fixed, placement: .topBarTrailing)
            ToolbarItem(placement: .topBarTrailing) { Button("Choose the days", systemImage: "calendar") { isChoosing = true } }
        }
        .sheet(isPresented: $isChoosing) { DaysSheet(range: model.range, choose: model.choose) }
        .task { await model.open() }
        .sensoryFeedback(.selection, trigger: model.range)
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
                        Text(count == 0 ? "Nothing is late" : count == 1 ? "1 task is not marked done" : "\(count) tasks are not marked done").font(.small).foregroundStyle(
                            Look.quiet)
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
            Label(kind == .design ? "Designs" : "Reels", systemImage: kind.icon).labelStyle(TightLabel()).font(.viola(20, .semibold, .title3)).foregroundStyle(.white, kind.color)
                .accessibilityAddTraits(.isHeader)
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 10), count: across), spacing: 10) {
                ForEach(tiles, id: \.name) { one in tile(one.name, one.count, one.tone.colors) }
            }
        }
        .padding(.top, 10)
    }

    private func tile(_ name: String, _ count: Int, _ colors: (from: UInt32, to: UInt32, line: UInt32, number: UInt32)) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(name).font(.small).foregroundStyle(Color(hex: 0xE4E4E7)).lineLimit(2, reservesSpace: tiles.count == 3)
            Spacer(minLength: 0)
            Text("\(count)").font(.viola(28, .bold, .title1)).foregroundStyle(Color(hex: colors.number)).contentTransition(.numericText())
        }
        .padding(12).frame(maxWidth: .infinity, minHeight: 100, alignment: .leading)
        .background(LinearGradient(colors: [Color(hex: colors.from), Color(hex: colors.to)], startPoint: .topLeading, endPoint: .bottomTrailing), in: .rect(cornerRadius: 14))
        .overlay { RoundedRectangle(cornerRadius: 14).strokeBorder(Color(hex: colors.line).opacity(0.6)) }
        .accessibilityElement(children: .ignore).accessibilityLabel("\(name): \(count)")
    }
}

struct ChartPanel<Content: View>: View {
    var title: String
    var words: String?
    @ViewBuilder var content: Content

    var body: some View {
        Panel {
            Text(title).font(.title).accessibilityAddTraits(.isHeader)
            if let words { Text(words).font(.small).foregroundStyle(Look.quiet).padding(.top, 2) }
            content.padding(.top, 14)
        }
    }
}

/// The first eight, and the others on request.
private struct Longest<Item, Row: View>: View {
    var all: [Item]
    @ViewBuilder var row: (Item) -> Row
    @State private var isOpen = false

    var body: some View {
        VStack(spacing: 14) {
            ForEach(Array((isOpen ? all : Array(all.prefix(8))).enumerated()), id: \.offset) { row($0.element) }
            if all.count > 8 { Button(isOpen ? "Show fewer" : "Show all \(all.count)") { withAnimation(.smooth) { isOpen.toggle() } }.font(.strong).tint(Look.cream) }
        }
    }
}

private struct NamedBar: View {
    var name: String
    var end: String
    var parts: [Part]
    var total: Int
    var face: (address: String?, name: String)?

    var body: some View {
        HStack(spacing: 12) {
            if let face { Portrait(address: face.address, name: face.name, size: 34) }
            VStack(spacing: 7) {
                HStack(spacing: 10) {
                    Words(name).font(.note).lineLimit(1)
                    Spacer(minLength: 0)
                    Text(end).font(.small).foregroundStyle(Look.quiet)
                }
                SplitBar(parts: parts, total: total, height: 8)
            }
        }
    }
}

private struct PeopleCard: View {
    var people: [ReportPage.Person]

    var body: some View {
        ChartPanel(title: "Work by person") {
            Longest(all: people) { one in
                NamedBar(
                    name: one.name, end: "\(one.done) of \(one.total) done",
                    parts: [
                        Part(name: "Designs", count: one.designs, color: Look.design), Part(name: "Reels", count: one.reels, color: Look.reel),
                        Part(name: "Other", count: one.other, color: Look.faint)
                    ], total: people[0].total, face: (one.avatar, one.name))
            }
            Legend(
                parts: [Part(name: "Designs", color: Look.design), Part(name: "Reels", color: Look.reel)]
                    + (people.contains { $0.other > 0 } ? [Part(name: "Other", color: Look.faint)] : [])
            ).padding(.top, 16)
        }
    }
}

private struct RecordingsCard: View {
    var rows: [ReportPage.Recordings]

    var body: some View {
        ChartPanel(title: "XAM", words: "Named recordings inside these days") {
            Longest(all: rows) { one in
                let edited = max(0, one.edited - one.posted)
                NamedBar(
                    name: one.name, end: "\(one.filmed) XAM",
                    parts: [
                        Part(name: "Posted", count: one.posted, color: Look.done), Part(name: "Edited", count: edited, color: Look.edited),
                        Part(name: "XAM", count: max(0, one.filmed - one.posted - edited), color: Look.reel)
                    ], total: rows[0].filmed)
            }
            Legend(parts: [Part(name: "Posted", color: Look.done), Part(name: "Edited, not posted", color: Look.edited), Part(name: "Only filmed", color: Look.reel)]).padding(
                .top, 16)
        }
    }
}

private struct KindsCard: View {
    var page: ReportPage

    var body: some View {
        let types = page.byType, phases = page.phases
        ChartPanel(title: "Kinds of work") {
            Longest(all: types) { one in NamedBar(name: one.name, end: "\(one.count)", parts: [Part(name: one.name, count: one.count, color: color(one))], total: types[0].count) }
            if phases.designs + phases.reels + phases.both > 0 {
                let parts = [
                    Part(name: "Posting", count: phases.designs, color: Look.design), Part(name: "Production", count: phases.reels, color: Look.reel),
                    Part(name: "Preparing and posting", count: phases.both, color: Look.both)
                ]
                Divider().overlay(.white.opacity(0.08)).padding(.vertical, 16)
                SplitBar(parts: parts, total: phases.designs + phases.reels + phases.both)
                Legend(parts: parts.filter { $0.count > 0 }, hasCounts: true).padding(.top, 12)
            }
        }
    }

    private func color(_ type: ReportPage.Amount) -> Color {
        let name = type.name.lowercased()
        if name.contains("design") { return Look.design }
        if name.contains("reel") || name.contains("video") { return Look.reel }
        return Color(server: type.color) ?? Look.cream
    }
}

/// The five clients with the most planned work. The first three stand on steps.
private struct Podium: View {
    var top: [ReportPage.TopClient]

    var body: some View {
        ChartPanel(title: "Top clients", words: "By planned designs, reels and stories") {
            HStack(alignment: .bottom, spacing: 8) {
                ForEach([(1, 74.0), (0, 104.0), (2, 54.0)].filter { $0.0 < top.count }, id: \.0) { place, height in step(top[place], place + 1, height) }
            }
            if top.count > 3 {
                VStack(spacing: 10) {
                    ForEach(Array(top.enumerated().dropFirst(3)), id: \.element.id) { place, one in
                        HStack(spacing: 12) {
                            Text("\(place + 1)").font(.strong).foregroundStyle(Look.quiet).frame(width: 16)
                            Logo(address: one.logo, name: one.name, size: 34)
                            Words(one.name).font(.note).lineLimit(1)
                            Spacer(minLength: 0)
                            Text("\(one.designs) · \(one.reels) · \(one.stories)").font(.small).foregroundStyle(Look.quiet)
                        }
                        .accessibilityElement(children: .ignore).accessibilityLabel("Place \(place + 1), \(one.name), \(words(one))")
                    }
                }
                .padding(.top, 14)
            }
        }
    }

    private func words(_ one: ReportPage.TopClient) -> String { "\(one.designs) designs, \(one.reels) reels, \(one.stories) stories" }

    private func step(_ one: ReportPage.TopClient, _ place: Int, _ height: CGFloat) -> some View {
        let color = [Look.cream, Color(hex: 0xC9CDD2), Color(hex: 0xCB9A6B)][place - 1]
        return VStack(spacing: 0) {
            Logo(address: one.logo, name: one.name, size: place == 1 ? 62 : 50)
            Words(one.name).font(.strong).lineLimit(1).padding(.top, 6).padding(.bottom, 8)
            VStack(spacing: 2) {
                Text("\(place)").font(.heading).foregroundStyle(color)
                Text("\(one.designs) · \(one.reels) · \(one.stories)").font(.small).foregroundStyle(Look.quiet)
                Spacer(minLength: 0)
            }
            .padding(.top, 8).frame(maxWidth: .infinity).frame(height: height)
            .background(
                LinearGradient(colors: [color.opacity(0.32), color.opacity(0.06)], startPoint: .top, endPoint: .bottom),
                in: .rect(topLeadingRadius: 16, bottomLeadingRadius: 8, bottomTrailingRadius: 8, topTrailingRadius: 16))
        }
        .accessibilityElement(children: .ignore).accessibilityLabel("Place \(place), \(one.name), \(words(one))")
    }
}

private struct PackageCard: View {
    var one: ReportPage.Package

    var body: some View {
        Panel(padding: 14) {
            HStack(spacing: 14) {
                Logo(address: one.logo, name: one.name, size: 50)
                VStack(alignment: .leading, spacing: 3) {
                    HStack {
                        Words(one.name).font(.strong).lineLimit(1)
                        Spacer(minLength: 0)
                        if one.isCovered {
                            Image(systemName: "checkmark.seal.fill").foregroundStyle(Look.done).accessibilityLabel("The package is covered")
                        } else if one.hasPackage {
                            Text("\(one.progress)%").font(.strong)
                        }
                    }
                    if one.hasPackage {
                        Capsule().fill(.white.opacity(0.08)).frame(height: 5)
                            .overlay(alignment: .leading) {
                                GeometryReader { space in
                                    Capsule().fill(one.isCovered ? Look.done : Look.cream).frame(width: space.size.width * min(1, max(0, Double(one.progress) / 100)))
                                }
                            }
                            .padding(.vertical, 5).accessibilityHidden(true)
                        HStack(spacing: 14) {
                            ForEach([("Designs", one.designs), ("Reels", one.reels), ("Stories", one.stories)].filter { $0.1.quota > 0 || $0.1.scheduled > 0 }, id: \.0) {
                                name, count in
                                Text("\(name) \(count.scheduled)/\(count.quota)").font(.small).foregroundStyle(count.scheduled >= count.quota ? Look.done : Look.quiet)
                            }
                        }
                    } else {
                        Text("No package set").font(.small).foregroundStyle(Look.quiet)
                    }
                }
            }
        }
    }
}
