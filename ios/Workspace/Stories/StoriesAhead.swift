import Foundation
import WorkspaceCore

/// New stories are on the phone before anybody opens Viola. A silent push brings a ticket for one person, and with it the
/// app fetches what it does not have yet. The system decides when such a push arrives, so everything also works without them:
/// the open app fetches the new stories of the page too, right after Home is there.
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
        let until = Date.now.addingTimeInterval(24)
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
        makeFolder()
        var room = clean(keeping: Set(list.files.compactMap { name($0.path) }))
        var isNew = false
        for item in list.files {
            guard let name = name(item.path), file(item.path) == nil else { continue }
            guard until.timeIntervalSinceNow > 1, !Task.isCancelled else { break }
            // The ticket opens only "stories/ahead/12/media".
            let bytes = await take(request("stories/ahead/\(name.replacing("-", with: "/"))"), as: name, type: item.type, room: room)
            if bytes > 0 { (room, isNew) = (room - bytes, true) }
        }
        return isNew
    }

    /// The stories of this page that the person has not seen, asked for as themself. Pictures always come; films and songs
    /// only over Wi-Fi, and nothing for somebody who saves data. The next film still loads while the one before it plays.
    @concurrent static func fetch(_ feed: StoryFeed, until: Date) async {
        #if DEBUG
        if await Demo.isOn { return }
        #endif
        makeFolder()
        let all = feed.people.flatMap(\.stories)
        var room = clean(keeping: Set(all.flatMap { [$0.media, $0.poster, $0.audio] }.compactMap { $0.flatMap(name) }))
        // The first new story of everybody, then the second: that is the way people go through them.
        let new = feed.others.map { $0.stories.filter { $0.status == .ready && !$0.isSeen } }
        let line = (0 ..< (new.map(\.count).max() ?? 0)).flatMap { place in new.compactMap { $0.indices.contains(place) ? $0[place] : nil } }
        let isSaving = ProcessInfo.processInfo.isLowPowerModeEnabled
        let pictures = line.compactMap { $0.kind == .video ? $0.poster : $0.media }, heavy = isSaving ? [] : line.flatMap { [$0.audio, $0.kind == .video ? $0.media : nil] }.compactMap(\.self)
        for (path, isHeavy) in pictures.map({ ($0, false) }) + heavy.map({ ($0, true) }) {
            guard !Task.isCancelled, Date.now < until else { return }
            guard let name = name(path), file(path) == nil else { continue }
            var request = URLRequest(url: await StoryPlayer.address(path))
            request.setValue(await Browser.userAgent, forHTTPHeaderField: "User-Agent")
            request.allowsConstrainedNetworkAccess = false
            request.allowsExpensiveNetworkAccess = !isHeavy
            request.networkServiceType = .background
            room -= await take(request, as: name, type: nil, room: room)
        }
    }

    // MARK: The folder

    private static func makeFolder() {
        guard !FileManager.default.fileExists(atPath: folder.path(percentEncoded: false)) else { return }
        // Readable while the phone is locked, because a silent push comes then too.
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true, attributes: [.protectionKey: FileProtectionType.completeUntilFirstUserAuthentication])
        var place = folder, values = URLResourceValues()
        values.isExcludedFromBackup = true
        try? place.setResourceValues(values)
    }

    private static func size(_ file: URL) -> Int { (try? file.resourceValues(forKeys: [.fileSizeKey]))?.fileSize ?? 0 }

    /// Takes away what is deleted, over, or not shared with this person any more. Answers the room that is left.
    private static func clean(keeping wanted: Set<String>) -> Int {
        var room = most.all
        for old in (try? FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil)) ?? [] {
            if wanted.contains(old.deletingPathExtension().lastPathComponent) { room -= size(old) } else { try? FileManager.default.removeItem(at: old) }
        }
        return room
    }

    /// Fetches one file. Answers how large it is, and nothing when it did not come.
    private static func take(_ request: URLRequest, as name: String, type: String?, room: Int) async -> Int {
        let files = FileManager.default
        guard let (part, answer) = try? await URLSession.shared.download(for: request) else { return 0 }
        let bytes = size(part), type = type ?? answer.mimeType ?? ""
        // The folder is gone when the person signed out in the meantime.
        guard (answer as? HTTPURLResponse)?.statusCode == 200, !type.hasPrefix("text/"), bytes > 0, bytes <= min(room, most.file), files.fileExists(atPath: folder.path(percentEncoded: false)),
            (try? files.moveItem(at: part, to: folder.appending(path: "\(name).\(ending(type))"))) != nil
        else {
            try? files.removeItem(at: part)
            return 0
        }
        return bytes
    }

    private static func ending(_ type: String) -> String {
        type.contains("quicktime")
            ? "mov"
            : type.contains("mpeg") && type.hasPrefix("audio") ? "mp3" : type.contains("mp4") ? (type.hasPrefix("audio") ? "m4a" : "mp4") : type.hasPrefix("image") ? "jpg" : "bin"
    }

    /// At sign out, with the pictures of stories and the person's own stickers.
    @MainActor static func clear() {
        try? FileManager.default.removeItem(at: folder)
        StoryCache.clear()
        OwnStickers.shared.clear()
    }
}
