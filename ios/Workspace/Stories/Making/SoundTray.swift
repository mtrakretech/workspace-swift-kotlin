import AVFoundation
import Combine
import SwiftUI
import WorkspaceCore

/// Songs for a story: listen, keep, choose, and cut the part that plays.
struct SoundTray: View {
    var model: StoryEditorModel
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        NavigationStack {
            Group { if model.draft.sound == nil { SongList(model: model) } else { SongEditor(model: model) } }
                .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark", role: .close) { dismiss() } } }
        }
        .presentationDetents(model.draft.sound == nil ? [.large] : [.medium, .large]).presentationDragIndicator(.visible).onDisappear { model.isSilent = false }
    }
}

private struct SongList: View {
    private static let saved = "Saved"
    /// Only songs that an admin uploaded. The free library has none.
    private static let kurdish = "Kurdish"
    private static let shelves: [(name: String, icon: String, colours: [UInt32])] = [
        (saved, "bookmark.fill", [0xF3E6BE, 0xC9A95A]), (kurdish, "sun.max.fill", [0xF87171, 0x15803D]), ("Chill", "leaf.fill", [0x34D399, 0x0F766E]), ("Lofi", "headphones", [0xA78BFA, 0x5B21B6]),
        ("Cozy", "cup.and.saucer.fill", [0xFDBA74, 0x9A3412]), ("Acoustic", "guitars.fill", [0xFCD34D, 0x92400E]), ("Pop", "star.fill", [0xF9A8D4, 0xBE185D]),
        ("Oriental", "moon.stars.fill", [0xFDE68A, 0x7C2D12]), ("Happy", "sun.max.fill", [0xFDE047, 0xEA580C]), ("Dance", "figure.dance", [0xF472B6, 0x7C3AED]),
        ("Ambient", "cloud.fill", [0x7DD3FC, 0x1E40AF]), ("Midnight", "moon.fill", [0x818CF8, 0x1E1B4B]), ("Cinematic", "film.fill", [0x94A3B8, 0x1E293B]),
        ("Hip hop", "music.mic", [0xFB7185, 0x881337])
    ]
    var model: StoryEditorModel
    @Environment(SignedIn.self) private var person
    @AppStorage("viola-song-shelf") private var shelf = "Chill"
    @State private var words = ""
    @State private var asked: String?
    @State private var songs: [StoryTrack]?
    @State private var isLimited = false
    @State private var problem: String?
    @State private var playing: Int?
    /// The song is chosen and still on its way.
    @State private var isWaiting = false
    @FocusState private var isSearching: Bool

    var body: some View {
        ScrollView {
            LazyVStack(spacing: 4) {
                if asked == nil { shelves.padding(.bottom, 8) }
                if let problem { note(problem, Look.late) }
                if isLimited, shelf != Self.saved || asked != nil { note("The song service rests for now. These songs come from your own library.", Look.quiet) }
                if let songs {
                    if songs.isEmpty, problem == nil {
                        note(asked == nil && shelf == Self.saved ? "Tap the bookmark on a song to keep it here."
                                : asked == nil && shelf == Self.kurdish ? "Kurdish songs appear here when an admin adds them in Stories settings on the website." : "No songs found. Try another word.", Look.quiet).padding(.top, 30)
                    }
                    ForEach(songs) { row($0) }
                } else {
                    ProgressView().controlSize(.large).frame(maxWidth: .infinity, minHeight: 220)
                }
            }
            .padding(.bottom, 24)
        }
        .scrollDismissesKeyboard(.immediately)
        .safeAreaInset(edge: .top, spacing: 8) { field }
        .font(.text).navigationTitle("Audio").navigationBarTitleDisplayMode(.inline)
        // Searches by itself after a pause in the typing.
        .task(id: words) {
            let wanted = words.trimmingCharacters(in: .whitespaces)
            guard wanted.count > 1 else { asked = nil; return }
            try? await Task.sleep(for: .milliseconds(450))
            if !Task.isCancelled { asked = wanted }
        }
        .task(id: "\(shelf) \(asked ?? "")") { await load() }
        .onDisappear {
            quiet()
            model.listener.replaceCurrentItem(with: nil)
        }
        .onReceive(NotificationCenter.default.publisher(for: AVPlayerItem.didPlayToEndTimeNotification).receive(on: DispatchQueue.main)) {
            if let item = $0.object as? AVPlayerItem, item === model.listener.currentItem { quiet() }
        }
        .task(id: playing) {
            while playing != nil, !Task.isCancelled {
                let isLate = model.listener.timeControlStatus == .waitingToPlayAtSpecifiedRate
                if isWaiting != isLate { isWaiting = isLate }
                try? await Task.sleep(for: .milliseconds(150))
            }
        }
        .sensoryFeedback(.selection, trigger: playing)
    }

