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
                    if !page.pendingEditing.isEmpty { Queue(title: "XAM Waiting for Editing", videos: page.pendingEditing, tone: .red) }
                    if !page.pendingPosting.isEmpty { Queue(title: "Edited Waiting for Posting", videos: page.pendingPosting, tone: .blue) }
                    let clients = page.clients.filter(\.isActive)
                    if clients.isEmpty {
                        Quiet(icon: "movieclapper", title: "No production in these days")
                    } else {
                        SectionTitle(text: "Clients", count: clients.count)
                        LazyVGrid(columns: [GridItem(.adaptive(minimum: 168), spacing: 12, alignment: .top)], spacing: 12) {
                            ForEach(clients) { client in
                                Button {
                                    navigator.open(.clientProduction(id: client.id, month: model.range.month?.text))
                                } label: {
                                    ClientCard(client: client)
                                }.buttonStyle(.press)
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
}

/// What waits, two beside each other. The oldest video stands first, with a light that runs around it.
private struct Queue: View {
    enum Tone { case red, blue }
    var title: String
    var videos: [WaitingVideo]
    var tone: Tone
    @Environment(Navigator.self) private var navigator

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack {
                Text(title).font(.title)
                Spacer()
                Text("\(videos.count)").font(.viola(12, .bold, .caption1)).foregroundStyle(.white).padding(.horizontal, 6).frame(minWidth: 28, minHeight: 28)
                    .background(tone == .red ? Color(hex: 0xE60026) : Color(hex: 0x2563EB), in: .capsule)
            }
            .padding(.horizontal, 4).accessibilityElement(children: .combine).accessibilityAddTraits(.isHeader)
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 150), spacing: 10, alignment: .top)], spacing: 10) {
                ForEach(videos) { video in
                    Button {
                        navigator.open(.clientProduction(id: video.clientId, month: video.month))
                    } label: {
                        card(video)
                    }.buttonStyle(.press)
                }
            }
        }
        .padding(.top, 4)
    }

    private func card(_ video: WaitingVideo) -> some View {
        let shape = RoundedRectangle(cornerRadius: 18, style: .continuous), leads = video.id == videos.first?.id && video.day != nil
        let about = video.notes.flatMap { $0.isEmpty ? nil : $0 } ?? video.recordingName
        return VStack(alignment: .leading, spacing: 6) {
            HStack(alignment: .top) {
                Logo(address: video.logoUrl, name: video.clientName, size: 44)
                Spacer(minLength: 4)
                if let by = video.recordedBy { Portrait(address: by.avatar, name: by.name, size: 28) }
            }
            Words(video.clientName).font(.strong).lineLimit(2).padding(.top, 2)
            Text(video.day.map { Clock.shortDay($0.start) } ?? "No recording date").font(.small).foregroundStyle(Look.quiet)
            if !about.isEmpty { Paragraph(about).font(.small).foregroundStyle(Look.faint).lineLimit(2) }
            Spacer(minLength: 0)
        }
        .foregroundStyle(.white).padding(12).frame(maxWidth: .infinity, minHeight: 138, alignment: .topLeading)
        .background(
            tone == .red
                ? AnyShapeStyle(Look.raised)
                : AnyShapeStyle(LinearGradient(colors: [Color(hex: 0x152238), Color(hex: 0x0E1522)], startPoint: .topLeading, endPoint: .bottomTrailing)), in: shape
        )
        .overlay { shape.strokeBorder(tone == .red ? Look.line : Color(hex: 0x60A5FA).opacity(0.16)) }
        .overlay { if leads { Comet(tone == .red ? [0x7F1D1D, 0xF87171, 0xE60026] : [0x1E40AF, 0x60A5FA, 0x3B82F6], shape) } }
    }
}

/// A light that runs around a card.
private struct Comet: View {
    var colors: [UInt32]
    var shape: RoundedRectangle
    @State private var isRound = false
    @Environment(\.accessibilityReduceMotion) private var isCalm

    init(_ colors: [UInt32], _ shape: RoundedRectangle) { (self.colors, self.shape) = (colors, shape) }

    var body: some View {
        let light = Gradient(colors: [.clear] + colors.map { Color(hex: $0) } + [.clear, .clear])
        shape.strokeBorder(AngularGradient(gradient: light, center: .center, angle: .degrees(isRound ? 360 : 0)), lineWidth: 1.5)
            .onAppear { if !isCalm { withAnimation(.linear(duration: 5).repeatForever(autoreverses: false)) { isRound = true } } }
            .allowsHitTesting(false).accessibilityHidden(true)
    }
}

private struct ClientCard: View {
    var client: ProductionBoard.Client

    var body: some View {
        Panel(padding: 14, radius: 18, line: client.isComplete ? Look.done.opacity(0.5) : nil) {
            HStack(alignment: .top) {
                Logo(address: client.logoUrl, name: client.name, size: 46)
                Spacer(minLength: 0)
                if client.isComplete { Image(systemName: "checkmark.seal.fill").font(.system(size: 20)).foregroundStyle(Look.done).accessibilityLabel("Everything is posted") }
            }
            Words(client.name).font(.strong).lineLimit(1).padding(.top, 8)
            VStack(spacing: 7) {
                number("Package", "\(client.packageCount)")
                if client.extraCount > 0 { number("Extra", "+\(client.extraCount)", Look.cream) }
                number("XAM", "\(client.savedCount)")
                number("Edited", "\(client.editedCount)")
                number("Posted", "\(client.postedCount)")
            }
            .padding(.top, 10)
        }
        .foregroundStyle(.white)
    }

    private func number(_ name: String, _ value: String, _ color: Color = Color(hex: 0xF4F4F5)) -> some View {
        HStack {
            Text(name).font(.small).foregroundStyle(Look.quiet)
            Spacer()
            Text(value).font(.strong).monospacedDigit().foregroundStyle(color)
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
