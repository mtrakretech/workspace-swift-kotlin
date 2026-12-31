import AVKit
import MediaPlayer
import Observation
import SwiftUI
import WorkspaceCore

/// Plays one voice message or song at a time. There is one player for all chats: it goes on when the chat is left or the phone
/// is locked, and stops when a recording starts or somebody signs out.
@Observable
final class ChatPlayer {
    /// What is heard, and where it stands.
    struct Track: Equatable {
        var media: ChatMedia
        /// Who sent the voice message, or the name of the song.
        var title: String
        var chat: String?
        var message: String?
    }
    private(set) var track: Track?
    private(set) var isPaused = false
    /// The file is still on its way to this phone.
    private(set) var isLoading = false
    private(set) var part = 0.0
    private(set) var length = 0.0
    /// How fast voice messages are played. It stays for the next one.
    private(set) var rate = Rates.kept
    var playing: String? { track?.media.id }

    /// The desk knows whose message it is and which voice message comes after it.
    @ObservationIgnored var about: (ChatMedia) -> Track = { Track(media: $0, title: $0.name) }
    @ObservationIgnored var next: (Track) -> Track? = { _ in nil }
    @ObservationIgnored var failed: () -> Void = {}
    @ObservationIgnored private var player: AVAudioPlayer?
    /// Two quick presses: only the last one is played.
    @ObservationIgnored private var turn = 0
    @ObservationIgnored private var clock: Task<Void, Never>?
    @ObservationIgnored private var signs: [any NSObjectProtocol] = []
    /// A call came in while it played.
    @ObservationIgnored private var wasInterrupted = false
    @ObservationIgnored private static weak var current: ChatPlayer?

    init() {
        Self.current = self
        let center = NotificationCenter.default
        signs = [
            center.addObserver(forName: AVAudioSession.interruptionNotification, object: nil, queue: .main) { [weak self] note in
                let kind = note.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt, options = note.userInfo?[AVAudioSessionInterruptionOptionKey] as? UInt ?? 0
                MainActor.assumeIsolated { self?.interrupted(kind == AVAudioSession.InterruptionType.began.rawValue, goesOn: AVAudioSession.InterruptionOptions(rawValue: options).contains(.shouldResume)) }
            },
            // The headphones are gone: nobody else should hear it.
            center.addObserver(forName: AVAudioSession.routeChangeNotification, object: nil, queue: .main) { [weak self] note in
                let reason = note.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt
                if reason == AVAudioSession.RouteChangeReason.oldDeviceUnavailable.rawValue { MainActor.assumeIsolated { self?.pause() } }
            }
        ]
    }
    isolated deinit { signs.forEach(NotificationCenter.default.removeObserver) }

    // MARK: Play and pause

    func press(_ media: ChatMedia) {
        guard playing == media.id else { return play(about(media)) }
        if isLoading { stop() } else if isPaused { resume() } else { pause() }
    }

    func pause() {
        guard let player, !isPaused else { return }
        player.pause()
        isPaused = true
        tellPhone()
    }
    func resume() {
        guard player != nil, isPaused else { return }
        isPaused = false
        Task {
            await Self.wake()
            guard let player, !isPaused else { return }
            // Somebody else may hold the sound, as during a call.
            if !player.play() { isPaused = true; failed() }
            tellPhone()
        }
    }
    private func interrupted(_ isBegin: Bool, goesOn: Bool) {
        if isBegin { if player != nil, !isPaused { wasInterrupted = true; pause() } } else if wasInterrupted { wasInterrupted = false; if goesOn { resume() } }
    }

    /// Starts at a place of it, from 0 to 1.
    func play(_ track: Track, from start: Double = 0) {
        // The next one follows without letting the music of others come back in between.
        silence()
        let turn = turn
        (self.track, isLoading, part, length) = (track, true, start, track.media.seconds ?? 0)
        Task {
            let file = await Self.file(track.media)
            guard turn == self.turn else { return }
            guard let file, let made = try? AVAudioPlayer(contentsOf: file) else { stop(); return failed() }
            await Self.wake()
            guard turn == self.turn else { return }
            // Music is always heard as it was made.
            (made.enableRate, made.rate) = (true, track.media.kind == .voice ? Float(rate) : 1)
            made.currentTime = min(0.99, max(0, part)) * made.duration
            guard made.play() else { stop(); return failed() }
            (player, isPaused, isLoading, length) = (made, false, false, made.duration)
            PhoneKeys.on(self)
            tellPhone()
            clock = Task { [weak self] in
                while !Task.isCancelled {
                    guard let self, let player = self.player else { return }
                    if !self.isSeeking { self.part = player.duration > 0 ? player.currentTime / player.duration : 0 }
                    if !player.isPlaying, !self.isPaused { return self.ended() }
                    try? await Task.sleep(for: .milliseconds(50))
                }
            }
        }
    }
    private func ended() {
        guard let track else { return }
        if let next = next(track) { play(next) } else { stop() }
    }

