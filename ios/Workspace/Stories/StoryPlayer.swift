import AVFoundation
import Observation
import SwiftUI
import WorkspaceCore

/// Runs the stories: one clock for each, which moves the line, measures how long it was watched, and goes on at its end.
@Observable
final class StoryPlayer {
    enum Hold { case finger, typing, picking, sheet, dragging, turning, away }

    private(set) var feed: StoryFeed
    private(set) var person: Int
    private(set) var story: Int
    private(set) var progress = 0.0
    private(set) var picture: UIImage?
    private(set) var isLoaded = false
    private(set) var isBroken = false
    private(set) var isFinished = false
    var notice: String?
    let film = AVPlayer()
    let isArchive: Bool

    @ObservationIgnored private let owner: SignedIn
    private var holds: Set<Hold> = []
    @ObservationIgnored private var clock: Task<Void, Never>?
    @ObservationIgnored private var watched = 0.0
    @ObservationIgnored private var reported: Set<Int> = []
    /// Told to Home when the viewer closes: Home lies below it and would draw itself again for each story.
    @ObservationIgnored private var seen: Set<Int> = []
    @ObservationIgnored private var warming: Task<Void, Never>?
    @ObservationIgnored private var nextFilm: (path: String, asset: AVURLAsset)?
    /// Grows when pictures of the neighbours arrived.
    private(set) var prepared = 0

    init(_ start: StoryStart, owner: SignedIn) {
        (feed, isArchive, self.owner) = (start.feed, start.isArchive, owner)
        let holder = start.story.flatMap { wanted in start.feed.people.firstIndex { $0.stories.contains { $0.id == wanted } } }
        let place = holder ?? start.feed.people.firstIndex { $0.id == start.person } ?? 0
        person = place
        let stories = start.feed.people.indices.contains(place) ? start.feed.people[place] : nil
        story = start.story.flatMap { wanted in stories?.stories.firstIndex { $0.id == wanted } } ?? stories?.firstNew ?? 0
    }

    var people: [StoryPerson] { feed.people }
    var who: StoryPerson? { feed.people.indices.contains(person) ? feed.people[person] : nil }
    var now: Story? { who.flatMap { $0.stories.indices.contains(story) ? $0.stories[story] : nil } }
    var isPaused: Bool { !holds.isEmpty }

    static func address(_ path: String) -> URL { URL(string: "/clients-calendar/workspace/\(path)", relativeTo: AppModel.site)?.absoluteURL ?? AppModel.site }

    func hold(_ why: Hold, _ isOn: Bool) {
        guard holds.contains(why) != isOn else { return }
        if isOn { holds.insert(why) } else { holds.remove(why) }
        playOrPause()
    }

    // MARK: Going on

    func start() { begin() }

    func next() {
        guard let who else { return finish() }
        if story + 1 < who.stories.count { go(person, story + 1) } else if person + 1 < people.count { go(person + 1, people[person + 1].firstNew) } else { finish() }
    }

    func back() {
        if story > 0 { go(person, story - 1) } else if person > 0 { go(person - 1, people[person - 1].firstNew) } else { go(0, 0) }
    }

    func show(person id: Int) {
        guard let place = people.firstIndex(where: { $0.id == id }), place != person else { return }
        go(place, people[place].firstNew)
    }

    func show(story place: Int) { if place != story { go(person, place) } }

    private func go(_ person: Int, _ story: Int) {
        report()
        (self.person, self.story) = (person, story)
        begin()
    }

    private func finish() {
        close()
        isFinished = true
    }

    func close() {
        report()
        if !seen.isEmpty { owner.home.change { [seen] in $0.stories?.markWatched(seen) } }
        seen = []
        clock?.cancel()
        warming?.cancel()
        film.pause()
        film.replaceCurrentItem(with: nil)
    }

    private func begin() {
        clock?.cancel()
        film.pause()
        film.replaceCurrentItem(with: nil)
        (progress, isLoaded, isBroken, picture, watched) = (0, false, false, StoryCache.known(now?.still), 0)
        guard let now, now.status == .ready else { return }
        clock = Task { await self.run(now) }
        prepareNeighbours()
    }

