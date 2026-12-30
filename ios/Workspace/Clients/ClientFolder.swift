import SwiftUI
import WorkspaceCore

/// The website's folder and its times: the flap leans further, a sheet comes up, and the labels fly out one after the other.
enum FolderMotion {
    static let out = Animation.timingCurve(0.23, 1, 0.32, 1, duration: 0.52)
    static let back = Animation.timingCurve(0.23, 1, 0.32, 1, duration: 0.312)
    /// Each name flies on its own, a moment after the one before, and lands softly.
    static func label(_ turn: Int) -> Animation { .spring(duration: 0.55, bounce: 0.24).delay(0.05 + Double(turn) * 0.05) }
    static func labelBack(_ turn: Int) -> Animation { .smooth(duration: 0.26).delay(Double(turn) * 0.02) }
}

/// Leans something around its lower edge, seen from the website's distance.
private nonisolated struct Lean: GeometryEffect {
    /// Above zero the upper edge goes away from the eye, under zero it comes nearer.
    var degrees: Double
    var distance: CGFloat
    var animatableData: Double {
        get { degrees }
        set { degrees = newValue }
    }

    func effectValue(size: CGSize) -> ProjectionTransform {
        let angle = degrees * .pi / 180
        var lean = ProjectionTransform()
        lean.m22 = cos(angle)
        lean.m23 = -sin(angle) / distance
        return ProjectionTransform(CGAffineTransform(translationX: -size.width / 2, y: -size.height)).concatenating(lean)
            .concatenating(ProjectionTransform(CGAffineTransform(translationX: size.width / 2, y: size.height)))
    }
}

/// The back plate with its tab.
private nonisolated struct FolderBack: Shape {
    var tab: CGFloat
    var radius: CGFloat

    func path(in rect: CGRect) -> Path {
        let plate = CGRect(x: 0, y: tab, width: rect.width, height: rect.height - tab)
        return Path(roundedRect: plate, cornerRadius: radius, style: .circular)
            .union(
                Path(roundedRect: CGRect(x: 0, y: 0, width: rect.width * 0.42, height: tab + radius), cornerRadii: .init(topLeading: radius, topTrailing: radius), style: .circular)
            )
    }
}

struct ClientFolder<Menu: View>: View {
    var client: Client
    var sections: [ClientSection]
    var unread: Int
    var isOpen: Bool
    var open: () -> Void
    var choose: (ClientSection) -> Void
    @ViewBuilder var menu: Menu
    /// Labels are only made for a folder that opens. A list of many clients holds none of them.
    @State private var hasLabels = false
    @Environment(\.accessibilityReduceMotion) private var isCalm

    var body: some View {
        Button(action: open) {
            // Every length grows with the folder, which is 136 wide on the website's phone page.
            Color.clear.aspectRatio(136 / (14 + 136 * 0.74), contentMode: .fit).overlay { GeometryReader { paper($0.size) } }
                .contentShape(.rect(cornerRadius: 16)).contentShape(.contextMenuPreview, .rect(cornerRadius: 16))
        }
        .buttonStyle(.press)
        .contextMenu { menu }
        .accessibilityLabel(client.name)
        .accessibilityValue([used, unread > 0 ? "\(unread) unread" : ""].filter { !$0.isEmpty }.joined(separator: ", "))
        .accessibilityActions { ForEach(sections) { section in Button(section.rawValue) { choose(section) } } }
        .overlay(alignment: .top) {
            if hasLabels {
                GeometryReader { room in
                    FolderLabels(
                        // An empty client shows all of them, so that something can be put in.
                        sections: sections.isEmpty ? ClientSection.allCases : sections, isOpen: isOpen, choose: choose,
                        middle: room.frame(in: .scrollView).midX, width: room.bounds(of: .scrollView)?.width ?? 0, top: room.frame(in: .global).minY + 16
                    )
                    .padding(.top, 16).frame(maxWidth: .infinity)
                }
            }
        }
        .overlay(alignment: .topTrailing) { Unread(count: unread).padding(2).allowsHitTesting(false).accessibilityHidden(true) }
        .padding(.horizontal, 6)
        .task(id: isOpen) {
            if isOpen { return hasLabels = true }
            guard hasLabels else { return }
            try? await Task.sleep(for: .milliseconds(520))
            if !Task.isCancelled { hasLabels = false }
        }
    }

