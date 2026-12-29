import SwiftUI
import WorkspaceCore

/// What lies on top of a story: the words, the drawing and the stickers. Places are in percent of the frame, so old and
/// new apps show the same story alike.
struct StoryTop: View {
    var story: Story
    var isLive = true
    var vote: ((String, Int) -> Void)?
    var ask: ((StoryExtras.Sticker) -> Void)?
    var show: ((StoryExtras.Sticker) -> Void)?

    var body: some View {
        GeometryReader { space in
            let size = space.size
            ZStack {
                if !story.extras.lines.isEmpty { StoryDrawing(lines: story.extras.lines).allowsHitTesting(false) }
                ForEach(Array(story.extras.stickers.enumerated()), id: \.offset) { _, sticker in
                    StickerView(
                        sticker: sticker, unit: sticker.size / 400 * size.width, given: sticker.id.flatMap { story.answers[$0] }, isLive: isLive, vote: vote, ask: ask, show: show
                    )
                    .fixedSize().rotationEffect(.degrees(sticker.turn ?? 0)).position(x: size.width * sticker.x / 100, y: size.height * sticker.y / 100)
                }
                if let words = story.words, let caption = story.caption, !caption.isEmpty {
                    StoryWordsView(text: caption, words: words, tags: story.extras.tags, width: size.width)
                        .rotationEffect(.degrees(Double(words.turn))).position(x: size.width * Double(words.x) / 100, y: size.height * Double(words.y) / 100).allowsHitTesting(
                            false)
                }
            }
        }
    }
}

struct StoryDrawing: View, Equatable {
    var lines: [StoryExtras.Line]
    /// Lines are only added or taken away at the end.
    nonisolated static func == (one: StoryDrawing, other: StoryDrawing) -> Bool {
        one.lines.count == other.lines.count && one.lines.last?.points == other.lines.last?.points && one.lines.last?.color == other.lines.last?.color
    }

    var body: some View {
        Canvas { context, size in
            let across = size.width / 1000, down = size.height / 1778
            for line in lines where line.points.count >= 2 {
                func point(_ index: Int) -> CGPoint { CGPoint(x: line.points[index * 2] * across, y: line.points[index * 2 + 1] * down) }
                let count = line.points.count / 2
                var path = Path()
                path.move(to: point(0))
                if count == 1 { path.addLine(to: CGPoint(x: point(0).x + 0.1, y: point(0).y)) }
                for index in 1 ..< max(1, count - 1) {
                    let here = point(index), next = point(index + 1)
                    path.addQuadCurve(to: CGPoint(x: (here.x + next.x) / 2, y: (here.y + next.y) / 2), control: here)
                }
                if count > 1 { path.addLine(to: point(count - 1)) }
                context.stroke(path, with: .color(Color(server: line.color) ?? .white), style: StrokeStyle(lineWidth: line.width * across, lineCap: .round, lineJoin: .round))
            }
        }
    }
}

struct StoryWordsView: View {
    var text: String
    var words: StoryWords
    var tags: [StoryExtras.Tag] = []
    var width: CGFloat

    var body: some View {
        let size = CGFloat(words.size) / 400 * width
        let ink = Color(server: words.color) ?? .white
        let isBright = ink.brightness > 0.59
        Text(marked)
            .font(Self.font(words.font, size)).italic(words.font == 4)
            .foregroundStyle(words.fill == 1 ? (isBright ? .black : .white) : ink)
            .multilineTextAlignment([.center, .leading, .trailing][words.align]).lineSpacing(size * 0.16)
            .shadow(
                color: words.font == 5 ? ink : .black.opacity(words.fill == 0 ? 0.4 : 0), radius: words.font == 5 ? size * 0.35 : size * 0.1, y: words.font == 5 ? 0 : size * 0.03
            )
            .padding(.horizontal, size * 0.4).padding(.vertical, size * 0.22)
            .background { if words.fill > 0 { RoundedRectangle(cornerRadius: size * 0.32).fill(words.fill == 1 ? ink : .black.opacity(0.65)) } }
            .frame(maxWidth: width * 0.88).fixedSize(horizontal: false, vertical: true)
    }

    private var marked: AttributedString {
        var marked = AttributedString(text)
        for tag in tags { if let place = marked.range(of: "@\(tag.text)") { marked[place].underlineStyle = .single } }
        return marked
    }

