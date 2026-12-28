import SwiftUI
import WorkspaceCore

struct ProductionView: View {
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    @State private var isChoosing = false

    var body: some View {
        let model = person.production!
        let board = model.board
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 18) {
                Text(model.range.words).font(.title).foregroundStyle(Look.cream).padding(.horizontal, 4)
                if let page = board.value {
                    if let problem = board.error { OldNews(problem: problem) }
                    if !page.pendingEditing.isEmpty { Queue(title: "Waiting for editing", videos: page.pendingEditing) }
                    if !page.pendingPosting.isEmpty { Queue(title: "Edited, waiting for posting", videos: page.pendingPosting) }
                    let clients = page.clients.filter(\.isActive)
                    if clients.isEmpty { Quiet(icon: "movieclapper", title: "No production in these days") } else {
                        SectionTitle(text: "Clients", count: clients.count)
                        LazyVGrid(columns: [GridItem(.adaptive(minimum: 168), spacing: 12)], spacing: 12) {
                            ForEach(clients) { client in
                                Button { navigator.open(.clientProduction(id: client.id, month: model.range.month?.text)) } label: { ClientCard(client: client) }.buttonStyle(.press)
                            }
                        }
                    }
                } else if let problem = board.error {
                    Quiet(icon: "wifi.slash", title: "Production could not be loaded", words: problem, retry: board.refreshSoon)
                } else {
                    ProgressView().controlSize(.large).frame(maxWidth: .infinity, minHeight: 200)
                }
            }
            .padding(.horizontal, 14).padding(.vertical, 8).frame(maxWidth: 1000).frame(maxWidth: .infinity)
        }
        .refreshable { await board.refresh() }
        .navigationTitle("Production")
        .toolbar {
            ToolbarItemGroup(placement: .topBarTrailing) {
                let base = model.range.month ?? Month(of: model.range.from)
                Button("Month before", systemImage: "chevron.left") { model.choose(.init(base.adding(-1))) }
                Button("Next month", systemImage: "chevron.right") { model.choose(.init(base.adding(1))) }
            }
            ToolbarSpacer(.fixed, placement: .topBarTrailing)
            ToolbarItem(placement: .topBarTrailing) { Button("Choose the days", systemImage: "calendar") { isChoosing = true } }
        }
        .sheet(isPresented: $isChoosing) { DaysSheet(range: model.range) }
        .task { await model.open() }
        .sensoryFeedback(.selection, trigger: model.range)
    }
}

private extension ProductionModel.Range {
    var words: String { month.map { Clock.month($0.first.start) } ?? "\(Clock.day(from.start)) to \(Clock.day(to.start))" }
}

/// The oldest video stands first, and leads.
private struct Queue: View {
    var title: String
    var videos: [WaitingVideo]
    @Environment(Navigator.self) private var navigator

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            SectionTitle(text: title, count: videos.count)
            ScrollView(.horizontal) {
                LazyHStack(spacing: 10) {
                    ForEach(videos) { video in
                        Button { navigator.open(.clientProduction(id: video.clientId, month: video.month)) } label: { card(video, leads: video.id == videos.first?.id && video.day != nil) }.buttonStyle(.press)
                    }
                }
            }
            .scrollIndicators(.hidden).scrollClipDisabled()
        }
    }

    private func card(_ video: WaitingVideo, leads: Bool) -> some View {
        Panel(padding: 14) {
            HStack(spacing: 10) {
                Portrait(address: video.logoUrl, name: video.clientName, size: 40)
                VStack(alignment: .leading, spacing: 2) {
                    Words(video.clientName).font(.strong).lineLimit(1)
                    Text(video.day.map { Clock.shortDay($0.start) } ?? "No recording day").font(.small).foregroundStyle(leads ? Look.reel : Look.quiet)
                }
                Spacer(minLength: 0)
                if let by = video.recordedBy { Portrait(address: by.avatar, name: by.name, size: 26) }
            }
            Paragraph(video.notes.flatMap { $0.isEmpty ? nil : $0 } ?? video.recordingName).font(.note).lineLimit(2, reservesSpace: true).padding(.top, 10)
            Steps(video: video).padding(.top, 10)
        }
        .foregroundStyle(.white).frame(width: 236)
        .overlay { if leads { RoundedRectangle(cornerRadius: 26).strokeBorder(Look.reel, lineWidth: 1.5) } }
    }
}

private struct ClientCard: View {
    var client: ProductionBoard.Client

    var body: some View {
        Panel(padding: 14) {
            HStack {
                Ring(part: client.rowCount == 0 ? 0 : Double(client.postedCount) / Double(client.rowCount), color: client.isComplete ? Look.done : color, width: 3) {
                    Portrait(address: client.logoUrl, name: client.name, size: 44)
                }
                .frame(width: 56, height: 56)
                Spacer()
                if client.isComplete { Image(systemName: "checkmark.seal.fill").font(.system(size: 22)).foregroundStyle(Look.done).accessibilityLabel("Everything is posted") }
                else { Text("\(client.postedCount)/\(client.rowCount)").font(.heading).monospacedDigit().accessibilityLabel("\(client.postedCount) of \(client.rowCount) posted") }
            }
            Words(client.name).font(.strong).lineLimit(1).padding(.top, 10)
            Text("Package \(client.packageCount)" + (client.extraCount > 0 ? " +\(client.extraCount) extra" : "")).font(.small).foregroundStyle(Look.quiet)
            HStack {
                number("Filmed", client.savedCount)
                Spacer()
                number("Edited", client.editedCount)
                Spacer()
                number("Posted", client.postedCount)
            }
            .padding(.top, 10)
        }
        .foregroundStyle(.white)
    }

    /// A client's own color can be nearly black.
    private var color: Color {
        guard let own = Color(server: client.primaryColor) else { return Look.cream }
        let light = own.resolve(in: EnvironmentValues())
        return light.red * 0.3 + light.green * 0.59 + light.blue * 0.11 > 0.25 ? own : Look.cream
    }

    private func number(_ name: String, _ count: Int) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Text("\(count)").font(.title)
            Text(name).font(.small).foregroundStyle(Look.quiet)
        }
        .accessibilityElement(children: .combine)
    }
}

/// Four small bars: named, day known, edited, posted.
struct Steps: View {
    var video: any Video

    var body: some View {
        HStack(spacing: 4) {
            ForEach(VideoStep.allCases, id: \.self) { step in
                Capsule().fill(!video.has(step) ? Look.line : step == .posted && video.cancelled ? Look.reel : Look.done).frame(height: 4)
            }
        }
        .accessibilityElement().accessibilityLabel("\(VideoStep.allCases.count(where: video.has)) of 4 steps done")
    }
}

private struct DaysSheet: View {
    @State var range: ProductionModel.Range
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            Form {
                DayRow(title: "From", day: Binding { range.from } set: { range = .init($0, max($0, range.to)) })
                DayRow(title: "Through", day: Binding { range.to } set: { range = .init(min($0, range.from), $0) })
                Button("This month") { range = .init(.now) }.font(.text)
            }
            .navigationTitle("Which days").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel", systemImage: "xmark", role: .cancel) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Show", systemImage: "checkmark", role: .confirm) {
                        person.production.choose(range)
                        dismiss()
                    }
                }
            }
        }
        .presentationDetents([.medium])
    }
}
