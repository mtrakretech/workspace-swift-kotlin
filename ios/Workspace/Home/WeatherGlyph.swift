import SwiftUI
import WorkspaceCore

/// The website's own weather icons with their movement, drawn on a field of 48 by 48.
struct WeatherGlyph: View {
    var sky: Sky
    var isDay = true
    var size: CGFloat
    var isMoving = false
    /// How far a cloud drifts to each side. The large icon goes further, or nobody would see it move.
    var drift: CGFloat = 0.8
    @Environment(\.accessibilityReduceMotion) private var isCalm

    private nonisolated static let cloud = Outline("M14 37a9 9 0 0 1-1.2-17.9A12 12 0 0 1 36 17.5 9.8 9.8 0 0 1 35 37Z")
    private nonisolated static let moon = Outline("M22 8a16.5 16.5 0 1 0 18 22A14 14 0 0 1 22 8Z")
    private nonisolated static let bolt = Outline("m26 25-7 10.5h5L21.5 45l9-12.5H25l3.5-7.5Z")
    private nonisolated static let mist = Outline("M10 37h24M16 42.5h22")
    private nonisolated static let flake = Outline("M0 0v5.2m-2.25-3.9l4.5 2.6m0-2.6l-4.5 2.6")
    private nonisolated static let wind = ["M6 19h23a5.5 5.5 0 1 0-5.2-7.3", "M6 27h31a5 5 0 1 1-4.7 6.7", "M6 35h15a4.5 4.5 0 1 1-4.2 6"].map { Outline($0) }

    var body: some View {
        // The website turns its sun in 30 steps a second too.
        TimelineView(.animation(minimumInterval: 1 / 30, paused: !isMoving || isCalm)) { now in
            Canvas { context, space in Self.draw(sky, isDay, isCalm ? nil : now.date.timeIntervalSinceReferenceDate, drift, in: context, space) }
        }
        // A little room around the field, so nothing that moves is cut.
        .frame(width: size * 52 / 48, height: size * 52 / 48).padding(-size * 2 / 48).accessibilityHidden(true)
    }