    private var used: String { sections.isEmpty ? "Empty" : sections.count == 1 ? "1 folder in use" : "\(sections.count) folders in use" }

    private func paper(_ size: CGSize) -> some View {
        let unit = size.width / 136, height = size.width * 0.74, radius = 14 * unit
        let color = client.isActive ? Color(server: client.primaryColor) ?? Color(hex: 0x303036) : Color(hex: 0x303036)
        let front = color.mix(with: Color(hex: 0x202127), by: 0.55, in: .device)
        let isUp = isOpen && !isCalm
        return ZStack(alignment: .topLeading) {
            FolderBack(tab: 14 * unit, radius: radius).fill(color).modifier(Lean(degrees: 8, distance: 600 * unit))
            PeekingLogo(client: client, size: 40 * unit)
                .rotationEffect(.degrees(isUp ? -5 : 0)).offset(x: 9 * unit, y: (isUp ? 26 : 19) * unit)
                .animation(isOpen ? FolderMotion.out : FolderMotion.back, value: isUp)
            RoundedRectangle(cornerRadius: 6 * unit).fill(Color(hex: 0xF5F5F5)).frame(width: size.width * 0.84, height: height * 0.5)
                .animation(.easeInOut(duration: isOpen ? 0.2 : 0.312)) { $0.opacity(isOpen ? 1 : 0) }
                .animation(isOpen ? FolderMotion.out : FolderMotion.back) { $0.offset(y: isOpen || isCalm ? 0 : 10 * unit) }
                .offset(x: size.width * 0.08, y: 14 * unit + height * 0.1)
            RoundedRectangle(cornerRadius: radius)
                .fill(
                    LinearGradient(
                        stops: [.init(color: front.mix(with: .white, by: 0.08, in: .device), location: 0), .init(color: front, location: 0.6)], startPoint: .top, endPoint: .bottom)
                )
                .shadow(color: .black.opacity(0.28), radius: 12 * unit, y: -10 * unit)
                .overlay(alignment: .bottom) {
                    Paragraph(client.name).font(.viola(15, .medium)).foregroundStyle(Color(hex: 0xF5F5F5)).lineLimit(3).minimumScaleFactor(0.7)
                        .padding(.horizontal, 16 * unit).padding(.top, 8 * unit).padding(.bottom, 28 * unit)
                }
                .frame(width: size.width, height: height * 0.76)
                .modifier(Lean(degrees: isUp ? -34 : -16, distance: 600 * unit)).animation(FolderMotion.out, value: isUp)
                .offset(y: size.height - height * 0.76)
        }
        .dynamicTypeSize(...DynamicTypeSize.accessibility1)
    }
}

/// The logo behind the flap: whole, at the upper edge of its place so a wide one is not hidden.
private struct PeekingLogo: View {
    var client: Client
    var size: CGFloat
    @State private var picture: UIImage?
    @Environment(\.displayScale) private var scale

    var body: some View {
        ZStack(alignment: .top) {
            if let picture {
                Image(uiImage: picture).resizable().scaledToFit()
            } else {
                Text(client.name.prefix(1).uppercased()).font(.system(size: size * 0.5, weight: .bold)).foregroundStyle(Look.cream)
            }
        }
        .frame(width: size, height: size, alignment: .top)
        .task(id: client.logoUrl) { picture = await Pictures.shared.picture(client.logoUrl, side: size * scale) }
    }
}

