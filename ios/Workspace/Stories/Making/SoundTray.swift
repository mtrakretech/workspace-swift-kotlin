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
        .presentationDetents(model.draft.sound == nil ? [.large] : [.medium, .large]).onDisappear { model.isSilent = false }
    }
}

private struct SongList: View {
    static let shelves = ["Chill", "Lofi", "Cozy", "Acoustic", "Pop", "Oriental", "Happy", "Dance", "Ambient", "Midnight", "Cinematic", "Hip hop"]
    var model: StoryEditorModel
    @Environment(SignedIn.self) private var person
    @AppStorage("viola-song-shelf") private var shelf = "Chill"
    @State private var words = ""
    @State private var asked: String?
    @State private var songs: [StoryTrack]?
    @State private var isLimited = false
    @State private var problem: String?
    @State private var playing: Int?
    @State private var player = AVPlayer()

    var body: some View {
        List {
            ScrollView(.horizontal) {
                HStack(spacing: 8) {
                    pill("Saved", "bookmark.fill")
                    ForEach(Self.shelves, id: \.self) { pill($0) }
                }
            }
            .scrollIndicators(.hidden).listRowSeparator(.hidden).listRowBackground(Color.clear).listRowInsets(EdgeInsets(top: 4, leading: 16, bottom: 8, trailing: 0))
            if let problem { Text(problem).foregroundStyle(Look.late).listRowBackground(Color.clear) }
            if isLimited, shelf != "Saved" || asked != nil {
                Text("The song service rests for now. These songs come from your own library.").font(.note).foregroundStyle(Look.quiet).listRowBackground(Color.clear)
            }
            if let songs {
                if songs.isEmpty, problem == nil {
                    Text(asked == nil && shelf == "Saved" ? "Tap the bookmark on a song to keep it here." : "No songs found. Try another word.").foregroundStyle(Look.quiet)
                        .listRowBackground(Color.clear)
                }
                ForEach(songs) { song in row(song).listRowBackground(Color.clear).listRowSeparatorTint(Look.line) }
            } else {
                ProgressView().frame(maxWidth: .infinity, minHeight: 160).listRowBackground(Color.clear).listRowSeparator(.hidden)
            }
        }
        .listStyle(.plain).font(.text).navigationTitle("Audio").navigationBarTitleDisplayMode(.inline)
        .searchable(text: $words, placement: .navigationBarDrawer(displayMode: .always), prompt: "Search songs or artists")
        .onSubmit(of: .search) {
            let new = words.trimmingCharacters(in: .whitespaces); if new.count > 1 { asked = new }
        }
        .onChange(of: words) { if words.isEmpty { asked = nil } }
        .task(id: "\(shelf) \(asked ?? "")") { await load() }
        .onDisappear {
            player.pause(); player.replaceCurrentItem(with: nil)
        }
        .onReceive(NotificationCenter.default.publisher(for: AVPlayerItem.didPlayToEndTimeNotification).receive(on: DispatchQueue.main)) { if ($0.object as? AVPlayerItem) === player.currentItem { quiet() } }
    }
    private func pill(_ name: String, _ icon: String? = nil) -> some View {
        let isOn = shelf == name && asked == nil
        return Button {
            (words, asked, shelf) = ("", nil, name)
        } label: {
            HStack(spacing: 5) {
                if let icon { Image(systemName: icon).font(.system(size: 12)) }; Text(name)
            }.font(.note).foregroundStyle(isOn ? .black : .white).padding(.horizontal, 14).frame(height: 36).background(isOn ? Look.cream : Look.inset, in: .capsule)
        }.buttonStyle(.plain)
    }
    private func row(_ song: StoryTrack) -> some View {
        let isPlaying = playing == song.id
        return HStack(spacing: 12) {
            Button {
                listen(song)
            } label: {
                HStack(spacing: 12) {
                    SongCover(song: song, size: 52).overlay { Image(systemName: isPlaying ? "pause.fill" : "play.fill").font(.system(size: 17)).shadow(radius: 4) }
                    VStack(alignment: .leading, spacing: 3) {
                        Words(song.title).font(.strong).foregroundStyle(isPlaying ? Look.cream : .white).lineLimit(1);
                        Text("\(song.artist), \(Duration.seconds(song.seconds).formatted(.time(pattern: .minuteSecond)))").font(.small).foregroundStyle(Look.quiet).lineLimit(1)
                    }
                    Spacer(minLength: 0)
                }
                .contentShape(.rect)
            }
            .accessibilityLabel("\(isPlaying ? "Pause" : "Listen to") \(song.title)")
            Button(song.isSaved ? "Remove from saved" : "Save", systemImage: song.isSaved ? "bookmark.fill" : "bookmark") { save(song) }.labelStyle(.iconOnly).foregroundStyle(
                song.isSaved ? Look.cream : Look.quiet
            ).frame(width: 34, height: 44)
            Button("Use") {
                quiet(); model.setSound(StorySound(song, isVideo: model.film != nil, length: model.length)); model.isSilent = false
            }.font(.strong).foregroundStyle(.black).padding(.horizontal, 14).frame(height: 34).background(Look.cream, in: .capsule).accessibilityLabel("Use \(song.title)")
        }
        .buttonStyle(.plain).padding(.vertical, 4)
    }
    private func load() async {
        quiet()
        (songs, problem) = (nil, nil)
        do { (songs, isLimited) = try await person.workspace.songs(asked ?? (shelf == "Saved" ? nil : shelf)) } catch is CancellationError {} catch {
            if !Task.isCancelled { (songs, problem) = ([], error.localizedDescription) }
        }
    }
    private func listen(_ song: StoryTrack) {
        if playing == song.id { return quiet() }
        model.isSilent = true
        player.replaceCurrentItem(with: AVPlayerItem(asset: StoryPlayer.asset(StoryPlayer.address("stories/music/\(song.id)/play"))))
        player.play()
        playing = song.id
    }
    private func quiet() { player.pause(); playing = nil }
    private func save(_ song: StoryTrack) {
        func mark(_ isSaved: Bool) { if let place = songs?.firstIndex(where: { $0.id == song.id }) { songs?[place].save(isSaved) } }
        mark(!song.isSaved)
        Task { do { try await person.workspace.saveSong(song.id, !song.isSaved) } catch { mark(song.isSaved); problem = error.localizedDescription } }
    }
}

