import ImageIO
import SwiftUI
import WorkspaceCore

/// The raised surface everything sits on.
struct Panel<Content: View>: View {
    var padding: CGFloat = 16
    var radius: CGFloat = 26
    @ViewBuilder var content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 0) { content }
            .padding(padding)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(LinearGradient(colors: [Look.raised, Look.raisedLow], startPoint: .topLeading, endPoint: .bottomTrailing), in: .rect(cornerRadius: radius))
            .overlay { RoundedRectangle(cornerRadius: radius).strokeBorder(LinearGradient(colors: [.white.opacity(0.2), .white.opacity(0.06)], startPoint: .topLeading, endPoint: .bottomTrailing)) }
            .contentShape(.rect(cornerRadius: radius))
    }
}

/// A panel that gives way under the finger.
struct PressStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed ? 0.97 : 1)
            .animation(.snappy(duration: 0.2), value: configuration.isPressed)
            .sensoryFeedback(.impact(weight: .light), trigger: configuration.isPressed) { _, pressed in pressed }
    }
}

extension ButtonStyle where Self == PressStyle {
    static var press: PressStyle { PressStyle() }
}

struct MainButton: View {
    var title: String
    var icon: String?
    var isBusy = false
    var action: () -> Void

    var body: some View {
        Button { if !isBusy { action() } } label: {
            ZStack {
                if isBusy { ProgressView().tint(Look.onCream) }
                Label { Text(title) } icon: { if let icon { Image(systemName: icon) } }
                    .labelStyle(TightLabel()).opacity(isBusy ? 0 : 1)
            }
            .font(.title).foregroundStyle(Look.onCream).frame(maxWidth: .infinity, minHeight: 34)
        }
        .buttonStyle(.glassProminent).buttonBorderShape(.capsule).controlSize(.large).tint(Look.cream)
    }
}

struct QuietButton: View {
    var title: String
    var icon: String?
    var tint: Color = .white
    var action: () -> Void

    var body: some View {
        Button(action: action) {
            Label { Text(title) } icon: { if let icon { Image(systemName: icon) } }
                .labelStyle(TightLabel()).font(.strong).foregroundStyle(tint).frame(maxWidth: .infinity, minHeight: 30)
        }
        .buttonStyle(.glass).buttonBorderShape(.capsule).controlSize(.large)
    }
}

struct TightLabel: LabelStyle {
    func makeBody(configuration: Configuration) -> some View { HStack(spacing: 8) { configuration.icon; configuration.title } }
}

/// Text that people wrote. Kurdish and Arabic stand on the right, also inside an English screen.
struct Words: View {
    var text: String
    init(_ text: String) { self.text = text }
    var body: some View {
        Text(text).multilineTextAlignment(.leading).environment(\.layoutDirection, text.readsFromRight ? .rightToLeft : .leftToRight)
    }
}

/// A whole paragraph of it, as wide as its place.
struct Paragraph: View {
    var text: String
    init(_ text: String) { self.text = text }
    var body: some View { Words(text).frame(maxWidth: .infinity, alignment: text.readsFromRight ? .trailing : .leading) }
}

nonisolated extension String {
    /// The first letter decides, as in every text editor.
    var readsFromRight: Bool {
        for letter in unicodeScalars where letter.properties.isAlphabetic {
            return (0x0590 ... 0x08FF).contains(letter.value) || (0xFB1D ... 0xFEFC).contains(letter.value)
        }
        return false
    }

    var initials: String {
        let letters = split(separator: " ").prefix(2).compactMap(\.first).map(String.init).joined().uppercased()
        return letters.isEmpty ? "?" : letters
    }
}

/// A person's photo or a client's logo. The first letters stand in until it is there.
struct Portrait: View {
    var address: String?
    var name: String
    var size: CGFloat
    var ring: Color = Look.line
    @State private var picture: UIImage?
    @Environment(\.displayScale) private var scale

    var body: some View {
        ZStack {
            Circle().fill(Color(hex: 0x26282B))
            if let picture {
                Image(uiImage: picture).resizable().scaledToFill()
            } else {
                Text(name.initials).font(.system(size: size * 0.34, weight: .medium)).lineLimit(1).minimumScaleFactor(0.5).padding(2)
            }
        }
        .frame(width: size, height: size).clipShape(.circle)
        .overlay { Circle().strokeBorder(ring, lineWidth: 1.5) }
        .accessibilityElement().accessibilityLabel(name)
        .task(id: address) { picture = await Pictures.shared.picture(address, side: size * scale) }
    }
}

/// Loads pictures with the person's session, makes them as small as they are shown, and keeps them.
final class Pictures {
    static let shared = Pictures()
    private let kept = NSCache<NSString, UIImage>()
    private let session: URLSession = {
        let settings = URLSessionConfiguration.default
        settings.httpCookieStorage = .shared
        settings.urlCache = URLCache(memoryCapacity: 8 << 20, diskCapacity: 120 << 20, directory: URL.cachesDirectory.appending(path: "pictures"))
        settings.requestCachePolicy = .returnCacheDataElseLoad
        return URLSession(configuration: settings)
    }()

    func picture(_ address: String?, side: CGFloat) async -> UIImage? {
        // Only our own site and other https addresses. The cookie storage gives the session to our site alone.
        guard let address, !address.isEmpty, let url = URL(string: address, relativeTo: AppModel.site)?.absoluteURL, url.scheme == "https" else { return nil }
        let name = "\(url.absoluteString)@\(Int(side))" as NSString
        if let known = kept.object(forKey: name) { return known }
        var request = URLRequest(url: url)
        request.setValue(Browser.userAgent, forHTTPHeaderField: "User-Agent")
        guard let (data, answer) = try? await session.data(for: request), (answer as? HTTPURLResponse)?.statusCode == 200,
              let small = await Self.small(data, side: side) else { return nil }
        kept.setObject(small, forKey: name)
        return small
    }

