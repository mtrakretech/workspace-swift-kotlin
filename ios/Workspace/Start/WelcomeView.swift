import SwiftUI
import WorkspaceCore

/// The first page, as on the website: what people say at Viola drifts by, and under it are the two ways in.
struct WelcomeView: View {
    var model: StartModel
    @State private var faces: [[UIImage]] = []
    @State private var welcome = 0
    @Environment(\.accessibilityReduceMotion) private var still
    private static let sayings = [
        "Ideas start here.", "Let’s create something bold.", "Made with Viola.", "Your next big idea?", "Create. Connect. Inspire.", "A little creative magic."
    ]
    private static let welcomes = ["Welcome to Viola Agency", "Meet other creative minds.", "Workspace for creative minds to connect"]

    var body: some View {
        VStack(spacing: 0) {
            VStack(spacing: 24) {
                Drift(sayings: Array(Self.sayings.prefix(3)), row: 0, seconds: 46, faces: faces)
                Drift(sayings: Array(Self.sayings.suffix(3)), row: 1, seconds: 52, faces: faces)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity).accessibilityHidden(true)
            VStack(spacing: 12) {
                HStack(spacing: 10) {
                    ViolaFace().fill(Look.cream).frame(width: 32, height: 32)
                    Text("Viola Workspace").font(.heading)
                }
                .accessibilityElement(children: .combine).accessibilityAddTraits(.isHeader)
                Text(Self.welcomes[welcome]).font(.text).foregroundStyle(Look.quiet).id(welcome).transition(.opacity).frame(minHeight: 28).padding(.bottom, 14)
                MainButton(title: "Open workspace") { model.go(.signIn) }
                QuietButton(title: "Create account") { model.go(.signUp) }
            }
            .padding(24).frame(maxWidth: 480)
        }
        .task { faces = await FaceSheet.load() }
        .task {
            while !still, !Task.isCancelled {
                try? await Task.sleep(for: .seconds(4))
                withAnimation(.smooth(duration: 0.5)) { welcome = (welcome + 1) % Self.welcomes.count }
            }
        }
    }
}

/// One row of people and their words. Two copies follow each other, so it never ends.
private struct Drift: View {
    var sayings: [String]
    var row: Int
    var seconds: Double
    var faces: [[UIImage]]
    @State private var width: CGFloat = 0
    @State private var moves = false
    @Environment(\.accessibilityReduceMotion) private var still

    var body: some View {
        Color.clear.frame(height: 154).overlay(alignment: .leading) {
            HStack(spacing: 0) {
                group.onGeometryChange(for: CGFloat.self) {
                    $0.size.width
                } action: {
                    width = $0
                }
                group
            }
            // One group, so a face that arrives while the row moves lands in its own circle.
            .fixedSize().geometryGroup().offset(x: moves == (row == 0) ? -width : 0)
        }
        .onChange(of: width) {
            guard !still, width > 0, !moves else { return }
            withAnimation(.linear(duration: seconds).repeatForever(autoreverses: false)) { moves = true }
        }
    }

    private var group: some View {
        HStack(spacing: 36) {
            ForEach(0 ..< sayings.count * 2, id: \.self) { place in
                let person = (place + row * 5) % FaceSheet.count
                Saying(text: sayings[place % sayings.count], faces: person < faces.count ? faces[person] : [], person: person, isOnTop: (place + row) % 2 == 1)
            }
        }
        .padding(.trailing, 36)
    }
}

private struct Saying: View {
    var text: String
    var faces: [UIImage]
    var person: Int
    /// The words are over the face, and their corner points down to it.
    var isOnTop: Bool
    private static let bubble = Color(hex: 0x1B1B19)

    var body: some View {
        VStack(spacing: 18) {
            if !isOnTop { Face(looks: faces, person: person) }
            Text(text).font(.strong).padding(.horizontal, 22).padding(.vertical, 15).background(Self.bubble, in: .rect(cornerRadius: 26))
                .overlay(alignment: isOnTop ? .bottom : .top) {
                    Corner().fill(Self.bubble).frame(width: 21, height: 14).rotationEffect(.degrees(isOnTop ? 0 : 180)).offset(y: isOnTop ? 13 : -13)
                }
            if isOnTop { Face(looks: faces, person: person) }
        }
    }

    private nonisolated struct Corner: Shape {
        func path(in place: CGRect) -> Path {
            Path { path in
                path.move(to: place.origin)
                path.addLine(to: CGPoint(x: place.maxX, y: place.minY))
                path.addLine(to: CGPoint(x: place.minX + place.width * 0.3, y: place.maxY))
                path.closeSubpath()
            }
        }
    }
}

/// Smiles now and then, each in their own time.
private struct Face: View {
    var looks: [UIImage]
    var person: Int
    @State private var look = 0
    @Environment(\.accessibilityReduceMotion) private var still
    private static let colours = [0xDCCBAA, 0xC1CDBB, 0xD8BEB4, 0xB6C8CF, 0xCBC1D4].map { Color(hex: $0) }
    private static let smiles = [[0, 1, 2, 1, 0], [0, 1, 2, 2, 1, 0], [0, 1, 1, 2, 1, 0], [0, 1, 2, 1, 2, 1, 0]]

    var body: some View {
        Circle().fill(Self.colours[person % Self.colours.count]).frame(width: 56, height: 56)
            .overlay { Image(uiImage: look < looks.count ? looks[look] : UIImage()).resizable().scaledToFit().frame(width: 43, height: 43) }
            .geometryGroup()
            .task(id: looks.count) {
                guard !still, looks.count == 3 else { return }
                while !Task.isCancelled {
                    try? await Task.sleep(for: .seconds(.random(in: 1.2 ... 4.6)))
                    for one in Self.smiles[person % Self.smiles.count] {
                        look = one
                        try? await Task.sleep(for: .milliseconds(100 + person % 4 * 12))
                    }
                }
            }
    }
}

/// Ten people with three looks each, cut out of the one picture the website has of them.
private enum FaceSheet {
    static let count = 10
    private static let rows: [(top: CGFloat, height: CGFloat)] = [
        (25, 152), (193, 152), (362, 158), (536, 160), (708, 158), (872, 170), (1047, 145), (1200, 135), (1338, 137), (1480, 139)
    ]

    static func load() async -> [[UIImage]] {
        guard let sheet = await Pictures.shared.picture("/images/intro/happy-sequence.webp", side: 1619)?.cgImage else { return [] }
        let scale = CGFloat(sheet.width) / 971
        return rows.map { row in
            [CGFloat(179), 334, 489].compactMap { left in
                sheet.cropping(to: CGRect(x: left * scale, y: row.top * scale, width: 150 * scale, height: row.height * scale)).map { UIImage(cgImage: $0) }
            }
        }
    }
}