/// The names of the filled folders. They fly out of the folder one by one and stay there. Each one opens its part of the client.
private struct FolderLabels: View {
    var sections: [ClientSection]
    var isOpen: Bool
    var choose: (ClientSection) -> Void
    /// Where the folder was when it opened: its middle, the width of the page, and how far down the screen the labels begin.
    @State var middle: CGFloat
    @State var width: CGFloat
    @State var top: CGFloat
    @State private var isOut = false
    @Environment(\.accessibilityReduceMotion) private var isCalm

    var body: some View {
        let spots = spots(sections.map { ($0.rawValue as NSString).size(withAttributes: [.font: Self.font]).width + 28 })
        ZStack(alignment: .top) {
            ForEach(Array(sections.enumerated()), id: \.element) { place, section in label(section, place, spots[place]) }
        }
        // They take no room, so the folder stays as large as it is.
        .frame(width: 0, height: 0, alignment: .top)
        .allowsHitTesting(isOpen).accessibilityHidden(true)
        .onAppear { isOut = isOpen }
        .onChange(of: isOpen) { isOut = isOpen }
    }

    private func label(_ section: ClientSection, _ place: Int, _ spot: CGPoint) -> some View {
        let isThere = isOut || isCalm
        return Button {
            choose(section)
        } label: {
            Text(section.rawValue).font(Font(Self.font)).foregroundStyle(Color(hex: 0x18181B)).fixedSize().padding(.horizontal, 14).frame(height: 34)
                .background(Color(hex: 0xF5F5F5), in: .capsule).contentShape(.rect.inset(by: -5))
        }
        .buttonStyle(.press)
        // The highest one leaves first and goes back last, so none flies through another.
        .rotationEffect(.degrees(isThere ? Self.tilt(place) : 0)).scaleEffect(isThere ? 1 : 0.5).offset(x: isThere ? spot.x : 0, y: isThere ? spot.y : 40)
        .animation(isOut ? FolderMotion.label(sections.count - 1 - place) : FolderMotion.labelBack(place), value: isOut)
        .opacity(isOut ? 1 : 0)
        .animation(.easeOut(duration: 0.1).delay(isOut ? 0.05 + Double(sections.count - 1 - place) * 0.05 : 0.12 + Double(place) * 0.02), value: isOut)
    }

    /// Each one lies a little differently, always the same way.
    private static func tilt(_ place: Int) -> Double {
        let chance = sin(Double(place) * 12.9898 + 4.1414) * 43758.5453
        return 10 * (chance - chance.rounded(.down) - 0.5)
    }

    private static var font: UIFont { .viola(13, .medium).withSize(13) }

    /// Rows of at most 200 points over the middle of the folder, the first one lowest. They stay on the screen and under its title.
    private func spots(_ widths: [CGFloat]) -> [CGPoint] {
        let gap = 8.0, most = 200.0, step = 45.0
        var rows: [(places: [Int], width: Double)] = []
        for (place, width) in widths.enumerated() {
            if let last = rows.last, last.width + gap + width <= most {
                rows[rows.count - 1] = (last.places + [place], last.width + gap + width)
            } else {
                rows.append(([place], width))
            }
        }
        var spots = [CGPoint](repeating: .zero, count: widths.count)
        let lower = max(0, 116 - (top - 32 - Double(rows.count - 1) * step))
        for (number, row) in rows.enumerated() {
            let edge = row.width / 2 + 12
            // The whole row moves in from the edge, so its names keep their distance.
            var x = (width > 2 * edge ? min(max(0, edge - middle), width - edge - middle) : 0) - row.width / 2
            for place in row.places {
                spots[place] = CGPoint(x: x + widths[place] / 2, y: lower - 32 - Double(number) * step)
                x += widths[place] + gap
            }
        }
        return spots
    }
}

/// Folders come in one after the other, 65 ms apart, and each only once. Those that are scrolled to later wait only for their neighbour.
final class FolderArrivals {
    private var known: Set<Int> = []
    private var first: Date?

