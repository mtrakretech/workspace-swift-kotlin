import AVFoundation
import Observation
import SwiftUI
import WorkspaceCore

/// Plays one voice message at a time.
@Observable
final class ChatPlayer {
    private(set) var playing: String?
    private(set) var isPaused = false
    private(set) var part = 0.0
    /// How fast voice messages are played. It stays for the next one.
    private(set) var rate = Rates.kept
    @ObservationIgnored private var player: AVAudioPlayer?
    /// Two quick presses: only the last one is played.
    @ObservationIgnored private var turn = 0
    @ObservationIgnored private var clock: Task<Void, Never>?

    func press(_ media: ChatMedia) {
        if playing == media.id, let player {
            if isPaused { player.play() } else { player.pause() }
            isPaused.toggle()
            return
        }
        stop()
        let turn = turn
        Task {
            guard let file = await Self.file(media), turn == self.turn, let made = try? AVAudioPlayer(contentsOf: file) else { return }
            try? AVAudioSession.sharedInstance().setCategory(.playback)
            try? AVAudioSession.sharedInstance().setActive(true)
            // Music is always heard as it was made.
            (made.enableRate, made.rate) = (true, media.kind == .voice ? Float(rate) : 1)
            (player, playing, isPaused, part) = (made, media.id, false, 0)
            made.play()
            clock = Task { [weak self] in
                while !Task.isCancelled, let self, let player = self.player {
                    self.part = player.duration > 0 ? player.currentTime / player.duration : 0
                    if !player.isPlaying, !self.isPaused { return self.stop() }
                    try? await Task.sleep(for: .milliseconds(50))
                }
            }
        }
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
        player?.rate = Float(rate)
    }

    func seek(_ part: Double) {
        guard let player else { return }
        player.currentTime = min(0.99, max(0, part)) * player.duration
        self.part = part
    }

    func stop() {
        turn += 1
        // Nothing was played: the sound of other apps is left alone, and the page closes at once.
        guard player != nil else { return }
        clock?.cancel()
        player?.stop()
        (player, playing, isPaused, part, clock) = (nil, nil, false, 0, nil)
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
    }

    private static func file(_ media: ChatMedia) async -> URL? {
        #if DEBUG
        if media.address == "sample:voice" { return ChatSamples.voice() }
        #endif
        guard let url = URL(string: media.address, relativeTo: AppModel.site)?.absoluteURL else { return nil }
        return url.isFileURL ? url : try? await Downloads.file(url, named: media.name.ifEmpty("voice.m4a"))
    }
}

/// Takes up a voice message while the microphone is held.
@Observable
final class ChatRecorder {
    private(set) var isOn = false
    private(set) var seconds = 0.0
    private(set) var loudness = 0.0
    @ObservationIgnored private var recorder: AVAudioRecorder?
    @ObservationIgnored private var wave: [Int] = []
    @ObservationIgnored private var clock: Task<Void, Never>?
    /// Let go before the microphone was ready: nothing may start after that.
    @ObservationIgnored private var turn = 0

    /// False when the microphone may not be used.
    func start() async -> Bool {
        turn += 1
        let turn = turn
        guard await AVAudioApplication.requestRecordPermission() else { return false }
        guard turn == self.turn else { return true }
        let file = ChatFiles.new("voice.m4a")
        let settings: [String: Any] = [AVFormatIDKey: Int(kAudioFormatMPEG4AAC), AVSampleRateKey: 24_000, AVNumberOfChannelsKey: 1, AVEncoderBitRateKey: 32_000]
        try? AVAudioSession.sharedInstance().setCategory(.playAndRecord, options: [.defaultToSpeaker, .allowBluetoothHFP])
        try? AVAudioSession.sharedInstance().setActive(true)
        guard let made = try? AVAudioRecorder(url: file, settings: settings) else { return false }
        made.isMeteringEnabled = true
        guard made.record() else { return false }
        (recorder, isOn, seconds, wave) = (made, true, 0, [])
        clock = Task { [weak self] in
            while !Task.isCancelled, let self, let recorder = self.recorder {
                recorder.updateMeters()
                let level = max(0, min(1, (Double(recorder.averagePower(forChannel: 0)) + 50) / 50))
                (self.seconds, self.loudness) = (recorder.currentTime, level)
                self.wave.append(Int(level * 100))
                try? await Task.sleep(for: .milliseconds(80))
            }
        }
        return true
    }

