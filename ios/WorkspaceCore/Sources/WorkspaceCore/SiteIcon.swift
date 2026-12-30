import Foundation

/// Which addresses the app may ask for the icon of a saved account: the account's own website, and nothing at home or in the office.
public enum SiteAddress {
    /// The name two accounts of one service share: `https://www.Example.com/login` and `example.com` are both `example.com`.
    public static func host(_ text: String) -> String? {
        guard let host = whole(text)?.host() else { return nil }
        return bare(host)
    }

    /// The website's front door. The saved path, question and names in front of the address never leave the phone.
    public static func origin(_ text: String) -> URL? {
        guard let site = whole(text), let host = site.host()?.lowercased(), isPublic(host) else { return nil }
        // A port of the open protocol does not speak the closed one, and iOS only speaks that.
        let port = site.scheme == "https" ? site.port.map { ":\($0)" } ?? "" : ""
        return URL(string: "https://\(host)\(port)/")
    }

    private static func whole(_ text: String) -> URL? {
        let text = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let site = URL(string: text.contains("://") ? text : "https://\(text)"), ["https", "http"].contains(site.scheme?.lowercased()), site.host()?.isEmpty == false else {
            return nil
        }
        return site
    }

    private static func bare(_ host: String) -> String {
        var host = host.lowercased()
        if host.hasSuffix(".") { host.removeLast() }
        return host.hasPrefix("www.") && host.count { $0 == "." } > 1 ? String(host.dropFirst(4)) : host
    }

    /// A name of the open internet. Numbers are refused in every way of writing them: no real ending begins with a digit.
    public static func isPublic(_ host: String) -> Bool {
        let parts = bare(host).split(separator: ".", omittingEmptySubsequences: false)
        guard parts.count > 1, !parts.contains(""), !host.contains(":"), let ending = parts.last, ending.first?.isLetter == true else { return false }
        return !["local", "localhost", "internal", "intranet", "lan", "home", "corp", "private", "arpa", "test", "invalid", "onion"].contains(ending)
    }

    /// The number a name leads to: 4 or 16 bytes. A public name can still point into the person's own network.
    public static func isPublic(number: [UInt8]) -> Bool {
        if number.count == 4 {
            switch (number[0], number[1]) {
            case (0, _), (10, _), (127, _), (169, 254), (192, 168), (224..., _): return false
            case (100, 64 ... 127), (172, 16 ... 31): return false
            case (192, 0): return number[2] != 0
            default: return true
            }
        }
        guard number.count == 16 else { return false }
        // An older number inside a newer one.
        if number.prefix(10).allSatisfy({ $0 == 0 }), number[10] == 0xFF, number[11] == 0xFF { return isPublic(number: Array(number.suffix(4))) }
        if number.prefix(12) == [0, 0x64, 0xFF, 0x9B, 0, 0, 0, 0, 0, 0, 0, 0] { return isPublic(number: Array(number.suffix(4))) }
        return !number.prefix(12).allSatisfy { $0 == 0 } && number[0] & 0xFE != 0xFC && number[0] != 0xFF && !(number[0] == 0xFE && number[1] & 0x80 == 0x80)
    }

    /// The same website, also under another of its names: `accounts.example.com` and `example.com`.
    public static func isSame(_ one: String, as other: String) -> Bool { family(one) == family(other) }

    private static func family(_ host: String) -> String {
        let parts = bare(host).split(separator: ".")
        let two = parts.suffix(2).joined(separator: ".")
        let isShared =
            sharedEndings.contains(two)
            || (parts.last?.count == 2 && parts.count > 2 && ["co", "com", "org", "net", "gov", "edu", "ac", "or", "ne", "go"].contains(parts[parts.count - 2]))
        return isShared ? parts.suffix(3).joined(separator: ".") : two
    }

    /// Hosts that give every customer a name of their own.
    private static let sharedEndings: Set = [
        "github.io", "gitlab.io", "vercel.app", "netlify.app", "pages.dev", "workers.dev", "web.app", "firebaseapp.com", "herokuapp.com", "myshopify.com", "wordpress.com",
        "blogspot.com", "wixsite.com", "webflow.io", "framer.app", "notion.site", "cloudfront.net", "amazonaws.com", "azurewebsites.net", "onrender.com", "fly.dev", "canva.site"
    ]
}

/// An icon that a page or its manifest names, with the size it says it has.
public struct IconLink: Equatable, Sendable {
    public var url: URL
    public var side: Int

