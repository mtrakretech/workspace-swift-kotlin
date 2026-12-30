import SwiftUI
import WorkspaceCore

struct ProductionView: View {
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator

    var body: some View {
        let model = person.production!
        let board = model.board
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 20) {
                Heading(range: model.range, choose: model.choose)
                if let page = board.value {
                    if let problem = board.error { OldNews(problem: problem) }
                    if !page.pendingEditing.isEmpty { Queue(title: "XAM", videos: page.pendingEditing, tone: .red) }
                    if !page.pendingPosting.isEmpty { Queue(title: "Edited", videos: page.pendingPosting, tone: .blue) }
                    let clients = page.clients.filter(\.isActive)
                    if clients.isEmpty {
                        Quiet(icon: "movieclapper", title: "No production in these days")
                    } else {
                        CardLines(items: clients) { client in
                            Button {
                                navigator.open(.clientProduction(id: client.id, month: model.range.month?.text))
                            } label: {
                                ClientCard(client: client)
                            }.buttonStyle(ClientPress(color: Color(server: client.primaryColor) ?? Look.quiet))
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
        .navigationTitle("Production Team").navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if model.range.month != .now {
                ToolbarItem(placement: .topBarTrailing) { Button("This month", systemImage: "arrow.uturn.backward") { model.choose(.init(.now)) } }
            }
        }
        .task { await model.open() }
        .sensoryFeedback(.selection, trigger: model.range)
    }
}

/// One line for the days on the page: a month back, the month, a month on. Under its name are other days to choose,
/// which move each other so that the first is never after the last.
private struct Heading: View {
    private enum End: String, Identifiable {
        case from = "From"
        case through = "Through"
        var id: Self { self }
    }
    var range: DayRange
    var choose: (DayRange) -> Void
    @State private var chosen: End?

    var body: some View {
        let days = "\(Clock.shortDay(range.from.start)) – \(Clock.shortDay(range.to.start))"
        HStack(spacing: 0) {
            step("Month before", "chevron.left", -1)
            Menu {
                Button("From \(Clock.shortDay(range.from.start))", systemImage: "calendar") { chosen = .from }
                Button("Through \(Clock.shortDay(range.to.start))", systemImage: "calendar") { chosen = .through }
            } label: {
                VStack(spacing: 2) {
                    HStack(spacing: 6) {
                        Text(range.month.map { Clock.month($0.first.start) } ?? "Chosen days").font(.viola(17, .semibold, .headline)).foregroundStyle(.white)
                        Image(systemName: "chevron.down").font(.system(size: 10, weight: .bold)).foregroundStyle(Look.cream)
                    }
                    Text(days).font(.viola(12, .regular, .caption1)).foregroundStyle(Look.quiet).monospacedDigit()
                }
                .lineLimit(1).minimumScaleFactor(0.7).contentTransition(.numericText()).frame(maxWidth: .infinity, minHeight: 58).contentShape(.rect)
            }
            .accessibilityLabel("Days").accessibilityValue(days)
            step("Next month", "chevron.right", 1)
        }
        .padding(.horizontal, 6).glassEffect(.regular, in: .capsule).animation(.smooth(duration: 0.3), value: range)
        .appSheet(item: $chosen) { end in
            ProductionDaySheet(end.rawValue, day: end == .from ? range.from : range.to) { day in
                choose(end == .from ? DayRange(day, max(day, range.to)) : DayRange(min(day, range.from), day))
            }
        }
    }

    private func step(_ name: String, _ icon: String, _ months: Int) -> some View {
        Button(name, systemImage: icon) { choose(range.step(months)) }.labelStyle(.iconOnly).font(.system(size: 16, weight: .semibold)).foregroundStyle(Look.cream)
            .frame(width: 48, height: 48).contentShape(.circle).buttonStyle(.press)
    }
}

/// What waits, two beside each other, the oldest first.
private struct Queue: View {
    struct Tone {
        var card: LinearGradient
        var line: Color, cardLine: Color, badge: Color, glow: Color

        private static func gradient(_ from: Color, _ to: Color) -> LinearGradient { LinearGradient(colors: [from, to], startPoint: .topLeading, endPoint: .bottomTrailing) }
        static let red = Tone(
            card: gradient(Color(hex: 0x7F1D1D).opacity(0.42), Color(hex: 0x44121C).opacity(0.3)), line: Color(hex: 0xF87171).opacity(0.24),
            cardLine: Color(hex: 0xF87171).opacity(0.16), badge: Color(hex: 0xE60026), glow: Color(hex: 0xFF0033).opacity(0.45))
        static let blue = Tone(
            card: gradient(Color(hex: 0x1D417F).opacity(0.42), Color(hex: 0x122544).opacity(0.3)), line: Color(hex: 0x60A5FA).opacity(0.3),
            cardLine: Color(hex: 0x60A5FA).opacity(0.16), badge: Color(hex: 0x2563EB), glow: Color(hex: 0x3B82F6).opacity(0.3))
    }
    var title: String
    var videos: [WaitingVideo]
    var tone: Tone
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(spacing: 12) {
                Text(title).font(.viola(16, .semibold, .headline))
                Spacer(minLength: 0)
                Text("\(videos.count)").font(.viola(12, .bold, .caption1)).monospacedDigit().contentTransition(.numericText()).padding(.horizontal, 6).frame(
                    minWidth: 28, minHeight: 28
                )
                .background(tone.badge, in: .capsule).shadow(color: tone.glow, radius: 7).animation(.smooth, value: videos.count)
            }
            .accessibilityElement(children: .combine).accessibilityAddTraits(.isHeader)
            CardLines(items: videos) { video in
                Button {
                    person.production.aim = video
                    navigator.open(.clientProduction(id: video.clientId, month: video.month))
                } label: {
                    card(video)
                }.buttonStyle(.press)
            }
        }
        .foregroundStyle(.white).padding(.horizontal, 14).padding(.vertical, 18).background(tone.card, in: .rect(cornerRadius: 24))
        .overlay { RoundedRectangle(cornerRadius: 24).strokeBorder(tone.line) }
    }

