import CoreText
import SwiftUI
import WorkspaceCore

/// Reads a shape the way an SVG file writes it.
nonisolated struct ShapeReader {
    private let text: [UInt8]
    private var at = 0
    private init(_ text: String) { self.text = Array(text.utf8) }

    static func path(_ text: String) -> Path {
        var reader = ShapeReader(text)
        return reader.read()
    }

    private mutating func skip() { while at < text.count, text[at] == 32 || text[at] == 44 || text[at] == 10 { at += 1 } }
    private var isNumber: Bool { at < text.count && (text[at] == 45 || text[at] == 46 || (48 ... 57).contains(text[at])) }

    private mutating func number() -> CGFloat {
        skip()
        var word: [UInt8] = [], hasPoint = false
        while at < text.count {
            let sign = text[at]
            if sign == 45, !word.isEmpty { break }
            if sign == 46 { if hasPoint { break }; hasPoint = true }
            guard sign == 45 || sign == 46 || (48 ... 57).contains(sign) else { break }
            word.append(sign)
            at += 1
        }
        return CGFloat(Double(String(decoding: word, as: UTF8.self)) ?? 0)
    }
    /// A yes or no in an arc can stand right before the next number.
    private mutating func flag() -> Bool {
        skip()
        defer { at += 1 }
        return at < text.count && text[at] == 49
    }

    private mutating func read() -> Path {
        var path = Path(), command: UInt8 = 0, now = CGPoint.zero, start = CGPoint.zero, bend = CGPoint.zero
        while true {
            skip()
            guard at < text.count else { return path }
            if !isNumber { command = text[at]; at += 1 } else if command == 77 { command = 76 } else if command == 109 { command = 108 }
            let isStep = command > 96, base = isStep ? now : .zero
            func moved(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: base.x + x, y: base.y + y) }
            var nextBend: CGPoint?
            switch command & 0xDF {
            case 77: now = moved(number(), number()); start = now; path.move(to: now)
            case 76: now = moved(number(), number()); path.addLine(to: now)
            case 72: now.x = base.x + number(); path.addLine(to: now)
            case 86: now.y = base.y + number(); path.addLine(to: now)
            case 67, 83:
                let first = command & 0xDF == 67 ? moved(number(), number()) : CGPoint(x: 2 * now.x - bend.x, y: 2 * now.y - bend.y), second = moved(number(), number()),
                    end = moved(number(), number())
                path.addCurve(to: end, control1: first, control2: second)
                (now, nextBend) = (end, second)
            case 65:
                let radius = CGSize(width: number(), height: number())
                _ = number()
                let isLarge = flag(), isClockwise = flag(), end = moved(number(), number())
                Self.arc(&path, from: now, to: end, radius, isLarge, isClockwise)
                now = end
            case 90: path.closeSubpath(); now = start
            default: return path
            }
            bend = nextBend ?? now
        }
    }

    private static func arc(_ path: inout Path, from: CGPoint, to end: CGPoint, _ radius: CGSize, _ isLarge: Bool, _ isClockwise: Bool) {
        guard from != end, radius.width > 0, radius.height > 0 else { return path.addLine(to: end) }
        // Seen in a space where the arc is a part of a circle of one.
        let x = (from.x - end.x) / 2 / radius.width, y = (from.y - end.y) / 2 / radius.height, half = x * x + y * y, grow = max(1, half.squareRoot())
        let far = (half < 1 ? ((1 - half) / half).squareRoot() : 0) * (isLarge == isClockwise ? -1 : 1), turned = CGPoint(x: far * y, y: -far * x)
        let middle = CGPoint(x: turned.x * radius.width + (from.x + end.x) / 2, y: turned.y * radius.height + (from.y + end.y) / 2)
        let first = atan2(y / grow - turned.y, x / grow - turned.x), last = atan2(-y / grow - turned.y, -x / grow - turned.x)
        let place = CGAffineTransform(translationX: middle.x, y: middle.y).scaledBy(x: radius.width * grow, y: radius.height * grow)
        path.addArc(center: .zero, radius: 1, startAngle: .radians(first), endAngle: .radians(last), clockwise: !isClockwise, transform: place)
    }
}