    private var field: some View {
        HStack(spacing: 10) {
            Image(systemName: "magnifyingglass").font(.system(size: 17, weight: .medium)).foregroundStyle(Look.cream).accessibilityHidden(true)
            TextField("Search songs or artists", text: $words).font(.text).focused($isSearching).submitLabel(.search).autocorrectionDisabled()
            if !words.isEmpty {
                Button("Clear", systemImage: "xmark.circle.fill") { words = "" }.labelStyle(.iconOnly).foregroundStyle(Look.quiet).frame(width: 36, height: 44).buttonStyle(.plain)
            }
        }
        .padding(.leading, 18).padding(.trailing, words.isEmpty ? 18 : 6).frame(height: 50).contentShape(.capsule).onTapGesture { isSearching = true }
        .glassEffect(.regular.interactive(), in: .capsule).padding(.horizontal, 16)
    }

    private var shelves: some View {
        ScrollView(.horizontal) {
            LazyHStack(spacing: 10) {
                ForEach(Self.shelves, id: \.name) { one in
                    let isOn = shelf == one.name
                    Button {
                        shelf = one.name
                    } label: {
                        VStack(alignment: .leading) {
                            Image(systemName: one.icon).font(.system(size: 18, weight: .semibold))
                            Spacer(minLength: 0)
                            Text(one.name).font(.strong).lineLimit(1)
                        }
                        .foregroundStyle(one.name == Self.saved ? .black : .white).padding(12).frame(width: 108, height: 78, alignment: .leading)
                        .background(LinearGradient(colors: one.colours.map { Color(hex: $0) }, startPoint: .topLeading, endPoint: .bottomTrailing), in: .rect(cornerRadius: 18))
                        .overlay { RoundedRectangle(cornerRadius: 18).strokeBorder(.white, lineWidth: isOn ? 2.5 : 0) }.opacity(isOn ? 1 : 0.72)
                    }
                    .buttonStyle(.press).accessibilityAddTraits(isOn ? .isSelected : [])
                }
            }
            .padding(.horizontal, 16)
        }
        .scrollIndicators(.hidden).frame(height: 82)
    }

    private func note(_ words: String, _ colour: Color) -> some View {
        Text(words).font(.note).foregroundStyle(colour).multilineTextAlignment(.center).frame(maxWidth: .infinity).padding(.horizontal, 24).padding(.vertical, 8)
    }