    @concurrent private static func small(_ data: Data, side: CGFloat) async -> UIImage? {
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceThumbnailMaxPixelSize: max(side, 32) * 1.4,
        ]
        guard let source = CGImageSourceCreateWithData(data as CFData, nil), let image = CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary) else { return nil }
        return UIImage(cgImage: image)
    }

    func clear() {
        kept.removeAllObjects()
        session.configuration.urlCache?.removeAllCachedResponses()
    }
}

/// The people on a task, overlapping.
struct Faces: View {
    var people: [(name: String, photo: String?)]
    var size: CGFloat = 22
    var most = 5

    var body: some View {
        HStack(spacing: -size / 3.2) {
            ForEach(Array(people.prefix(most).enumerated()), id: \.offset) { Portrait(address: $1.photo, name: $1.name, size: size, ring: Look.raised) }
            if people.count > most {
                Text("+\(people.count - most)").font(.system(size: 9, weight: .semibold)).frame(width: size, height: size).background(Color(hex: 0x34373B), in: .circle)
            }
        }
    }
}

struct Unread: View {
    var count: Int
    var body: some View {
        if count > 0 {
            Text(count > 99 ? "99+" : "\(count)").font(.system(size: 11, weight: .bold)).foregroundStyle(.white)
                .padding(.horizontal, 5).frame(minWidth: 19, minHeight: 19).background(Look.reel, in: .capsule)
                .accessibilityLabel("\(count) unread")
        }
    }
}

struct SectionTitle: View {
    var text: String
    var count: Int?

    var body: some View {
        HStack(spacing: 10) {
            Text(text).font(.heading)
            if let count { Text("\(count)").font(.small).padding(.horizontal, 8).frame(minHeight: 22).background(Look.line, in: .capsule) }
        }
        .padding(.horizontal, 4).accessibilityElement(children: .combine).accessibilityAddTraits(.isHeader)
    }
}

/// A darker field inside a panel.
struct Inset<Content: View>: View {
    @ViewBuilder var content: Content
    var body: some View {
        VStack(alignment: .leading, spacing: 4) { content }.padding(.horizontal, 14).padding(.vertical, 12)
            .frame(maxWidth: .infinity, alignment: .leading).background(Look.inset, in: .rect(cornerRadius: 18))
    }
}

/// What a screen shows when it has nothing: a problem with a way to try again, or simply empty.
struct Quiet: View {
    var icon: String
    var title: String
    var words: String?
    var retry: (() -> Void)?

    var body: some View {
        ContentUnavailableView {
            Label(title, systemImage: icon).font(.title)
        } description: {
            if let words { Text(words).font(.note) }
        } actions: {
            if let retry { Button("Try again", systemImage: "arrow.clockwise", action: retry).buttonStyle(.glass) }
        }
    }
}

/// Shown over the last known data when a fresh answer did not come.
struct OldNews: View {
    var problem: String
    var body: some View {
        Label("\(problem) Showing the last update.", systemImage: "wifi.slash").font(.small).foregroundStyle(.white)
            .padding(.horizontal, 14).padding(.vertical, 9).background(Look.late.opacity(0.14), in: .capsule)
    }
}

struct KindTag: View {
    var type: WorkType?
    var body: some View {
        let kind = type?.kind ?? .other
        Label(type?.shownName ?? "Task", systemImage: kind.icon).labelStyle(TightLabel()).font(.small).lineLimit(1).foregroundStyle(kind.color)
            .padding(.horizontal, 10).padding(.vertical, 6).background(kind.color.opacity(0.14), in: .capsule).fixedSize()
    }
}

/// How much of something is done, as a ring.
struct Ring<Center: View>: View {
    var part: Double
    var color: Color
    var width: CGFloat = 6
    @ViewBuilder var center: Center

    var body: some View {
        ZStack {
            Circle().stroke(color.opacity(0.18), lineWidth: width)
            Circle().trim(from: 0, to: min(1, max(0, part))).stroke(color, style: StrokeStyle(lineWidth: width, lineCap: .round)).rotationEffect(.degrees(-90))
            center
        }
        .padding(width / 2).animation(.smooth, value: part)
    }
}

/// The Viola AI face, drawn from the website's own shape.
struct ViolaFace: Shape {
    var insetAmount: CGFloat = 0

    func path(in rect: CGRect) -> Path {
        let scale = min(rect.width, rect.height) / 880
        var path = Path()
        func point(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: rect.midX + (x - 540) * scale, y: rect.midY + (y - 540) * scale) }
        path.move(to: point(751.63, 409.91))
        for (x, y) in [(939.99, 285.29), (939.99, 605.78), (541.6, 862), (140.01, 605.78), (140.01, 285.29), (329.86, 409.91)] { path.addLine(to: point(x, y)) }
        path.move(to: point(751.58, 409.88))
        for (x, y) in [(751.58, 218.74), (541.64, 351.97), (329.84, 218.62), (329.84, 409.88)] { path.addLine(to: point(x, y)) }
        var drawn = path.strokedPath(StrokeStyle(lineWidth: 68 * scale, lineCap: .round, lineJoin: .round))
        for x in [605.76, 408.47] {
            drawn.addRoundedRect(in: CGRect(origin: point(x, 461.52), size: CGSize(width: 65.76 * scale, height: 109.61 * scale)), cornerSize: CGSize(width: 32.88 * scale, height: 32.88 * scale))
        }
        return drawn
    }
}
