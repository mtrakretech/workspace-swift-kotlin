import Foundation

// Making a story. What is written here has to look the same in the old and the new apps, so places, sizes, looks and
// the drawing keep the measures that the server and the website use.

public struct StoryMember: Decodable, Identifiable, Sendable, Equatable { public var id: Int, name: String, avatar: String? }
public struct StoryPlace: Decodable, Sendable, Equatable { public var name: String, about: String?, lat: Double, lng: Double }

public struct StoryTrack: Decodable, Identifiable, Sendable, Equatable {
    public var id: Int, title: String, artist: String, seconds: Double, image: String?, saved: Bool?, license: String?
    public var isSaved: Bool { saved == true }
    public mutating func save(_ isSaved: Bool) { saved = isSaved }
}

/// A song beside a story: where it begins and how long it plays, in seconds.
public struct StorySound: Sendable, Equatable {
    public static let usual = 15.0, most = 30.0
    public var track: StoryTrack, start: Double, plays: Double?, volume = 100, original: Int
    /// Songs often begin quietly, so it starts a little way in.
    public init(_ track: StoryTrack, isVideo: Bool, length: Double) {
        self.track = track
        start = track.seconds > length * 3 ? (track.seconds * 0.2).rounded() : 0
        plays = isVideo ? nil : min(Self.usual, track.seconds)
        original = isVideo ? 40 : 0
    }
    public func lasts(_ length: Double) -> Double { min(length, track.seconds, plays ?? length) }
    public mutating func move(to start: Double, length: Double) { self.start = max(0, min(start, track.seconds - lasts(length))) }
    var json: JSON {
        var all: [String: JSON] = ["track": .int(track.id), "start": .number(start), "volume": .int(volume), "original": .int(original)]
        if let plays { all["seconds"] = .number(plays) }
        return .object(all)
    }
}

/// How large a picture lies on the screen, and how far from the middle in shares of the screen.
public struct StoryView: Sendable, Equatable {
    public var zoom = 1.0, x = 0.0, y = 0.0
    public init(zoom: Double = 1, x: Double = 0, y: Double = 0) { (self.zoom, self.x, self.y) = (zoom, x, y) }
    /// Tall pictures fill the screen, wide ones are shown whole.
    public static func isFilling(_ ratio: Double) -> Bool { ratio < 0.8 }
    static func box(_ ratio: Double, _ screen: Double) -> (w: Double, h: Double) { isFilling(ratio) ? (1, 1) : ratio > screen ? (1, screen / ratio) : (ratio / screen, 1) }
    /// Kept so that no edge comes inside the screen while there is picture left.
    public func kept(ratio: Double, screen: Double) -> StoryView {
        let (w, h) = Self.box(ratio, screen), zoom = min(max(zoom, 1), max(5, 2 / h))
        let right = max(0, w * zoom - 1) / 2, down = max(0, h * zoom - 1) / 2
        return StoryView(zoom: zoom, x: min(max(x, -right), right), y: min(max(y, -down), down))
    }
    /// The part that stays in sight, in shares of the whole picture. Nil when nothing was cut.
    public func crop(ratio: Double, screen: Double) -> StoryCrop? {
        guard zoom >= 1.005 else { return nil }
        let (w, h) = Self.box(ratio, screen)
        func side(_ size: Double, _ move: Double) -> (Double, Double) {
            let long = size * zoom, from = 0.5 - long / 2 + move, start = max(0, from); return ((start - from) / long, (min(1, from + long) - start) / long)
        }
        let (x, wide) = side(w, self.x), (y, high) = side(h, self.y)
        let across = Self.isFilling(ratio) ? min(1, screen / ratio) : 1, down = Self.isFilling(ratio) ? min(1, ratio / screen) : 1
        return StoryCrop(x: (1 - across) / 2 + x * across, y: (1 - down) / 2 + y * down, w: wide * across, h: high * down)
    }
}
public struct StoryCrop: Sendable, Equatable {
    public var x: Double, y: Double, w: Double, h: Double
    var json: JSON { .object(["x": .number(x), "y": .number(y), "w": .number(w), "h": .number(h)]) }
}

