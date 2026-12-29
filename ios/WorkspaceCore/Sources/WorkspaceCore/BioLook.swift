import Foundation

/// The colours of a bio page and the ready looks for it, the same ones as on the website.
public enum BioLook {
    public enum Colour: String, CaseIterable, Identifiable, Sendable {
        case page, panel, button, text, muted, accent, iconText, line, iconBg, accentSoft, avatarBg, topButton, topButtonText, cardBorder, glow1, glow2, browserTheme
        public var id: String { rawValue }
        public var title: String {
            switch self {
            case .page: "Page background";
            case .panel: "Profile surface";
            case .button: "Link card";
            case .text: "Main text";
            case .muted: "Secondary text";
            case .accent: "Accent"
            case .iconText: "Icon colour";
            case .line: "Border colour";
            case .iconBg: "Icon tile";
            case .accentSoft: "Soft accent";
            case .avatarBg: "Avatar backdrop";
            case .topButton: "Top buttons"
            case .topButtonText: "Top button icons";
            case .cardBorder: "Card outline";
            case .glow1: "Glow, top left";
            case .glow2: "Glow, bottom right";
            case .browserTheme: "Tab colour"
            }
        }
        /// What a page has before anybody chooses.
        public var usual: String {
            switch self {
            case .page: "#e6dbce";
            case .panel: "#faf6f0";
            case .button: "#fffdf9";
            case .text: "#302820";
            case .muted: "#83796f";
            case .accent, .iconText, .browserTheme: "#8d5b3d";
            case .line: "#e9dfd4"
            case .iconBg: "#f2e9df";
            case .accentSoft: "#f4ece3";
            case .avatarBg: "#f1e5d8";
            case .topButton: "#fffdf9";
            case .topButtonText: "#302820";
            case .cardBorder: "#ffffff";
            case .glow1: "#f5ede3";
            case .glow2: "#d5c2af"
            }
        }
    }
    public static let groups: [(title: String, words: String, colours: [Colour])] = [
        ("Surfaces", "The three large background areas.", [.page, .panel, .button]),
        ("Text and icons", "Everything that draws the eye.", [.text, .muted, .accent, .iconText]),
        ("Details", "Borders, tiles and outlines.", [.line, .iconBg, .accentSoft, .avatarBg, .topButton, .topButtonText, .cardBorder]),
        ("Background glow", "The two soft lights behind the card.", [.glow1, .glow2])
    ]

    public struct Theme: Identifiable, Sendable, Equatable {
        public var id: String, title: String, colours: [Colour: String]
    }

    private static func palette(
        _ page: String, _ panel: String, _ button: String, _ text: String, _ muted: String, _ accent: String, _ soft: String, _ line: String, top: String? = nil,
        _ own: [Colour: String] = [:]
    ) -> [Colour: String] {
        [
            .page: page, .panel: panel, .button: button, .text: text, .muted: muted, .accent: accent, .line: line, .iconText: text, .iconBg: soft, .accentSoft: soft,
            .avatarBg: soft,
            .cardBorder: panel, .glow1: panel, .glow2: soft, .browserTheme: panel, .topButton: top ?? button, .topButtonText: text
        ].merging(own) { $1 }
    }

