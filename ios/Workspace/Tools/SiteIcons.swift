import CryptoKit
import ImageIO
import SwiftUI
import WorkspaceCore

/// The icon of a website, and how it wants to stand on its tile.
nonisolated struct SiteIcon: Sendable {
    var image: UIImage
    /// A whole square, made to fill the tile like an app's icon.
    var fills = false
    /// Dark lines on nothing, which the dark screen would swallow.
    var isDark = false

    static let side = 192

    /// The largest picture in the file, as small as it is shown.
    init?(_ data: Data) {
        guard let source = CGImageSourceCreateWithData(data as CFData, nil), let place = Self.largest(source)?.place else { return nil }
        let options: [CFString: Any] = [kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceThumbnailMaxPixelSize: Self.side]
        guard let picture = CGImageSourceCreateThumbnailAtIndex(source, place, options as CFDictionary) else { return nil }
        image = UIImage(cgImage: picture)
        look(at: picture)
    }

    /// The longer side in pixels of the largest picture. An .ico holds several.
    static func side(of data: Data) -> Int? { CGImageSourceCreateWithData(data as CFData, nil).flatMap { largest($0)?.side } }

    private static func largest(_ source: CGImageSource) -> (place: Int, side: Int)? {
        (0 ..< min(CGImageSourceGetCount(source), 32)).compactMap { place in
            guard let facts = CGImageSourceCopyPropertiesAtIndex(source, place, nil) as? [CFString: Any], let width = facts[kCGImagePropertyPixelWidth] as? Int,
                let height = facts[kCGImagePropertyPixelHeight] as? Int, (1 ... 4096).contains(width), (1 ... 4096).contains(height)
            else { return nil }
            return (place, max(width, height))
        }.max { $0.side < $1.side }
    }

    private mutating func look(at picture: CGImage) {
        let side = 32
        var dots = [UInt8](repeating: 0, count: side * side * 4)
        let isDrawn = dots.withUnsafeMutableBytes { room in
            guard
                let page = CGContext(
                    data: room.baseAddress, width: side, height: side, bitsPerComponent: 8, bytesPerRow: side * 4, space: CGColorSpaceCreateDeviceRGB(),
                    bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
            else { return false }
            page.draw(picture, in: CGRect(x: 0, y: 0, width: side, height: side))
            return true
        }
        guard isDrawn else { return }
        // Around the corners a square may be round already, because the tile is too. A round logo is empty at these places.
        let edge = [9, 16, 22].flatMap { [($0, 0), ($0, side - 1), (0, $0), (side - 1, $0)] }
        fills = min(picture.width, picture.height) >= 96 && picture.width == picture.height && edge.allSatisfy { dots[($0.1 * side + $0.0) * 4 + 3] > 240 }
        var light = 0, count = 0
        for dot in stride(from: 0, to: dots.count, by: 4) where dots[dot + 3] > 128 {
            light += (Int(dots[dot]) * 3 + Int(dots[dot + 1]) * 6 + Int(dots[dot + 2])) / 10
            count += 1
        }
        isDark = !fills && count > 0 && light / count < 70
    }
}

/// Finds and keeps the icons of the websites in the Password Manager. Only the website itself is asked, never a service in between.
final class SiteIcons {
    static let shared = SiteIcons()
    private struct Known { var icon: SiteIcon?, until: Date }
    private var known: [URL: Known] = [:]
    private var running: [URL: Task<SiteIcon?, Never>] = [:]
    /// Goes up at sign out, so an answer still on its way is not written for the next person.
    private var round = 0
    private let folder = URL.cachesDirectory.appending(path: "site-icons", directoryHint: .isDirectory)

    /// What is there at once.
    func ready(_ address: String) -> SiteIcon? { SiteAddress.origin(address).flatMap { known[$0]?.icon } }

    func icon(_ address: String) async -> SiteIcon? {
        guard let site = SiteAddress.origin(address) else { return nil }
        #if DEBUG
        if Demo.isOn { return Demo.siteIcon(site) }
        #endif
        if let one = known[site], one.until > .now { return one.icon }
        if let task = running[site] { return await task.value }
        let file = folder.appending(path: SHA256.hash(data: Data(site.absoluteString.utf8)).map { String(format: "%02x", $0) }.joined()), started = round
        let task = Task { () -> SiteIcon? in
            let (icon, until) = await Self.look(site, file, old: known[site]?.icon)
            if started == round { (known[site], running[site]) = (Known(icon: icon, until: until), nil) } else { try? FileManager.default.removeItem(at: file) }
            return icon
        }
        running[site] = task
        return await task.value
    }

    /// An icon stays a month. A site without one is asked again after a day, and one that could not be reached after ten minutes.
    @concurrent private static func look(_ site: URL, _ file: URL, old: SiteIcon?) async -> (SiteIcon?, Date) {
        let day = 86400.0
        let saved = try? Data(contentsOf: file), made = (try? file.resourceValues(forKeys: [.contentModificationDateKey]))?.contentModificationDate
        let kept = saved.flatMap(SiteIcon.init)
        if let saved, let made {
            let until = made.addingTimeInterval(saved.isEmpty ? day : 30 * day)
            if until > .now, saved.isEmpty || kept != nil { return (kept, until) }
        }
        do {
            let finder = SiteIconFinder(side: SiteIcon.side(of:)) { try await SiteReader.read($0, $1, of: site) }
            let icon = try await finder.icon(of: site).flatMap(SiteIcon.init)
            if icon == nil, let last = kept ?? old { return (last, .now.addingTimeInterval(day)) }
            try? FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
            try? (icon?.image.pngData() ?? Data()).write(to: file, options: .atomic)
            return (icon, .now.addingTimeInterval(icon == nil ? day : 30 * day))
        } catch { return (kept ?? old, .now.addingTimeInterval(600)) }
    }

    /// At sign out. Which services a team uses is nobody else's business.
    func clear() {
        round += 1
        running.values.forEach { $0.cancel() }
        (known, running) = ([:], [:])
        try? FileManager.default.removeItem(at: folder)
    }
}

/// A service on its tile. Its first letters stand in until the icon is there, and stay when the site has none.
struct ServiceIcon: View {
    var url: String
    var name: String
    var size: CGFloat = 46
    @State private var found: SiteIcon?

    var body: some View {
        let icon = found ?? SiteIcons.shared.ready(url), shape = RoundedRectangle(cornerRadius: size * 0.28, style: .continuous)
        ZStack {
            shape.fill(icon?.isDark == true ? AnyShapeStyle(Color(hex: 0xF4F4F2)) : AnyShapeStyle(Look.inset))
            if let icon {
                Image(uiImage: icon.image).resizable().interpolation(.high).scaledToFit().padding(icon.fills ? 0 : size * 0.2).transition(.opacity)
            } else {
                Text(name.initials.prefix(1)).font(.viola(size * 0.42, .semibold)).foregroundStyle(Look.cream).minimumScaleFactor(0.5).transition(.opacity)
            }
        }
        .frame(width: size, height: size).clipShape(shape).overlay { shape.strokeBorder(.white.opacity(0.1), lineWidth: 0.5) }
        .animation(.smooth(duration: 0.25), value: icon == nil).accessibilityHidden(true)
        .task(id: url) {
            found = nil
            let icon = await SiteIcons.shared.icon(url)
            if !Task.isCancelled { found = icon }
        }
    }
}
