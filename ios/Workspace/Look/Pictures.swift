import ImageIO
import UIKit
import UniformTypeIdentifiers
import WorkspaceCore

/// Loads pictures with the person's session, makes them as small as they are shown, and keeps them: in the memory for the
/// screen that is open, and on the phone for the next start. A picture that was seen once never needs the internet again.
final class Pictures {
    static let shared = Pictures()
    private let kept: NSCache<NSString, UIImage> = {
        let kept = NSCache<NSString, UIImage>()
        // Without a limit iOS closes the app when many large pictures were looked at.
        kept.totalCostLimit = 120 << 20
        return kept
    }()
    /// The same face stands in many rows. It is asked for once.
    private var running: [NSString: Task<UIImage?, Never>] = [:]
    /// Goes up at sign out, so a picture that was on its way is not kept for the next person.
    private var turn = 0

    private static func name(_ address: String, _ side: CGFloat) -> NSString { "\(address)@\(Int(side))" as NSString }

    /// Only our own site and other https addresses. The cookie storage gives the session to our site alone.
    private static func place(_ address: String?) -> URL? {
        guard let address, !address.isEmpty, let url = URL(string: address, relativeTo: AppModel.site)?.absoluteURL, url.scheme == "https" else { return nil }
        return url
    }

    /// The picture when it is in the memory: a row that comes back while scrolling has it with its first drawing.
    func known(_ address: String?, side: CGFloat) -> UIImage? { address.flatMap { kept.object(forKey: Self.name($0, side)) } }

    func picture(_ address: String?, side: CGFloat) async -> UIImage? {
        #if DEBUG
        if let drawn = Demo.picture(address) { return drawn }
        #endif
        guard let address, let url = Self.place(address) else { return nil }
        let name = Self.name(address, side)
        if let known = kept.object(forKey: name) { return known }
        if let running = running[name] { return await running.value }
        let turn = turn, work = Task { await PictureShelf.picture(url, side: side) }
        running[name] = work
        let found = await work.value
        if turn == self.turn {
            running[name] = nil
            if let found { keep(found, name) }
        }
        return found
    }

    func picture(file: URL, side: CGFloat) async -> UIImage? {
        let name = Self.name(file.path(), side)
        if let known = kept.object(forKey: name) { return known }
        guard let small = await PictureShelf.small(file, side: side) else { return nil }
        keep(small, name)
        return small
    }

    /// Brings pictures to the phone before somebody looks at them, a few at a time. What is there already is not asked for.
    func fetch(_ addresses: [String], until: Date) async {
        #if DEBUG
        if Demo.isOn { return }
        #endif
        var seen = Set<URL>()
        let places = addresses.compactMap(Self.place).filter { seen.insert($0).inserted }
        await withTaskGroup(of: Void.self) { group in
            for (index, place) in places.enumerated() {
                if index >= 4 { await group.next() }
                if Task.isCancelled || Date.now > until { return }
                group.addTask { await PictureShelf.bring(place) }
            }
        }
    }

    private func keep(_ picture: UIImage, _ name: NSString) {
        kept.setObject(picture, forKey: name, cost: picture.cgImage.map { $0.bytesPerRow * $0.height } ?? 0)
    }

    func tidy() async { await PictureShelf.tidy() }

    func clear() {
        turn += 1
        for work in running.values { work.cancel() }
        running = [:]
        kept.removeAllObjects()
        PictureShelf.clear()
    }
}

