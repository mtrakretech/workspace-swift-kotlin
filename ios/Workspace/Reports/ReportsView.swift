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
                    SummaryCard(
                        title: "Designs", kind: .design, done: page.designs.completed, planned: page.designs.planned,
                        parts: [Part(name: "Done", count: page.designs.completed, color: Look.design)],
                        numbers: [("Done", page.designs.completed), ("Pending", page.designs.pending)])
                    SummaryCard(
                        title: "Reels", kind: .reel, done: page.reels.completed, planned: page.reels.planned,
                        parts: [
                            Part(name: "Posted", count: page.reels.completed, color: Look.reel),
                            Part(name: "Edited, not posted", count: page.reels.edited, color: Look.reel.opacity(0.45))
                        ],
                        numbers: [("Posted", page.reels.completed), ("Edited, not posted", page.reels.edited), ("Pending", page.reels.pending)]
                            + (page.reels.extra > 0 ? [("Extra", page.reels.extra)] : []))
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
                    PaperButtons(page: page, model: model)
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
                if let chosen { Portrait(address: chosen.logoUrl, name: chosen.name, size: 28) } else { Image(systemName: "person.2").foregroundStyle(Look.cream) }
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

private struct SummaryCard: View {
    var title: String
    var kind: WorkKind
    var done: Int
    var planned: Int
    var parts: [Part]
    var numbers: [(name: String, count: Int)]

    var body: some View {
        Panel {
            Label(title, systemImage: kind.icon).labelStyle(TightLabel()).font(.heading).foregroundStyle(.white, kind.color)
            HStack(alignment: .firstTextBaseline, spacing: 8) {
                Text("\(done)").font(.viola(44, .light, .largeTitle)).contentTransition(.numericText())
                Text("of \(planned)").font(.title).foregroundStyle(Look.quiet)
            }
            .padding(.top, 6).padding(.bottom, 10)
            SplitBar(parts: parts, total: planned)
            HStack(alignment: .top, spacing: 20) {
                ForEach(numbers, id: \.name) { one in
                    VStack(alignment: .leading, spacing: 0) {
                        Text("\(one.count)").font(.title)
                        Text(one.name).font(.small).foregroundStyle(Look.quiet)
                    }
                    .accessibilityElement(children: .combine)
                }
            }
            .padding(.top, 14)
        }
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
        ChartPanel(title: "Filmed videos", words: "Named recordings inside these days") {
            Longest(all: rows) { one in
                let edited = max(0, one.edited - one.posted)
                NamedBar(
                    name: one.name, end: "\(one.filmed) filmed",
                    parts: [
                        Part(name: "Posted", count: one.posted, color: Look.done), Part(name: "Edited", count: edited, color: Look.edited),
                        Part(name: "Filmed", count: max(0, one.filmed - one.posted - edited), color: Look.reel)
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
                            Portrait(address: one.logo, name: one.name, size: 34)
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
            Portrait(address: one.logo, name: one.name, size: place == 1 ? 62 : 50, ring: color)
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
                Ring(part: Double(one.progress) / 100, color: one.isCovered ? Look.done : Look.cream, width: 3) { Portrait(address: one.logo, name: one.name, size: 46) }.frame(
                    width: 58, height: 58)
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
