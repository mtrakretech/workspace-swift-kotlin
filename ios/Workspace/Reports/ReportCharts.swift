import SwiftUI
import WorkspaceCore

extension Look {
    static let edited = Color(hex: 0x3B82F6)
    static let both = Color(hex: 0xF97316)
    /// The reel's red inside a chart, as on the website.
    static let reelBar = Color(hex: 0xEF4444)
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

/// A whole in slices: a pie, a ring, or slices of one width whose length is the number.
struct Slices: View {
    enum Kind { case pie, ring, polar }
    var kind: Kind
    var parts: [Part]
    @State private var isIn = false
    @Environment(\.accessibilityReduceMotion) private var isCalm

    var body: some View {
        let total = max(1, parts.reduce(0) { $0 + $1.count }), steps = AxisSteps(parts.map(\.count).max() ?? 0), time = isIn || isCalm ? Arrival.chart : 0
        ZStack {
            if kind == .polar {
                ForEach(steps.all.dropFirst(), id: \.self) { step in
                    Circle().strokeBorder(.white.opacity(0.1)).frame(width: side * CGFloat(step) / CGFloat(steps.top), height: side * CGFloat(step) / CGFloat(steps.top))
                }
            }
            ForEach(Array(parts.enumerated()), id: \.offset) { place, part in
                let before = parts.prefix(place).reduce(0) { $0 + $1.count }
                let from = kind == .polar ? Double(place) / Double(parts.count) : Double(before) / Double(total)
                let to = kind == .polar ? Double(place + 1) / Double(parts.count) : Double(before + part.count) / Double(total)
                let slice = Slice(time: time, place: place, from: from, to: to, hole: kind == .ring ? 0.5 : 0, reach: kind == .polar ? Double(part.count) / Double(steps.top) : 1)
                slice.fill(part.color.opacity(kind == .polar ? 0.73 : 1))
                    .overlay { slice.stroke(kind == .polar ? part.color : .white.opacity(0.1), lineWidth: kind == .polar ? 1 : 0.5) }
                    .animation(time > 0 ? .linear(duration: Arrival.chart) : nil, value: time)
            }
        }
        .frame(width: side, height: side).frame(maxWidth: .infinity)
        .arrives($isIn, key: parts.map(\.count))
        .accessibilityHidden(true)
    }
    private var side: CGFloat { 188 }

    private nonisolated struct Slice: Shape {
        var time: Double
        var place: Int
        var from: Double, to: Double, hole: Double, reach: Double
        var animatableData: Double {
            get { time }
            set { time = newValue }
        }

        func path(in rect: CGRect) -> Path {
            let part = Arrival.part(time, place), radius = rect.width / 2 * part, center = CGPoint(x: rect.midX, y: rect.midY)
            guard part > 0, to > from, reach > 0 else { return Path() }
            let start = Angle.degrees(360 * from * part - 90), end = Angle.degrees(360 * to * part - 90)
            var path = Path()
            path.addArc(center: center, radius: radius * reach, startAngle: start, endAngle: end, clockwise: false)
            if hole > 0 { path.addArc(center: center, radius: radius * hole, startAngle: end, endAngle: start, clockwise: true) } else { path.addLine(to: center) }
            path.closeSubpath()
            return path
        }
    }
}

/// Finished and open work of everybody, on one axis for each person.
struct RadarChart: View {
    var names: [String]
    var sets: [(counts: [Int], color: Color, fill: Color)]
    @State private var isIn = false
    @Environment(\.accessibilityReduceMotion) private var isCalm

    var body: some View {
        let steps = AxisSteps(sets.flatMap(\.counts).max() ?? 0), time = isIn || isCalm ? Arrival.chart : 0
        GeometryReader { space in
            let center = CGPoint(x: space.size.width / 2, y: space.size.height / 2), radius = min(space.size.width / 2 - 62, space.size.height / 2 - 24)
            ZStack {
                Path { path in
                    for step in steps.all.dropFirst() {
                        path.addPath(Web(time: Arrival.chart, set: 0, shares: names.map { _ in Double(step) / Double(steps.top) }).path(in: box(center, radius)))
                    }
                    for place in names.indices {
                        path.move(to: center)
                        path.addLine(to: Web.point(center, radius, place, names.count))
                    }
                }
                .stroke(.white.opacity(0.1))
                ForEach(sets.indices, id: \.self) { set in
                    let web = Web(time: time, set: set, shares: sets[set].counts.map { Double($0) / Double(steps.top) })
                    ZStack {
                        web.fill(sets[set].fill)
                        web.stroke(sets[set].color, style: StrokeStyle(lineWidth: 2.5, lineJoin: .round))
                        Web(time: time, set: set, shares: web.shares, hasDots: true).fill(sets[set].color)
                    }
                    .frame(width: radius * 2, height: radius * 2).position(center)
                    .animation(time > 0 ? .linear(duration: Arrival.chart) : nil, value: time)
                }
                ForEach(names.indices, id: \.self) { place in
                    let spot = Web.point(center, radius + 12, place, names.count), side = spot.x - center.x
                    Text(names[place].sided).font(.viola(11, .regular, .caption2)).foregroundStyle(Color(hex: 0xD6D6D6)).lineLimit(1).minimumScaleFactor(0.7)
                        .frame(width: 74, alignment: abs(side) < 8 ? .center : side > 0 ? .leading : .trailing)
                        .position(x: spot.x + (abs(side) < 8 ? 0 : side > 0 ? 35 : -35), y: spot.y)
                }
            }
        }
        .frame(height: 240)
        .arrives($isIn, key: sets.map(\.counts))
        .accessibilityHidden(true)
    }

    private func box(_ center: CGPoint, _ radius: CGFloat) -> CGRect { CGRect(x: center.x - radius, y: center.y - radius, width: radius * 2, height: radius * 2) }

    private nonisolated struct Web: Shape {
        var time: Double
        var set: Int
        var shares: [Double]
        var hasDots = false
        var animatableData: Double {
            get { time }
            set { time = newValue }
        }

        static func point(_ center: CGPoint, _ radius: CGFloat, _ place: Int, _ count: Int) -> CGPoint {
            let angle = Double(place) / Double(max(1, count)) * 2 * .pi - .pi / 2
            return CGPoint(x: center.x + radius * cos(angle), y: center.y + radius * sin(angle))
        }

        func path(in rect: CGRect) -> Path {
            var path = Path()
            let center = CGPoint(x: rect.midX, y: rect.midY)
            let points = shares.enumerated().map { place, share in Self.point(center, rect.width / 2 * share * Arrival.part(time, place, set: set), place, shares.count) }
            if hasDots {
                for point in points { path.addEllipse(in: CGRect(x: point.x - 3, y: point.y - 3, width: 6, height: 6)) }
            } else if !points.isEmpty {
                path.addLines(points)
                path.closeSubpath()
            }
            return path
        }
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
