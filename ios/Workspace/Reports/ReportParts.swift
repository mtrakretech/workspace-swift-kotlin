import Charts
import SwiftUI
import WorkspaceCore

/// Designs and reels day by day. A finger on it reads one day.
struct TimelineChart: View {
    var points: [ReportPage.Point]
    @State private var read: Date?
    @State private var isIn = false
    @Environment(\.accessibilityReduceMotion) private var isCalm

    var body: some View {
        let shown = read.flatMap { date in points.min { abs($0.day.start.timeIntervalSince(date)) < abs($1.day.start.timeIntervalSince(date)) } }
        let steps = AxisSteps(points.map { max($0.designs, $0.reels) }.max() ?? 0)
        VStack(alignment: .leading, spacing: 10) {
            Text(shown.map { "\(Clock.shortDay($0.day.start)): \($0.designs) designs, \($0.reels) reels" } ?? "Hold a day to read it")
                .font(.small).foregroundStyle(shown == nil ? Look.faint : .white).contentTransition(.opacity)
            Chart {
                // They hold the axes and speak for VoiceOver. The lines that are seen draw themselves behind.
                ForEach(points, id: \.day) { point in
                    LineMark(x: .value("Day", point.day.start), y: .value("Designs", point.designs), series: .value("Kind", "Designs"))
                    LineMark(x: .value("Day", point.day.start), y: .value("Reels", point.reels), series: .value("Kind", "Reels"))
                }
                .foregroundStyle(.clear)
                if let shown {
                    RuleMark(x: .value("Day", shown.day.start)).foregroundStyle(Look.quiet).lineStyle(StrokeStyle(lineWidth: 1))
                    PointMark(x: .value("Day", shown.day.start), y: .value("Designs", shown.designs)).foregroundStyle(Look.designBar).symbolSize(90)
                    PointMark(x: .value("Day", shown.day.start), y: .value("Reels", shown.reels)).foregroundStyle(Look.reelBar).symbolSize(90)
                }
            }
            .chartXSelection(value: $read)
            .chartXScale(domain: points[0].day.start ... points[points.count - 1].day.start)
            .chartYScale(domain: 0 ... steps.top)
            .chartXAxis {
                AxisMarks(values: .automatic(desiredCount: 4)) { value in
                    AxisGridLine().foregroundStyle(.white.opacity(0.05))
                    AxisValueLabel { if let date = value.as(Date.self) { Text(Clock.shortDay(date)).font(.viola(10, .regular, .caption2)).foregroundStyle(Look.quiet) } }
                }
            }
            .chartYAxis {
                AxisMarks(position: .leading, values: steps.all) { value in
                    AxisGridLine().foregroundStyle(.white.opacity(0.05))
                    AxisValueLabel { if let count = value.as(Int.self) { Text("\(count)").font(.viola(10, .regular, .caption2)).foregroundStyle(Look.quiet) } }
                }
            }
            .chartBackground { chart in
                GeometryReader { space in
                    if let plot = chart.plotFrame.map({ space[$0] }) {
                        ZStack {
                            wave(points.map(\.designs), steps.top, 0, Look.designBar)
                            wave(points.map(\.reels), steps.top, 1, Look.reelBar)
                        }
                        .frame(width: plot.width, height: plot.height).offset(x: plot.minX, y: plot.minY)
                    }
                }
                .accessibilityHidden(true)
            }
            .frame(height: 200)
            .arrives($isIn, key: points.map { [$0.designs, $0.reels] })
            .sensoryFeedback(.selection, trigger: shown?.day)
        }
    }

    private func wave(_ counts: [Int], _ top: Int, _ set: Int, _ color: Color) -> some View {
        let time = isIn || isCalm ? Arrival.chart : 0, shares = counts.map { Double($0) / Double(top) }
        return ZStack {
            Wave(time: time, set: set, shares: shares, kind: .area).fill(color.opacity(0.1))
            Wave(time: time, set: set, shares: shares, kind: .line).stroke(color, style: StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round))
            Wave(time: time, set: set, shares: shares, kind: .dots).fill(color)
        }
        .animation(time > 0 ? .linear(duration: Arrival.chart) : nil, value: time)
    }
}