    public static let themes: [Theme] = [
        Theme(
            id: "cream", title: "Soft cream",
            colours: palette("#b4aaa4", "#fff1e9", "#fffaf8", "#4f3321", "#7a5f4e", "#4f3321", "#fbe3d6", "#f0dccf", top: "#ffffff", [.topButtonText: "#000000"])),
        Theme(
            id: "viola", title: "Viola olive",
            colours: palette(
                "#ecebe7", "#fafaf7", "#ffffff", "#22231f", "#62645c", "#526044", "#eff0e8", "#dedfd5",
                [.iconText: "#3f4c33", .accentSoft: "#e5e9dc", .glow1: "#e0e4d4", .glow2: "#d3d5ca", .browserTheme: "#526044"])),
        Theme(id: "white", title: "Clean white", colours: palette("#e4e4e2", "#ffffff", "#f4f4f2", "#161616", "#666666", "#161616", "#ececea", "#e4e4e2")),
        Theme(id: "night", title: "Night", colours: palette("#050505", "#141414", "#232323", "#f6f1e4", "#a8a49a", "#f4e8be", "#2f2e2a", "#333333")),
        Theme(id: "coffee", title: "Coffee", colours: palette("#1f1510", "#3b271c", "#4d3527", "#fbeee0", "#cdb39e", "#e9b887", "#5d4231", "#64483a")),
        Theme(id: "rose", title: "Rose", colours: palette("#d9b8bb", "#fff0f1", "#ffffff", "#6b2737", "#96606b", "#a83f57", "#fbdde1", "#f3d3d8")),
        Theme(id: "sky", title: "Sky", colours: palette("#a9bccb", "#eef6fc", "#ffffff", "#17364f", "#577389", "#1f6aa5", "#d9eaf7", "#d3e3ef")),
        Theme(id: "forest", title: "Forest", colours: palette("#12211a", "#1d3529", "#294838", "#f0f5e9", "#aec2b2", "#c8dc9c", "#355a47", "#3b5f4d")),
        Theme(id: "festive", title: "Festive red", colours: palette("#8e0b10", "#fdeeee", "#ffffff", "#8a070b", "#a94a4d", "#b00b10", "#fde8e8", "#f3cccc"))
    ]

    /// A starting point for the page's shape. Links, photo and texts stay.
    public struct Style: Identifiable, Sendable {
        public var id: String, title: String, words: String, font: String
        var theme: [String: JSON], shows: [BioPage.Part: Bool]
    }
    public static let styles: [Style] = [
        Style(
            id: "modern", title: "Modern", words: "Photo, name and big round buttons with centred text.", font: "albert",
            theme: [
                "cardStyle": "sheet", "glow": false, "deco": false, "brandStyle": "viola", "radius": 24, "width": 580, "shadow": 42, "linkLayout": "center", "linkAction": "menu",
                "linkHeight": 64, "linkGap": 14, "linkRadius": 32,
                "linkBorder": false, "iconSize": 48, "iconTile": false, "avatarSize": 96, "avatarRing": false, "avatarShape": "circle"
            ], shows: [.brand: true, .brandTag: false, .shareButton: true, .avatar: true, .title: true, .kicker: false, .linksHeading: false, .linkCount: false, .footer: false]),
        Style(
            id: "classic", title: "Classic card", words: "A floating card with icon tiles, headings and arrows.", font: "sans",
            theme: [
                "cardStyle": "floating", "glow": true, "deco": true, "brandStyle": "name", "radius": 28, "width": 480, "shadow": 12, "linkLayout": "classic", "linkAction": "arrow",
                "linkHeight": 70, "linkGap": 10, "linkRadius": 18,
                "linkBorder": true, "iconSize": 44, "iconTile": true, "avatarSize": 112, "avatarRing": true, "avatarShape": "circle"
            ], shows: [.brand: true, .brandTag: true, .shareButton: true, .avatar: true, .title: true, .kicker: true, .linksHeading: true, .linkCount: true, .footer: true]),
        Style(
            id: "tiles", title: "Tiles", words: "Two links side by side, icon on top.", font: "albert",
            theme: [
                "cardStyle": "sheet", "glow": false, "deco": false, "brandStyle": "logo", "radius": 24, "width": 580, "shadow": 42, "linkLayout": "grid", "linkAction": "none",
                "linkHeight": 96, "linkGap": 14, "linkRadius": 24,
                "linkBorder": false, "iconSize": 52, "iconTile": false, "avatarSize": 96, "avatarRing": false, "avatarShape": "circle"
            ], shows: [.brand: false, .brandTag: false, .shareButton: true, .avatar: true, .title: true, .kicker: false, .linksHeading: false, .linkCount: false, .footer: false])
    ]

    // MARK: Colours from a client's own brand

