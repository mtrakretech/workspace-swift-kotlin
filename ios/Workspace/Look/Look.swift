import CoreText
import Observation
import SwiftUI
import WorkspaceCore

/// The workspace is dark for everyone, with one cream accent. Designs are yellow and reels are red wherever they appear.
nonisolated enum Look {
    static let night = Color(hex: 0x0C0C0C)
    static let raised = Color(hex: 0x181818)
    static let raisedLow = Color(hex: 0x111112)
    static let inset = Color.white.opacity(0.05)
    static let line = Color.white.opacity(0.14)
    static let quiet = Color(hex: 0xA6A6A6)
    static let faint = Color(hex: 0x7C7C7C)
    static let cream = Color(hex: 0xF4E8BE)
    static let onCream = Color(hex: 0x12100E)
    static let design = Color(hex: 0xFACC15)
    static let reel = Color(hex: 0xFB4B55)
    static let done = Color(hex: 0x10B981)
    static let late = Color(hex: 0xFF6B5C)
    static let gold = Color(hex: 0xBD9A3B)
}

nonisolated extension Color {
    init(hex: UInt32) {
        self.init(.sRGB, red: Double(hex >> 16 & 0xFF) / 255, green: Double(hex >> 8 & 0xFF) / 255, blue: Double(hex & 0xFF) / 255)
    }

    /// `#1f6f54` as the server writes a client's colour.
    init?(server text: String?) {
        guard let text, text.count == 7, text.hasPrefix("#"), let value = UInt32(text.dropFirst(), radix: 16) else { return nil }
        self.init(hex: value)
    }
}

nonisolated extension WorkKind {
    var color: Color {
        switch self {
        case .design: Look.design
        case .reel: Look.reel
        case .other: Look.quiet
        }
    }

    var icon: String {
        switch self {
        case .design: "paintpalette"
        case .reel: "movieclapper"
        case .other: "briefcase"
        }
    }
}

nonisolated extension WorkType {
    /// The server calls a design a "post"; people here call it a design.
    var shownName: String {
        switch slug {
        case "post": "Design"
        case "over-post": "Extra design"
        case "over-reel": "Extra reel"
        default: name.isEmpty ? "Task" : name
        }
    }
}

/// The website writes in Outfit, which is free for everybody and comes with the app. Its Kurdish font is Viola's own and
/// not in this public repository: the app gets it once from the website it belongs to and keeps it. Until then the
/// phone's own Kurdish letters stand in.
@Observable
final class BrandFonts {
    /// Goes up when the fonts arrive, so the screens draw their texts again.
    private(set) var version = 0
    private let folder = URL.applicationSupportDirectory.appending(path: "fonts", directoryHint: .isDirectory)
    private static let latin: [(String, Font.Weight)] = [("Light", .light), ("Regular", .regular), ("Medium", .medium), ("SemiBold", .semibold), ("Bold", .bold)]
    private static let arabic = ["ViolaKrd-Regular", "ViolaKrd-Bold"]

    fileprivate static var latinNames: [Font.Weight: String] = [:]
    fileprivate static var arabicNames: [String] = []

    init() {
        for (style, weight) in Self.latin {
            Self.latinNames[weight] = Bundle.main.url(forResource: "Outfit-\(style)", withExtension: "ttf").flatMap(Self.register)
        }
        registerKurdish()
        dressBars()
    }

    /// The bars and switches that the system draws itself.
    private func dressBars() {
        UINavigationBar.appearance().titleTextAttributes = [.font: UIFont.viola(17, .semibold, .headline)]
        UINavigationBar.appearance().largeTitleTextAttributes = [.font: UIFont.viola(30, .semibold, .largeTitle)]
        UIBarButtonItem.appearance().setTitleTextAttributes([.font: UIFont.viola(16, .medium, .body)], for: .normal)
        UITextField.appearance(whenContainedInInstancesOf: [UISearchBar.self]).defaultTextAttributes = [.font: UIFont.viola(16, .regular, .body), .foregroundColor: UIColor.white]
        UISegmentedControl.appearance().setTitleTextAttributes([.font: UIFont.viola(13, .medium, .footnote)], for: .normal)
    }

    private func file(_ name: String) -> URL { folder.appending(path: "\(name).ttf") }

    private static func register(_ file: URL) -> String? {
        CTFontManagerRegisterFontsForURL(file as CFURL, .process, nil)
        let found = CTFontManagerCreateFontDescriptorsFromURL(file as CFURL) as? [CTFontDescriptor]
        return found?.first.flatMap { CTFontDescriptorCopyAttribute($0, kCTFontNameAttribute) as? String }
    }