    private func row(_ song: StoryTrack) -> some View {
        let isPlaying = playing == song.id
        return HStack(spacing: 12) {
            Button {
                listen(song)
            } label: {
                HStack(spacing: 12) {
                    SongCover(song: song, size: 56)
                        .overlay {
                            ZStack {
                                RoundedRectangle(cornerRadius: 56 * 0.22).fill(.black.opacity(isPlaying ? 0.55 : 0.25))
                                if isPlaying, isWaiting {
                                    ProgressView().tint(.white)
                                } else if isPlaying {
                                    Image(systemName: "waveform").font(.system(size: 22, weight: .bold)).foregroundStyle(Look.cream).symbolEffect(.variableColor.iterative, options: .repeating)
                                } else {
                                    Image(systemName: "play.fill").font(.system(size: 17))
                                }
                            }
                        }
                    VStack(alignment: .leading, spacing: 3) {
                        Words(song.title).font(.strong).foregroundStyle(isPlaying ? Look.cream : .white).lineLimit(1)
                        Words("\(song.artist), \(Duration.seconds(song.seconds).formatted(.time(pattern: .minuteSecond)))").font(.small).foregroundStyle(Look.quiet).lineLimit(1)
                    }
                    Spacer(minLength: 0)
                }
                .contentShape(.rect)
            }
            .accessibilityLabel("\(isPlaying ? "Pause" : "Listen to") \(song.title)")
            Button(song.isSaved ? "Remove from saved" : "Save", systemImage: song.isSaved ? "bookmark.fill" : "bookmark") { save(song) }.labelStyle(.iconOnly).foregroundStyle(
                song.isSaved ? Look.cream : Look.quiet
            ).frame(width: 36, height: 48).contentShape(.rect)
            Button {
                quiet()
                model.setSound(StorySound(song, isVideo: model.film != nil, length: model.length))
                model.isSilent = false
            } label: {
                Text("Use").font(.strong).foregroundStyle(.black).padding(.horizontal, 16).frame(height: 36).background(Look.cream, in: .capsule).contentShape(.capsule)
            }
            .accessibilityLabel("Use \(song.title)")
        }
        .buttonStyle(.plain).padding(.horizontal, 10).padding(.vertical, 7)
        .background { if isPlaying { RoundedRectangle(cornerRadius: 20).fill(Look.inset) } }.padding(.horizontal, 6)
        .animation(.snappy(duration: 0.2), value: isPlaying)
    }

    private func load() async {
        quiet()
        problem = nil
        let isSaved = asked == nil && shelf == Self.saved, name = asked ?? shelf
        // The saved ones can change in between, so they are asked for again; the old answer stands until then.
        if let known = model.shelves[name] { (songs, isLimited) = (known.songs, known.isLimited); if !isSaved { return } } else { songs = nil }
        do {
            let answer = try await person.workspace.songs(isSaved ? nil : name)
            if Task.isCancelled { return }
            (songs, isLimited) = (answer.songs, answer.isLimited)
            model.shelves[name] = (answer.songs, answer.isLimited)
        } catch is CancellationError {} catch {
            if !Task.isCancelled { (songs, problem) = (songs ?? [], error.localizedDescription) }
        }
    }
    private func listen(_ song: StoryTrack) {
        if playing == song.id { return quiet() }
        model.isSilent = true
        model.listener.replaceCurrentItem(with: AVPlayerItem(asset: StoryPlayer.asset(StoryPlayer.address("stories/music/\(song.id)/play"))))
        model.listener.play()
        playing = song.id
    }
    private func quiet() { model.listener.pause(); playing = nil }
    private func save(_ song: StoryTrack) {
        let before = song.isSaved
        mark(song.id, !before)
        Task { do { try await person.workspace.saveSong(song.id, !before) } catch { mark(song.id, before); problem = error.localizedDescription } }
    }
    private func mark(_ id: Int, _ isSaved: Bool) {
        if let place = songs?.firstIndex(where: { $0.id == id }) { songs?[place].save(isSaved) }
        for name in Array(model.shelves.keys) { if let place = model.shelves[name]?.songs.firstIndex(where: { $0.id == id }) { model.shelves[name]?.songs[place].save(isSaved) } }
    }
}

struct SongCover: View {
    var image: String?
    var size: CGFloat
    init(song: StoryTrack, size: CGFloat) {
        image = song.image
        self.size = size
    }
    init(song: StoryExtras.Song, size: CGFloat) {
        image = song.picture.map { StoryPlayer.address($0).absoluteString }
        self.size = size
    }
    var body: some View {
        ZStack {
            Look.inset;
            if let image { AssetPicture(address: image) } else { Image(systemName: "music.note").font(.system(size: size * 0.4)).foregroundStyle(Look.faint) }
        }.frame(width: size, height: size).clipShape(.rect(cornerRadius: size * 0.22))
    }
}

private struct SongEditor: View {
    @Bindable var model: StoryEditorModel
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var wave: [Double] = []
    @State private var problem: String?

