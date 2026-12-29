import SwiftUI
import WorkspaceCore

/// The website's own weather icons, drawn on a field of 48 by 48.
struct WeatherGlyph: View {
    var sky: Sky
    var isDay = true
    var size: CGFloat

    private nonisolated static let cloud = Outline("M14 37a9 9 0 0 1-1.2-17.9A12 12 0 0 1 36 17.5 9.8 9.8 0 0 1 35 37Z")
    private static let moon = Outline("M22 8a16.5 16.5 0 1 0 18 22A14 14 0 0 1 22 8Z")
    private static let bolt = Outline("m26 25-7 10.5h5L21.5 45l9-12.5H25l3.5-7.5Z")
    private static let mist = Outline("M10 37h24M16 42.5h22")
    private static let wind = Outline("M6 19h23a5.5 5.5 0 1 0-5.2-7.3M6 27h31a5 5 0 1 1-4.7 6.7M6 35h15a4.5 4.5 0 1 1-4.2 6")

    var body: some View {
        Canvas { context, space in
            let place = CGRect(origin: .zero, size: space), scale = min(space.width, space.height) / 48
            func draw(_ outline: Outline, _ shading: GraphicsContext.Shading, move: CGSize = .zero, by factor: CGFloat = 1) {
                let change = CGAffineTransform(translationX: move.width * scale, y: move.height * scale).scaledBy(x: factor, y: factor)
                context.fill(outline.path(in: place, field: 48).applying(change), with: shading)
            }
            func line(_ outline: Outline, _ color: Color, _ width: CGFloat) {
                context.stroke(outline.path(in: place, field: 48), with: .color(color), style: StrokeStyle(lineWidth: width * scale, lineCap: .round, lineJoin: .round))
            }
            func fade(_ top: UInt32, _ bottom: UInt32, _ from: CGFloat, _ to: CGFloat) -> GraphicsContext.Shading {
                .linearGradient(Gradient(colors: [Color(hex: top), Color(hex: bottom)]), startPoint: CGPoint(x: 0, y: from * scale), endPoint: CGPoint(x: 0, y: to * scale))
            }
            func sun(_ x: CGFloat, _ y: CGFloat, _ radius: CGFloat) {
                for turn in stride(from: 0.0, to: 360, by: 45) {
                    let angle = turn * .pi / 180
                    var ray = Path()
                    ray.move(to: CGPoint(x: (x + sin(angle) * (radius + 4)) * scale, y: (y - cos(angle) * (radius + 4)) * scale))
                    ray.addLine(to: CGPoint(x: (x + sin(angle) * (radius + 7.6)) * scale, y: (y - cos(angle) * (radius + 7.6)) * scale))
                    context.stroke(ray, with: .color(Color(hex: 0xFFC53D)), style: StrokeStyle(lineWidth: 2.6 * scale, lineCap: .round))
                }
                context.fill(
                    Path(ellipseIn: CGRect(x: (x - radius) * scale, y: (y - radius) * scale, width: 2 * radius * scale, height: 2 * radius * scale)),
                    with: fade(0xFFDF70, 0xFFAD1F, y - radius, y + radius))
            }
            func falling(_ dark: Bool) { draw(Self.cloud, dark ? fade(0xB3C0CE, 0x65778B, 5, 32) : fade(0xF5F9FC, 0xA9BBCA, 5, 32), move: CGSize(width: 0, height: -5)) }
            func drops(_ places: [CGFloat]) { for x in places { line(Outline("M\(x) 34l-1.5 5"), Color(hex: 0x58B4FF), 2.6) } }

            switch sky {
            case .clear: if isDay { sun(24, 24, 10) } else { draw(Self.moon, .color(Color(hex: 0xE5EDF7))) }
            case .partlyCloudy:
                if isDay { sun(18, 17, 7.5) } else { draw(Self.moon, .color(Color(hex: 0xE5EDF7)), move: CGSize(width: 2, height: 0), by: 0.62) }
                draw(Self.cloud, fade(0xF5F9FC, 0xA9BBCA, 18, 42), move: CGSize(width: 8.5, height: 10), by: 0.86)
            case .cloudy: draw(Self.cloud, fade(0xF5F9FC, 0xA9BBCA, 10, 37))
            case .fog:
                line(Self.mist, Color(hex: 0xB8CBD6), 2.4)
                falling(false)
            case .drizzle: drops([19, 30]); falling(true)
            case .rain: drops([15, 24.5, 34]); falling(true)
            case .thunder:
                drops([14, 35])
                falling(true)
                draw(Self.bolt, .color(Color(hex: 0xFFD34D)))
            case .snow:
                for x in [15.0, 24.5, 34] { line(Outline("M\(x) 34v5.2m-2.25-3.9l4.5 2.6m0-2.6l-4.5 2.6"), Color(hex: 0xD8F0FF), 1.7) }
                falling(false)
            case .wind: line(Self.wind, Color(hex: 0xB8CBD6), 2.8)
            }
        }
        .frame(width: size, height: size).accessibilityHidden(true)
    }
}