    private func card(_ video: WaitingVideo) -> some View {
        let name = video.recordingName.trimmingCharacters(in: .whitespacesAndNewlines), notes = (video.notes ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let about = [name, notes == name ? "" : notes].filter { !$0.isEmpty }
        return VStack(alignment: .leading, spacing: 7) {
            HStack(alignment: .top, spacing: 6) {
                WideLogo(address: video.logoUrl, name: video.clientName, width: 52, height: 40).enteringPart(0)
                Spacer(minLength: 0)
                if let by = video.recordedBy { Portrait(address: by.avatar, name: by.name, size: 28, ring: .clear).accessibilityLabel("Recorded by \(by.name)").enteringPart(4) }
            }
            Paragraph(video.clientName).font(.viola(15, .bold, .subheadline)).enteringPart(1)
            Text(video.day.map { Clock.fullDay($0.start) } ?? "No recording date").font(.small).foregroundStyle(Look.quiet)
                .frame(maxWidth: .infinity, alignment: video.clientName.readsFromRight ? .trailing : .leading).enteringPart(2)
            ForEach(about, id: \.self) { Paragraph($0).font(.viola(12, .regular, .caption1)).foregroundStyle(Look.quiet).lineLimit(4).enteringPart(3) }
        }
        .padding(12).frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading).background(tone.card, in: .rect(cornerRadius: 18))
        .overlay { RoundedRectangle(cornerRadius: 18).strokeBorder(tone.cardLine) }.contentShape(.rect(cornerRadius: 18))
    }
}

private extension Clock {
    static func fullDay(_ date: Date) -> String {
        date.formatted(Date.FormatStyle(locale: Locale(identifier: "en_US"), calendar: ErbilTime.calendar, timeZone: ErbilTime.zone).day().month(.abbreviated).year())
    }
}

/// Under the finger a card is framed in its client's colour.
private struct ClientPress: ButtonStyle {
    var color: Color

    func makeBody(configuration: Configuration) -> some View {
        configuration.label.overlay { RoundedRectangle(cornerRadius: 18).strokeBorder(color, lineWidth: 2).opacity(configuration.isPressed ? 1 : 0) }
            .scaleEffect(configuration.isPressed ? 0.97 : 1).animation(.easeInOut(duration: 0.18), value: configuration.isPressed)
            .sensoryFeedback(.impact(weight: .light), trigger: configuration.isPressed) { _, pressed in pressed }
    }
}

private struct ClientCard: View {
    var client: ProductionBoard.Client

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .top) {
                WideLogo(address: client.logoUrl, name: client.name, width: 60, height: 54)
                Spacer(minLength: 0)
                if client.isComplete {
                    Image(systemName: "checkmark.seal.fill").font(.system(size: 20)).foregroundStyle(VideoStep.posted.color).accessibilityLabel("Everything is posted")
                }
            }
            .enteringPart(0)
            Paragraph(client.name).font(.viola(15, .bold, .subheadline)).foregroundStyle(client.isComplete ? Color(hex: 0xB7F4CF) : .white).lineLimit(2).enteringPart(1)
            VStack(spacing: 8) {
                number("Package", "\(client.packageCount)")
                if client.extraCount > 0 { number("Extra", "+\(client.extraCount)", Look.cream) }
                number("XAM", "\(client.savedCount)")
                number("Edited", "\(client.editedCount)")
                number("Posted", "\(client.postedCount)")
            }
        }
        .padding(15).frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading).background(Color(hex: 0x151515), in: .rect(cornerRadius: 18))
        .overlay { RoundedRectangle(cornerRadius: 18).strokeBorder(client.isComplete ? Color(hex: 0x319B64) : .white.opacity(0.08)) }.contentShape(.rect(cornerRadius: 18))
    }

    private func number(_ name: String, _ value: String, _ color: Color = Color(hex: 0xF4F4F5)) -> some View {
        HStack(alignment: .firstTextBaseline) {
            Text(name).font(.viola(12, .regular, .caption1)).foregroundStyle(Look.quiet)
            Spacer(minLength: 6)
            Text(value).font(.viola(13, .semibold, .footnote)).monospacedDigit().foregroundStyle(color)
        }
        .accessibilityElement(children: .combine)
    }
}