    private func registerKurdish() {
        let files = Self.arabic.map(file)
        guard files.allSatisfy({ FileManager.default.fileExists(atPath: $0.path(percentEncoded: false)) }) else { return }
        Self.arabicNames = files.compactMap(Self.register)
        dressBars()
        version += 1
    }

    /// Asked for at the start and again after a sign-in, because the website's host lets nobody in before its own check.
    func fetchMissing(from site: URL) async {
        let missing = Self.arabic.filter { !FileManager.default.fileExists(atPath: file($0).path(percentEncoded: false)) }
        guard !missing.isEmpty else { return }
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        for name in missing {
            var request = URLRequest(url: site.appending(path: "fonts/\(name).ttf"))
            request.setValue(Browser.userAgent, forHTTPHeaderField: "User-Agent")
            guard let (data, answer) = try? await URLSession.shared.data(for: request), (answer as? HTTPURLResponse)?.statusCode == 200, Self.isFont(data) else { return }
            try? data.write(to: file(name), options: .atomic)
        }
        registerKurdish()
    }

    /// The host's check page would arrive here as a web page.
    private static func isFont(_ data: Data) -> Bool {
        data.count > 10_000 && [Data([0, 1, 0, 0]), Data("OTTO".utf8), Data("true".utf8)].contains(data.prefix(4))
    }
}

extension Font {
    static func viola(_ size: CGFloat, _ weight: Font.Weight = .regular, _ style: UIFont.TextStyle = .body) -> Font { Font(UIFont.viola(size, weight, style)) }

    static var hero: Font { viola(30, .semibold, .largeTitle) }
    static var heading: Font { viola(22, .semibold, .title2) }
    static var title: Font { viola(17, .semibold, .headline) }
    static var strong: Font { viola(15, .semibold, .subheadline) }
    static var text: Font { viola(16, .regular, .body) }
    static var note: Font { viola(14, .regular, .subheadline) }
    static var small: Font { viola(12, .medium, .caption1) }
}

extension UIFont {
    /// The brand's Latin font with its Kurdish one behind it, so a sentence can hold both. It grows with the phone's text size.
    static func viola(_ size: CGFloat, _ weight: Font.Weight = .regular, _ style: UIFont.TextStyle = .body) -> UIFont {
        guard let latin = BrandFonts.latinNames[weight] ?? BrandFonts.latinNames[.regular] else {
            let system: [Font.Weight: UIFont.Weight] = [.light: .light, .medium: .medium, .semibold: .semibold, .bold: .bold]
            return UIFontMetrics(forTextStyle: style).scaledFont(for: .systemFont(ofSize: size, weight: system[weight] ?? .regular))
        }
        let isHeavy = weight == .semibold || weight == .bold
        let behind = BrandFonts.arabicNames.count == 2 ? [UIFontDescriptor(name: BrandFonts.arabicNames[isHeavy ? 1 : 0], size: 0)] : []
        let descriptor = UIFontDescriptor(name: latin, size: size).addingAttributes([.cascadeList: behind])
        return UIFontMetrics(forTextStyle: style).scaledFont(for: UIFont(descriptor: descriptor, size: size))
    }
}

nonisolated enum Clock {
    private static func style() -> Date.FormatStyle {
        Date.FormatStyle(locale: Locale(identifier: "en_US"), calendar: ErbilTime.calendar, timeZone: ErbilTime.zone)
    }

    static func time(_ date: Date) -> String { date.formatted(style().hour(.defaultDigits(amPM: .abbreviated)).minute()) }
    static func day(_ date: Date) -> String { date.formatted(style().weekday(.wide).day().month(.wide)) }
    static func shortDay(_ date: Date) -> String { date.formatted(style().day().month(.abbreviated)) }
    static func weekday(_ date: Date) -> String { date.formatted(style().weekday(.abbreviated)) }
    static func month(_ date: Date) -> String { date.formatted(style().month(.wide).year()) }
    static func hour(_ date: Date) -> Int { ErbilTime.calendar.component(.hour, from: date) }

    /// "in 2 h 5 min", "12 min ago", "in 3 days".
    static func distance(from now: Date, to date: Date) -> String {
        let minutes = Int((date.timeIntervalSince(now) / 60).rounded(.towardZero))
        let far = abs(minutes)
        let words: String
        switch far {
        case 0: return "now"
        case ..<60: words = "\(far) min"
        case ..<(24 * 60): words = "\(far / 60) h" + (far % 60 > 0 ? " \(far % 60) min" : "")
        case ..<(48 * 60): words = "1 day"
        default: words = "\(far / (24 * 60)) days"
        }
        return minutes > 0 ? "in \(words)" : "\(words) ago"
    }
}