struct SongCover: View {
    var song: StoryTrack
    var size: CGFloat
    var body: some View {
        ZStack {
            Look.inset;
            if let image = song.image { AssetPicture(address: image) } else { Image(systemName: "music.note").font(.system(size: size * 0.4)).foregroundStyle(Look.faint) }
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
                VStack(alignment: .leading, spacing: 18) {
                    HStack(spacing: 12) {
                        SongCover(song: sound.track, size: 52)
                        VStack(alignment: .leading, spacing: 3) {
                            Words(sound.track.title).font(.strong).lineLimit(1); Text(sound.track.artist).font(.small).foregroundStyle(Look.quiet).lineLimit(1)
                        }
                        Spacer(minLength: 0)
                        Button(model.isSilent ? "Play" : "Pause", systemImage: model.isSilent ? "play.fill" : "pause.fill") { model.isSilent.toggle() }.modifier(CameraKnob())
                        Button("Remove the song", systemImage: "trash") { model.setSound(nil) }.modifier(CameraKnob())
                    }
                    SongCut(wave: wave, seconds: sound.track.seconds, start: sound.start, lasts: lasts) { start in
                        var new = sound; new.move(to: start, length: model.length); model.setSound(new)
                    }.id(sound.track.id)
                    let lengths = [5.0, 10, 15, 30].filter { $0 <= most } + (model.film != nil && ![5.0, 10, 15, 30].contains(most) ? [most] : [])
                    if lengths.count > 1 {
                        Text("How long it plays").font(.note).foregroundStyle(Look.quiet)
                        HStack(spacing: 8) {
                            ForEach(lengths, id: \.self) { one in
                                let isOn = abs(lasts - one) < 0.05;
                                Button {
                                    var new = sound; new.plays = model.film != nil && one >= most ? nil : one; new.move(to: new.start, length: model.length); model.setSound(new)
                                } label: {
                                    Text(one == most && ![5.0, 10, 15, 30].contains(one) ? "All" : "\(Int(one))s").font(.strong).foregroundStyle(isOn ? .black : .white).frame(
                                        maxWidth: .infinity, minHeight: 40
                                    ).background(isOn ? Look.cream : Look.inset, in: .capsule)
                                }.buttonStyle(.press)
                            }
                        }
                    }
                    if model.film != nil {
                        level("The song", sound.volume) {
                            var new = sound; new.volume = $0; model.setSound(new)
                        };
                        level("The video's own sound", sound.original) {
                            var new = sound; new.original = $0; model.setSound(new)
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

/// The whole song as a row of bars. The bright window is the part that plays; a finger moves it.
private struct SongCut: View {
    var wave: [Double]
    var seconds: Double
    var start: Double
    var lasts: Double
    var move: (Double) -> Void
    @State private var held: Double?

    var body: some View {
        let from = held ?? start
        VStack(spacing: 8) {
            GeometryReader { space in
                let width = space.size.width, window = max(18, width * lasts / max(seconds, lasts)), place = (width - window) * from / max(0.1, seconds - lasts)
                ZStack(alignment: .leading) {
                    bars.foregroundStyle(.white.opacity(0.3))
                    bars.foregroundStyle(Look.cream).mask(alignment: .leading) { Rectangle().frame(width: window).offset(x: place) }
                    RoundedRectangle(cornerRadius: 12).stroke(Look.cream, lineWidth: 2.5).frame(width: window).offset(x: place)
                }
                .contentShape(.rect)
                .gesture(
                    DragGesture(minimumDistance: 0).onChanged {
                        held = min(max((($0.location.x - window / 2) / max(1, width - window)) * (seconds - lasts), 0), max(0, seconds - lasts))
                    }.onEnded { _ in
                        if let held { move(held) }; held = nil
                    })
            }
            .frame(height: 64)
            HStack {
                Text(time(from)); Spacer(); Text(time(from + lasts))
            }.font(.small).monospacedDigit().foregroundStyle(Look.quiet)
        }
        .sensoryFeedback(.selection, trigger: Int(from))
        .accessibilityElement().accessibilityLabel("Where the song starts").accessibilityValue(time(from)).accessibilityAdjustableAction {
            move(from + ($0 == .increment ? 5 : -5))
        }
    }
    private var bars: some View {
        Canvas { context, size in
            let count = max(1, Int(size.width / 5))
            for bar in 0 ..< count {
                let loud =
                    wave.isEmpty
                    ? 0.3 + 0.5 * abs(sin(Double(bar) * 1.7) * cos(Double(bar) * 0.31)) : wave[min(wave.count - 1, bar * wave.count / count)] / max(0.01, wave.max() ?? 1)
                let height = max(3, min(1, loud) * (size.height - 14))
                context.fill(Path(roundedRect: CGRect(x: CGFloat(bar) * 5 + 1, y: (size.height - height) / 2, width: 3, height: height), cornerRadius: 1.5), with: .foreground)
            }
        }
    }
    private func time(_ seconds: Double) -> String { Duration.seconds(seconds).formatted(.time(pattern: .minuteSecond)) }
}