/// A colour look: a few flat layers over the picture, each with its way of mixing.
public struct StoryLook: Identifiable, Sendable {
    public enum Blend: Sendable { case softLight, saturation, lighten, colorBurn, colorDodge, screen }
    public struct Layer: Sendable { public var blend: Blend, red: Double, green: Double, blue: Double, alpha: Double }
    public var name: String, swatch: [String], layers: [Layer]
    public var id: String { name }
    private init(_ name: String, _ swatch: String..., layers: [(Blend, Double, Double, Double, Double)]) {
        (self.name, self.swatch, self.layers) = (name, swatch, layers.map { Layer(blend: $0, red: $1 / 255, green: $2 / 255, blue: $3 / 255, alpha: $4) })
    }
    public static let all = [
        StoryLook("Normal", "#ffffff", "#ffffff", layers: []),
        StoryLook("Warm", "#ffd36e", "#f0703a", layers: [(.softLight, 255, 150, 50, 0.6)]),
        StoryLook("Mono", "#eeeeee", "#333333", layers: [(.saturation, 128, 128, 128, 1)]),
        StoryLook("Film", "#d9b38c", "#5d5063", layers: [(.softLight, 255, 205, 150, 0.45), (.lighten, 46, 38, 56, 1)]),
        StoryLook("Bold", "#ff4d6d", "#5b3df5", layers: [(.colorBurn, 222, 222, 222, 1), (.colorDodge, 30, 30, 30, 1)]),
        StoryLook("Rose", "#ffd1dc", "#e0709a", layers: [(.softLight, 255, 120, 170, 0.55), (.screen, 24, 10, 18, 1)]),
        StoryLook("Cool", "#9be7ff", "#2f6df6", layers: [(.softLight, 50, 125, 255, 0.6)])
    ]
}

/// Several photos as one picture of 1080 by 1920.
public enum StoryCollage {
    public static let width = 1080.0, height = 1920.0
    static func rows(_ count: Int) -> [Int] { [2: [1, 1], 3: [1, 2], 4: [2, 2], 5: [2, 1, 2]][count] ?? [2, 2, 2] }
    public static func cells(_ count: Int) -> [(x: Double, y: Double, w: Double, h: Double)] {
        let rows = rows(count), gap = 4.0
        return rows.enumerated().flatMap { row, columns in
            (0 ..< columns).map { column in
                let left = Double(column) / Double(columns) * width + (column > 0 ? gap : 0), top = Double(row) / Double(rows.count) * height + (row > 0 ? gap : 0)
                let right = Double(column + 1) / Double(columns) * width - (column + 1 < columns ? gap : 0),
                    bottom = Double(row + 1) / Double(rows.count) * height - (row + 1 < rows.count ? gap : 0)
                return (left, top, right - left, bottom - top)
            }
        }
    }
}

