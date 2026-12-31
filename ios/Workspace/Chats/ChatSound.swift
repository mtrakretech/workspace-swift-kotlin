import SwiftUI
import WorkspaceCore

/// What is heard right now, over the messages, the list and the page of a chat. A tap goes to the message.
struct SoundBar: View {
    static let high: CGFloat = 48
    var player: ChatPlayer
    /// On the glass of a head it has no glass of its own.
    var isOnGlass = false
    var open: (ChatPlayer.Track) -> Void

    var body: some View {
        if let track = player.track {
            HStack(spacing: 4) {
                Button { player.press(track.media) } label: {
                    SoundKey(player: player, isOn: true, size: 32)
                }
                .buttonStyle(.press).padding(.leading, 8).accessibilityLabel(player.isPaused ? "Play" : "Pause")
                Button { open(track) } label: {
                    VStack(alignment: .leading, spacing: 1) {
                        Text(track.title.sided).font(.viola(14.5, .medium)).foregroundStyle(.white)
                        SoundClock(player: player, words: track.media.kind == .voice ? "Voice message" : nil)
                    }
                    .lineLimit(1).frame(maxWidth: .infinity, alignment: .leading).padding(.leading, 6).contentShape(.rect)
                }
                .buttonStyle(.plain).accessibilityHint("Goes to the message")
                if track.media.kind == .voice { SpeedKey(player: player, height: 26) }
                Button("Close", systemImage: "xmark") { withAnimation(.snappy(duration: 0.25)) { player.stop() } }.labelStyle(.iconOnly).font(.system(size: 15)).foregroundStyle(.white).frame(width: 40, height: 48).contentShape(.rect).buttonStyle(.plain)
            }
            .frame(height: Self.high).overlay(alignment: .bottom) { SoundLine(player: player).padding(.horizontal, 24) }
            .background { if isOnGlass { Capsule().fill(ChatLook.onGlass) } else { Color.clear.glassEffect(ChatLook.glass, in: .capsule) } }.clipShape(.capsule)
            .transition(.opacity.combined(with: .scale(scale: 0.96)))
        }
    }
}

/// Play, pause, or a ring while the file is on its way.
struct SoundKey: View {
    var player: ChatPlayer
    var isOn: Bool
    var size: CGFloat = 46

    var body: some View {
        ZStack {
            if isOn, player.isLoading { ProgressView().tint(Look.onCream).controlSize(size > 40 ? .regular : .small) } else {
                Image(systemName: isOn && !player.isPaused ? "pause.fill" : "play.fill").font(.system(size: size * 0.39)).foregroundStyle(Look.onCream).contentTransition(.symbolEffect(.replace))
            }
        }
        .frame(width: size, height: size).background(Look.cream, in: .circle)
    }
}

struct SpeedKey: View {
    var player: ChatPlayer
    var height: CGFloat = 20
    var body: some View {
        let rate = player.rate.formatted(.number.locale(Locale(identifier: "en")))
        Button { player.nextRate() } label: {
            Text(rate + "×").font(.viola(height > 22 ? 13 : 12, .semibold, .caption1)).monospacedDigit().foregroundStyle(Look.cream).padding(.horizontal, 9).frame(height: height).background(Look.cream.opacity(0.18), in: .capsule)
                .padding(.vertical, 10).padding(.horizontal, 6).contentShape(.rect)
        }
        .buttonStyle(.plain).padding(.vertical, -10).padding(.horizontal, -6).accessibilityLabel("Speed \(rate)").sensoryFeedback(.selection, trigger: player.rate)
    }
}

/// Only these small parts are drawn again while something is heard.
private struct SoundClock: View {
    var player: ChatPlayer
    var words: String?
    var body: some View {
        Text((words.map { $0 + ", " } ?? "") + "\(ChatWords.length(player.length * player.part)) of \(ChatWords.length(player.length))").font(.viola(12.5)).monospacedDigit().foregroundStyle(ChatLook.soft)
    }
}
private struct SoundLine: View {
    var player: ChatPlayer
    var body: some View {
        GeometryReader { room in Capsule().fill(Look.cream).frame(width: room.size.width * player.part) }.frame(height: 2).accessibilityHidden(true)
    }
}