    private func run(_ story: Story) async {
        if story.kind == .video, picture == nil, let poster = story.poster {
            // The film does not wait for its first picture.
            Task { let found = await StoryCache.picture(poster); if now?.id == story.id, picture == nil { picture = found } }
        }
        if Task.isCancelled { return }
        switch story.kind {
        case .text: break
        case .photo:
            guard let media = story.media else { isBroken = true; return }
            var found = picture
            if found == nil { found = await StoryCache.picture(media) }
            if found == nil, !Task.isCancelled {
                try? await Task.sleep(for: .milliseconds(500))
                found = await StoryCache.picture(media)
            }
            if Task.isCancelled { return }
            if picture == nil { picture = found }
            if found == nil { isBroken = true; return }
        case .video: if let media = story.media { await load(media) } else { isBroken = true; return }
        }
        if story.kind != .video, let sound = story.audio { await load(sound) }
        if Task.isCancelled { return }
        isLoaded = story.kind != .video
        if !isArchive {
            seen.insert(story.id)
            feed.markWatched([story.id])
        }
        playOrPause()

        let still = story.audio != nil ? Double(story.durationMs ?? 0) / 1000 : 0
        let total = still > 0 ? still : Double(feed.settings.photoSeconds ?? 6)
        var last = ContinuousClock.now
        while !Task.isCancelled {
            try? await Task.sleep(for: .milliseconds(33))
            let moment = ContinuousClock.now
            let step = min(0.5, Double((moment - last).components.attoseconds) / 1e18 + Double((moment - last).components.seconds))
            last = moment
            if isPaused || Task.isCancelled { continue }
            if story.kind == .video {
                guard let item = film.currentItem else { continue }
                if item.status == .failed { isBroken = true; return }
                let length = item.duration.seconds
                guard item.status == .readyToPlay, length.isFinite, length > 0 else { continue }
                let time = film.currentTime().seconds
                if time > 0 { isLoaded = true }
                if film.timeControlStatus == .playing { watched += step }
                progress = min(1, time / length)
                if time >= length - 0.06 { return ended() }
            } else {
                watched += step
                progress = min(1, watched / total)
                if progress >= 1 { return ended() }
            }
        }
    }

    private func ended() {
        progress = 1
        next()
    }

    /// A film or a song of the workspace, asked for as this person.
    static func asset(_ address: URL) -> AVURLAsset {
        AVURLAsset(url: address, options: [AVURLAssetHTTPCookiesKey: HTTPCookieStorage.shared.cookies(for: AppModel.site) ?? [], AVURLAssetHTTPUserAgentKey: Browser.userAgent])
    }

    private func load(_ path: String) async {
        await StoryAudio.begin()
        let asset: AVURLAsset
        if let nextFilm, nextFilm.path == path { asset = nextFilm.asset } else { asset = await Self.film(path) }
        if Task.isCancelled { return }
        film.replaceCurrentItem(with: AVPlayerItem(asset: asset))
    }

    private static func film(_ path: String) async -> AVURLAsset { await StoriesAhead.find(path).map { AVURLAsset(url: $0) } ?? asset(address(path)) }

    private func playOrPause() { if isPaused || film.currentItem == nil { film.pause() } else { film.play() } }

    /// The next pictures, and the beginning of the next film, are ready before the story changes.
    private func prepareNeighbours() {
        var next: [Story] = []
        if let who { next += who.stories.dropFirst(story + 1).prefix(2) }
        for side in [person + 1, person - 1] where people.indices.contains(side) { next += people[side].stories.dropFirst(people[side].firstNew).prefix(1) }
        warming?.cancel()
        warming = Task {
            for story in next {
                guard let path = story.still, StoryCache.known(path) == nil else { continue }
                _ = await StoryCache.picture(path)
                if Task.isCancelled { return }
                prepared += 1
            }
            guard let path = next.first(where: { $0.kind == .video && $0.status == .ready })?.media, nextFilm?.path != path else { return }
            let asset = await Self.film(path)
            if Task.isCancelled { return }
            nextFilm = (path, asset)
            _ = try? await asset.load(.isPlayable, .duration)
        }
    }

