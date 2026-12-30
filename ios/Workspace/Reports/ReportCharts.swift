import SwiftUI
import WorkspaceCore

/// One calm set of colors for Reports: gold for designs, coral for reels, mint for what is done. Everything else is dark.
extension Look {
    static let designBar = Color(hex: 0xEFC25A)
    static let reelBar = Color(hex: 0xEE6C75)
    static let doneBar = Color(hex: 0x55CDA5)
    static let edited = Color(hex: 0x78A9F5)
    static let both = Color(hex: 0xE99A63)
    /// What is still open in a bar.
    static let rest = Color(hex: 0x34343A)
}

/// What a color in a chart stands for.
struct Part: Identifiable {
    var name: String
    var count = 0
    var color: Color
    var id: String { name }
}

struct Legend: View {
    var parts: [Part]
    var hasCounts = false

    var body: some View {
        FlowRow(spacing: 14, line: 8, isCentered: true) {
            ForEach(Array(parts.enumerated()), id: \.offset) { _, part in
                HStack(spacing: 6) {
                    Circle().fill(part.color).overlay { Circle().strokeBorder(.white.opacity(0.18), lineWidth: 0.5) }.frame(width: 7, height: 7)
                    Words(part.name).foregroundStyle(Color(hex: 0xD6D6D6)).lineLimit(2)
                    if hasCounts { CountUp(value: part.count).foregroundStyle(.white) }
                }
                .font(.small).accessibilityElement(children: .combine)
            }
        }
    }
}

/// Things one after another, on as many lines as they need.
struct FlowRow: Layout {
    var spacing: CGFloat = 8
    var line: CGFloat = 8
    var isCentered = false

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let size = arrange(subviews, in: proposal.width ?? .infinity).size
        return CGSize(width: isCentered ? max(size.width, proposal.replacingUnspecifiedDimensions(by: size).width) : size.width, height: size.height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for (view, place) in zip(subviews, arrange(subviews, in: bounds.width).places) {
            view.place(at: CGPoint(x: bounds.minX + place.x, y: bounds.minY + place.y), anchor: .topLeading, proposal: ProposedViewSize(width: bounds.width, height: nil))
        }
    }

    private func arrange(_ views: Subviews, in width: CGFloat) -> (places: [CGPoint], size: CGSize) {
        var places: [CGPoint] = [], x: CGFloat = 0, y: CGFloat = 0, high: CGFloat = 0, wide: CGFloat = 0, first = 0
        func center() {
            guard isCentered, width < .infinity else { return }
            let left = max(0, width - (x - spacing)) / 2
            for place in first ..< places.count { places[place].x += left }
        }
        for view in views {
            let size = view.sizeThatFits(ProposedViewSize(width: width == .infinity ? nil : width, height: nil))
            if x > 0, x + size.width > width {
                center()
                (x, y, high, first) = (0, y + high + line, 0, places.count)
            }
            places.append(CGPoint(x: x, y: y))
            (x, high, wide) = (x + size.width + spacing, max(high, size.height), max(wide, x + size.width))
        }
        center()
        return (places, CGSize(width: wide, height: y + high))
    }
}

/// Whole steps for an axis, five at most.
nonisolated struct AxisSteps {
    var top: Int
    var all: [Int]

    init(_ most: Int) {
        var step = 1, next = [2, 5, 10], place = 0
        while most > step * 5 {
            step = next[place]
            place += 1
            if place == 3 { (next, place) = (next.map { $0 * 10 }, 0) }
        }
        top = max(1, (most + step - 1) / step) * step
        all = Array(stride(from: 0, through: top, by: step))
    }
}

/// Bars side by side for every name. A tap on a name reads its numbers. Many names scroll to the side.
struct BarGroups: View {
    struct Row: Equatable {
        var name: String
        var counts: [Int]
        var words: String
    }
    var rows: [Row]
    var colors: [Color]
    private let high: CGFloat = 220, names: CGFloat = 34, axis: CGFloat = 24
    @State private var isIn = false
    @State private var chosen: Int?
    @Environment(\.accessibilityReduceMotion) private var isCalm