public extension StoryExtras {
    static let moves = ["beat", "bounce", "spin", "shake", "float", "swing"]
    static let mostStickers = 20, mostLines = 300
    /// The stickers one can choose from, the same as on Android (contract/fixtures/story-stickers.json).
    static let groups: [Group] = [
        Group("New", [
            ("NEW", 0, "beat"),
            ("🔥 HOT", 1, "shake"),
            ("JUST DROPPED", 2, "bounce"),
            ("COMING SOON", 5, "float"),
            ("OUT NOW", 4, "beat"),
            ("LIMITED", 2, "swing"),
            ("SOLD OUT", 1, "shake"),
            ("SALE", 4, "beat"),
            ("50% OFF", 0, "bounce"),
            ("LAST CHANCE", 1, "shake"),
            ("FREE", 7, "bounce"),
            ("TAP HERE 👆", 3, "bounce")
        ]),
        Group("Work", [
            ("BEHIND THE SCENES", 2, "float"),
            ("🎬 ON SET", 1, "swing"),
            ("ACTION!", 0, "shake"),
            ("📸 SAY CHEESE", 3, "bounce"),
            ("NEW REEL", 6, "beat"),
            ("NEW LOGO", 5, "spin"),
            ("IN PROGRESS", 0, "float"),
            ("DEADLINE ⏰", 4, "shake"),
            ("DONE ✓", 7, "bounce"),
            ("APPROVED", 7, "beat"),
            ("TEAM WORK 🤝", 5, "swing"),
            ("COFFEE FIRST ☕", 3, "float")
        ]),
        Group("Mood", [
            ("WOW", 0, "beat"),
            ("LOL 😂", 6, "shake"),
            ("OMG", 1, "shake"),
            ("LOVE IT ❤️", 3, "beat"),
            ("SO COOL 😎", 5, "swing"),
            ("YES!", 7, "bounce"),
            ("NOPE", 2, "shake"),
            ("GOOD VIBES ✨", 6, "float"),
            ("MOOD", 2, "float"),
            ("LET'S GO 🚀", 4, "bounce"),
            ("100% 💯", 0, "beat"),
            ("SLAY 💅", 6, "swing")
        ]),
        Group("Every day", [
            ("GOOD MORNING ☀️", 0, "float"),
            ("GOOD NIGHT 🌙", 5, "float"),
            ("MONDAY", 2, "shake"),
            ("FRIDAY 🎉", 6, "bounce"),
            ("WEEKEND", 7, "swing"),
            ("THANK YOU 🙏", 3, "beat"),
            ("WELCOME", 5, "swing"),
            ("HAPPY BIRTHDAY 🎂", 6, "bounce"),
            ("CONGRATS 🏆", 0, "bounce"),
            ("FOOD TIME 🍕", 4, "swing"),
            ("TRAVEL ✈️", 3, "float"),
            ("GAME ON ⚽", 7, "spin")
        ]),
        Group("کوردی", [
            ("نوێ", 0, "beat"),
            ("دەستخۆش 👏", 7, "bounce"),
            ("سوپاس 🙏", 3, "beat"),
            ("پیرۆزە 🎉", 6, "bounce"),
            ("بەیانی باش ☀️", 0, "float"),
            ("شەو باش 🌙", 5, "float"),
            ("بەخێربێن", 5, "swing"),
            ("زۆر جوانە 😍", 6, "beat"),
            ("بەم زووانە", 2, "float"),
            ("ئەمڕۆ", 1, "shake"),
            ("سبەینێ", 3, "swing"),
            ("تەواو بوو ✓", 7, "bounce"),
            ("داشکاندن", 4, "beat"),
            ("ڕۆژێکی خۆش 🌸", 6, "swing")
        ])
    ]
    struct Group: Sendable {
        public var name: String, stickers: [Sticker]
        init(_ name: String, _ all: [(String, Int, String)]) { (self.name, stickers) = (name, all.map { Sticker("badge", $0, move: $2, look: $1) }) }
    }
    /// A picture the person brought along. Its text is the name under which this phone keeps it; it is never sent.
    static let own = "own"
    /// True once the drawing is as long as the server takes.
    static func isFull(_ lines: [Line]) -> Bool { lines.count >= mostLines || lines.reduce(0) { $0 + 40 + $1.points.reduce(0) { $0 + "\(Int($1))".count + 1 } } > 45_000 }
}

public extension StoryExtras.Sticker {
    static func sizes(_ type: String) -> ClosedRange<Double> {
        ["own": 40 ... 400, "emoji": 16 ... 200, "time": 14 ... 120, "mention": 12 ... 80, "poll": 12 ... 32, "question": 12 ... 32, "badge": 14 ... 90, "countdown": 12 ... 32][type] ?? 12 ... 60
    }
    static func first(_ type: String) -> Double { ["own": 150, "emoji": 72, "time": 48, "poll": 20, "question": 20, "badge": 36, "date": 28, "weather": 30, "countdown": 20][type] ?? 26 }

