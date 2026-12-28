import Charts
import SwiftUI
import WorkspaceCore

/// One stretch of a bar. A color means the same thing on every screen: yellow is a design, red a reel, green is done.
struct Part: Identifiable {
    var name: String
    var count = 0
    var color: Color
    var id: String { name }
}

extension Look {
    static let edited = Color(hex: 0x3B82F6)
    static let both = Color(hex: 0x8B7CF6)
}

/// Parts of one whole, side by side. What is left of the total stays empty.
struct SplitBar: View {
    var parts: [Part]
    var total: Int
    var height: CGFloat = 10
    @State private var growth = 0.0
    @Environment(\.accessibilityReduceMotion) private var isCalm

    var body: some View {
        GeometryReader { space in
            let shown = parts.filter { $0.count > 0 }
            let whole = max(total, shown.reduce(0) { $0 + $1.count }, 1)
            let room = space.size.width - CGFloat(max(0, shown.count - 1)) * 2
            HStack(spacing: 2) {
                ForEach(shown) { part in Capsule().fill(part.color).frame(width: max(height / 2, room * CGFloat(part.count) / CGFloat(whole) * growth)) }
                Capsule().fill(.white.opacity(0.08))
            }
            .frame(width: space.size.width, alignment: .leading).clipped()
        }
        .frame(height: height)
        .onAppear { withAnimation(isCalm ? nil : .smooth(duration: 0.6)) { growth = 1 } }
        .accessibilityElement().accessibilityLabel(parts.map { "\($0.count) \($0.name.lowercased())" }.joined(separator: ", ") + ", of \(total)")
    }
}

struct Legend: View {
    var parts: [Part]
    var hasCounts = false

    var body: some View {
        FlowRow(spacing: 16, line: 6) {
            ForEach(parts) { part in
                HStack(spacing: 7) {
                    Circle().fill(part.color).frame(width: 9, height: 9)
                    Text(part.name).foregroundStyle(Look.quiet)
                    if hasCounts { Text("\(part.count)") }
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

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize { arrange(subviews, in: proposal.width ?? .infinity).size }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for (view, place) in zip(subviews, arrange(subviews, in: bounds.width).places) {
            view.place(at: CGPoint(x: bounds.minX + place.x, y: bounds.minY + place.y), anchor: .topLeading, proposal: ProposedViewSize(width: bounds.width, height: nil))
        }
    }

    private func arrange(_ views: Subviews, in width: CGFloat) -> (places: [CGPoint], size: CGSize) {
        var places: [CGPoint] = [], x: CGFloat = 0, y: CGFloat = 0, high: CGFloat = 0, wide: CGFloat = 0
        for view in views {
            let size = view.sizeThatFits(ProposedViewSize(width: width == .infinity ? nil : width, height: nil))
            if x > 0, x + size.width > width { (x, y, high) = (0, y + high + line, 0) }
            places.append(CGPoint(x: x, y: y))
            (x, high, wide) = (x + size.width + spacing, max(high, size.height), max(wide, x + size.width))
        }
        return (places, CGSize(width: wide, height: y + high))
    }
}

/// Designs and reels day by day. A finger on it reads one day.
struct TimelineChart: View {
    var points: [ReportPage.Point]
    @State private var read: Date?

    var body: some View {
        let shown = read.flatMap { date in points.min { abs($0.day.start.timeIntervalSince(date)) < abs($1.day.start.timeIntervalSince(date)) } }
        VStack(alignment: .leading, spacing: 10) {
            Text(shown.map { "\(Clock.shortDay($0.day.start)): \($0.designs) designs, \($0.reels) reels" } ?? "Hold a day to read it")
                .font(.note).foregroundStyle(shown == nil ? Look.faint : .white).contentTransition(.opacity)
            Chart {
                ForEach(points, id: \.day) { point in
                    LineMark(x: .value("Day", point.day.start), y: .value("Designs", point.designs), series: .value("Kind", "Designs")).foregroundStyle(Look.design)
                    LineMark(x: .value("Day", point.day.start), y: .value("Reels", point.reels), series: .value("Kind", "Reels")).foregroundStyle(Look.reel)
                }
                .lineStyle(StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round))
                if let shown {
                    RuleMark(x: .value("Day", shown.day.start)).foregroundStyle(Look.quiet).lineStyle(StrokeStyle(lineWidth: 1))
                    PointMark(x: .value("Day", shown.day.start), y: .value("Designs", shown.designs)).foregroundStyle(Look.design).symbolSize(90)
                    PointMark(x: .value("Day", shown.day.start), y: .value("Reels", shown.reels)).foregroundStyle(Look.reel).symbolSize(90)
                }
            }
            .chartXSelection(value: $read)
            .chartXAxis {
                AxisMarks(values: .automatic(desiredCount: 4)) { value in
                    AxisValueLabel { if let date = value.as(Date.self) { Text(Clock.shortDay(date)).font(.small).foregroundStyle(Look.faint) } }
                }
            }
            .chartYAxis {
                AxisMarks(position: .leading, values: .automatic(desiredCount: 3)) { value in
                    AxisGridLine().foregroundStyle(.white.opacity(0.08))
                    AxisValueLabel { if let count = value.as(Int.self) { Text("\(count)").font(.small).foregroundStyle(Look.faint) } }
                }
            }
            .frame(height: 180)
            .sensoryFeedback(.selection, trigger: shown?.day)
        }
    }
}