    var body: some View {
        ScrollView {
            if let sound = model.draft.sound {
                let lasts = sound.lasts(model.length), most = min(model.length, sound.track.seconds)
                VStack(alignment: .leading, spacing: 20) {
                    HStack(spacing: 14) {
                        SongCover(song: sound.track, size: 64)
                        VStack(alignment: .leading, spacing: 3) {
                            Words(sound.track.title).font(.title).lineLimit(2)
                            Words(sound.track.artist).font(.note).foregroundStyle(Look.quiet).lineLimit(1)
                        }
                        Spacer(minLength: 0)
                        round(model.isSilent ? "Play" : "Pause", model.isSilent ? "play.fill" : "pause.fill") { model.isSilent.toggle() }
                        round("Remove the song", "trash") { model.setSound(nil) }
                    }
                    SongCut(wave: wave, seconds: sound.track.seconds, start: sound.start, lasts: lasts, isSilent: model.isSilent, place: { model.songPlace }) { start in
                        guard var new = model.draft.sound else { return }
                        new.move(to: start, length: model.length)
                        model.setSound(new)
                    }.id(sound.track.id)
                    let lengths = [5.0, 10, 15, 30].filter { $0 <= most } + (model.film != nil && ![5.0, 10, 15, 30].contains(most) ? [most] : [])
                    if lengths.count > 1 {
                        VStack(alignment: .leading, spacing: 8) {
                            Text("How long it plays").font(.note).foregroundStyle(Look.quiet)
                            HStack(spacing: 8) {
                                ForEach(lengths, id: \.self) { one in
                                    let isOn = abs(lasts - one) < 0.05
                                    Button {
                                        var new = sound
                                        new.plays = model.film != nil && one >= most ? nil : one
                                        new.move(to: new.start, length: model.length)
                                        model.setSound(new)
                                    } label: {
                                        Text(one == most && ![5.0, 10, 15, 30].contains(one) ? "All" : "\(Int(one))s").font(.strong).foregroundStyle(isOn ? .black : .white).frame(
                                            maxWidth: .infinity, minHeight: 42
                                        ).background(isOn ? Look.cream : Look.inset, in: .capsule)
                                    }.buttonStyle(.press).accessibilityAddTraits(isOn ? .isSelected : [])
                                }
                            }
                        }
                    }
                    if model.film != nil {
                        level("The song", sound.volume) { value in
                            guard var new = model.draft.sound else { return }
                            new.volume = value
                            model.setSound(new)
                        }
                        level("The video's own sound", model.draft.isMuted ? 0 : sound.original) { value in
                            guard var new = model.draft.sound else { return }
                            model.draft.isMuted = value == 0
                            new.original = value
                            model.setSound(new)
                        }
                    }
                    if let problem { Message(text: problem, isProblem: true) }
                    MainButton(title: "Done", icon: "checkmark") { dismiss() }
                }
                .padding(18)
                // Brought to the own server meanwhile, so posting does not wait for it.
                .task(id: sound.track.id) {
                    do { wave = try await person.workspace.prepareSong(sound.track.id) } catch is CancellationError {} catch { problem = error.localizedDescription }
                }
            }
        }
        .navigationTitle("Song").navigationBarTitleDisplayMode(.inline)
    }
    private func round(_ title: String, _ icon: String, press: @escaping () -> Void) -> some View {
        Button(title, systemImage: icon, action: press).labelStyle(.iconOnly).font(.system(size: 17, weight: .semibold)).foregroundStyle(.white).frame(width: 46, height: 46)
            .background(Look.inset, in: .circle).contentShape(.circle).buttonStyle(.plain)
    }
    private func level(_ title: String, _ value: Int, set: @escaping (Int) -> Void) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                Text(title); Spacer(); Text("\(value)%").monospacedDigit()
            }.font(.note).foregroundStyle(Look.quiet);
            Slider(
                value: Binding {
                    Double(value)
                } set: {
                    set(Int($0.rounded()))
                }, in: 0 ... 100, step: 5
            ) {
                Text(title)
            } minimumValueLabel: {
                Image(systemName: "speaker.slash")
            } maximumValueLabel: {
                Image(systemName: "speaker.wave.2")
            }.tint(Look.cream)
        }
    }
}