    init(
        _ type: String, _ text: String, x: Double = 50, y: Double = 38, options: [String] = [], user: Int? = nil, move: String? = nil, look: Int? = nil, temp: Int? = nil,
        icon: String? = nil, until: Date? = nil, url: String? = nil, lat: Double? = nil, lng: Double? = nil
    ) {
        (self.type, self.x, self.y, size, turn, self.user, self.move, self.look, self.temp, self.icon, self.url, self.lat, self.lng) = (
            type, x, y, Self.first(type), 0, user, move, look, temp, icon, url, lat, lng
        )
        (self.text, self.options, self.until) = (text, options, until.map { ISO8601DateFormatter().string(from: $0) })
    }
    var json: JSON {
        func one(_ value: Double) -> JSON { .number((value * 10).rounded() / 10) }
        var all: [String: JSON] = [
            "type": .string(type), "text": .string(text), "x": one(min(max(x, 0), 100)), "y": one(min(max(y, 0), 100)), "size": one(size),
            "turn": one(((turn ?? 0).truncatingRemainder(dividingBy: 360) + 360).truncatingRemainder(dividingBy: 360))
        ]
        if type == "poll" { all["options"] = .list(options.map(JSON.string)) }
        for (key, value) in ["move": move, "icon": icon, "until": until, "url": url] { if let value { all[key] = .string(value) } }
        for (key, value) in ["user": user, "look": look, "temp": temp] { if let value { all[key] = .int(value) } }
        for (key, value) in ["lat": lat, "lng": lng] { if let value { all[key] = .number(value) } }
        return .object(all)
    }
}

public extension StoryExtras.Line {
    /// A finished line without the points that change nothing one can see.
    init(color: String, width: Double, drawn: [Double]) { self.init(color: color, width: width, points: Self.thin(drawn.map { $0.rounded() })) }
    static func thin(_ points: [Double], _ tolerance: Double = 2) -> [Double] {
        let last = points.count / 2 - 1
        guard last >= 2 else { return points }
        var keep: Set = [0, last], open = [(0, last)]
        while let (a, b) = open.popLast() {
            let (ax, ay) = (points[a * 2], points[a * 2 + 1]), dx = points[b * 2] - ax, dy = points[b * 2 + 1] - ay, length = (dx * dx + dy * dy).squareRoot()
            var far = tolerance, index = 0
            for i in a + 1 ..< max(b, a + 1) {
                let px = points[i * 2] - ax, py = points[i * 2 + 1] - ay
                let distance = length > 0 ? abs(px * dy - py * dx) / length : (px * px + py * py).squareRoot()
                if distance > far { (far, index) = (distance, i) }
            }
            if index > 0 { keep.insert(index); open += [(a, index), (index, b)] }
        }
        return keep.sorted().flatMap { [points[$0 * 2], points[$0 * 2 + 1]] }
    }
    var json: JSON { .object(["color": .string(color), "width": .number(width), "points": .list(points.map { .int(Int($0)) })]) }
}

public enum StoryTags {
    /// Who is named with "@" in the text. Longest names first, so "@Ali Hassan" is never read as "@Ali".
    public static func find(_ text: String, in people: [StoryMember]) -> [StoryExtras.Tag] {
        let sorted = people.sorted { $0.name.count > $1.name.count }
        var found: Set<Int> = [], rest = text[...]
        while let at = rest.firstIndex(of: "@") {
            rest = rest[rest.index(after: at)...]
            if let one = sorted.first(where: { one in rest.hasPrefix(one.name) && !(rest.dropFirst(one.name.count).first.map { $0.isLetter || $0.isNumber } ?? false) }) {
                found.insert(one.id); rest = rest.dropFirst(one.name.count)
            }
        }
        return people.filter { found.contains($0.id) }.map { StoryExtras.Tag(user: $0.id, text: $0.name) }
    }
    /// What is being typed after "@" at the end of the text.
    public static func asked(_ text: String) -> String? { text.firstMatch(of: /(?:^|\s)@([^\s@]*(?: [^\s@]*)?)$/).map { String($0.1) } }
    public static func offers(_ text: String, _ people: [StoryMember]) -> [StoryMember] {
        guard let asked = asked(text), !people.contains(where: { asked == "\($0.name) " }) else { return [] }
        return matching(asked, people)
    }
    public static func matching(_ words: String, _ people: [StoryMember]) -> [StoryMember] {
        let wanted = words.trimmingCharacters(in: .whitespaces).lowercased()
        let found = people.filter { wanted.isEmpty || $0.name.lowercased().contains(wanted) }
        return found.filter { $0.name.lowercased().hasPrefix(wanted) } + found.filter { !$0.name.lowercased().hasPrefix(wanted) }
    }
    public static func finish(_ text: String, with one: StoryMember) -> String { asked(text).map { String(text.dropLast($0.count)) + one.name + " " } ?? text }
}