/// The pictures on the phone. Each is kept as it came, and once more for every size it was shown in, which is read many
/// times faster. All of it happens off the main thread, so nothing on the screen waits.
nonisolated enum PictureShelf {
    private static var folder: URL { URL.cachesDirectory.appending(path: "shown-pictures", directoryHint: .isDirectory) }
    private static let most = (file: 15 << 20, all: 300 << 20)
    /// The same address can hold another picture one day. After this time it is asked for again, unseen.
    private static let fresh: TimeInterval = 14 * 86400

    private static let session: URLSession = {
        let settings = URLSessionConfiguration.default
        settings.httpCookieStorage = .shared
        settings.urlCache = nil
        settings.timeoutIntervalForRequest = 30
        return URLSession(configuration: settings)
    }()

    private static func file(_ url: URL) -> URL { folder.appending(path: WorkspaceHTTP.shelf(url)) }
    private static func day(_ file: URL) -> Date? { (try? FileManager.default.attributesOfItem(atPath: file.path(percentEncoded: false)))?[.modificationDate] as? Date }

    @concurrent static func picture(_ url: URL, side: CGFloat) async -> UIImage? {
        let whole = file(url), ready = whole.appendingPathExtension("\(Int(side))")
        if let came = day(whole) {
            if Date.now.timeIntervalSince(came) > fresh { Task.detached(priority: .background) { await load(url) } }
            if let made = day(ready), made >= came, let picture = read(ready, side: side) { return picture }
        } else if await !load(url) {
            return nil
        }
        guard let picture = read(whole, side: side) else {
            // No picture after all. The next try asks the server again.
            try? FileManager.default.removeItem(at: whole)
            return nil
        }
        if side <= 800 { write(picture, ready) }
        return picture
    }

    @concurrent static func small(_ file: URL, side: CGFloat) async -> UIImage? { read(file, side: side) }

    /// Ahead of time. It leaves people alone who save their data.
    @concurrent static func bring(_ url: URL) async { if day(file(url)) == nil { _ = await load(url, isAhead: true) } }

    @discardableResult @concurrent private static func load(_ url: URL, isAhead: Bool = false) async -> Bool {
        var request = URLRequest(url: url)
        request.setValue(await Browser.userAgent, forHTTPHeaderField: "User-Agent")
        if isAhead {
            request.allowsConstrainedNetworkAccess = false
            request.networkServiceType = .background
        }
        guard let (data, answer) = try? await session.data(for: request), (answer as? HTTPURLResponse)?.statusCode == 200, !data.isEmpty, data.count <= most.file,
            answer.mimeType?.hasPrefix("text/") != true, !Task.isCancelled
        else { return false }
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        return (try? data.write(to: file(url), options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])) != nil
    }

    /// Unpacked here and now. Without that the main thread does it with the first drawing, and the page stutters.
    private static func read(_ file: URL, side: CGFloat) -> UIImage? {
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceCreateThumbnailWithTransform: true, kCGImageSourceShouldCacheImmediately: true,
            kCGImageSourceThumbnailMaxPixelSize: max(side, 32) * 1.4
        ]
        guard let source = CGImageSourceCreateWithURL(file as CFURL, [kCGImageSourceShouldCache: false] as CFDictionary) else { return nil }
        return CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary).map { UIImage(cgImage: $0) }
    }

    private static func write(_ picture: UIImage, _ file: URL) {
        guard let image = picture.cgImage else { return }
        let isSolid = [.none, .noneSkipFirst, .noneSkipLast].contains(image.alphaInfo)
        guard let data = isSolid ? picture.jpegData(compressionQuality: 0.88) : picture.pngData() else { return }
        try? data.write(to: file, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
    }

    /// The pictures that came first go first when there are too many.
    @concurrent static func tidy() async {
        // Where an earlier version kept them.
        try? FileManager.default.removeItem(at: URL.cachesDirectory.appending(path: "pictures"))
        let keys: Set<URLResourceKey> = [.fileSizeKey, .contentModificationDateKey]
        let files = ((try? FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: Array(keys))) ?? []).compactMap { file in
            (try? file.resourceValues(forKeys: keys)).map { (file: file, size: $0.fileSize ?? 0, day: $0.contentModificationDate ?? .distantPast) }
        }
        var room = most.all
        for one in files.sorted(by: { $0.day > $1.day }) {
            room -= one.size
            if room < 0 { try? FileManager.default.removeItem(at: one.file) }
        }
    }

    static func clear() { try? FileManager.default.removeItem(at: folder) }
}