    /// Nil for one that was here before.
    func delay(_ id: Int, at place: Int) -> Double? {
        guard known.insert(id).inserted else { return nil }
        let start = first ?? .now
        first = start
        return Double(Date.now.timeIntervalSince(start) < 0.3 ? min(place, 12) : place % 2) * 0.065
    }
}

struct FolderArriving: ViewModifier {
    var id: Int
    var place: Int
    var arrivals: FolderArrivals
    @State private var isHere = false
    @Environment(\.accessibilityReduceMotion) private var isCalm

    func body(content: Content) -> some View {
        content.opacity(isHere ? 1 : 0).offset(y: isHere ? 0 : 12).scaleEffect(isHere ? 1 : 0.97).blur(radius: isHere ? 0 : 3)
            .onAppear {
                guard !isHere else { return }
                guard let delay = arrivals.delay(id, at: place), !isCalm else { return isHere = true }
                withAnimation(.timingCurve(0.16, 1, 0.3, 1, duration: 0.32).delay(delay)) { isHere = true }
            }
    }
}

// MARK: Inside a client

/// The outlined folder with its coloured icon, and its name under it.
struct Subfolder: View {
    var section: ClientSection
    var count: Int
    @Environment(\.isFolderPressed) private var isPressed

    var body: some View {
        VStack(spacing: 4) {
            SubfolderShape().fill(Color(hex: 0x191B1F))
                .overlay { SubfolderShape().stroke(Color(hex: isPressed ? 0xC4BD9B : 0x44464D), lineWidth: 0.8) }
                .aspectRatio(320 / 224, contentMode: .fit)
                .overlay {
                    GeometryReader { room in
                        section.webIcon.line(20).foregroundStyle(section.color).frame(width: 34, height: 34)
                            .background(section.color.opacity(0.1), in: .rect(cornerRadius: 12))
                            .overlay { RoundedRectangle(cornerRadius: 12).strokeBorder(section.color.opacity(0.25)) }
                            .position(x: room.size.width / 2, y: room.size.height * 0.54)
                    }
                }
            HStack(spacing: 5) {
                Text(section.rawValue).foregroundStyle(Look.quiet)
                if count > 0 { Text("\(count)").foregroundStyle(Look.faint).monospacedDigit() }
            }
            .font(.viola(13, .regular, .footnote))
        }
        .contentShape(.rect)
    }
}

/// Under the finger the outline turns cream, as under the website's pointer.
struct SubfolderStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.environment(\.isFolderPressed, configuration.isPressed)
            .scaleEffect(configuration.isPressed ? 0.96 : 1).animation(.snappy(duration: 0.2), value: configuration.isPressed)
            .sensoryFeedback(.impact(weight: .light), trigger: configuration.isPressed) { _, pressed in pressed }
    }
}

private extension EnvironmentValues { @Entry var isFolderPressed = false }

/// Drawn on the website's field of 320 by 224.
private nonisolated struct SubfolderShape: Shape {
    func path(in rect: CGRect) -> Path {
        var path = Path()
        func at(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: x, y: y) }
        path.move(to: at(18, 54))
        path.addCurve(to: at(40, 32), control1: at(18, 42), control2: at(27, 32))
        path.addLine(to: at(108, 32))
        path.addCurve(to: at(129, 43), control1: at(117, 32), control2: at(123, 36))
        path.addLine(to: at(140, 55))
        path.addCurve(to: at(156, 62), control1: at(144, 60), control2: at(149, 62))
        path.addLine(to: at(280, 62))
        path.addCurve(to: at(302, 84), control1: at(293, 62), control2: at(302, 71))
        path.addLine(to: at(302, 188))
        path.addCurve(to: at(280, 210), control1: at(302, 201), control2: at(293, 210))
        path.addLine(to: at(40, 210))
        path.addCurve(to: at(18, 188), control1: at(27, 210), control2: at(18, 201))
        path.closeSubpath()
        return path.applying(CGAffineTransform(scaleX: rect.width / 320, y: rect.height / 224))
    }
}