    func stop() {
        guard track != nil else { return }
        // Nothing was played: the sound of other apps is left alone, and the page closes at once.
        let hadSound = player != nil
        silence()
        guard hadSound else { return }
        PhoneKeys.off()
        Task.detached { try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation) }
    }
    private func silence() {
        turn += 1
        clock?.cancel()
        player?.stop()
        (player, track, isPaused, isLoading, part, length, clock, isSeeking, wasInterrupted) = (nil, nil, false, false, 0, 0, nil, false, false)
    }

    /// Heard also when the phone is set to silent. Asking the system for it takes a moment, so it is done beside the screen.
    @concurrent private static func wake() async {
        let session = AVAudioSession.sharedInstance()
        try? session.setCategory(.playback)
        try? session.setActive(true)
    }

    // MARK: Moving in it

    /// A finger is on the wave: the picture follows it, and the sound moves when it is lifted.
    @ObservationIgnored private var isSeeking = false
    func drag(_ part: Double) { (isSeeking, self.part) = (true, min(1, max(0, part))) }
    func seek(_ part: Double) {
        isSeeking = false
        self.part = min(1, max(0, part))
        guard let player else { return }
        player.currentTime = min(0.995, self.part) * player.duration
        tellPhone()
    }

    private enum Rates {
        static let all = [1, 1.5, 2]
        static let key = "chat-voice-rate"
        static var kept: Double { let one = UserDefaults.standard.double(forKey: key); return all.contains(one) ? one : 1 }
    }

    /// From 1× to 1.5× to 2× and back.
    func nextRate() {
        rate = Rates.all[((Rates.all.firstIndex(of: rate) ?? 0) + 1) % Rates.all.count]
        UserDefaults.standard.set(rate, forKey: Rates.key)
        if track?.media.kind == .voice { player?.rate = Float(rate) }
        tellPhone()
    }

    // MARK: The lock screen

    private func tellPhone() {
        guard let track, let player else { return }
        MPNowPlayingInfoCenter.default().nowPlayingInfo = [
            MPMediaItemPropertyTitle: track.title, MPMediaItemPropertyArtist: track.media.kind == .voice ? "Voice message" : "Viola", MPMediaItemPropertyPlaybackDuration: player.duration,
            MPNowPlayingInfoPropertyElapsedPlaybackTime: player.currentTime, MPNowPlayingInfoPropertyPlaybackRate: isPaused ? 0 : Double(player.rate), MPNowPlayingInfoPropertyDefaultPlaybackRate: Double(player.rate)
        ]
    }

    /// The keys of the lock screen, the headphones and the control centre.
    private enum PhoneKeys {
        private static var isReady = false
        static func on(_ player: ChatPlayer) {
            guard !isReady else { return }
            isReady = true
            let keys = MPRemoteCommandCenter.shared()
            func key(_ key: MPRemoteCommand, _ work: @escaping @MainActor (ChatPlayer) -> Void) {
                key.isEnabled = true
                key.addTarget { _ in MainActor.assumeIsolated { if let now = ChatPlayer.current, now.track != nil { work(now); return .success } else { return .noActionableNowPlayingItem } } }
            }
            key(keys.playCommand) { $0.resume() }
            key(keys.pauseCommand) { $0.pause() }
            key(keys.togglePlayPauseCommand) { if $0.isPaused { $0.resume() } else { $0.pause() } }
            keys.changePlaybackPositionCommand.isEnabled = true
            keys.changePlaybackPositionCommand.addTarget { event in
                let at = (event as? MPChangePlaybackPositionCommandEvent)?.positionTime ?? 0
                return MainActor.assumeIsolated {
                    guard let now = ChatPlayer.current, now.length > 0 else { return .noActionableNowPlayingItem }
                    now.seek(at / now.length)
                    return .success
                }
            }
        }
        static func off() {
            guard isReady else { return }
            isReady = false
            let keys = MPRemoteCommandCenter.shared()
            for key in [keys.playCommand, keys.pauseCommand, keys.togglePlayPauseCommand, keys.changePlaybackPositionCommand] { key.removeTarget(nil) }
            MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
        }
    }

    // MARK: Files

    private nonisolated static let folder = URL.temporaryDirectory.appending(path: "chat-sound", directoryHint: .isDirectory)

    /// What was heard once is on this phone and starts at once.
    private static func file(_ media: ChatMedia) async -> URL? {
        #if DEBUG
        if media.address == "sample:voice" { return ChatSamples.voice() }
        #endif
        guard let url = URL(string: media.address, relativeTo: AppModel.site)?.absoluteURL else { return nil }
        if url.isFileURL { return url }
        let kind = (media.name as NSString).pathExtension, kept = folder.appending(path: "\(media.source ?? media.id).\(kind.isEmpty ? "m4a" : kind)")
        if FileManager.default.fileExists(atPath: kept.path()) { return kept }
        guard let file = try? await Downloads.file(url, named: "sound") else { return nil }
        defer { try? FileManager.default.removeItem(at: file.deletingLastPathComponent()) }
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        // Two presses may bring the same file twice.
        try? FileManager.default.moveItem(at: file, to: kept)
        return FileManager.default.fileExists(atPath: kept.path()) ? kept : nil
    }

    /// Nothing of a person stays, neither the sound nor the files.
    static func forget() {
        current?.stop()
        FilmRoom.close()
        try? FileManager.default.removeItem(at: folder)
    }
    /// Something else is about to be heard.
    static func rest() { current?.pause() }
}