    /// Sent once when a story is left, with the time it was on screen.
    private func report() {
        guard !isArchive, let now, now.status == .ready, isLoaded, let who else { return }
        let isAgain = reported.contains(now.id)
        if isAgain, who.isMine || watched < 0.25 { return }
        reported.insert(now.id)
        let (id, time, isWhole, workspace) = (now.id, Int(watched * 1000), progress >= 0.98, owner.workspace)
        watched = 0
        Task { try? await workspace.watched(id, milliseconds: time, finished: isWhole, again: isAgain) }
    }

    // MARK: Answers

    private func change(_ id: Int, _ how: @escaping (inout Story) -> Void) {
        feed.change(id) {
            how(&$0); return true
        }
        owner.home.change {
            $0.stories?.change(id) {
                how(&$0); return true
            }
        }
    }

    private func send(_ work: () async throws -> Void, undo: () -> Void = {}) async -> Bool {
        do {
            try await work()
            return true
        } catch {
            undo()
            say(error.localizedDescription)
            return false
        }
    }

    func say(_ words: String) {
        notice = words
        Task {
            try? await Task.sleep(for: .seconds(2.4))
            if notice == words { notice = nil }
        }
    }

    /// The same emoji again takes it back.
    func react(_ emoji: String) async {
        guard let now else { return }
        let before = now.emoji, after = before == emoji ? nil : emoji
        change(now.id) { $0.emoji = after }
        _ = await send {
            try await owner.workspace.react(to: now.id, after)
        } undo: {
            change(now.id) { $0.emoji = before }
        }
    }

    func reply(_ words: String) async -> Bool {
        guard let now else { return false }
        let worked = await send { try await owner.workspace.reply(to: now.id, words) }
        if worked { say("Sent") }
        return worked
    }

    func vote(_ sticker: String, _ choice: Int) async {
        guard let now, now.answers[sticker] == nil else { return }
        change(now.id) { $0.answers[sticker] = .choice(choice) }
        _ = await send {
            try await owner.workspace.vote(on: now.id, sticker: sticker, choice)
        } undo: {
            change(now.id) { $0.answers[sticker] = nil }
        }
    }

    func answer(_ sticker: String, _ words: String) async {
        guard let now, now.answers[sticker] == nil else { return }
        change(now.id) { $0.answers[sticker] = .written }
        if await send({ try await owner.workspace.answer(now.id, sticker: sticker, words) }, undo: { change(now.id) { $0.answers[sticker] = nil } }) { say("Sent") }
    }

    func share() async {
        guard let now else { return }
        change(now.id) { $0.mentionsMe = false }
        if await send({ try await owner.workspace.shareStory(now.id) }, undo: { change(now.id) { $0.mentionsMe = true } }) {
            say("Added to your story.")
            owner.home.refreshSoon()
        }
    }

    func repost() async {
        guard let now else { return }
        if await send({ try await owner.workspace.repostStory(now.id) }) {
            say("Shared to your story again.")
            owner.home.refreshSoon()
        }
    }

    func delete() async {
        guard let now, await send({ try await owner.workspace.deleteStory(now.id) }) else { return }
        clock?.cancel()
        isLoaded = false
        let wasLast = (who?.stories.count ?? 1) <= 1
        feed.change(now.id) { _ in false }
        owner.home.change { $0.stories?.change(now.id) { _ in false } }
        if wasLast || people.isEmpty { return finish() }
        story = min(story, (who?.stories.count ?? 1) - 1)
        begin()
    }

    func seenReplies(_ id: Int) { change(id) { $0.unread = 0 } }
}

extension Story {
    /// The picture that shows it before anything plays.
    var still: String? { kind == .photo ? media : kind == .video ? poster : nil }
}

extension StoryFeed {
    /// A feed that holds only your own stories, for the archive.
    static func archive(_ page: StoryArchive, stories: [Story]) -> StoryFeed? {
        var feed = page.feed
        feed.people = [StoryPerson(own: feed.me, stories: stories)]
        return stories.isEmpty ? nil : feed
    }
}