    /// Sharp enough for the largest place that shows it, at three pixels a point.
    public static let enough = 160

    /// The smallest sharp one first, because it is quick; then the others from the largest down.
    static func ordered(_ links: [IconLink]) -> [IconLink] {
        let sharp = links.filter { $0.side >= enough }.sorted { $0.side < $1.side }, small = links.filter { $0.side < enough }.sorted { $0.side > $1.side }
        return (sharp + small).reduce(into: []) { all, one in if !all.contains(where: { $0.url == one.url }) { all.append(one) } }
    }
}

/// The part of a web page that names its icons.
public struct IconPage: Equatable, Sendable {
    public var icons: [IconLink] = []
    public var manifest: URL?

    public init(_ html: Data, at address: URL) {
        var base = address, touch: [IconLink] = [], plain: [IconLink] = []
        for tag in Self.tags(html) {
            guard let link = tag.values["href"]?.trimmingCharacters(in: .whitespacesAndNewlines), !link.isEmpty, let url = URL(string: link, relativeTo: base)?.absoluteURL else {
                continue
            }
            if tag.name == "base" {
                base = url
                continue
            }
            let kinds = Set((tag.values["rel"] ?? "").lowercased().split(whereSeparator: \.isWhitespace))
            if kinds.contains("manifest") { manifest = manifest ?? url }
            guard Self.isPicture(url, tag.values["type"]) else { continue }
            let side = Self.side(tag.values["sizes"])
            if kinds.contains("apple-touch-icon") || kinds.contains("apple-touch-icon-precomposed") {
                touch.append(IconLink(url: url, side: side ?? 180))
            } else if kinds.contains("icon") {
                plain.append(IconLink(url: url, side: side ?? 32))
            }
        }
        icons = touch + plain
    }

    /// The icons of a web app's manifest. One made to be cut has a wide edge and one for a single colour has no colours, so both stay out.
    static func manifest(_ data: Data, at address: URL) -> [IconLink] {
        struct Manifest: Decodable { struct Icon: Decodable { var src: String?, sizes: String?, type: String?, purpose: String? }; var icons: [Icon]? }
        let icons = (try? JSONDecoder().decode(Manifest.self, from: data))?.icons ?? []
        return icons.compactMap { one in
            guard let src = one.src, let url = URL(string: src, relativeTo: address)?.absoluteURL, isPicture(url, one.type) else { return nil }
            if let purpose = one.purpose?.lowercased(), !purpose.isEmpty, !purpose.contains("any") { return nil }
            return IconLink(url: url, side: side(one.sizes) ?? 32)
        }
    }

    /// iOS has no reader for drawings, and an icon written into the page itself is never a large one.
    private static func isPicture(_ url: URL, _ type: String?) -> Bool {
        ["https", "http"].contains(url.scheme) && url.pathExtension.lowercased() != "svg" && type?.lowercased().contains("svg") != true
    }

    /// `16x16 180x180` is 180. "any" says nothing about a bitmap.
    private static func side(_ sizes: String?) -> Int? {
        sizes?.lowercased().split(whereSeparator: \.isWhitespace).compactMap { $0.split(separator: "x").first.flatMap { Int($0) } }.max()
    }

    private struct Tag { var name: String, values: [String: String] }

