import Foundation
import WorkspaceCore

/// New stories are on the phone before anybody opens Viola. A silent push brings a ticket for one person, and with it the
/// app fetches what it does not have yet. The system decides when such a push arrives, so everything also works without them.
nonisolated enum StoriesAhead {
    private struct List: Decodable { var files: [Item] }
    private struct Item: Decodable { var path: String; var type: String }
    private static let most = (file: 40 << 20, all: 200 << 20)

    private static var folder: URL { URL.applicationSupportDirectory.appending(path: "stories-ahead", directoryHint: .isDirectory) }
    /// "stories/12/media" is kept as "12-media.mp4".
    private static func name(_ path: String) -> String? { path.wholeMatch(of: #/stories/([0-9]{1,12})/(media|poster|audio)(\?.*)?/#).map { "\($0.1)-\($0.2)" } }

    /// The file of a story, when it came ahead.
    static func file(_ path: String) -> URL? {
        guard let name = name(path) else { return nil }
        #if DEBUG
        if let invented = Demo.story(name) { return invented }
        #endif
        return ((try? FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil)) ?? []).first { $0.deletingPathExtension().lastPathComponent == name }
    }

    @concurrent static func find(_ path: String) async -> URL? { file(path) }

    /// The system gives about 30 seconds. What is whole stays, and the next push or the open app fetches the rest.
    @concurrent static func fetch(_ ticket: String, site: URL) async -> Bool {
        let until = Date.now.addingTimeInterval(24), files = FileManager.default
        func request(_ path: String) -> URLRequest {
            var request = URLRequest(
                url: site.appending(path: "clients-calendar/workspace/\(path)"), cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: max(2, until.timeIntervalSinceNow))
            request.httpShouldHandleCookies = false
            request.setValue(ticket, forHTTPHeaderField: "X-Story-Ticket")
            request.setValue("application/json, */*", forHTTPHeaderField: "Accept")
            return request
        }
        guard let (data, answer) = try? await URLSession.shared.data(for: request("stories/ahead/phone")), (answer as? HTTPURLResponse)?.statusCode == 200,
            let list = try? JSONDecoder().decode(List.self, from: data)
        else { return false }
        if !files.fileExists(atPath: folder.path(percentEncoded: false)) {
            // Readable while the phone is locked, because a silent push comes then too.
            try? files.createDirectory(at: folder, withIntermediateDirectories: true, attributes: [.protectionKey: FileProtectionType.completeUntilFirstUserAuthentication])
            var place = folder, values = URLResourceValues()
            values.isExcludedFromBackup = true
            try? place.setResourceValues(values)
        }
        func size(_ file: URL) -> Int { (try? file.resourceValues(forKeys: [.fileSizeKey]))?.fileSize ?? 0 }
        let wanted = Set(list.files.compactMap { name($0.path) })
        var room = most.all
        // Deleted, over, or not shared with this person any more.
        for old in (try? files.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil)) ?? [] {
            if wanted.contains(old.deletingPathExtension().lastPathComponent) { room -= size(old) } else { try? files.removeItem(at: old) }
        }
        var isNew = false
        for item in list.files {
            guard let name = name(item.path), file(item.path) == nil else { continue }
            guard until.timeIntervalSinceNow > 1, !Task.isCancelled else { break }
            // The ticket opens only "stories/ahead/12/media".
            guard let (part, answer) = try? await URLSession.shared.download(for: request("stories/ahead/\(name.replacing("-", with: "/"))")) else { continue }
            let bytes = size(part)
            guard (answer as? HTTPURLResponse)?.statusCode == 200, bytes > 0, bytes <= min(room, most.file), files.fileExists(atPath: folder.path(percentEncoded: false)) else {
                try? files.removeItem(at: part); continue
            }
            let ending =
                item.type.contains("quicktime")
                ? "mov"
                : item.type.contains("mpeg") && item.type.hasPrefix("audio")
                    ? "mp3" : item.type.contains("mp4") ? (item.type.hasPrefix("audio") ? "m4a" : "mp4") : item.type.hasPrefix("image") ? "jpg" : "bin"
            if (try? files.moveItem(at: part, to: folder.appending(path: "\(name).\(ending)"))) != nil {
                (room, isNew) = (room - bytes, true)
            } else {
                try? files.removeItem(at: part)
            }
        }
        return isNew
    }

    /// At sign out, with the pictures of stories and the person's own stickers.
    @MainActor static func clear() {
        try? FileManager.default.removeItem(at: folder)
        StoryCache.clear()
        OwnStickers.shared.clear()
    }
}
