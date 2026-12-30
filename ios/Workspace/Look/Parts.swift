import ImageIO
import SwiftUI
import WorkspaceCore

/// The raised surface everything sits on.
struct Panel<Content: View>: View {
    var padding: CGFloat = 16
    var radius: CGFloat = 22
    var fill: AnyShapeStyle?
    var line: Color?
    @ViewBuilder var content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 0) { content }
            .padding(padding)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(fill ?? Self.plain, in: .rect(cornerRadius: radius))
            .overlay { RoundedRectangle(cornerRadius: radius).strokeBorder(line.map(AnyShapeStyle.init) ?? Self.line) }
            .contentShape(.rect(cornerRadius: radius))
    }

    private static var plain: AnyShapeStyle { AnyShapeStyle(LinearGradient(colors: [Look.raised, Look.raisedLow], startPoint: .topLeading, endPoint: .bottomTrailing)) }
    private static var line: AnyShapeStyle {
        AnyShapeStyle(LinearGradient(colors: [.white.opacity(0.14), .white.opacity(0.06)], startPoint: .topLeading, endPoint: .bottomTrailing))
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

extension Binding {
    /// One row of a list that can lose rows. SwiftUI may ask a field for its text once more after its row is gone, and
    /// `list[place]` would close the app then.
    func row<Row: Sendable>(_ place: Int, or empty: Row) -> Binding<Row> where Value == [Row] {
        Binding<Row> {
            wrappedValue.indices.contains(place) ? wrappedValue[place] : empty
        } set: {
            if wrappedValue.indices.contains(place) { wrappedValue[place] = $0 }
        }
    }
}

extension ButtonStyle where Self == PressStyle {
    static var press: PressStyle { PressStyle() }
}

extension View {
    /// The name of a field over it, in a form. A field that is filled in still says what it is.
    func named(_ title: String) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(title).font(.small).foregroundStyle(Look.quiet).accessibilityHidden(true)
            self.accessibilityLabel(title)
        }
    }
}

struct MainButton: View {
    var title: String
    var icon: String?
    var isBusy = false
    var action: () -> Void
    @Environment(\.isEnabled) private var isEnabled

    var body: some View {
        Button {
            if !isBusy { action() }
        } label: {
            ZStack {
                if isBusy { ProgressView().tint(Look.onCream) }
                Label {
                    Text(title)
                } icon: {
                    if let icon { Image(systemName: icon) }
                }
                .labelStyle(TightLabel()).opacity(isBusy ? 0 : 1)
            }
            .font(.title).foregroundStyle(isEnabled ? Look.onCream : Look.quiet).frame(maxWidth: .infinity, minHeight: 34)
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
            Label {
                Text(title)
            } icon: {
                if let icon { Image(systemName: icon) }
            }
            .labelStyle(TightLabel()).font(.strong).foregroundStyle(tint).frame(maxWidth: .infinity, minHeight: 30)
        }
        .buttonStyle(.glass).buttonBorderShape(.capsule).controlSize(.large)
    }
}

struct TightLabel: LabelStyle {
    func makeBody(configuration: Configuration) -> some View {
        HStack(spacing: 8) {
            configuration.icon; configuration.title
        }
    }
}

/// Text that people wrote. Kurdish and Arabic stand on the right, also inside an English screen.
struct Words: View {
    var text: String
    init(_ text: String) { self.text = text }
    var body: some View {
        Text(text.sided).multilineTextAlignment(.leading).environment(\.layoutDirection, text.readsFromRight ? .rightToLeft : .leftToRight)
    }
}

extension View {
    /// A field or a text that begins on the side its words begin on. "Trailing" does not say that: on iOS 27 it is the end of
    /// the words themselves, and that is the left side for Kurdish.
    func sided(like words: String) -> some View {
        multilineTextAlignment(.leading).environment(\.layoutDirection, words.readsFromRight ? .rightToLeft : .leftToRight)
    }
}

/// A whole paragraph of it, as wide as its place.
struct Paragraph: View {
    var text: String
    /// Without it the words take only the room they need, as in a bubble.
    var isWide: Bool
    init(_ text: String, isWide: Bool = true) { (self.text, self.isWide) = (text, isWide) }
    var body: some View { Words(text).frame(maxWidth: isWide ? .infinity : nil, alignment: text.readsFromRight ? .trailing : .leading) }
}

nonisolated extension String {
    var initials: String {
        let letters = split(separator: " ").prefix(2).compactMap(\.first).map(String.init).joined().uppercased()
        return letters.isEmpty ? "?" : letters
    }
}

