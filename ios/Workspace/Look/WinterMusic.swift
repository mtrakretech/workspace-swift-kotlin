import AVFoundation
import Observation

/// The website's own quiet music box, played by the phone itself: 32 bells over 24 seconds, again and again.
@Observable
final class WinterMusic {
    static let shared = WinterMusic()
    enum State { case off, starting, playing, failed }
    private(set) var state = State.off
    @ObservationIgnored private var engine: AVAudioEngine?

    private static func repeating(_ sound: AVAudioPCMBuffer, on player: AVAudioPlayerNode) { player.scheduleBuffer(sound, at: nil, options: .loops) }

    func turn(_ isOn: Bool) async {
        guard isOn else { return stop() }
        guard engine == nil, state != .starting else { return }
        state = .starting
        let sound = await Self.melody()
        guard state == .starting else { return }
        do {
            let format = AVAudioFormat(standardFormatWithSampleRate: Self.rate, channels: 1)!
            guard let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: AVAudioFrameCount(sound.count)), let room = buffer.floatChannelData?[0] else {
                throw CancellationError()
            }
            buffer.frameLength = buffer.frameCapacity
            for (index, value) in sound.enumerated() { room[index] = value }
            let made = AVAudioEngine(), player = AVAudioPlayerNode()
            made.attach(player)
            made.connect(player, to: made.mainMixerNode, format: format)
            try AVAudioSession.sharedInstance().setCategory(.ambient)
            try made.start()
            Self.repeating(buffer, on: player)
            player.play()
            (engine, state) = (made, .playing)
        } catch {
            state = .failed
        }
    }

    private func stop() {
        engine?.stop()
        (engine, state) = (nil, .off)
    }

    private nonisolated static let rate = 22050.0

    @concurrent private nonisolated static func melody() async -> [Float] {
        let notes = [76, 79, 83, 79, 74, 78, 81, 78, 72, 76, 79, 83, 74, 78, 81, 86, 76, 79, 84, 83, 74, 78, 83, 81, 72, 76, 81, 79, 74, 78, 79, 71]
        let count = Int(rate * 24)
        var sound = [Float](repeating: 0, count: count)
        for (index, note) in notes.enumerated() {
            let start = Int(Double(index) * 0.75 * rate), tone = 440 * pow(2, Double(note - 69) / 12)
            for (ratio, volume, fall) in [(1.0, 0.055, 2.8), (2.0, 0.012, 1.2)] {
                let step = 2 * Double.pi * tone * ratio / rate
                for place in 0 ..< Int(fall * rate) {
                    let time = Double(place) / rate
                    let loud = time < 0.018 ? volume * time / 0.018 : volume * pow(0.00001 / volume, (time - 0.018) / (fall - 0.018))
                    let value = Float(sin(step * Double(place)) * loud)
                    // The end of the phrase rings into its beginning, and each bell has one soft echo.
                    sound[(start + place) % count] += value
                    sound[(start + place + Int(0.375 * rate)) % count] += value * 0.18
                }
            }
        }
        return sound
    }
}