/// The voice as bars. A tap starts there, a finger moves through it.
struct SoundWave: View {
    var media: ChatMedia
    var player: ChatPlayer
    static let step: CGFloat = 4.4

    var body: some View {
        let isOn = player.playing == media.id, part = isOn ? player.part : 0, wide = CGFloat(max(1, media.wave.count)) * Self.step
        HStack(alignment: .bottom, spacing: 2) {
            ForEach(Array(media.wave.enumerated()), id: \.offset) { place, level in
                Capsule().fill(.white.opacity(Double(place) / Double(max(1, media.wave.count)) < part ? 1 : 0.38)).frame(width: 2.4, height: 3 + CGFloat(level) * 0.19)
            }
        }
        .frame(height: 23, alignment: .bottom).modifier(Seeking(media: media, player: player, wide: wide)).accessibilityLabel("Voice message, \(ChatWords.length(media.seconds ?? 0))")
    }
}

/// The line of a song, with a knob for the finger.
struct SoundTrack: View {
    var media: ChatMedia
    var player: ChatPlayer
    var wide: CGFloat = 178

    var body: some View {
        let part = player.part
        ZStack(alignment: .leading) {
            Capsule().fill(.white.opacity(0.28)).frame(height: 3)
            Capsule().fill(Look.cream).frame(width: wide * part, height: 3)
            Circle().fill(Look.cream).frame(width: 11, height: 11).offset(x: (wide - 11) * part)
        }
        .frame(width: wide, height: 18).modifier(Seeking(media: media, player: player, wide: wide)).accessibilityHidden(true)
    }
}

private struct Seeking: ViewModifier {
    var media: ChatMedia
    var player: ChatPlayer
    var wide: CGFloat

    func body(content: Content) -> some View {
        content.contentShape(.rect.inset(by: -8))
            .gesture(SpatialTapGesture().onEnded { tap in
                let part = tap.location.x / wide
                if player.playing == media.id { player.seek(part) } else { player.play(player.about(media), from: part) }
            })
            .gesture(SeekPull(isOn: player.playing == media.id) { x, isOver in
                if isOver { player.seek(x / wide) } else { player.drag(x / wide) }
            })
    }
}

/// A finger that moves through a sound. The pull for an answer and the way back leave it alone.
struct SeekPull: UIGestureRecognizerRepresentable {
    static let name = "seek"
    var isOn: Bool
    var moved: (CGFloat, Bool) -> Void

    final class Helper: NSObject, UIGestureRecognizerDelegate {
        func gestureRecognizerShouldBegin(_ gesture: UIGestureRecognizer) -> Bool {
            guard let pan = gesture as? UIPanGestureRecognizer else { return false }
            let speed = pan.velocity(in: pan.view)
            return abs(speed.x) > abs(speed.y)
        }
        /// A scroll, a pull to the side and the way back wait until it is clear that the finger is not here for the sound.
        func gestureRecognizer(_ gesture: UIGestureRecognizer, shouldBeRequiredToFailBy other: UIGestureRecognizer) -> Bool { other is UIPanGestureRecognizer }
    }
    func makeCoordinator(converter: CoordinateSpaceConverter) -> Helper { Helper() }
    func makeUIGestureRecognizer(context: Context) -> UIPanGestureRecognizer {
        let pan = UIPanGestureRecognizer()
        (pan.name, pan.delegate) = (Self.name, context.coordinator)
        return pan
    }
    func updateUIGestureRecognizer(_ pan: UIPanGestureRecognizer, context: Context) { pan.isEnabled = isOn }
    func handleUIGestureRecognizerAction(_ pan: UIPanGestureRecognizer, context: Context) {
        switch pan.state {
        case .began, .changed: moved(context.converter.localLocation.x, false)
        case .ended, .cancelled, .failed: moved(context.converter.localLocation.x, true)
        default: break
        }
    }
}