/// The icons of a bio page, 32 points wide.
nonisolated struct LinkDrawing: Decodable, Sendable {
    private struct Written: Decodable { var d: String; var line: Double?; var colour: String?; var evenOdd: Bool?; var move: [Double]? }
    var path: Path, line: Double?, colour: String?, isEvenOdd: Bool

    init(from decoder: any Decoder) throws {
        let one = try Written(from: decoder), path = ShapeReader.path(one.d)
        self.path = one.move.map { path.offsetBy(dx: $0[0], dy: $0[1]) } ?? path
        (line, colour, isEvenOdd) = (one.line, one.colour, one.evenOdd ?? false)
    }

    static let all: [String: [LinkDrawing]] = {
        guard let file = Bundle.main.url(forResource: "link-icons", withExtension: "json"), let data = try? Data(contentsOf: file) else { return [:] }
        return (try? JSONDecoder().decode([String: [LinkDrawing]].self, from: data)) ?? [:]
    }()

    static func name(_ icon: String) -> String {
        switch icon {
        case "x": "X";
        case "tiktok": "TikTok";
        case "whatsapp": "WhatsApp";
        case "youtube": "YouTube";
        case "linkedin": "LinkedIn";
        case "github": "GitHub";
        default: icon.capitalized
        }
    }
}

/// One icon of a link: a drawing in the given colour, or a picture that somebody chose.
struct LinkIcon: View {
    var name: String
    var tint: Color
    var side: CGFloat

    var body: some View {
        if let drawings = LinkDrawing.all[name] {
            Canvas { canvas, size in
                canvas.scaleBy(x: size.width / 32, y: size.height / 32)
                for one in drawings {
                    let ink = GraphicsContext.Shading.color(Color(server: one.colour) ?? tint)
                    if let line = one.line {
                        canvas.stroke(one.path, with: ink, style: StrokeStyle(lineWidth: line, lineCap: .round, lineJoin: .round))
                    } else {
                        canvas.fill(one.path, with: ink, style: FillStyle(eoFill: one.isEvenOdd))
                    }
                }
            }
            .frame(width: side, height: side)
        } else if name.contains("/") {
            BioPicture(place: name, side: side) { Color.clear }.frame(width: side, height: side)
        } else {
            Text(name.first.map { String($0).uppercased() } ?? "•").font(.system(size: side * 0.8, design: .serif)).foregroundStyle(tint).frame(width: side, height: side)
        }
    }
}

/// A picture of a bio page. `place` is what the page says, on this server or somewhere else.
struct BioPicture<Without: View>: View {
    var place: String
    var side: CGFloat
    var fills = false
    @ViewBuilder var without: Without
    @Environment(SignedIn.self) private var person
    @Environment(\.displayScale) private var scale
    @State private var picture: UIImage?

    var body: some View {
        ZStack {
            if let picture { Image(uiImage: picture).resizable().aspectRatio(contentMode: fills ? .fill : .fit) } else { without }
        }
        .task(id: place) { picture = await Pictures.shared.picture(person.workspace.bioPicture(place), side: side * scale) }
    }
}

/// The fonts that a page can use. The app gets them from the website when a page needs them.
@Observable
final class BioFonts {
    static let shared = BioFonts()
    private var names: [String: String] = [:]
    @ObservationIgnored private var asked: Set<String> = []

    private static let builtIn = ["sans": "dm-sans-latin", "albert": "albert-sans-latin", "serif": "playfair-display-latin"]

    func fetch(for page: BioPage, _ workspace: Workspace) async {
        let used = Set(BioPage.Text.allCases.map { page[$0].font })
        for (id, file) in Self.builtIn where used.contains(id) || id == "sans" || id == "serif" {
            await fetch(id, workspace.bioPicture("/fonts/\(file).woff2").map { $0.replacingOccurrences(of: "/fonts/", with: "/bio-link/fonts/") })
        }
        for font in page.fonts where used.contains(font.family) { await fetch(font.family, workspace.bioPicture(font.file)) }
    }

    private func fetch(_ id: String, _ address: String?) async {
        guard asked.insert(id).inserted, let address, let url = URL(string: address), url.scheme == "https" else { return }
        var request = URLRequest(url: url)
        request.setValue(Browser.userAgent, forHTTPHeaderField: "User-Agent")
        guard let (data, answer) = try? await URLSession.shared.data(for: request), (answer as? HTTPURLResponse)?.statusCode == 200, data.count > 1000 else { return }
        guard let made = CTFontManagerCreateFontDescriptorFromData(data as CFData) else { return }
        let font = CTFontCreateWithFontDescriptor(made, 16, nil)
        CTFontManagerRegisterFontDescriptors([made] as CFArray, .process, true, nil)
        names[id] = CTFontCopyPostScriptName(font) as String
    }

    func font(_ id: String, _ size: CGFloat, _ weight: Int) -> Font {
        let weight: Font.Weight =
            switch weight {
            case ..<250: .thin;
            case ..<350: .light;
            case ..<450: .regular;
            case ..<550: .medium;
            case ..<650: .semibold;
            case ..<750: .bold;
            default: .heavy
            }
        if let name = names[id] { return .custom(name, fixedSize: size).weight(weight) }
        return .system(size: size, weight: weight, design: id == "serif" ? .serif : .default)
    }
}

extension Color {
    init(bio hex: String) { self = Color(server: hex) ?? .gray }
}