    /// The message, or nothing when it was thrown away or is shorter than a second.
    func finish(keeps: Bool) -> ChatMedia? {
        turn += 1
        guard let recorder else { return nil }
        let file = recorder.url, seconds = recorder.currentTime, wave = wave
        clock?.cancel()
        recorder.stop()
        (self.recorder, isOn, clock, loudness) = (nil, false, nil, 0)
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        guard keeps, seconds >= 0.8 else {
            try? FileManager.default.removeItem(at: file)
            return nil
        }
        let bars = 42, size = (try? file.resourceValues(forKeys: [.fileSizeKey]).fileSize) ?? 0
        let small = (0 ..< bars).map { wave.isEmpty ? 0 : wave[min(wave.count - 1, $0 * wave.count / bars)] }
        return ChatMedia(kind: .voice, address: file.absoluteString, name: "voice.m4a", bytes: size, seconds: seconds, wave: small)
    }
}

/// Files that wait on this phone until they are sent.
nonisolated enum ChatFiles {
    static func new(_ name: String) -> URL {
        let folder = URL.temporaryDirectory.appending(path: "chat/\(UUID().uuidString)", directoryHint: .isDirectory)
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        let safe = URL(filePath: name).lastPathComponent
        return folder.appending(path: safe.isEmpty || safe == "/" ? "file" : safe)
    }

    @concurrent static func part(of file: URL, at offset: Int, _ most: Int) async throws -> Data {
        let handle = try FileHandle(forReadingFrom: file)
        defer { try? handle.close() }
        try handle.seek(toOffset: UInt64(offset))
        return try handle.read(upToCount: most) ?? Data()
    }

    @concurrent static func photo(_ picture: UIImage, name: String = "photo.jpg") async -> ChatMedia? {
        let file = new(name)
        guard let data = picture.jpegData(compressionQuality: 0.86), (try? data.write(to: file)) != nil else { return nil }
        return ChatMedia(kind: .photo, address: file.absoluteString, name: name, bytes: data.count, width: Int(picture.size.width * picture.scale), height: Int(picture.size.height * picture.scale))
    }

    @concurrent static func film(_ file: URL) async -> ChatMedia? {
        let film = AVURLAsset(url: file), maker = AVAssetImageGenerator(asset: film)
        maker.appliesPreferredTrackTransform = true
        maker.maximumSize = CGSize(width: 1200, height: 1200)
        guard let length = try? await film.load(.duration), let still = try? await maker.image(at: .zero).image else { return nil }
        let picture = new("still.jpg"), size = (try? file.resourceValues(forKeys: [.fileSizeKey]).fileSize) ?? 0
        try? UIImage(cgImage: still).jpegData(compressionQuality: 0.8)?.write(to: picture)
        return ChatMedia(kind: .video, address: file.absoluteString, preview: picture.absoluteString, name: file.lastPathComponent, bytes: size, width: still.width, height: still.height, seconds: length.seconds)
    }

    /// A file that was chosen, copied to where the app may read it later.
    @concurrent static func file(_ place: URL) async -> ChatMedia? {
        let isOpen = place.startAccessingSecurityScopedResource()
        defer { if isOpen { place.stopAccessingSecurityScopedResource() } }
        let copy = new(place.lastPathComponent)
        guard (try? FileManager.default.copyItem(at: place, to: copy)) != nil else { return nil }
        let isSound = ["mp3", "m4a", "wav", "aac", "flac"].contains(place.pathExtension.lowercased())
        return ChatMedia(kind: isSound ? .music : .file, address: copy.absoluteString, name: place.lastPathComponent, bytes: (try? copy.resourceValues(forKeys: [.fileSizeKey]).fileSize) ?? 0)
    }
}