    static func font(_ kind: Int, _ size: CGFloat) -> Font {
        switch kind {
        case 1: .viola(size, .bold)
        case 2: .viola(size, .light)
        case 3: .custom("Courier New", size: size).bold()
        case 4: .custom("Georgia", size: size)
        case 5: .viola(size, .medium)
        default: .viola(size, .semibold)
        }
    }
}

extension Color {
    var brightness: Double {
        let light = resolve(in: EnvironmentValues())
        return Double(light.red) * 0.299 + Double(light.green) * 0.587 + Double(light.blue) * 0.114
    }
}

struct StickerView: View {
    var sticker: StoryExtras.Sticker
    /// The size of one letter.
    var unit: CGFloat
    var given: Story.Given?
    var isLive = true
    var vote: ((String, Int) -> Void)?
    var ask: ((StoryExtras.Sticker) -> Void)?
    var show: ((StoryExtras.Sticker) -> Void)?

    private static let badges: [(back: UInt32, ink: UInt32)] = [
        (0xFDE047, 0x111111), (0xED4956, 0xFFFFFF), (0x111111, 0xFDE047), (0xFFFFFF, 0x111111), (0xDC2626, 0xFEF08A), (0x4F46E5, 0xFFFFFF), (0xF9A8D4, 0x500724),
        (0x34D399, 0x052E16)
    ]

    var body: some View {
        let font = Font.viola(unit, .bold)
        switch sticker.type {
        case "emoji": Text(sticker.text).font(.system(size: unit)).modifier(StickerMove(move: isLive ? sticker.move : nil, unit: unit))
        case "badge":
            let look = Self.badges[min(max(0, sticker.look ?? 0), Self.badges.count - 1)]
            Text(sticker.text).font(font).lineLimit(1).foregroundStyle(Color(hex: look.ink)).padding(.horizontal, unit * 0.78).padding(.vertical, unit * 0.4)
                .background { BadgeGround(colour: Color(hex: look.back), unit: unit, isLive: isLive) }.modifier(StickerMove(move: isLive ? sticker.move : nil, unit: unit))
        case StoryExtras.own:
            if let picture = OwnStickers.shared.picture(sticker.text) { Image(uiImage: picture).resizable().scaledToFit().frame(width: unit, height: unit) }
        case "time": Text(sticker.text).font(font).foregroundStyle(.white).shadow(color: .black.opacity(0.6), radius: unit * 0.1, y: unit * 0.03)
        case "mention":
            Text("\(Text("@").foregroundStyle(Color(hex: 0xFD8D32)))\(Text(sticker.text).foregroundStyle(Color(hex: 0xD10869)))").font(font).lineLimit(1)
                .padding(.horizontal, unit * 0.75).padding(.vertical, unit * 0.4).background(.white, in: .rect(cornerRadius: unit * 0.45))
        case "place", "link":
            Button {
                show?(sticker)
            } label: {
                HStack(spacing: unit * 0.3) {
                    Image(systemName: sticker.type == "place" ? "mappin.and.ellipse" : "link").foregroundStyle(
                        sticker.type == "place" ? Color(hex: 0xED4956) : Color(hex: 0x3897F0))
                    Words(sticker.text).foregroundStyle(Color(hex: 0x111111)).lineLimit(1)
                }
                .font(font).padding(.horizontal, unit * 0.75).padding(.vertical, unit * 0.4).background(.white, in: .rect(cornerRadius: unit * 0.45))
            }
            .buttonStyle(.plain).allowsHitTesting(show != nil)
        case "date": date
        case "weather":
            HStack(spacing: unit * 0.4) {
                Text(sticker.icon ?? "").font(.system(size: unit * 1.5))
                Text("\(sticker.temp ?? 0)°").font(.viola(unit * 1.5, .bold))
                VStack(alignment: .leading, spacing: 0) {
                    Text(sticker.text).font(.viola(unit * 0.6, .bold))
                    Text("Apple Weather").font(.viola(unit * 0.42)).foregroundStyle(Color(hex: 0xCBD5E1))
                }
            }
            .foregroundStyle(.white).padding(.horizontal, unit * 0.75).padding(.vertical, unit * 0.4).background(Color(hex: 0x0B3A67), in: .rect(cornerRadius: unit * 0.7))
        case "countdown": countdown
        case "poll": poll
        case "question": question
        default: EmptyView()
        }
    }