    /// Every `link` and `base`, without what stands in comments and scripts.
    private static func tags(_ html: Data) -> [Tag] {
        let text = Array(html), low = text.map { (65 ... 90).contains($0) ? $0 + 32 : $0 }
        var at = 0, found: [Tag] = []
        func starts(_ word: String, _ place: Int) -> Bool { low[place...].starts(with: word.utf8) }
        func after(_ word: String, _ place: Int) -> Int {
            var place = place
            while place < low.count {
                if low[place] == word.utf8.first, starts(word, place) { return place + word.utf8.count }
                place += 1
            }
            return low.count
        }
        func isSpace(_ place: Int) -> Bool { low[place] <= 32 }
        while at < low.count {
            guard low[at] == 60 else {
                at += 1
                continue
            }
            if starts("<!--", at) {
                at = after("-->", at + 4)
            } else if starts("<script", at) {
                at = after("</script", at)
            } else if starts("<style", at) {
                at = after("</style", at)
            } else if let name = ["link", "base"].first(where: { starts("<\($0)", at) }), at + 5 < low.count, isSpace(at + 5) || low[at + 5] == 47 {
                at += 5
                var values: [String: String] = [:]
                while at < low.count, low[at] != 62 {
                    if isSpace(at) || low[at] == 47 || low[at] == 61 {
                        at += 1
                        continue
                    }
                    let start = at
                    while at < low.count, !isSpace(at), low[at] != 61, low[at] != 62, low[at] != 47 { at += 1 }
                    let key = String(decoding: low[start ..< at], as: UTF8.self)
                    while at < low.count, isSpace(at) { at += 1 }
                    guard at < low.count, low[at] == 61 else {
                        values[key] = values[key] ?? ""
                        continue
                    }
                    at += 1
                    while at < low.count, isSpace(at) { at += 1 }
                    guard at < low.count else { break }
                    let quote = low[at] == 34 || low[at] == 39 ? low[at] : nil
                    if quote != nil { at += 1 }
                    let first = at
                    while at < low.count, quote.map({ low[at] != $0 }) ?? (!isSpace(at) && low[at] != 62) { at += 1 }
                    values[key] = values[key] ?? String(decoding: text[first ..< at], as: UTF8.self).replacingOccurrences(of: "&amp;", with: "&")
                    if quote != nil { at += 1 }
                }
                found.append(Tag(name: name, values: values))
            } else {
                at += 1
            }
        }
        return found
    }
}

/// Finds the best icon a website has for itself. How a file is read and measured is the app's.
public struct SiteIconFinder: Sendable {
    public enum Kind: Sendable {
        /// Only the beginning of the page, up to the end of its head.
        case page, manifest, picture
        public var most: Int { self == .picture ? 2 << 20 : 768 << 10 }
    }
    /// The file and where it was in the end. Nil when the site does not give it; an error when the site could not be reached.
    public typealias Read = @Sendable (URL, Kind) async throws -> (data: Data, url: URL)?

    private let read: Read
    private let side: @Sendable (Data) -> Int?
    public init(side: @escaping @Sendable (Data) -> Int?, read: @escaping Read) { (self.side, self.read) = (side, read) }

    public func icon(of site: URL) async throws -> Data? {
        var best: (data: Data, side: Int)?, problem: (any Error)?, tried: Set<URL> = []

        func ask(_ url: URL, _ kind: Kind) async -> (data: Data, url: URL)? {
            guard !Task.isCancelled, let url = Self.allowed(url, for: site) else { return nil }
            do { return try await read(url, kind) } catch {
                problem = error
                return nil
            }
        }
        /// True when a sharp one is there.
        func take(_ links: [IconLink]) async -> Bool {
            let own = links.compactMap { link in Self.allowed(link.url, for: site).map { IconLink(url: $0, side: link.side) } }
            for link in IconLink.ordered(own) where tried.count < 6 && link.side > best?.side ?? 0 && tried.insert(link.url).inserted {
                guard let file = await ask(link.url, .picture), let size = side(file.data), size > best?.side ?? 0 else { continue }
                best = (file.data, size)
                if size >= IconLink.enough { return true }
            }
            return false
        }

        var links: [IconLink] = []
        if let home = await ask(site, .page) {
            let page = IconPage(home.data, at: home.url)
            links = page.icons
            if !links.contains(where: { $0.side >= IconLink.enough }), let manifest = page.manifest, let file = await ask(manifest, .manifest) {
                links += IconPage.manifest(file.data, at: file.url)
            }
        }
        if await take(links) { return best?.data }
        // Many sites have these without saying so, and give them also to those who may not see the page.
        for (path, side) in [("apple-touch-icon.png", 180), ("favicon.ico", 48)] where await take([IconLink(url: site.appending(path: path), side: side)]) { break }
        if best == nil, let problem { throw problem }
        return best?.data
    }

    /// The same address over the closed protocol, when it belongs to this website.
    public static func allowed(_ url: URL, for site: URL) -> URL? {
        guard let host = url.host(), let own = site.host(), SiteAddress.isPublic(host), SiteAddress.isSame(host, as: own),
            var parts = URLComponents(url: url, resolvingAgainstBaseURL: true)
        else { return nil }
        if parts.scheme == "http" { (parts.scheme, parts.port) = ("https", nil) }
        (parts.user, parts.password, parts.fragment) = (nil, nil, nil)
        return parts.scheme == "https" ? parts.url : nil
    }
}