/// The window stands still and the song is pulled through it, so every second can be hit. The line below shows where in the
/// whole song that is; a finger on it jumps there.
private struct SongCut: View {
    var wave: [Double]
    var seconds: Double
    var start: Double
    var lasts: Double
    var isSilent: Bool
    var place: () -> Double
    var move: (Double) -> Void
    @State private var held: Double?
    @State private var before: Double?

    var body: some View {
        let from = held ?? start, end = max(0, seconds - lasts)
        VStack(spacing: 12) {
            GeometryReader { space in
                let width = space.size.width, window = width * 0.6, second = window / max(0.5, lasts), left = (width - window) / 2
                ZStack(alignment: .leading) {
                    bars(from, second: second, left: left, window: window)
                    RoundedRectangle(cornerRadius: 16).strokeBorder(Look.cream, lineWidth: 3).frame(width: window).offset(x: left).allowsHitTesting(false)
                    TimelineView(.animation(minimumInterval: 1 / 20, paused: isSilent || held != nil)) { _ in
                        let part = min(1, max(0, (place() - start) / max(0.5, lasts)))
                        Capsule().fill(.white).frame(width: 3, height: space.size.height - 18).offset(x: left + 5 + (window - 13) * part).opacity(isSilent || held != nil ? 0 : 1)
                    }
                    .allowsHitTesting(false)
                }
                .contentShape(.rect)
                .gesture(
                    DragGesture(minimumDistance: 3).onChanged { drag in
                        let base = before ?? start
                        before = base
                        held = min(max(base - drag.translation.width / second, 0), end)
                    }.onEnded { _ in letGo() })
            }
            .frame(height: 84).background(Look.inset, in: .rect(cornerRadius: 16)).clipShape(.rect(cornerRadius: 16))
            GeometryReader { space in
                let width = space.size.width, part = max(14, width * min(1, lasts / max(seconds, 0.5)))
                ZStack(alignment: .leading) {
                    Capsule().fill(.white.opacity(0.18)).frame(height: 5)
                    Capsule().fill(Look.cream).frame(width: part, height: 9).offset(x: end > 0 ? (width - part) * from / end : 0)
                }
                .frame(maxHeight: .infinity).contentShape(.rect)
                .gesture(
                    DragGesture(minimumDistance: 0).onChanged { held = min(max(($0.location.x - part / 2) / max(1, width - part), 0), 1) * end }.onEnded { _ in letGo() })
            }
            .frame(height: 30)
            HStack {
                Text("\(time(from)) – \(time(from + lasts))").foregroundStyle(.white); Spacer(); Text(time(seconds))
            }.font(.small).monospacedDigit().foregroundStyle(Look.quiet)
        }
        .sensoryFeedback(.selection, trigger: Int(from))
        .accessibilityElement().accessibilityLabel("Where the song starts").accessibilityValue(time(from)).accessibilityAdjustableAction {
            move(from + ($0 == .increment ? 5 : -5))
        }
    }
    private func letGo() {
        if let held { move(held) }
        (held, before) = (nil, nil)
    }
    /// Only the bars that can be seen are drawn.
    private func bars(_ from: Double, second: Double, left: CGFloat, window: CGFloat) -> some View {
        let loudest = max(0.01, wave.max() ?? 1), step = 5.0
        return Canvas { context, size in
            let count = max(1, Int(seconds * second / step)), first = left - from * second
            let low = max(0, Int(-first / step)), high = min(count, Int((size.width - first) / step) + 1)
            guard low < high else { return }
            for bar in low ..< high {
                let made: Double = 0.3 + 0.5 * abs(sin(Double(bar) * 1.7) * cos(Double(bar) * 0.31))
                let loud: Double = wave.isEmpty ? made : wave[min(wave.count - 1, bar * wave.count / count)] / loudest
                let height = max(4, min(1, loud) * (size.height - 30)), x = first + Double(bar) * step + 1
                let isIn = x >= left && x <= left + window
                context.fill(
                    Path(roundedRect: CGRect(x: x, y: (size.height - height) / 2, width: 3, height: height), cornerRadius: 1.5), with: .color(isIn ? Look.cream : .white.opacity(0.28)))
            }
        }
    }
    private func time(_ seconds: Double) -> String { Duration.seconds(seconds).formatted(.time(pattern: .minuteSecond)) }
}