/// A web address somebody typed. "violakrd.com" is enough.
public func webAddress(_ words: String) -> URL? {
    let words = words.trimmingCharacters(in: .whitespaces), whole = words.firstMatch(of: /^(?i)https?:\/\//) == nil ? "https://\(words)" : words
    guard whole.count <= 500, !whole.contains(" "), let url = URL(string: whole), let host = url.host(), host.contains("."), !host.hasSuffix("."), !host.hasPrefix("."),
        url.user() == nil
    else { return nil }
    return url
}

/// The little picture for a weather of Apple's.
public func skyEmoji(_ code: String, isDay: Bool) -> String {
    let all: [([String], String)] = [
        (["Thunder", "Storm", "Hail"], "⛈️"), (["Snow", "Flurr", "Blizzard", "Sleet", "Wintry"], "❄️"), (["Rain", "Drizzle", "Shower"], "🌧️"), (["Fog", "Haze", "Smok", "Dust"], "🌫️"),
        (["Wind", "Breez"], "💨"), (["Partly", "MostlyClear"], "🌤️"), (["Cloud"], "☁️")
    ]
    return all.first { words, _ in words.contains { code.contains($0) } }?.1 ?? (isDay ? "☀️" : "🌙")
}

/// A story that is ready to go.
public struct StoryDraft: Identifiable, Sendable {
    public enum File: Sendable { case photo(Data), video(URL) }
    public var id = UUID(), file: File?, caption = "", words = StoryWords(), stickers: [StoryExtras.Sticker] = [], lines: [StoryExtras.Line] = [], tags: [StoryExtras.Tag] = [],
        sound: StorySound?, crop: StoryCrop?, view = StoryView()
    /// A video without its own sound. A song beside it still plays.
    public var isMuted = false
    public init(_ file: File? = nil) { self.file = file }
    public var kind: Story.Kind {
        switch file {
        case .photo: .photo;
        case .video: .video;
        case nil: .text
        }
    }
    public var isEmpty: Bool { file == nil && caption.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && stickers.isEmpty && lines.isEmpty }

    /// Who sees it and for how long are the usual ones from the Stories rules; one story does not change them.
    func body(upload: String?, can: StoryFeed.Can) -> [String: JSON] {
        let text = caption.trimmingCharacters(in: .whitespacesAndNewlines)
        func shares(_ who: String) -> JSON { .bool(can.share.contains(who) && can.shareDefault.contains(who)) }
        var extras: [String: JSON] = [:]
        let sent = stickers.filter { $0.type != StoryExtras.own }
        if !sent.isEmpty { extras["stickers"] = .list(sent.map(\.json)) }
        if !lines.isEmpty { extras["lines"] = .list(lines.map(\.json)) }
        if !tags.isEmpty { extras["tags"] = .list(tags.map { .object(["user": .int($0.user), "text": .string($0.text)]) }) }
        var all: [String: JSON] = [
            "kind": .string(kind.rawValue), "caption": .string(text), "hours": .int(can.usualHours),
            "audience": .object(["team": shares("team"), "clients": shares("clients"), "roles": .list([]), "users": .list([])])
        ]
        if let upload { all["upload"] = .string(upload) }
        if kind == .video, let crop { all["crop"] = crop.json }
        if kind == .text || !text.isEmpty { all["background"] = .string(words.packed) }
        if !extras.isEmpty { all["extras"] = .object(extras) }
        if var sound {
            if isMuted { sound.original = 0 }
            all["sound"] = sound.json
        }
        return all
    }
}

public extension StoryFeed.Can {
    var usualHours: Int { hours.contains(24) ? 24 : hours.first ?? 24 }
    /// Nobody would see it: the rules name no usual audience.
    var reachesNobody: Bool { !["team", "clients"].contains { share.contains($0) && shareDefault.contains($0) } }
    var mostSeconds: Double { Double(videoSeconds ?? 60) }
    var mostMegabytes: Int { videoMegabytes ?? 100 }
}

public extension Workspace {
    static let storyPart = 6 * 1024 * 1024
    func storyMembers() async throws -> [StoryMember] {
        struct Answer: Decodable, Sendable { var users: [StoryMember] }; let answer: Answer = try await http.get("workspace/stories/people"); return answer.users
    }
    func storyPlaces(_ words: String) async throws -> [StoryPlace] { try await places(["q": words]) }
    func storyPlace(lat: Double, lng: Double) async throws -> StoryPlace? { try await places(["lat": String(format: "%.5f", lat), "lng": String(format: "%.5f", lng)]).first }
    private func places(_ query: [String: String?]) async throws -> [StoryPlace] {
        struct Answer: Decodable, Sendable { var places: [StoryPlace] }; let answer: Answer = try await http.get("workspace/stories/places", query: query); return answer.places
    }

    /// Songs of one kind or with some words, or your saved ones. `isLimited`: the song service rests, and these are from the own library.
    func songs(_ words: String?) async throws -> (songs: [StoryTrack], isLimited: Bool) {
        struct Answer: Decodable, Sendable { var tracks: [StoryTrack]; var limited: Bool? }
        let answer: Answer = try await http.get("workspace/stories/music", query: words.map { ["online": "1", "q": $0.lowercased()] } ?? ["saved": "1"])
        return (answer.tracks, answer.limited == true)
    }
    func saveSong(_ id: Int, _ isSaved: Bool) async throws { try await http.post("workspace/stories/music/\(id)/favorite", ["saved": .bool(isSaved)]) }
    /// Brings a song to the own server, so posting does not wait for it, and answers how loud it is along its length.
    func prepareSong(_ id: Int) async throws -> [Double] {
        struct Answer: Decodable { var wave: [Double]? };
        return try JSONDecoder().decode(Answer.self, from: try await http.post("workspace/stories/music/\(id)/prepare")).wave ?? []
    }

    func sendStoryPart(_ upload: String, kind: String, offset: Int, size: Int, _ data: Data) async throws {
        var form = FormBody()
        for (name, value) in [("upload", upload), ("kind", kind), ("offset", "\(offset)"), ("size", "\(size)")] { form.add(name, value) }
        form.add("file", file: data, named: "part", type: "application/octet-stream")
        try await http.post("workspace/stories/upload", form: form)
    }
    func postStory(_ draft: StoryDraft, upload: String?, can: StoryFeed.Can) async throws { try await http.post("workspace/stories", draft.body(upload: upload, can: can)) }
    func changeStory(_ story: Int, caption: String) async throws { try await http.post("workspace/stories/\(story)", ["caption": .string(caption)]) }
    /// Asks for a video with the words and stickers laid over it, as a clear picture of 1080 by 1920.
    func makeStoryFilm(_ story: Int, over: Data) async throws {
        var form = FormBody()
        form.add("overlay", file: over, named: "overlay.png", type: "image/png")
        try await http.post("workspace/stories/\(story)/film", form: form)
    }
    func hideStory(_ story: Int, _ isHidden: Bool) async throws { try await http.post("workspace/stories/\(story)", ["hidden": .bool(isHidden)]) }
}