    /// Without a time everything rests in its place.
    private nonisolated static func draw(_ sky: Sky, _ isDay: Bool, _ time: Double?, _ drift: CGFloat, in canvas: GraphicsContext, _ space: CGSize) {
        var context = canvas
        let scale = space.width / 52, field = CGRect(x: 0, y: 0, width: 48, height: 48)
        context.scaleBy(x: scale, y: scale)
        context.translateBy(x: 2, y: 2)

        /// Where a movement of so many seconds is now, from 0 to 1.
        func part(_ seconds: Double, ahead: Double = 0) -> Double? { time.map { (($0 + ahead) / seconds).truncatingRemainder(dividingBy: 1) } }
        /// From side to side and back, slower at the ends.
        func swing(_ seconds: Double, ahead: Double = 0, by width: CGFloat = 0.8) -> CGFloat { part(seconds, ahead: ahead).map { -cos($0 * 2 * .pi) * width } ?? 0 }
        func moved(_ x: CGFloat, _ y: CGFloat = 0, _ draw: (GraphicsContext) -> Void) {
            var inner = context
            inner.translateBy(x: x, y: y)
            draw(inner)
        }
        func fade(_ top: UInt32, _ bottom: UInt32, _ from: CGFloat, _ to: CGFloat) -> GraphicsContext.Shading {
            .linearGradient(Gradient(colors: [Color(hex: top), Color(hex: bottom)]), startPoint: CGPoint(x: 0, y: from), endPoint: CGPoint(x: 0, y: to))
        }
        func round(_ width: CGFloat) -> StrokeStyle { StrokeStyle(lineWidth: width, lineCap: .round, lineJoin: .round) }

        func sun(_ x: CGFloat, _ y: CGFloat, _ radius: CGFloat) {
            var rays = Path()
            for turn in 0 ..< 8 {
                let angle = (Double(turn) / 8 + (part(24) ?? 0)) * 2 * .pi
                rays.move(to: CGPoint(x: x + sin(angle) * (radius + 4), y: y - cos(angle) * (radius + 4)))
                rays.addLine(to: CGPoint(x: x + sin(angle) * (radius + 7.6), y: y - cos(angle) * (radius + 7.6)))
            }
            context.stroke(rays, with: .color(Color(hex: 0xFFC53D)), style: round(2.6))
            context.fill(Path(ellipseIn: CGRect(x: x - radius, y: y - radius, width: 2 * radius, height: 2 * radius)), with: fade(0xFFDF70, 0xFFAD1F, y - radius, y + radius))
        }
        func cloud(_ isDark: Bool = false, _ context: GraphicsContext) {
            context.fill(Self.cloud.path(in: field, field: 48), with: isDark ? fade(0xB3C0CE, 0x65778B, 7, 37) : fade(0xF5F9FC, 0xA9BBCA, 7, 37))
        }
        /// Rain and snow fall eleven steps and are only seen in between.
        func falling(_ seconds: Double, _ places: [(x: CGFloat, ahead: Double)], _ draw: (GraphicsContext) -> Void) {
            for place in places {
                let part = part(seconds, ahead: place.ahead)
                var inner = context
                inner.opacity = part.map { min(1, $0 / 0.25, (1 - $0) / 0.35) } ?? 1
                inner.translateBy(x: place.x, y: 34 + (part.map { -5 + 11 * $0 } ?? 0))
                draw(inner)
            }
        }
        func rain(_ places: [(CGFloat, Double)]) {
            var drop = Path()
            drop.move(to: .zero)
            drop.addLine(to: CGPoint(x: -1.5, y: 5))
            falling(1.3, places) { $0.stroke(drop, with: .color(Color(hex: 0x58B4FF)), style: round(2.6)) }
        }

        switch sky {
        case .clear: if isDay { sun(24, 24, 10) } else { context.fill(moon.path(in: field, field: 48), with: .color(Color(hex: 0xE5EDF7))) }
        case .partlyCloudy:
            if isDay {
                sun(18, 17, 7.5)
            } else {
                var small = context
                small.translateBy(x: 2, y: 0)
                small.scaleBy(x: 0.62, y: 0.62)
                small.fill(moon.path(in: field, field: 48), with: .color(Color(hex: 0xE5EDF7)))
            }
            moved(8.5 + swing(6, by: drift), 10) { inner in
                var small = inner
                small.scaleBy(x: 0.86, y: 0.86)
                cloud(false, small)
            }
        case .cloudy: moved(swing(6, by: drift)) { cloud(false, $0) }
        case .fog:
            moved(swing(5, by: drift)) { $0.stroke(mist.path(in: field, field: 48), with: .color(Color(hex: 0xB8CBD6)), style: round(2.4)) }
            moved(0, -5) { cloud(false, $0) }
        case .drizzle, .rain:
            rain([(15, 0), (24.5, 0.5), (34, 0.95)])
            moved(0, -5) { cloud(true, $0) }
        case .thunder:
            rain([(14, 0), (35, 0.5)])
            moved(0, -5) { cloud(true, $0) }
            // Two short flickers in 3.2 seconds.
            let flash = part(3.2).map { part in max(0, 1 - min(abs(part - 0.64), abs(part - 0.72)) / 0.04) } ?? 0
            context.opacity = 1 - 0.75 * flash
            context.fill(bolt.path(in: field, field: 48), with: .color(Color(hex: 0xFFD34D)))
        case .snow:
            let place = CGRect(x: 0, y: 0, width: 48, height: 48)
            falling(2.8, [(15, 0), (24.5, 1.1), (34, 2)]) { $0.stroke(flake.path(in: place, field: 48), with: .color(Color(hex: 0xD8F0FF)), style: round(1.7)) }
            moved(0, -5) { cloud(false, $0) }
        case .wind:
            for (index, line) in wind.enumerated() {
                moved(swing(3, ahead: Double(index), by: drift)) { $0.stroke(line.path(in: field, field: 48), with: .color(Color(hex: 0xB8CBD6)), style: round(2.8)) }
            }
        case .unknown:
            context.stroke(Self.cloud.path(in: field, field: 48), with: .color(Look.quiet), style: round(2.6))
            var slash = Path()
            slash.move(to: CGPoint(x: 9, y: 9))
            slash.addLine(to: CGPoint(x: 40, y: 41))
            context.stroke(slash, with: .color(Look.quiet), style: round(2.6))
        }
    }
}
