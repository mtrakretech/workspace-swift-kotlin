import AVFoundation
import SwiftUI
import UniformTypeIdentifiers
import WorkspaceCore

/// The sound that every phone of the team plays for an alert. Only a Super Admin chooses it.
struct AlertSoundsView: View {
    @Environment(SignedIn.self) private var person
    @State private var isChoosing = false
    @State private var isBusy = false
    @State private var leaving: AlertSound?
    @State private var playing: Int?
    @State private var player: AVPlayer?

    var body: some View {
        Loaded(spacing: 10) {
            try await person.workspace.alertSounds()
        } content: { sounds, remote in
            Text("The phones fetch a new sound the next time Viola opens on them. It can be up to 29 seconds long.").font(.note).foregroundStyle(Look.quiet).padding(.horizontal, 4)
            row(AlertSound(name: "The phone’s own sound", active: !sounds.contains { $0.active }), remote)
            ForEach(sounds) { row($0, remote) }
            MainButton(title: "Add a sound", icon: "plus", isBusy: isBusy) { isChoosing = true }.padding(.top, 8)
                .fileImporter(isPresented: $isChoosing, allowedContentTypes: [.audio]) { if case .success(let place) = $0 { add(place, remote) } }
        }
        .beside { _, remote in
            Color.clear
                .confirmationDialog(
                    "Delete this sound?",
                    isPresented: Binding {
                        leaving != nil
                    } set: {
                        if !$0 { leaving = nil }
                    }, titleVisibility: .visible, presenting: leaving
                ) { sound in
                    Button("Delete \(sound.name)", role: .destructive) { change(remote, "The sound is deleted.") { try await person.workspace.removeSound(sound.id ?? 0) } }
                }
        }
        .navigationTitle("Alert sounds").navigationBarTitleDisplayMode(.inline)
        .onDisappear { player?.pause() }
    }

    private func row(_ sound: AlertSound, _ remote: Remote<[AlertSound]>) -> some View {
        let id = sound.id ?? 0
        return Panel(padding: 14, radius: 20) {
            HStack(spacing: 12) {
                Button(playing == id ? "Stop" : "Listen", systemImage: id == 0 ? "bell.fill" : playing == id ? "stop.fill" : "play.fill") { listen(sound) }.labelStyle(.iconOnly)
                    .disabled(id == 0)
                    .foregroundStyle(Look.cream).frame(width: 42, height: 42).background(Look.inset, in: .circle)
                VStack(alignment: .leading, spacing: 2) {
                    Words(sound.name).font(.strong).lineLimit(1)
                    if let length = sound.durationMs {
                        Text("\((Double(length) / 1000).formatted(.number.precision(.fractionLength(1)))) seconds").font(.small).foregroundStyle(Look.quiet)
                    }
                }
                Spacer(minLength: 0)
                if sound.active { Tag(text: "In use", tint: Look.done) }
                Menu("More", systemImage: "ellipsis") {
                    if !sound.active {
                        Button("Use this sound", systemImage: "checkmark") { change(remote, "This is the sound for everybody now.") { try await person.workspace.useSound(id) } }
                    }
                    Button("Send me a test", systemImage: "bell.badge") { change(nil, "A test alert is on its way to your phones.") { try await person.workspace.tryOutSound(id) } }
                    if id != 0 { Button("Delete", systemImage: "trash", role: .destructive) { leaving = sound } }
                }
                .labelStyle(.iconOnly).frame(width: 40, height: 40).foregroundStyle(Look.quiet)
            }
        }
        .buttonStyle(.plain)
    }

    private func change(_ remote: Remote<[AlertSound]>?, _ words: String, _ work: @escaping () async throws -> Void) {
        Task {
            if await person.change(words, work) { await PhoneSound.follow(person.workspace) }
            await remote?.refresh()
        }
    }
    private func listen(_ sound: AlertSound) {
        player?.pause()
        guard playing != sound.id, let id = sound.id else { return playing = nil }
        let made = AVPlayer(playerItem: AVPlayerItem(asset: StoryPlayer.asset(AppModel.site.appending(path: "clients-calendar/workspace/notification-sounds/file/\(id).wav"))))
        (player, playing) = (made, id)
        made.play()
        Task {
            try? await Task.sleep(for: .milliseconds((sound.durationMs ?? 0) + 600))
            if player === made { playing = nil }
        }
    }
    private func add(_ place: URL, _ remote: Remote<[AlertSound]>) {
        isBusy = true
        Task {
            let name = String(place.deletingPathExtension().lastPathComponent.prefix(80))
            await person.change("The sound is added. Use it to put it on every phone.") {
                let isOurs = place.startAccessingSecurityScopedResource()
                defer { if isOurs { place.stopAccessingSecurityScopedResource() } }
                try await person.workspace.addSound(try await PlainSound.wav(place), name: name)
            }
            isBusy = false
            await remote.refresh()
        }
    }
}

/// The server takes plain WAV files only, so every other kind becomes one here first.
nonisolated enum PlainSound {
    static func wav(_ place: URL) async throws -> Data {
        let source = try AVAudioFile(forReading: place), form = source.processingFormat
        guard Double(source.length) / form.sampleRate <= 29 else { throw Trouble("The sound must be shorter than 29 seconds.") }
        let goal = FileManager.default.temporaryDirectory.appending(path: "\(UUID().uuidString).wav")
        defer { try? FileManager.default.removeItem(at: goal) }
        // 3 MB is the most the server takes: 29 seconds in two channels at 44.1 kHz are too many, so long ones have one channel.
        let channels = Double(source.length) / form.sampleRate > 15 ? 1 : min(2, form.channelCount)
        guard let kind = AVAudioFormat(commonFormat: .pcmFormatFloat32, sampleRate: 44100, channels: channels, interleaved: false),
            let change = AVAudioConverter(from: form, to: kind)
        else { throw Trouble("This sound could not be read.") }
        do {
            let file = try AVAudioFile(
                forWriting: goal,
                settings: [
                    AVFormatIDKey: kAudioFormatLinearPCM, AVSampleRateKey: 44100, AVNumberOfChannelsKey: channels, AVLinearPCMBitDepthKey: 16, AVLinearPCMIsFloatKey: false,
                    AVLinearPCMIsBigEndianKey: false
                ], commonFormat: .pcmFormatFloat32, interleaved: false)
            while let part = AVAudioPCMBuffer(pcmFormat: kind, frameCapacity: 16384) {
                var problem: NSError?
                let state = change.convert(to: part, error: &problem) { count, status in
                    guard let taken = AVAudioPCMBuffer(pcmFormat: form, frameCapacity: count), (try? source.read(into: taken, frameCount: count)) != nil, taken.frameLength > 0
                    else { status.pointee = .endOfStream; return nil }
                    status.pointee = .haveData
                    return taken
                }
                if let problem { throw problem }
                if part.frameLength > 0 { try file.write(from: part) }
                if state == .endOfStream || part.frameLength == 0 { break }
            }
        }
        return try Data(contentsOf: goal)
    }
}