    private var date: some View {
        let day = Day(sticker.text)?.start ?? .now
        func part(_ style: Date.FormatStyle) -> String {
            var style = style; style.timeZone = ErbilTime.zone; style.locale = Locale(identifier: "en_GB"); return day.formatted(style)
        }
        return VStack(spacing: 0) {
            Text(part(.dateTime.month(.wide))).font(.viola(unit * 0.72, .bold)).foregroundStyle(.white).padding(.vertical, unit * 0.3).frame(maxWidth: .infinity).background(
                Color(hex: 0xED4956))
            Text(part(.dateTime.day())).font(.viola(unit * 2.4, .bold)).foregroundStyle(Color(hex: 0x111111))
            Text(part(.dateTime.weekday(.wide))).font(.viola(unit * 0.66)).foregroundStyle(Color(hex: 0x52525B)).padding(.bottom, unit * 0.5)
        }
        .frame(width: unit * 5.4).background(.white).clipShape(.rect(cornerRadius: unit * 0.6))
    }

    private var countdown: some View {
        TimelineView(.periodic(from: .now, by: 1)) { time in
            let left = max(0, Int((ErbilTime.moment(sticker.until) ?? time.date).timeIntervalSince(time.date)))
            VStack(spacing: unit * 0.55) {
                if !sticker.text.isEmpty { Words(sticker.text).font(.viola(unit, .bold)).multilineTextAlignment(.center) }
                if left == 0 {
                    Text("It’s time!").font(.viola(unit * 1.2, .bold))
                } else {
                    HStack(spacing: unit * 0.4) {
                        ForEach([(left / 86400, "days"), (left / 3600 % 24, "hours"), (left / 60 % 60, "min"), (left % 60, "sec")], id: \.1) { value, name in
                            VStack(spacing: 0) {
                                Text(value < 10 ? "0\(value)" : "\(value)").font(.viola(unit * 1.35, .bold)).monospacedDigit().foregroundStyle(.white)
                                Text(name).font(.viola(unit * 0.6)).foregroundStyle(Color(hex: 0xD4D4D8))
                            }
                            .padding(.vertical, unit * 0.35).frame(maxWidth: .infinity).background(Color(hex: 0x111111), in: .rect(cornerRadius: unit * 0.45))
                        }
                    }
                }
            }
            .foregroundStyle(Color(hex: 0x111111)).padding(unit * 0.85).frame(width: unit * 14).background(.white, in: .rect(cornerRadius: unit * 0.9))
        }
    }

    private var poll: some View {
        VStack(spacing: unit * 0.45) {
            if !sticker.text.isEmpty { Words(sticker.text).font(.viola(unit, .bold)).multilineTextAlignment(.center) }
            ForEach(Array(sticker.options.enumerated()), id: \.offset) { index, option in
                let isChosen = given == .choice(index)
                Button {
                    if let id = sticker.id, given == nil { vote?(id, index) }
                } label: {
                    Words(option).font(.viola(unit * 0.95, .semibold)).foregroundStyle(isChosen ? .white : Color(hex: 0x111111)).padding(.vertical, unit * 0.5).frame(
                        maxWidth: .infinity
                    )
                    .background(isChosen ? Color(hex: 0x3897F0) : Color(hex: 0xEFEFEF), in: .rect(cornerRadius: unit * 0.55)).opacity(given != nil && !isChosen ? 0.55 : 1)
                }
                .buttonStyle(.press).allowsHitTesting(vote != nil && given == nil).accessibilityAddTraits(isChosen ? .isSelected : [])
            }
        }
        .foregroundStyle(Color(hex: 0x111111)).padding(unit * 0.75).frame(width: unit * 13).background(.white, in: .rect(cornerRadius: unit * 0.9))
    }

    private var question: some View {
        VStack(spacing: unit * 0.45) {
            Words(sticker.text).font(.viola(unit, .bold)).multilineTextAlignment(.center)
            Button {
                if given == nil { ask?(sticker) }
            } label: {
                Text(given == nil ? "Type something…" : "Answer sent ✓").font(.viola(unit * 0.9)).foregroundStyle(Color(hex: 0x71717A)).padding(.vertical, unit * 0.5).frame(
                    maxWidth: .infinity
                )
                .background(Color(hex: 0xEFEFEF), in: .rect(cornerRadius: unit * 0.55))
            }
            .buttonStyle(.press).allowsHitTesting(ask != nil && given == nil)
        }
        .foregroundStyle(Color(hex: 0x111111)).padding(unit * 0.75).frame(width: unit * 13).background(.white, in: .rect(cornerRadius: unit * 0.9))
    }
}

