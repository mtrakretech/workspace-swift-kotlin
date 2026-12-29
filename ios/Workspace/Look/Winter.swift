import SwiftUI
import WorkspaceCore

/// The website's winter look: a blue night, snow on the cards and a small house. In December and the first week of January.
enum Winter {
    static let key = "snow"
    static func isSeason(_ day: Day = Day(at: .now)) -> Bool { day.month == 12 || (day.month == 1 && day.day <= 7) }

    static let text = Color(hex: 0xE8F6FF)
    static let quiet = Color(hex: 0xBBCEDD)
    static let line = Color(hex: 0xBCD9F0).opacity(0.21)
    static let panel = LinearGradient(colors: [Color(hex: 0xB0CFEB).opacity(0.12), Color(hex: 0x142332).opacity(0.2)], startPoint: .topLeading, endPoint: .bottomTrailing)
    static let inset = Color(hex: 0xBEDCF5).opacity(0.05)
    static let selected = LinearGradient(colors: [Color(hex: 0xEE5363), Color(hex: 0xB71E39)], startPoint: .topLeading, endPoint: .bottomTrailing)
}

extension EnvironmentValues {
    /// The Calendar and the parts beside it never have it, as on the website.
    @Entry var isWinter = false
}

/// The page behind everything.
struct Night: View {
    @Environment(\.isWinter) private var isWinter

    var body: some View {
        GeometryReader { space in
            if isWinter {
                RadialGradient(
                    stops: [.init(color: Color(hex: 0x121A23), location: 0), .init(color: Color(hex: 0x0D1218), location: 0.65), .init(color: Color(hex: 0x0F1821), location: 1)],
                    center: .top, startRadius: 0, endRadius: space.size.height)
            } else {
                Look.night
            }
        }
        .ignoresSafeArea()
    }
}

/// One bank of snow: high at the corner, thin towards the middle of the card.
private struct SnowBank: Shape {
    nonisolated func path(in rect: CGRect) -> Path {
        func point(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: rect.minX + rect.width * x / 100, y: rect.minY + rect.height * y / 100) }
        var path = Path()
        path.move(to: point(0, 100))
        let curves: [(CGFloat, CGFloat, CGFloat, CGFloat, CGFloat, CGFloat)] = [
            (1, 63, 7, 36, 17, 22), (25, 9, 34, 7, 43, 11), (53, 12, 57, 24, 68, 25), (83, 24, 94, 35, 100, 44),
            (93, 51, 84, 58, 73, 57), (61, 59, 59, 50, 47, 53), (36, 53, 32, 65, 23, 68), (11, 77, 5, 88, 0, 100)
        ]
        for (x1, y1, x2, y2, x, y) in curves { path.addCurve(to: point(x, y), control1: point(x1, y1), control2: point(x2, y2)) }
        path.closeSubpath()
        return path
    }
}

/// Snow lying on the upper corners of a card. The place gives neighbours different shares of it.
struct SnowCaps: View {
    var place: Int

    var body: some View {
        GeometryReader { space in
            let (left, right) = [(0.28, 0.23), (0.22, 0.31), (0.34, 0.18)][abs(place) % 3]
            let wide = min(120, max(40, space.size.width * left)), small = min(100, max(36, space.size.width * right))
            bank(wide, wide / 3.6).offset(x: -1, y: -wide / 3.6 * 0.28)
            bank(small, small / 3.2).scaleEffect(x: -1).offset(x: space.size.width - small + 1, y: -small / 3.2 * 0.28)
        }
        .allowsHitTesting(false).accessibilityHidden(true)
    }

    private func bank(_ width: CGFloat, _ height: CGFloat) -> some View {
        SnowBank().fill(
            LinearGradient(
                stops: [
                    .init(color: Color(hex: 0xFAFDFF), location: 0.12), .init(color: Color(hex: 0xEDF5FF), location: 0.38), .init(color: Color(hex: 0xC8DBEF), location: 0.64),
                    .init(color: Color(hex: 0x8EAECB), location: 0.86), .init(color: Color(hex: 0x7192B3), location: 1)
                ], startPoint: .top, endPoint: .bottom)
        ).frame(width: width, height: height)
    }
}

