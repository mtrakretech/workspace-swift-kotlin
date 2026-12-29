import SwiftUI

/// The logo of Viola in one colour, drawn from the website's own shape. `ViolaFace` is only for Viola AI.
nonisolated struct ViolaLogo: Shape {
    static let ratio: CGFloat = 520.04 / 418.21

    func path(in rect: CGRect) -> Path {
        let scale = min(rect.width / 520.04, rect.height / 418.21)
        func points(_ all: [(CGFloat, CGFloat)]) -> [CGPoint] { all.map { CGPoint(x: rect.midX + ($0.0 - 260.02) * scale, y: rect.midY + ($0.1 - 209.1) * scale) } }
        var path = Path()
        path.addLines(
            points([
                (520.04, 43.31), (520.04, 251.65), (261.06, 418.21), (0, 251.65), (0, 43.31), (123.41, 124.32), (123.41, 195.62), (261.06, 285.42), (397.6, 195.62), (397.6, 124.32)
            ]))
        path.closeSubpath()
        path.addLines(points([(397.6, 0.02), (397.6, 124.32), (261.06, 214.68), (123.41, 124.32), (123.41, 0), (261.06, 86.62)]))
        path.closeSubpath()
        return path
    }
}