/// A person's photo in a circle. The first letters stand in until it is there. A client has a ``Logo``, which is never cut.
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
                Text(name.initials).font(.viola(size * 0.34, .medium)).lineLimit(1).minimumScaleFactor(0.5).padding(2)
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
    private let kept: NSCache<NSString, UIImage> = {
        let kept = NSCache<NSString, UIImage>()
        // Without a limit iOS closes the app when many large pictures were looked at.
        kept.totalCostLimit = 120 << 20
        return kept
    }()
    private let session: URLSession = {
        let settings = URLSessionConfiguration.default
        settings.httpCookieStorage = .shared
        settings.urlCache = URLCache(memoryCapacity: 8 << 20, diskCapacity: 120 << 20, directory: URL.cachesDirectory.appending(path: "pictures"))
        settings.requestCachePolicy = .returnCacheDataElseLoad
        return URLSession(configuration: settings)
    }()

    func picture(_ address: String?, side: CGFloat) async -> UIImage? {
        // Only our own site and other https addresses. The cookie storage gives the session to our site alone.
        #if DEBUG
        if let drawn = Demo.picture(address) { return drawn }
        #endif
        guard let address, !address.isEmpty, let url = URL(string: address, relativeTo: AppModel.site)?.absoluteURL, url.scheme == "https" else { return nil }
        let name = "\(url.absoluteString)@\(Int(side))" as NSString
        if let known = kept.object(forKey: name) { return known }
        var request = URLRequest(url: url)
        request.setValue(Browser.userAgent, forHTTPHeaderField: "User-Agent")
        guard let (data, answer) = try? await session.data(for: request), (answer as? HTTPURLResponse)?.statusCode == 200,
            let small = await Self.small(data, side: side)
        else { return nil }
        keep(small, name)
        return small
    }

    func picture(file: URL, side: CGFloat) async -> UIImage? {
        let name = "\(file.path())@\(Int(side))" as NSString
        if let known = kept.object(forKey: name) { return known }
        guard let data = try? Data(contentsOf: file), let small = await Self.small(data, side: side) else { return nil }
        keep(small, name)
        return small
    }

    @concurrent private static func small(_ data: Data, side: CGFloat) async -> UIImage? {
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceThumbnailMaxPixelSize: max(side, 32) * 1.4
        ]
        guard let source = CGImageSourceCreateWithData(data as CFData, nil), let image = CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary) else { return nil }
        return UIImage(cgImage: image)
    }

    private func keep(_ picture: UIImage, _ name: NSString) {
        kept.setObject(picture, forKey: name, cost: picture.cgImage.map { $0.bytesPerRow * $0.height } ?? 0)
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
    var radius: CGFloat = 16
    @ViewBuilder var content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 4) { content }.padding(.horizontal, 14).padding(.vertical, 12)
            .frame(maxWidth: .infinity, alignment: .leading).background(Look.inset, in: .rect(cornerRadius: radius))
    }
}

/// The number beside a day, in the website's gold circle.
struct GoldCount: View {
    var count: Int
    var body: some View {
        Text("\(count)").font(.small).foregroundStyle(Look.cream).monospacedDigit().padding(.horizontal, 8).frame(minWidth: 30, minHeight: 30)
            .background(Look.gold.opacity(0.15), in: .capsule).overlay { Capsule().strokeBorder(Look.gold.opacity(0.35)) }
    }
}

/// A client's logo as it is: whole, without a circle, a frame or a colour behind it, as on the website.
struct Logo: View {
    var address: String?
    var name: String
    var size: CGFloat
    @State private var picture: UIImage?
    @Environment(\.displayScale) private var scale

    var body: some View {
        ZStack {
            if let picture {
                Image(uiImage: picture).resizable().scaledToFit()
            } else {
                Text(name.initials).font(.viola(size * 0.42, .semibold)).foregroundStyle(Look.cream).lineLimit(1).minimumScaleFactor(0.5)
            }
        }
        .frame(width: size, height: size).accessibilityElement().accessibilityLabel(name)
        .task(id: address) { picture = await Pictures.shared.picture(address, side: size * scale) }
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
    /// For a kind of work that has no colour of its own.
    var plain = Look.quiet
    var body: some View {
        let accent = type.map { $0.accent == Look.quiet ? plain : $0.accent } ?? plain
        Text((type?.shownName ?? "Task").sided).font(.viola(12, .semibold, .caption1)).lineLimit(1).foregroundStyle(accent)
            .padding(.horizontal, 8).padding(.vertical, 4).background(accent.opacity(0.1), in: .rect(cornerRadius: 7))
            .overlay { RoundedRectangle(cornerRadius: 7).strokeBorder(accent.opacity(0.19)) }.fixedSize()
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
nonisolated struct ViolaFace: Shape {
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
            drawn.addRoundedRect(
                in: CGRect(origin: point(x, 461.52), size: CGSize(width: 65.76 * scale, height: 109.61 * scale)), cornerSize: CGSize(width: 32.88 * scale, height: 32.88 * scale))
        }
        return drawn
    }
}