/// The website's own line icons, on its field of 24 by 24.
nonisolated enum WebIcon: Shape {
    case clipboard, image, text, layers, film, note, link, printer

    func line(_ size: CGFloat) -> some View {
        stroke(style: StrokeStyle(lineWidth: 1.8 * size / 24, lineCap: .round, lineJoin: .round)).frame(width: size, height: size).accessibilityHidden(true)
    }

    func path(in rect: CGRect) -> Path {
        var path = Path()
        for line in lines {
            path.addLines(line.map { CGPoint(x: $0.0, y: $0.1) })
            if line.count > 3, line[0] == line[line.count - 1] { path.closeSubpath() }
        }
        if self == .link {
            let half = Self.halfLink
            path.addPath(half)
            // The other half is the same one turned around the middle.
            path.addPath(half, transform: CGAffineTransform(a: -1, b: 0, c: 0, d: -1, tx: 24, ty: 24))
        }
        return path.applying(CGAffineTransform(scaleX: rect.width / 24, y: rect.height / 24))
    }

    private static var halfLink: Path {
        var path = Path()
        path.move(to: CGPoint(x: 10, y: 13))
        path.addRelativeArc(center: CGPoint(x: 13.22, y: 10.62), radius: 4, startAngle: .degrees(143.6), delta: .degrees(-97.6))
        path.addLine(to: CGPoint(x: 20, y: 9.5))
        path.addRelativeArc(center: CGPoint(x: 17, y: 6.5), radius: 4.243, startAngle: .degrees(45), delta: .degrees(-180))
        path.addLine(to: CGPoint(x: 12, y: 5.5))
        return path
    }

    private static func box(_ x: Double, _ y: Double, _ width: Double, _ height: Double) -> [(Double, Double)] {
        [(x, y), (x + width, y), (x + width, y + height), (x, y + height), (x, y)]
    }

    private var lines: [[(Double, Double)]] {
        switch self {
        case .clipboard: [[(9, 4), (5, 4), (5, 21), (19, 21), (19, 4), (15, 4)], Self.box(9, 2, 6, 4), [(8, 11), (16, 11)], [(8, 15), (14, 15)]]
        case .image: [Self.box(3, 4, 18, 16), [(7, 14), (10, 11), (13, 14), (15, 12), (19, 16)], [(8, 8), (8.01, 8)]]
        case .text: [Self.box(4, 4, 16, 16), [(8, 8), (16, 8)], [(12, 8), (12, 16)], [(10, 16), (14, 16)]]
        case .layers: [[(12, 3), (2, 8), (12, 13), (22, 8), (12, 3)], [(2, 12), (12, 17), (22, 12)], [(2, 16), (12, 21), (22, 16)]]
        case .film:
            [
                Self.box(3, 3, 18, 18), [(7, 3), (7, 21)], [(17, 3), (17, 21)], [(3, 8), (7, 8)], [(3, 16), (7, 16)], [(17, 8), (21, 8)], [(17, 16), (21, 16)],
                [(7, 12), (17, 12)]
            ]
        case .note: [[(4, 3), (20, 3), (20, 16), (15, 21), (4, 21), (4, 3)], [(15, 21), (15, 16), (20, 16)]]
        case .link: []
        case .printer: [[(6, 8), (6, 3), (18, 3), (18, 8)], [(6, 17), (3, 17), (3, 8), (21, 8), (21, 17), (18, 17)], Self.box(6, 14, 12, 7), [(17, 11), (18, 11)]]
        }
    }
}

extension ClientSection {
    var webIcon: WebIcon {
        switch self {
        case .brief: .clipboard
        case .logos: .image
        case .fonts: .text
        case .brandAssets: .layers
        case .videoOutro: .film
        case .notes: .note
        case .links: .link
        }
    }
}