    private static func parts(_ hex: String) -> [Double] {
        let value = Int(hex.dropFirst(), radix: 16) ?? 0
        return [Double(value >> 16 & 255), Double(value >> 8 & 255), Double(value & 255)]
    }
    public static func isHex(_ text: String) -> Bool { text.wholeMatch(of: /#[0-9A-Fa-f]{6}/) != nil }
    /// `part` of the second colour in the first: 0 is all of the first.
    public static func mix(_ first: String, _ second: String, _ part: Double) -> String {
        "#"
            + zip(parts(first), parts(second)).map { one, two in
                let value = Int((one + (two - one) * part).rounded())
                return (value < 16 ? "0" : "") + String(value, radix: 16)
            }.joined()
    }
    static func luminance(_ hex: String) -> Double {
        let linear = parts(hex).map { part -> Double in
            let v = part / 255; return v <= 0.04045 ? v / 12.92 : power((v + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * linear[0] + 0.7152 * linear[1] + 0.0722 * linear[2]
    }
    private static func power(_ base: Double, _ exponent: Double) -> Double { Foundation.pow(base, exponent) }
    public static func contrast(_ first: String, _ second: String) -> Double {
        let one = luminance(first), two = luminance(second)
        return (max(one, two) + 0.05) / (min(one, two) + 0.05)
    }
    /// The same colour, moved toward black or white until it can be read on the other.
    public static func readable(_ colour: String, on surface: String, _ wanted: Double) -> String {
        let toward = luminance(surface) > 0.35 ? "#000000" : "#ffffff"
        for step in 0 ... 20 { let next = mix(colour, toward, Double(step) / 20); if contrast(next, surface) >= wanted { return next } }
        return toward
    }

    private static func build(_ page: String, _ panel: String, _ button: String, _ text: String, _ accent: String) -> [Colour: String] {
        let soft = mix(panel, accent, 0.12)
        return [
            .page: page, .panel: panel, .button: button, .text: text, .accent: accent, .muted: readable(mix(text, panel, 0.32), on: panel, 4.5), .line: mix(panel, text, 0.14),
            .iconText: readable(accent, on: soft, 3), .iconBg: soft, .accentSoft: soft,
            .avatarBg: soft, .cardBorder: panel, .glow1: panel, .glow2: soft, .browserTheme: panel, .topButton: button, .topButtonText: text
        ]
    }

    /// Two looks from a client's brand colours, always readable.
    public static func brand(main: String, accent: String?) -> [Theme] {
        let second = accent == main ? nil : accent, pale = second.flatMap { luminance($0) > 0.6 ? $0 : nil }
        let deep = luminance(main) < 0.75 ? main : second.flatMap { luminance($0) < 0.75 ? $0 : nil } ?? "#1b1b1b"
        let panel = pale.map { mix($0, "#ffffff", 0.35) } ?? mix(deep, "#ffffff", 0.93)
        let light = build(mix(deep, "#ffffff", 0.62), panel, mix(panel, "#ffffff", 0.75), readable(deep, on: panel, 7), readable(deep, on: panel, 3))
        let card = luminance(deep) < 0.12 ? deep : mix(deep, "#000000", 0.55), text = readable(pale ?? "#ffffff", on: card, 7)
        let highlight = readable(second.flatMap { luminance($0) > 0.15 ? $0 : nil } ?? text, on: card, 4.5)
        return [
            Theme(id: "brand-light", title: "Brand light", colours: light),
            Theme(id: "brand-dark", title: "Brand dark", colours: build(mix(card, "#000000", 0.45), card, mix(card, "#ffffff", 0.12), text, highlight))
        ]
    }
}

extension JSON: ExpressibleByStringLiteral, ExpressibleByBooleanLiteral, ExpressibleByIntegerLiteral {
    public init(stringLiteral value: String) { self = .string(value) }
    public init(booleanLiteral value: Bool) { self = .bool(value) }
    public init(integerLiteral value: Int) { self = .int(value) }
}
