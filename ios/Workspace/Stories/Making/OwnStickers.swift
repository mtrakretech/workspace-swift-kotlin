import SwiftUI
import WorkspaceCore

/// Stickers a person brought along: square pictures with see-through ground, kept on this phone only. The server knows no
/// pictures as stickers, so a story that is posted has them drawn into its photo or video.
@Observable final class OwnStickers {
    static let shared = OwnStickers()
    static let most = 60
    private(set) var names: [String] = []
    /// Also those that were deleted while they still lie on a story.
    @ObservationIgnored private var pictures: [String: UIImage] = [:]
    private static let folder = URL.applicationSupportDirectory.appending(path: "own-stickers", directoryHint: .isDirectory)

    private init() {
        let files = (try? FileManager.default.contentsOfDirectory(at: Self.folder, includingPropertiesForKeys: nil)) ?? []
        // The name begins with the time, so the newest is first.
        names = files.filter { $0.pathExtension == "png" }.map { $0.deletingPathExtension().lastPathComponent }.sorted(by: >)
    }

    private static func file(_ name: String) -> URL { folder.appending(path: "\(name).png") }

    func picture(_ name: String) -> UIImage? {
        if let known = pictures[name] { return known }
        guard let found = UIImage(contentsOfFile: Self.file(name).path(percentEncoded: false)) else { return nil }
        pictures[name] = found
        return found
    }

    func add(_ data: Data) async throws {
        guard names.count < Self.most else { throw Trouble("You have \(Self.most) stickers of your own. Delete one first.") }
        guard let whole = await StoryImage.read(data, side: 768), let square = await Self.squared(whole), let picture = UIImage(data: square) else {
            throw Trouble("This picture cannot be opened here. Choose a PNG.")
        }
        let name = "\(Int(Date.now.timeIntervalSince1970 * 1000))-\(UUID().uuidString.prefix(8))"
        try FileManager.default.createDirectory(at: Self.folder, withIntermediateDirectories: true)
        try square.write(to: Self.file(name), options: .atomic)
        pictures[name] = picture
        names.insert(name, at: 0)
    }

    func remove(_ name: String) {
        _ = picture(name)
        try? FileManager.default.removeItem(at: Self.file(name))
        names.removeAll { $0 == name }
    }

    func clear() {
        try? FileManager.default.removeItem(at: Self.folder)
        (names, pictures) = ([], [:])
    }

    /// In the middle of a square. What was see-through stays see-through.
    @concurrent private static func squared(_ picture: UIImage) async -> Data? {
        let side = max(picture.size.width, picture.size.height)
        guard side > 0 else { return nil }
        let format = UIGraphicsImageRendererFormat()
        (format.scale, format.opaque) = (1, false)
        return UIGraphicsImageRenderer(size: CGSize(width: side, height: side), format: format).pngData { _ in
            picture.draw(in: CGRect(x: (side - picture.size.width) / 2, y: (side - picture.size.height) / 2, width: picture.size.width, height: picture.size.height))
        }
    }
}