    var body: some View {
        let steps = AxisSteps(rows.flatMap(\.counts).max() ?? 0), plot = high - names - 8
        let read = chosen.flatMap { rows.indices.contains($0) ? rows[$0] : nil }
        VStack(alignment: .leading, spacing: 10) {
            Words(read?.words ?? "Tap a name to read it").font(.small).foregroundStyle(read == nil ? Look.faint : .white).contentTransition(.opacity)
            GeometryReader { space in
                let room = space.size.width - axis, wide = max(56, room / CGFloat(max(1, rows.count)))
                ZStack(alignment: .topLeading) {
                    ForEach(steps.all, id: \.self) { step in
                        let y = 8 + plot * (1 - CGFloat(step) / CGFloat(steps.top))
                        Rectangle().fill(.white.opacity(0.05)).frame(width: room, height: 1).offset(x: axis, y: y)
                        Text("\(step)").font(.viola(10, .regular, .caption2)).foregroundStyle(Look.quiet).lineLimit(1).minimumScaleFactor(0.6)
                            .frame(width: axis - 6, height: 14, alignment: .trailing).offset(y: y - 7)
                    }
                    ScrollView(.horizontal) {
                        HStack(alignment: .top, spacing: 0) {
                            ForEach(Array(rows.enumerated()), id: \.offset) { place, row in
                                VStack(spacing: 5) {
                                    Growing(
                                        time: isIn || isCalm ? Arrival.chart : 0, place: place, shares: row.counts.map { CGFloat($0) / CGFloat(steps.top) }, colors: colors
                                    )
                                    .frame(width: min(wide * 0.78, 84), height: plot)
                                    Text(row.name.sided).font(.viola(10, .regular, .caption2)).foregroundStyle(chosen == place ? .white : Look.quiet).lineLimit(2)
                                        .minimumScaleFactor(0.8).multilineTextAlignment(.center).frame(width: wide - 6, height: names - 5, alignment: .top)
                                }
                                .padding(.top, 8).frame(width: wide)
                                .background { if chosen == place { RoundedRectangle(cornerRadius: 10).fill(.white.opacity(0.05)) } }
                                .contentShape(.rect)
                                .onTapGesture { withAnimation(.snappy(duration: 0.2)) { chosen = chosen == place ? nil : place } }
                                .accessibilityElement().accessibilityLabel(row.words)
                            }
                        }
                    }
                    .scrollIndicators(.hidden).scrollBounceBehavior(.basedOnSize, axes: .horizontal).frame(width: room).offset(x: axis)
                }
            }
            .frame(height: high)
            .arrives($isIn, key: rows)
        }
        .sensoryFeedback(.selection, trigger: chosen)
    }

    private struct Growing: View {
        var time: Double
        var place: Int
        var shares: [CGFloat]
        var colors: [Color]

        var body: some View {
            HStack(spacing: 2) {
                ForEach(Array(zip(shares, colors).enumerated()), id: \.offset) { set, one in
                    Bar(time: time, place: place, set: set, share: one.0).fill(one.1).animation(time > 0 ? .linear(duration: Arrival.chart) : nil, value: time)
                }
            }
        }
    }

    private nonisolated struct Bar: Shape {
        var time: Double
        var place: Int
        var set: Int
        var share: CGFloat
        var animatableData: Double {
            get { time }
            set { time = newValue }
        }

        func path(in rect: CGRect) -> Path {
            let high = rect.height * share * Arrival.part(time, place, set: set), radius = min(4, high, rect.width / 2)
            guard high > 0 else { return Path() }
            return UnevenRoundedRectangle(topLeadingRadius: radius, topTrailingRadius: radius).path(
                in: CGRect(x: rect.minX, y: rect.maxY - high, width: rect.width, height: high))
        }
    }
}

/// One line in parts, which fills from the left when it comes on screen. What the parts leave stays dark.
struct PartBar: View {
    var parts: [Part]
    var whole: Int
    var height: CGFloat = 10
    @State private var isIn = false
    @Environment(\.accessibilityReduceMotion) private var isCalm

    var body: some View {
        let shown = parts.filter { $0.count > 0 }, all = CGFloat(max(1, whole, parts.reduce(0) { $0 + $1.count }))
        GeometryReader { space in
            HStack(spacing: 2) {
                ForEach(shown) { part in Rectangle().fill(part.color).frame(width: max(2, space.size.width * CGFloat(part.count) / all - 2)) }
            }
            .frame(width: space.size.width, alignment: .leading)
            .mask(alignment: .leading) { Rectangle().frame(width: isIn || isCalm ? space.size.width : 0) }
            .animation(isIn ? Arrival.rise(1.1) : nil, value: isIn)
        }
        .frame(height: height).background(Look.rest).clipShape(.capsule).arrives($isIn, key: parts.map(\.count)).accessibilityHidden(true)
    }
}

