import AVFoundation
import Observation
import SwiftUI
import WorkspaceCore

/// Takes up a voice message while the microphone is held.
@Observable
final class ChatRecorder {
    enum Start { case on, asked, refused }
    /// True from the touch on, also while the microphone is still waking up.
    private(set) var isOn = false
    private(set) var seconds = 0.0
    private(set) var loudness = 0.0
    @ObservationIgnored private let microphone = Microphone()
    @ObservationIgnored private var wave: [Int] = []
    @ObservationIgnored private var clock: Task<Void, Never>?

    /// Shows at once that it records and wakes the microphone beside it. `failed` is told when the phone does not let it.
    func start(failed: @escaping () -> Void) -> Start {
        switch AVAudioApplication.shared.recordPermission {
        case .granted: break
        case .undetermined: return .asked
        default: return .refused
        }
        guard !isOn else { return .on }
        (isOn, seconds, loudness, wave) = (true, 0, 0, [])
        let file = ChatFiles.new("voice.m4a"), microphone = microphone
        clock = Task { [weak self] in
            guard await microphone.start(file) else {
                guard let self, isOn, !Task.isCancelled else { return }
                (isOn, clock) = (false, nil)
                return failed()
            }
            while !Task.isCancelled, let now = await microphone.now(), let self {
                guard !Task.isCancelled else { return }
                (seconds, loudness) = (now.seconds, now.loudness)
                wave.append(Int(now.loudness * 100))
                try? await Task.sleep(for: .milliseconds(80))
            }
        }
        return .on
    }

    /// The message, or nothing when it was thrown away or there is nothing to hear in it.
    func finish(keeps: Bool) async -> ChatMedia? {
        guard isOn else { return nil }
        let wave = wave
        clock?.cancel()
        (isOn, clock, loudness) = (false, nil, 0)
        guard let (file, seconds) = await microphone.stop() else { return nil }
        guard keeps, seconds >= 0.3 else {
            try? FileManager.default.removeItem(at: file)
            return nil
        }
        let bars = 42, size = (try? file.resourceValues(forKeys: [.fileSizeKey]).fileSize) ?? 0
        let small = (0 ..< bars).map { wave.isEmpty ? 0 : wave[min(wave.count - 1, $0 * wave.count / bars)] }
        return ChatMedia(kind: .voice, address: file.absoluteString, name: "voice.m4a", bytes: size, seconds: seconds, wave: small)
    }
}

/// The microphone itself. Waking it takes the phone a moment, so that happens beside the screen and one after the other.
private actor Microphone {
    private var recorder: AVAudioRecorder?
    /// A call may stop the recording, and then the recorder has forgotten how long it was.
    private var seconds = 0.0

    func start(_ file: URL) -> Bool {
        // Let go before it began.
        guard !Task.isCancelled else { return false }
        let settings: [String: Any] = [AVFormatIDKey: Int(kAudioFormatMPEG4AAC), AVSampleRateKey: 24_000, AVNumberOfChannelsKey: 1, AVEncoderBitRateKey: 32_000]
        let session = AVAudioSession.sharedInstance()
        try? session.setCategory(.playAndRecord, options: [.defaultToSpeaker, .allowBluetoothHFP])
        try? session.setAllowHapticsAndSystemSoundsDuringRecording(true)
        try? session.setActive(true)
        guard let made = try? AVAudioRecorder(url: file, settings: settings) else { return rest() }
        made.isMeteringEnabled = true
        guard made.record() else { return rest() }
        (recorder, seconds) = (made, 0)
        return true
    }
    func now() -> (seconds: Double, loudness: Double)? {
        guard let recorder else { return nil }
        recorder.updateMeters()
        seconds = max(seconds, recorder.currentTime)
        return (seconds, max(0, min(1, (Double(recorder.averagePower(forChannel: 0)) + 50) / 50)))
    }
    func stop() -> (file: URL, seconds: Double)? {
        guard let recorder else { return nil }
        let length = max(seconds, recorder.currentTime)
        recorder.stop()
        self.recorder = nil
        _ = rest()
        return (recorder.url, length)
    }
    private func rest() -> Bool {
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        return false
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

    @concurrent static func write(_ data: Data, to file: URL) async throws { try data.write(to: file, options: .completeFileProtectionUntilFirstUserAuthentication) }

    /// A small picture of it, which others see while the file is on its way.
    @concurrent static func poster(of media: ChatMedia) async -> Data? {
        let options: [CFString: Any] = [kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceCreateThumbnailWithTransform: true, kCGImageSourceThumbnailMaxPixelSize: 720]
        guard let file = URL(string: media.preview ?? media.address), file.isFileURL, let source = CGImageSourceCreateWithURL(file as CFURL, nil), let small = CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary) else { return nil }
        return UIImage(cgImage: small).jpegData(compressionQuality: 0.8)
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