/// Falling snow. The system's own particle layer draws it, so it costs the app nothing while lists scroll.
struct Snowfall: UIViewRepresentable {
    func makeUIView(context: Context) -> SnowView { SnowView() }
    func updateUIView(_ view: SnowView, context: Context) {}

    final class SnowView: UIView {
        override class var layerClass: AnyClass { CAEmitterLayer.self }

        override init(frame: CGRect) {
            super.init(frame: frame)
            isUserInteractionEnabled = false
            isAccessibilityElement = false
            guard let snow = layer as? CAEmitterLayer else { return }
            snow.emitterShape = .line
            snow.renderMode = .unordered
            snow.emitterCells = [cell(Self.dot, rate: 1.1, scale: 0.35, range: 0.28), cell(Self.star, rate: 0.32, scale: 0.6, range: 0.3)]
            // It has been snowing for a while when the app opens.
            snow.beginTime = CACurrentMediaTime() - 25
        }

        required init?(coder: NSCoder) { nil }

        override func layoutSubviews() {
            super.layoutSubviews()
            guard let snow = layer as? CAEmitterLayer else { return }
            snow.emitterPosition = CGPoint(x: bounds.midX, y: -20)
            snow.emitterSize = CGSize(width: bounds.width, height: 1)
        }

        private func cell(_ picture: UIImage, rate: Float, scale: CGFloat, range: CGFloat) -> CAEmitterCell {
            let cell = CAEmitterCell()
            cell.contents = picture.cgImage
            cell.contentsScale = picture.scale
            cell.birthRate = rate
            cell.lifetime = 32
            cell.velocity = 46
            cell.velocityRange = 22
            cell.emissionLongitude = .pi
            cell.emissionRange = .pi / 14
            cell.spinRange = 0.5
            cell.scale = scale
            cell.scaleRange = range
            cell.color = UIColor(red: 0.89, green: 0.94, blue: 0.98, alpha: 0.5).cgColor
            cell.alphaRange = 0.35
            return cell
        }

        private static let dot = UIGraphicsImageRenderer(size: CGSize(width: 14, height: 14)).image { context in
            UIColor.white.setFill()
            context.cgContext.fillEllipse(in: CGRect(x: 1, y: 1, width: 12, height: 12))
        }

        private static let star = UIGraphicsImageRenderer(size: CGSize(width: 24, height: 24)).image { context in
            let pen = context.cgContext
            pen.translateBy(x: 12, y: 12)
            pen.setStrokeColor(UIColor.white.cgColor)
            pen.setLineCap(.round)
            pen.setLineWidth(1.6)
            for _ in 0 ..< 6 {
                pen.rotate(by: .pi / 3)
                pen.move(to: .zero)
                pen.addLine(to: CGPoint(x: 0, y: -10))
                for side in [-3.0, 3.0] {
                    pen.move(to: CGPoint(x: 0, y: -6))
                    pen.addLine(to: CGPoint(x: side, y: -9))
                }
            }
            pen.strokePath()
        }
    }
}

/// A picture of our own site that is not in this repository.
struct SitePicture: View {
    var path: String
    var side: CGFloat
    @State private var picture: UIImage?
    @Environment(\.displayScale) private var scale

    var body: some View {
        ZStack { if let picture { Image(uiImage: picture).resizable().scaledToFit().transition(.opacity) } }
            .animation(.smooth, value: picture == nil)
            .task(id: path) { picture = await Pictures.shared.picture(path, side: side * scale) }
            .allowsHitTesting(false).accessibilityHidden(true)
    }
}

/// The hills, the tree and the house at the bottom of the page.
struct WinterHills: View {
    var body: some View {
        GeometryReader { space in
            // On a tablet the hills are narrower than the page, so they end softly.
            let height = min(space.size.width / 3, 144), isWhole = height * 3 >= space.size.width
            SitePicture(path: "/seasonal/uploaded-winter-landscape.webp", side: 600)
                .frame(width: height * 3, height: height)
                .mask {
                    LinearGradient(
                        stops: [
                            .init(color: isWhole ? .black : .clear, location: 0), .init(color: .black, location: 0.14), .init(color: .black, location: 0.86),
                            .init(color: isWhole ? .black : .clear, location: 1)
                        ], startPoint: .leading, endPoint: .trailing)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottom)
        }
        .ignoresSafeArea().allowsHitTesting(false)
    }
}