/// A badge like a glossy sticker: light from above, a fine edge, and a shine that passes over it now and then.
private struct BadgeGround: View {
    var colour: Color
    var unit: CGFloat
    var isLive: Bool
    @Environment(\.accessibilityReduceMotion) private var isCalm

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: unit * 0.55, style: .continuous)
        shape.fill(colour)
            .overlay { shape.fill(LinearGradient(colors: [.white.opacity(0.3), .clear, .black.opacity(0.1)], startPoint: .top, endPoint: .bottom)) }
            .overlay { if isLive, !isCalm { shine } }
            .overlay { shape.strokeBorder(.white.opacity(0.45), lineWidth: max(0.5, unit * 0.045)) }
            .clipShape(shape).shadow(color: .black.opacity(0.28), radius: unit * 0.16, y: unit * 0.09)
    }
    private var shine: some View {
        GeometryReader { space in
            TimelineView(.animation(minimumInterval: 1 / 30)) { time in
                let part = CGFloat(min(1, (time.date.timeIntervalSinceReferenceDate / 3.2).truncatingRemainder(dividingBy: 1) * 2.6))
                LinearGradient(colors: [.clear, .white.opacity(0.5), .clear], startPoint: .leading, endPoint: .trailing).frame(width: unit * 1.3, height: space.size.height * 2)
                    .rotationEffect(.degrees(20)).position(x: -unit * 1.5 + (space.size.width + unit * 3) * part, y: space.size.height / 2)
            }
        }
    }
}

/// The small movement a sticker was given.
private struct StickerMove: ViewModifier {
    var move: String?
    var unit: CGFloat
    @Environment(\.accessibilityReduceMotion) private var isCalm

    private static func bump(_ part: Double, _ middle: Double) -> Double { exp(-pow((part - middle) / 0.07, 2)) }

    func body(content: Content) -> some View {
        if let move, !isCalm {
            TimelineView(.animation(minimumInterval: 1 / 60)) { time in
                let now = time.date.timeIntervalSinceReferenceDate
                switch move {
                case "beat":
                    // Two beats and a rest, like a heart.
                    let part = (now / 1.15).truncatingRemainder(dividingBy: 1)
                    content.scaleEffect(1 + 0.2 * Self.bump(part, 0.12) + 0.13 * Self.bump(part, 0.34))
                case "bounce":
                    // Flies like a ball and is pressed flat when it lands.
                    let part = (now / 0.95).truncatingRemainder(dividingBy: 1), flat = max(0, 1 - min(part, 1 - part) / 0.12)
                    let high = 2.6 * part * (1 - part)
                    content.scaleEffect(x: 1 + 0.1 * flat, y: 1 - 0.14 * flat, anchor: .bottom).offset(y: -unit * CGFloat(high))
                case "spin":
                    // One quick turn that swings out, then it can be read.
                    let part = min(1, (now / 2.8).truncatingRemainder(dividingBy: 1) / 0.5), rest = part - 1
                    let turned: Double = 1 + 2.3 * rest * rest * rest + 1.3 * rest * rest
                    content.rotationEffect(.degrees(360 * turned)).scaleEffect(1 - 0.12 * sin(part * .pi))
                case "shake":
                    let part = (now / 1.5).truncatingRemainder(dividingBy: 1) / 0.5
                    content.rotationEffect(.degrees(part < 1 ? 11 * sin(part * .pi * 6) * (1 - part) : 0))
                case "float":
                    let aside = 0.14 * sin(now * 0.9), up = 0.3 * sin(now * 1.7)
                    content.rotationEffect(.degrees(3 * sin(now * 1.1))).offset(x: unit * CGFloat(aside), y: unit * CGFloat(up))
                case "swing": content.rotationEffect(.degrees(11 * sin(now * .pi / 1.05) + 2 * sin(now * 5.1)), anchor: .top)
                default: content
                }
            }
        } else {
            content
        }
    }
}