/// A film in the phone's own player: sound, speed, ten seconds back and on, a window over other apps, and the way out in its own corner.
final class FilmRoom: NSObject, AVPlayerViewControllerDelegate, UIGestureRecognizerDelegate {
    /// It stays while the film is in its small window and no page holds it.
    private static var now: FilmRoom?
    private let page = AVPlayerViewController()
    private var watch: NSKeyValueObservation?
    private var isSmall = false

    static func show(_ asset: AVURLAsset, title: String, words: String, failed: @escaping @MainActor @Sendable () -> Void) {
        close()
        ChatPlayer.rest()
        let room = FilmRoom(), item = AVPlayerItem(asset: asset), player = AVPlayer(playerItem: item)
        item.externalMetadata = [(AVMetadataIdentifier.commonIdentifierTitle, title), (.iTunesMetadataTrackSubTitle, words)].filter { !$0.1.isEmpty }.map { name, text in
            let one = AVMutableMetadataItem()
            (one.identifier, one.value, one.extendedLanguageTag) = (name, text as NSString, "und")
            return one
        }
        (room.page.player, room.page.delegate, room.page.canStartPictureInPictureAutomaticallyFromInline) = (player, room, true)
        room.page.modalPresentationStyle = .fullScreen
        room.watch = item.observe(\.status) { item, _ in
            guard item.status == .failed else { return }
            Task { @MainActor in
                guard now === room else { return }
                close()
                failed()
            }
        }
        let back = UIScreenEdgePanGestureRecognizer(target: room, action: #selector(pulledBack))
        (back.edges, back.delegate) = (.left, room)
        room.page.view.addGestureRecognizer(back)
        now = room
        top?.present(room.page, animated: true)
        Task {
            await wake()
            if now === room { player.play() }
        }
    }

    static func close() {
        guard let room = now else { return }
        now = nil
        room.page.player?.pause()
        if room.page.presentingViewController != nil { room.page.dismiss(animated: true) }
        room.quiet()
    }

    private static var top: UIViewController? {
        let window = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.flatMap(\.windows).first(where: \.isKeyWindow)
        var page = window?.rootViewController
        while let next = page?.presentedViewController, !next.isBeingDismissed { page = next }
        return page
    }

    /// Heard also when the phone is set to silent.
    @concurrent private static func wake() async {
        let session = AVAudioSession.sharedInstance()
        try? session.setCategory(.playback, mode: .moviePlayback)
        try? session.setActive(true)
    }
    /// The music of other apps comes back.
    private func quiet() {
        watch = nil
        page.player?.replaceCurrentItem(with: nil)
        Task.detached { try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation) }
    }

    @objc private func pulledBack(_ pull: UIScreenEdgePanGestureRecognizer) {
        if pull.state == .ended, pull.translation(in: pull.view).x > 60 { Self.close() }
    }
    func gestureRecognizer(_ gesture: UIGestureRecognizer, shouldBeRequiredToFailBy other: UIGestureRecognizer) -> Bool { true }

    func playerViewController(_ page: AVPlayerViewController, willEndFullScreenPresentationWithAnimationCoordinator turn: any UIViewControllerTransitionCoordinator) {
        let goesOn = page.player?.timeControlStatus != .paused
        turn.animate(alongsideTransition: nil) { state in
            if state.isCancelled { if goesOn { page.player?.play() } } else if !self.isSmall, Self.now === self { Self.close() }
        }
    }
    func playerViewControllerWillStartPictureInPicture(_ page: AVPlayerViewController) { isSmall = true }
    func playerViewController(_ page: AVPlayerViewController, failedToStartPictureInPictureWithError error: any Error) { isSmall = false }
    func playerViewControllerDidStopPictureInPicture(_ page: AVPlayerViewController) {
        isSmall = false
        // Closed in its window, and not brought back to the whole screen.
        if page.presentingViewController == nil, Self.now === self { Self.close() }
    }
    func playerViewController(_ page: AVPlayerViewController, restoreUserInterfaceForPictureInPictureStopWithCompletionHandler done: @escaping (Bool) -> Void) {
        guard page.presentingViewController == nil, let top = Self.top else { return done(true) }
        top.present(page, animated: false) { done(true) }
    }
}