/// Names under each other, the longest line first, each with its number.
struct ShareRows: View {
    var parts: [Part]

    var body: some View {
        let sorted = parts.sorted { $0.count > $1.count }, most = max(1, sorted.first?.count ?? 1)
        VStack(spacing: 14) {
            ForEach(Array(sorted.enumerated()), id: \.offset) { _, part in
                VStack(spacing: 7) {
                    HStack(spacing: 10) {
                        Words(part.name).font(.note).foregroundStyle(Color(hex: 0xE2E2E5)).lineLimit(1)
                        Spacer(minLength: 0)
                        CountUp(value: part.count, alignment: .trailing).font(.strong)
                    }
                    PartBar(parts: [part], whole: most, height: 7)
                }
                .accessibilityElement(children: .ignore).accessibilityLabel("\(part.name): \(part.count)")
            }
        }
    }
}

/// How much is done, as a ring with the percent in it.
struct DoneRing: View {
    var done: Int
    var whole: Int
    var color: Color
    var size: CGFloat = 78
    @State private var isIn = false
    @Environment(\.accessibilityReduceMotion) private var isCalm

    var body: some View {
        let share = whole > 0 ? min(1, Double(done) / Double(whole)) : 0
        ZStack {
            Circle().stroke(Look.rest, lineWidth: 8)
            Circle().trim(from: 0, to: isIn || isCalm ? share : 0).stroke(color, style: StrokeStyle(lineWidth: 8, lineCap: .round)).rotationEffect(.degrees(-90))
                .opacity(share > 0 ? 1 : 0).animation(isIn ? Arrival.rise(1.3) : nil, value: isIn).animation(Arrival.rise(0.9), value: share)
            HStack(spacing: 0) {
                CountUp(value: Int((share * 100).rounded()))
                Text("%")
            }
            .font(.viola(17, .bold, .headline)).dynamicTypeSize(...DynamicTypeSize.large)
        }
        .padding(4).frame(width: size, height: size).arrives($isIn, key: [done, whole]).accessibilityHidden(true)
    }
}

/// One line of the timeline, bent as softly as on the website, with its light area under it.
nonisolated struct Wave: Shape {
    enum Kind { case line, area, dots }
    var time: Double
    var set: Int
    var shares: [Double]
    var kind: Kind
    var animatableData: Double {
        get { time }
        set { time = newValue }
    }

    func path(in rect: CGRect) -> Path {
        guard shares.count > 1 else { return Path() }
        let points = shares.enumerated().map { place, share in
            CGPoint(x: rect.minX + rect.width * CGFloat(place) / CGFloat(shares.count - 1), y: rect.maxY - rect.height * share * Arrival.part(time, place, set: set))
        }
        var path = Path()
        if kind == .dots {
            for point in points { path.addEllipse(in: CGRect(x: point.x - 2.25, y: point.y - 2.25, width: 4.5, height: 4.5)) }
            return path
        }
        func held(_ point: CGPoint) -> CGPoint { CGPoint(x: min(rect.maxX, max(rect.minX, point.x)), y: min(rect.maxY, max(rect.minY, point.y))) }
        /// The handles before and after a point, with a tension of 0.4.
        func handles(_ place: Int) -> (CGPoint, CGPoint) {
            let here = points[place], last = points[max(0, place - 1)], next = points[min(points.count - 1, place + 1)]
            let before = hypot(here.x - last.x, here.y - last.y), after = hypot(next.x - here.x, next.y - here.y), whole = max(before + after, 0.001)
            let x = (next.x - last.x) * 0.4, y = (next.y - last.y) * 0.4
            return (
                held(CGPoint(x: here.x - x * before / whole, y: here.y - y * before / whole)), held(CGPoint(x: here.x + x * after / whole, y: here.y + y * after / whole))
            )
        }
        path.move(to: points[0])
        for place in 1 ..< points.count { path.addCurve(to: points[place], control1: handles(place - 1).1, control2: handles(place).0) }
        if kind == .area {
            path.addLine(to: CGPoint(x: rect.maxX, y: rect.maxY))
            path.addLine(to: CGPoint(x: rect.minX, y: rect.maxY))
            path.closeSubpath()
        }
        return path
    }
}
