import AVFoundation
import Photos
import SwiftUI
import WorkspaceCore

/// One story while it is being made.
@Observable final class StoryEditorModel {
    struct Placed: Identifiable { let id = UUID(); var sticker: StoryExtras.Sticker }
    enum Tray: String, Identifiable { case stickers, sound; var id: String { rawValue } }
    enum Tool { case words, stickers, sound }

    let person: SignedIn
    let can: StoryFeed.Can
    var draft: StoryDraft
    /// The photo as it was taken, before a look or a cut.
    let picture: UIImage?
    let film: AVPlayer?
    private(set) var ratio: Double
    var stickers: [Placed]
    var look = 0
    var isTyping = false
    var isDrawing = false
    var hasLooks = false
    var tray: Tray?
    var problem: String?
    var note: String?
    private(set) var isBusy = false
    private(set) var isSaving = false
    private(set) var people: [StoryMember] = []
    /// Somebody listens to other songs, or has pressed pause.
    var isSilent = false { didSet { playSound() } }
    private(set) var length: Double
    @ObservationIgnored private let music = AVPlayer()
    /// For listening to songs before one is chosen.
    @ObservationIgnored let listener = AVPlayer()
    /// Songs that were already asked for, so going back to a shelf shows them at once.
    @ObservationIgnored var shelves: [String: (songs: [StoryTrack], isLimited: Bool)] = [:]
    @ObservationIgnored private var loop: Task<Void, Never>?
    @ObservationIgnored private var end: (any NSObjectProtocol)?

    init(_ person: SignedIn, can: StoryFeed.Can, draft: StoryDraft, picture: UIImage?) {
        (self.person, self.can, self.draft, self.picture) = (person, can, draft, picture)
        stickers = draft.stickers.map { Placed(sticker: $0) }
        ratio = picture.map { $0.size.width / max(1, $0.size.height) } ?? 9 / 16
        length = StorySound.most
        if case .video(let file) = draft.file { film = AVPlayer(url: file) } else { film = nil }
    }

    func begin() async {
        if let film, let item = film.currentItem {
            length = can.mostSeconds
            if let seconds = try? await item.asset.load(.duration).seconds { length = min(can.mostSeconds, seconds) }
            if let track = try? await item.asset.loadTracks(withMediaType: .video).first, let (size, turn) = try? await track.load(.naturalSize, .preferredTransform) {
                let upright = CGRect(origin: .zero, size: size).applying(turn)
                if upright.height > 0 { ratio = upright.width / upright.height }
            }
            end = NotificationCenter.default.addObserver(forName: AVPlayerItem.didPlayToEndTimeNotification, object: item, queue: .main) { [weak self] _ in
                MainActor.assumeIsolated { self?.restart() }
            }
        }
        await StoryAudio.begin()
        if Task.isCancelled { return }
        restart()
        if people.isEmpty { people = (try? await person.workspace.storyMembers()) ?? [] }
    }
    func open(_ tool: Tool?) {
        switch tool {
        case .words: isTyping = true
        case .stickers: tray = .stickers
        case .sound: tray = .sound
        case nil: break
        }
    }
    func close() {
        loop?.cancel()
        listener.pause()
        listener.replaceCurrentItem(with: nil)
        film?.pause()
        music.pause()
        music.replaceCurrentItem(with: nil)
        if let end { NotificationCenter.default.removeObserver(end) }
        end = nil
    }

    // MARK: Sound

    func restart() { film?.seek(to: .zero); film?.play(); playSound() }
    func setSound(_ sound: StorySound?) {
        let isOther = sound?.track.id != draft.sound?.track.id || sound?.start != draft.sound?.start || sound?.plays != draft.sound?.plays; draft.sound = sound;
        if isOther { restart() } else { level() }
    }
    private func level() { music.volume = Float(draft.sound?.volume ?? 100) / 100; film?.volume = isSilent || draft.isMuted ? 0 : Float(draft.sound?.original ?? 100) / 100 }
    /// The video's own sound, off or on. Off, it is also taken out of what is posted and saved.
    func mute(_ isMuted: Bool) {
        draft.isMuted = isMuted
        // Beside a song it can have been turned down to nothing, and then "on" would not be heard.
        if !isMuted, draft.sound?.original == 0 { draft.sound?.original = 40 }
        level()
    }
    private func playSound() {
        loop?.cancel()
        level()
        guard let sound = draft.sound, !isSilent else { return music.pause() }
        let address = StoryPlayer.address("stories/music/\(sound.track.id)/play")
        if (music.currentItem?.asset as? AVURLAsset)?.url != address { music.replaceCurrentItem(with: AVPlayerItem(asset: StoryPlayer.asset(address))) }
        let lasts = sound.lasts(length), start = CMTime(seconds: sound.start, preferredTimescale: 600)
        music.seek(to: start, toleranceBefore: .zero, toleranceAfter: .positiveInfinity)
        music.play()
        loop = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .milliseconds(120))
                guard let self, !Task.isCancelled else { return }
                // Beside a photo it plays over and over. Beside a video it ends, and begins again with the video.
                if music.currentTime().seconds - sound.start >= lasts { if film == nil { await music.seek(to: start); music.play() } else { music.pause() } }
            }
        }
    }

    /// Where the song is now, in seconds.
    var songPlace: Double { let now = music.currentTime().seconds; return now.isFinite ? now : 0 }

    // MARK: Things on the story

    /// Own stickers are drawn into the photo or video, so the person must be allowed to post one.
    var canUseOwn: Bool { film != nil ? can.video : can.photo }

    var canAdd: Bool { stickers.count < StoryExtras.mostStickers }
    func add(_ sticker: StoryExtras.Sticker) {
        if canAdd { stickers.append(Placed(sticker: sticker)) }
        tray = nil
    }
    func tap(_ one: Placed) {
        guard let place = stickers.firstIndex(where: { $0.id == one.id }) else { return }
        switch one.sticker.type {
        case "emoji", "badge":
            let moves = StoryExtras.moves
            stickers[place].sticker.move = one.sticker.move.flatMap(moves.firstIndex).map { $0 + 1 < moves.count ? moves[$0 + 1] : nil } ?? moves[0]
        default: break
        }
    }
    func toFront(_ id: UUID) { if let place = stickers.firstIndex(where: { $0.id == id }), place != stickers.count - 1 { stickers.append(stickers.remove(at: place)) } }
    var tags: [StoryExtras.Tag] { people.isEmpty ? draft.tags : StoryTags.find(draft.caption, in: people) }
    var hasWords: Bool { !draft.caption.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
    var isEmpty: Bool { draft.file == nil && !hasWords && stickers.isEmpty && draft.lines.isEmpty }

    // MARK: Ready

    /// Everything as the server wants it. A photo is cut and coloured here; a video is cut by the server. Own stickers are
    /// drawn in here, and then the picture or the film already has the size of a story.
    private func ready() async throws -> StoryDraft {
        var ready = draft
        let all = stickers.map(\.sticker), own = all.filter { $0.type == StoryExtras.own }
        (ready.stickers, ready.tags) = (all.filter { $0.type != StoryExtras.own }, tags)
        if !own.isEmpty {
            var only = StoryDraft()
            (only.stickers, only.words.back) = (own, draft.words.back)
            if case .video(let file) = draft.file {
                guard let over = StoryPrint(draft: only, back: .clear).picture() else { throw Trouble("The stickers could not be drawn.") }
                let made = try await StoryFilm.burn(file, view: draft.view, over: over, isMuted: draft.isMuted && draft.sound == nil)
                ready.file = .video(try await StoryFind.video(made, can: can))
            } else if let picture {
                guard let over = StoryPrint(draft: only, back: .clear).picture() else { throw Trouble("The stickers could not be drawn.") }
                ready.file = .photo(await Self.framed(picture, draft.view, StoryLook.all[look].layers, over))
            } else {
                // A page of words with a picture on it is a photo for the server.
                guard let page = StoryPrint(draft: only, back: .paper).picture(), let data = await StoryImage.jpeg(page) else { throw Trouble("The stickers could not be drawn.") }
                ready.file = .photo(data)
            }
            ready.view = StoryView()
            return ready
        }
        let crop = draft.view.crop(ratio: ratio, screen: 9 / 16)
        if let picture { ready.file = .photo(await Self.finished(picture, crop, StoryLook.all[look].layers)); ready.view = StoryView() } else if film != nil { ready.crop = crop }
        // With a song the server turns the video's own sound down to nothing. Alone, the sound is not even sent.
        if draft.isMuted, draft.sound == nil, case .video(let file) = draft.file { ready.file = .video(try await StoryFilm.silent(file)) }
        return ready
    }
    func share(_ send: (StoryDraft) -> Void) async {
        guard !isBusy, !isEmpty else { return }
        if can.reachesNobody { problem = "No usual audience is set in the Stories rules."; return }
        isBusy = true
        defer { isBusy = false }
        do { send(try await ready()) } catch { problem = error.localizedDescription }
    }
    /// The whole frame as it stands on the screen, with something drawn over it.
    @concurrent private static func framed(_ picture: UIImage, _ view: StoryView, _ layers: [StoryLook.Layer], _ over: UIImage) async -> Data {
        let screen = CGRect(x: 0, y: 0, width: 1080, height: 1920), whole = picture.size
        let across = screen.width / max(1, whole.width), down = screen.height / max(1, whole.height)
        let share = (StoryView.isFilling(whole.width / max(1, whole.height)) ? max(across, down) : min(across, down)) * view.zoom
        let size = CGSize(width: whole.width * share, height: whole.height * share)
        let format = UIGraphicsImageRendererFormat()
        (format.scale, format.opaque, format.preferredRange) = (1, true, .standard)
        return UIGraphicsImageRenderer(size: screen.size, format: format).jpegData(withCompressionQuality: 0.9) { context in
            UIColor(white: 0.067, alpha: 1).setFill()
            context.fill(screen)
            picture.draw(
                in: CGRect(
                    x: screen.width * (0.5 + view.x) - size.width / 2, y: screen.height * (0.5 + view.y) - size.height / 2, width: size.width, height: size.height))
            for layer in layers {
                context.cgContext.setBlendMode(layer.blend.forPrint)
                context.cgContext.setFillColor(red: layer.red, green: layer.green, blue: layer.blue, alpha: layer.alpha)
                context.cgContext.fill(screen)
            }
            context.cgContext.setBlendMode(.normal)
            over.draw(in: screen)
        }
    }
    @concurrent private static func finished(_ picture: UIImage, _ crop: StoryCrop?, _ layers: [StoryLook.Layer]) async -> Data {
        let whole = picture.size,
            part = crop.map { CGRect(x: $0.x * whole.width, y: $0.y * whole.height, width: $0.w * whole.width, height: $0.h * whole.height) } ?? CGRect(origin: .zero, size: whole)
        let share = min(1, 1920 / max(part.width, part.height)), size = CGSize(width: max(1, (part.width * share).rounded()), height: max(1, (part.height * share).rounded()))
        let format = UIGraphicsImageRendererFormat()
        (format.scale, format.opaque, format.preferredRange) = (1, true, .standard)
        return UIGraphicsImageRenderer(size: size, format: format).jpegData(withCompressionQuality: 0.9) { context in
            UIColor(white: 0.07, alpha: 1).setFill()
            context.fill(CGRect(origin: .zero, size: size))
            picture.draw(in: CGRect(x: -part.minX * share, y: -part.minY * share, width: whole.width * share, height: whole.height * share))
            for layer in layers {
                context.cgContext.setBlendMode(layer.blend.forPrint)
                context.cgContext.setFillColor(red: layer.red, green: layer.green, blue: layer.blue, alpha: layer.alpha)
                context.cgContext.fill(CGRect(origin: .zero, size: size))
            }
        }
    }

    func save() async {
        guard !isSaving else { return }
        isSaving = true
        defer { isSaving = false }
        guard await PHPhotoLibrary.requestAuthorization(for: .addOnly) == .authorized else { problem = "Viola may not add to your photos. You can allow it in Settings."; return }
        do {
            if case .video(let file) = draft.file {
                if stickers.isEmpty, !hasWords, draft.lines.isEmpty, draft.view.zoom <= 1 {
                    let quiet = draft.isMuted ? try await StoryFilm.silent(file) : nil
                    defer { if let quiet { try? FileManager.default.removeItem(at: quiet) } }
                    try await PhotoAlbum.add(film: quiet ?? file)
                } else {
                    var all = draft
                    (all.stickers, all.tags) = (stickers.map(\.sticker), tags)
                    guard let over = StoryPrint(draft: all, back: .clear).picture() else { throw Trouble("The video could not be made.") }
                    let made = try await StoryFilm.burn(file, view: draft.view, over: over, isMuted: draft.isMuted)
                    defer { try? FileManager.default.removeItem(at: made) }
                    try await PhotoAlbum.add(film: made)
                }
                note = draft.sound == nil ? "Saved" : "Saved, without the song."
            } else {
                let now = try await ready(), back: UIImage? = if case .photo(let data) = now.file { UIImage(data: data) } else { nil }
                guard let picture = StoryPrint(draft: now, back: back.map(StoryPrint.Back.picture) ?? .paper).picture(), let data = await StoryImage.jpeg(picture) else {
                    throw Trouble("The picture could not be made.")
                }
                try await PhotoAlbum.add(photo: data)
                note = "Saved"
            }
        } catch { problem = error.localizedDescription }
    }
}

extension StoryLook.Blend {
    var onScreen: BlendMode {
        switch self {
        case .softLight: .softLight;
        case .saturation: .saturation;
        case .lighten: .lighten;
        case .colorBurn: .colorBurn;
        case .colorDodge: .colorDodge;
        case .screen: .screen
        }
    }
    nonisolated var forPrint: CGBlendMode {
        switch self {
        case .softLight: .softLight;
        case .saturation: .saturation;
        case .lighten: .lighten;
        case .colorBurn: .colorBurn;
        case .colorDodge: .colorDodge;
        case .screen: .screen
        }
    }
}

/// The finished story as one picture of 1080 by 1920.
private struct StoryPrint: View {
    enum Back { case clear, paper, picture(UIImage) }
    var draft: StoryDraft
    var back: Back
    var body: some View {
        // Own stickers lie below everything else, as they do once they are part of the photo.
        let own = draft.stickers.filter { $0.type == StoryExtras.own }, others = draft.stickers.filter { $0.type != StoryExtras.own }
        ZStack {
            switch back {
            case .clear: Color.clear
            case .paper: StoryPaper(back: draft.words.back)
            case .picture(let back):
                Color(hex: 0x111111)
                Image(uiImage: back).resizable().aspectRatio(contentMode: StoryView.isFilling(back.size.width / max(1, back.size.height)) ? .fill : .fit).frame(
                    width: 360, height: 640
                ).clipped()
            }
            stickers(own)
            StoryDrawing(lines: draft.lines)
            stickers(others)
            if !draft.caption.isEmpty {
                StoryWordsView(text: draft.caption, words: draft.words, tags: draft.tags, width: 360).rotationEffect(.degrees(Double(draft.words.turn))).position(
                    x: 3.6 * Double(draft.words.x), y: 6.4 * Double(draft.words.y))
            }
        }
        .frame(width: 360, height: 640).clipped()
    }
    private func stickers(_ all: [StoryExtras.Sticker]) -> some View {
        ForEach(Array(all.enumerated()), id: \.offset) { _, one in
            StickerView(sticker: one, unit: one.size / 400 * 360, isLive: false).fixedSize().rotationEffect(.degrees(one.turn ?? 0)).position(x: 3.6 * one.x, y: 6.4 * one.y)
        }
    }
    func picture() -> UIImage? {
        let drawn = ImageRenderer(content: self)
        drawn.scale = 3
        return drawn.uiImage
    }
}
struct StoryPaper: View {
    var back: Int
    var body: some View {
        LinearGradient(
            colors: StoryWords.backs[min(max(0, back), StoryWords.backs.count - 1)].split(separator: ",").compactMap { Color(server: String($0)) }, startPoint: .topLeading,
            endPoint: .bottomTrailing)
    }
}

struct StoryEditor: View {
    @Bindable var model: StoryEditorModel
    var leave: () -> Void
    var share: (StoryDraft) -> Void
    @State private var isOverBin: Bool?
    @State private var viewBefore: StoryView?
    @State private var isLeaving = false

    /// The page has the size of the screen, whatever stands on it, and the story a size that is counted out. When it was left
    /// to the layout, the page slid to the right while the keyboard was open.
    var body: some View {
        GeometryReader { room in
            let tools: CGFloat = 86, width = max(120, min(room.size.width, (room.size.height - tools) * 9 / 16))
            page(CGSize(width: width, height: width * 16 / 9)).frame(width: room.size.width, height: room.size.height, alignment: .top)
        }
        .ignoresSafeArea(.keyboard)
        .task { await model.begin() }
        .onDisappear { model.close() }
        .appSheet(item: $model.tray) { tray in
            switch tray {
            case .stickers: StickerTray(model: model)
            case .sound: SoundTray(model: model)
            }
        }
        .confirmationDialog("Leave this story?", isPresented: $isLeaving, titleVisibility: .visible) {
            Button("Leave it", role: .destructive, action: leave)
        } message: {
            Text("What you made is lost.")
        }
        .sensoryFeedback(.selection, trigger: isOverBin)
        .swipesBack(isOn: !model.isTyping && !model.isDrawing, follows: false, back)
    }
    private func back() { if model.stickers.isEmpty, model.draft.lines.isEmpty, !model.hasWords { leave() } else { isLeaving = true } }

    private func page(_ size: CGSize) -> some View {
        VStack(spacing: 0) {
            ZStack {
                back(size).contentShape(.rect).gesture(picture(size)).onTapGesture {
                    if model.hasLooks { withAnimation(.snappy) { model.hasLooks = false } } else { model.isTyping = true }
                }
                // Own stickers become part of the photo or video, so they lie below the rest here too.
                ForEach(model.stickers.filter { $0.sticker.type == StoryExtras.own }) { one in sticker(one, size) }
                if !model.isDrawing { StoryDrawing(lines: model.draft.lines).equatable().allowsHitTesting(false) }
                ForEach(model.stickers.filter { $0.sticker.type != StoryExtras.own }) { one in sticker(one, size) }
                if model.hasWords, !model.isTyping { words(size) }
                if model.isEmpty, !model.isTyping, !model.isDrawing { Text("Tap to type").font(.viola(24, .semibold)).opacity(0.75).allowsHitTesting(false) }
                if let isOverBin { bin(isOverBin).position(x: size.width / 2, y: size.height - 52) }
                if model.isTyping { WordsEditor(model: model, size: size).frame(width: size.width, height: size.height) }
                if model.isDrawing { DrawingPad(model: model).frame(width: size.width, height: size.height) }
            }
            .frame(width: size.width, height: size.height).coordinateSpace(.named("story"))
            .background(Color(hex: 0x18181B)).clipShape(.rect(cornerRadius: 18))
            .overlay(alignment: .top) { if !model.isTyping, !model.isDrawing, isOverBin == nil { top } }
            .overlay(alignment: .bottom) {
                if model.hasLooks, !model.isTyping, !model.isDrawing {
                    looks.padding(.vertical, 12).background(LinearGradient(colors: [.clear, .black.opacity(0.6)], startPoint: .top, endPoint: .bottom)).transition(.opacity)
                }
            }
            .overlay(alignment: .bottom) {
                if let words = model.problem ?? model.note {
                    Text(words).font(.note).multilineTextAlignment(.center).padding(.horizontal, 16).padding(.vertical, 11).background(
                        model.problem == nil ? Color(hex: 0x27272A) : Color(hex: 0x7F1D1D), in: .rect(cornerRadius: 14)
                    ).padding(18).onTapGesture { (model.problem, model.note) = (nil, nil) }.task(id: words) {
                        try? await Task.sleep(for: .seconds(5)); if !Task.isCancelled { (model.problem, model.note) = (nil, nil) }
                    }
                }
            }
            Spacer(minLength: 0)
            if !model.isTyping, !model.isDrawing { bottom.padding(.bottom, 6) }
        }
    }

    private var top: some View {
        HStack {
            Button("Back", systemImage: "xmark", action: back).modifier(CameraKnob())
            Spacer()
            Button {
                Task { await model.share(share) }
            } label: {
                Group { if model.isBusy { ProgressView().tint(.black) } else { Text("Share").font(.strong) } }.foregroundStyle(.black).frame(minWidth: 54).padding(.horizontal, 16)
                    .frame(height: 44).contentShape(.capsule)
            }.buttonStyle(.plain).glassEffect(.regular.tint(Look.cream).interactive(), in: .capsule).disabled(model.isEmpty || model.isBusy).opacity(model.isEmpty ? 0.5 : 1)
        }
        .padding(12)
    }

    private var bottom: some View {
        GlassEffectContainer(spacing: 4) {
            HStack(spacing: 0) {
                tool("Text", "textformat") { model.isTyping = true }
                tool("Stickers", "face.smiling") { model.tray = .stickers }
                tool("Audio", "music.note", isOn: model.draft.sound != nil) { model.tray = .sound }
                if model.film != nil {
                    let isMuted = model.draft.isMuted
                    tool(isMuted ? "No sound" : "Sound", isMuted ? "speaker.slash.fill" : "speaker.wave.2.fill", isOn: isMuted) { model.mute(!isMuted) }
                        .accessibilityLabel("The video's own sound").accessibilityValue(isMuted ? "Off" : "On").sensoryFeedback(.selection, trigger: isMuted)
                }
                if model.film == nil { tool("Effects", nil, isOn: model.hasLooks || model.look > 0) { withAnimation(.snappy) { model.hasLooks.toggle() } } }
                tool("Draw", "scribble.variable") {
                    model.hasLooks = false; model.isDrawing = true
                }
                tool(model.isSaving ? "Saving" : "Save", "square.and.arrow.down") { Task { await model.save() } }.disabled(model.isSaving || model.isEmpty)
            }
        }
        .padding(.top, 10).padding(.horizontal, 8)
    }
    private func tool(_ title: String, _ icon: String?, isOn: Bool = false, press: @escaping () -> Void) -> some View {
        Button(action: press) {
            VStack(spacing: 5) {
                Group { if let icon { Image(systemName: icon).font(.system(size: 19, weight: .medium)) } else { LooksIcon(isOn: isOn) } }
                    .frame(width: 48, height: 48).foregroundStyle(isOn ? .black : .white).contentShape(.circle)
                    .glassEffect(isOn ? .regular.tint(Look.cream).interactive() : .regular.interactive(), in: .circle)
                Text(title).font(.small).foregroundStyle(Look.quiet).lineLimit(1).minimumScaleFactor(0.8)
            }.frame(maxWidth: .infinity)
        }.buttonStyle(.plain)
    }
    private var looks: some View {
        ScrollView(.horizontal) {
            HStack(spacing: 14) {
                if model.picture != nil {
                    ForEach(Array(StoryLook.all.enumerated()), id: \.element.id) { place, one in choice(one.name, one.swatch, isOn: model.look == place) { model.look = place } }
                } else {
                    ForEach(StoryWords.backs.indices, id: \.self) { place in
                        choice(
                            ["Violet", "Ocean", "Forest", "Sunset", "Gold", "Slate", "Berry", "Night"][place], StoryWords.backs[place].split(separator: ",").map(String.init),
                            isOn: model.draft.words.back == place
                        ) { model.draft.words.back = place }
                    }
                }
            }
            .padding(.horizontal, 12)
        }
        .scrollIndicators(.hidden)
    }
    private func choice(_ name: String, _ colours: [String], isOn: Bool, press: @escaping () -> Void) -> some View {
        Button(action: press) {
            VStack(spacing: 5) {
                Circle().fill(LinearGradient(colors: colours.compactMap { Color(server: $0) }, startPoint: .topLeading, endPoint: .bottomTrailing)).frame(width: 46, height: 46)
                    .padding(3).overlay { Circle().stroke(isOn ? .white : .clear, lineWidth: 2) };
                Text(name).font(.small).foregroundStyle(isOn ? .white : Look.quiet)
            }
        }.buttonStyle(.press).accessibilityAddTraits(isOn ? .isSelected : [])
    }

    // MARK: The story

    @ViewBuilder private func back(_ size: CGSize) -> some View {
        let view = model.draft.view
        if let picture = model.picture {
            ZStack {
                Color(hex: 0x111111)
                Image(uiImage: picture).resizable().aspectRatio(contentMode: StoryView.isFilling(model.ratio) ? .fill : .fit).frame(width: size.width, height: size.height)
                    .scaleEffect(view.zoom).offset(x: view.x * size.width, y: view.y * size.height)
                ForEach(Array(StoryLook.all[model.look].layers.enumerated()), id: \.offset) { _, one in
                    Color(red: one.red, green: one.green, blue: one.blue, opacity: one.alpha).blendMode(one.blend.onScreen)
                }
            }
            .compositingGroup().frame(width: size.width, height: size.height).clipped().accessibilityLabel("Your photo")
        } else if let film = model.film {
            FilmView(player: film).scaleEffect(view.zoom).offset(x: view.x * size.width, y: view.y * size.height).frame(width: size.width, height: size.height).background(
                Color(hex: 0x111111)
            ).clipped().accessibilityLabel("Your video")
        } else {
            StoryPaper(back: model.draft.words.back)
        }
    }
    /// Two fingers size the picture, and the spot under them stays under them. One finger moves it once it is larger.
    private func picture(_ size: CGSize) -> some Gesture {
        MagnifyGesture().simultaneously(with: DragGesture(minimumDistance: 6)).onChanged { both in
            guard model.draft.file != nil else { return }
            let from = viewBefore ?? model.draft.view
            viewBefore = from
            var next = from
            if let pinch = both.first, pinch.magnification.isFinite {
                next.zoom = from.zoom * pinch.magnification
                let (x, y) = (pinch.startAnchor.x - 0.5, pinch.startAnchor.y - 0.5)
                (next.x, next.y) = (x - (x - from.x) * next.zoom / from.zoom, y - (y - from.y) * next.zoom / from.zoom)
            }
            if let drag = both.second, from.zoom > 1 || both.first != nil { next.x += drag.translation.width / size.width; next.y += drag.translation.height / size.height }
            model.draft.view = next
        }.onEnded { _ in
            viewBefore = nil
            withAnimation(.snappy(duration: 0.25)) { model.draft.view = model.draft.view.kept(ratio: model.ratio, screen: 9 / 16) }
        }
    }

    private func sticker(_ one: StoryEditorModel.Placed, _ size: CGSize) -> some View {
        Movable(
            spot: Spot(x: one.sticker.x, y: one.sticker.y, size: one.sticker.size, turn: one.sticker.turn ?? 0), sizes: StoryExtras.Sticker.sizes(one.sticker.type), frame: size,
            isOverBin: $isOverBin,
            change: { spot in
                guard let place = model.stickers.firstIndex(where: { $0.id == one.id }) else { return }
                (model.stickers[place].sticker.x, model.stickers[place].sticker.y, model.stickers[place].sticker.size, model.stickers[place].sticker.turn) = (
                    spot.x, spot.y, spot.size, spot.turn
                )
            }, tap: { model.tap(one) }, lift: { model.toFront(one.id) }, remove: { model.stickers.removeAll { $0.id == one.id } }
        ) {
            StickerView(sticker: one.sticker, unit: one.sticker.size / 400 * size.width).fixedSize()
        }
        .accessibilityLabel("\(one.sticker.type) sticker, \(one.sticker.text)")
    }
    private func words(_ size: CGSize) -> some View {
        let words = model.draft.words
        return Movable(
            spot: Spot(x: Double(words.x), y: Double(words.y), size: Double(words.size), turn: Double(words.turn)), sizes: 12 ... 80, frame: size, isOverBin: $isOverBin,
            change: { spot in
                (model.draft.words.x, model.draft.words.y, model.draft.words.size, model.draft.words.turn) = (
                    Int(spot.x.rounded()), Int(spot.y.rounded()), Int(spot.size.rounded()), Int(spot.turn.rounded())
                )
            }, tap: { model.isTyping = true }, lift: {},
            remove: {
                model.draft.caption = ""; let back = words.back; model.draft.words = StoryWords(); model.draft.words.back = back
            }
        ) {
            StoryWordsView(text: model.draft.caption, words: words, tags: model.tags, width: size.width)
        }
    }
    private func bin(_ isOver: Bool) -> some View {
        Image(systemName: "trash").font(.system(size: 22, weight: .semibold)).frame(width: 58, height: 58).background(
            isOver ? Color(hex: 0xED4956) : .black.opacity(0.55), in: .circle
        ).scaleEffect(isOver ? 1.25 : 1).animation(.snappy(duration: 0.18), value: isOver).allowsHitTesting(false)
    }
}

/// Three colours that mix where they meet: what an effect does to a picture.
private struct LooksIcon: View {
    var isOn: Bool
    var body: some View {
        ZStack {
            ForEach(Array([0xFF5A6E, 0x35D08A, 0x4C8DFF].enumerated()), id: \.offset) { place, colour in
                let angle = Double(place) * 2 * .pi / 3 - .pi / 2
                Circle().fill(isOn ? Color.black.opacity(0.35) : Color(hex: UInt32(colour))).blendMode(isOn ? .normal : .screen)
                    .overlay { if isOn { Circle().strokeBorder(.black, lineWidth: 1.4) } }
                    .frame(width: 15, height: 15).offset(x: cos(angle) * 5, y: sin(angle) * 5 + 1)
            }
        }
        .frame(width: 28, height: 28).compositingGroup().accessibilityHidden(true)
    }
}

struct Spot: Equatable { var x: Double, y: Double, size: Double, turn: Double }

/// Something on the story that fingers move, size and turn. Dropped on the bin it is gone.
struct Movable<Content: View>: View {
    var spot: Spot
    var sizes: ClosedRange<Double>
    var frame: CGSize
    @Binding var isOverBin: Bool?
    var change: (Spot) -> Void
    var tap: () -> Void
    var lift: () -> Void
    var remove: () -> Void
    @ViewBuilder var content: Content
    /// Where it was when each kind of movement began.
    @State private var place: CGPoint?
    @State private var size: Double?
    @State private var turn: Double?
    @State private var isInLine = false

    var body: some View {
        content.padding(14).contentShape(.rect).scaleEffect(isOverBin == true && place != nil ? 0.5 : 1).rotationEffect(.degrees(spot.turn)).position(
            x: frame.width * spot.x / 100, y: frame.height * spot.y / 100
        )
        .overlay {
            if place != nil, isInLine { Rectangle().fill(Look.cream.opacity(0.7)).frame(width: 1).frame(maxHeight: .infinity).position(x: frame.width / 2, y: frame.height / 2) }
        }
        .gesture(moving.simultaneously(with: sizing).simultaneously(with: turning))
        .simultaneousGesture(TapGesture().onEnded(tap))
        .animation(.snappy(duration: 0.18), value: isOverBin)
        .sensoryFeedback(.alignment, trigger: isInLine) { _, now in now }
        .accessibilityElement(children: .combine).accessibilityAddTraits(.isButton).accessibilityAction(.default, tap).accessibilityAction(named: "Remove", remove)
        .accessibilityAdjustableAction { way in
            var next = spot; next.size = min(max(spot.size * (way == .increment ? 1.15 : 0.87), sizes.lowerBound), sizes.upperBound); change(next)
        }
    }
    private var moving: some Gesture {
        DragGesture(minimumDistance: 4, coordinateSpace: .named("story")).onChanged { drag in
            let from = place ?? CGPoint(x: spot.x, y: spot.y)
            if place == nil { place = from; lift() }
            var next = spot
            next.x = min(max(from.x + drag.translation.width / frame.width * 100, 0), 99)
            next.y = min(max(from.y + drag.translation.height / frame.height * 100, 0), 99)
            isInLine = abs(next.x - 50) < 1.6
            if isInLine { next.x = 50 }
            change(next)
            isOverBin = drag.location.y > frame.height - 96 && abs(drag.location.x - frame.width / 2) < 62
        }.onEnded { _ in
            let isGone = isOverBin == true
            (place, isOverBin, isInLine) = (nil, nil, false)
            if isGone { remove() }
        }
    }
    private var sizing: some Gesture {
        MagnifyGesture(minimumScaleDelta: 0.01).onChanged { pinch in
            // Two fingers on one spot have no size and no angle, and a number that is none would end the app.
            guard pinch.magnification.isFinite else { return }
            let from = size ?? spot.size
            size = from
            var next = spot
            next.size = min(max(from * pinch.magnification, sizes.lowerBound), sizes.upperBound)
            change(next)
        }.onEnded { _ in size = nil }
    }
    private var turning: some Gesture {
        RotateGesture(minimumAngleDelta: .degrees(3)).onChanged { twist in
            guard twist.rotation.degrees.isFinite else { return }
            let from = turn ?? spot.turn
            turn = from
            var next = spot
            next.turn = (from + twist.rotation.degrees).truncatingRemainder(dividingBy: 360)
            // It rests where it stands straight.
            let straight = (next.turn / 90).rounded() * 90
            if abs(next.turn - straight) < 4 { next.turn = straight }
            change(next)
        }.onEnded { _ in turn = nil }
    }
}

/// Typing on the story itself: the words look as they will look for everybody.
private struct WordsEditor: View {
    @Bindable var model: StoryEditorModel
    var size: CGSize
    private var width: CGFloat { size.width }
    @FocusState private var isWriting: Bool

    var body: some View {
        let words = model.draft.words, letter = CGFloat(words.size) / 400 * width, ink = Color(server: words.color) ?? .white
        ZStack {
            Color.black.opacity(model.draft.file == nil ? 0.15 : 0.45).onTapGesture(perform: done)
            // Below the cursor and not behind it.
            if model.draft.caption.isEmpty {
                Text("Type something…").font(.viola(17, .medium)).foregroundStyle(.white.opacity(0.65)).offset(y: letter + 14).padding(.bottom, 180).allowsHitTesting(false)
                    .accessibilityHidden(true)
            }
            TextField("Type something", text: $model.draft.caption.limited(to: 700), prompt: Text(verbatim: ""), axis: .vertical)
                .font(StoryWordsView.font(words.font, letter)).italic(words.font == 4).lineSpacing(letter * 0.16).multilineTextAlignment([.center, .leading, .trailing][words.align])
                .foregroundStyle(words.fill == 1 ? (ink.brightness > 0.59 ? .black : .white) : ink).tint(words.fill == 1 && model.hasWords ? .black : .white)
                .padding(.horizontal, letter * 0.4).padding(.vertical, letter * 0.22)
                .background { if words.fill > 0, model.hasWords { RoundedRectangle(cornerRadius: letter * 0.32).fill(words.fill == 1 ? ink : .black.opacity(0.65)) } }
                .frame(width: max(80, width - 124)).fixedSize(horizontal: false, vertical: true).focused($isWriting).padding(.bottom, 180)
            HStack {
                SizeSlider(
                    value: Binding {
                        Double(model.draft.words.size)
                    } set: {
                        model.draft.words.size = Int($0)
                    }, range: 12 ... 80
                ).padding(.leading, 10); Spacer()
            }.padding(.bottom, 180)
        }
        .overlay(alignment: .top) {
            HStack(spacing: 10) {
                Button("Alignment", systemImage: ["text.aligncenter", "text.alignleft", "text.alignright"][words.align]) { model.draft.words.align = (words.align + 1) % 3 }
                    .modifier(CameraKnob())
                Button {
                    model.draft.words.fill = (words.fill + 1) % 3
                } label: {
                    Text("A").font(.viola(18, .bold)).foregroundStyle(words.fill == 1 ? .black : .white).frame(width: 27, height: 27).background(
                        words.fill == 1 ? .white : words.fill == 2 ? .black : .clear, in: .rect(cornerRadius: 7)
                    ).overlay { RoundedRectangle(cornerRadius: 7).stroke(.white, lineWidth: 1.5) }.frame(width: 44, height: 44).contentShape(.circle)
                }.buttonStyle(.plain).glassEffect(.regular.interactive(), in: .circle).accessibilityLabel(["No background", "Filled background", "Dark background"][words.fill])
                if model.draft.file == nil {
                    Button {
                        model.draft.words.back = (words.back + 1) % StoryWords.backs.count
                    } label: {
                        StoryPaper(back: words.back).clipShape(.circle).frame(width: 27, height: 27).overlay { Circle().stroke(.white, lineWidth: 2) }.frame(width: 44, height: 44)
                    }.buttonStyle(.plain).accessibilityLabel("Change background")
                }
                Spacer()
                Button("Done", action: done).font(.strong).foregroundStyle(.white).padding(.horizontal, 18).frame(height: 44).contentShape(.capsule)
                    .buttonStyle(.plain).glassEffect(.regular.interactive(), in: .capsule)
            }
            .padding(12)
        }
        .overlay(alignment: .bottom) { choices.padding(.bottom, 14).modifier(OverKeyboard()) }
        .onAppear { isWriting = true }
    }
    private func done() { isWriting = false; if !model.hasWords { model.draft.caption = "" }; model.isTyping = false }

    private var choices: some View {
        let offers = StoryTags.offers(model.draft.caption, model.people)
        return VStack(spacing: 10) {
            if !offers.isEmpty {
                ScrollView(.horizontal) {
                    HStack(spacing: 12) {
                        ForEach(offers.prefix(12)) { one in
                            Button {
                                model.draft.caption = StoryTags.finish(model.draft.caption, with: one)
                            } label: {
                                VStack(spacing: 4) {
                                    Portrait(address: one.avatar, name: one.name, size: 44); Words(one.name).font(.small).lineLimit(1)
                                }.frame(width: 70)
                            }.buttonStyle(.press)
                        }
                    }.padding(.horizontal, 12)
                }.scrollIndicators(.hidden)
            } else {
                ScrollView(.horizontal) {
                    HStack(spacing: 8) {
                        ForEach(StoryWords.fonts.indices, id: \.self) { place in
                            let isOn = model.draft.words.font == place;
                            Button {
                                model.draft.words.font = place
                            } label: {
                                Text(StoryWords.fonts[place]).font(StoryWordsView.font(place, 15)).foregroundStyle(isOn ? .black : .white).padding(.horizontal, 14).frame(
                                    height: 36
                                ).background(isOn ? .white : .black.opacity(0.5), in: .capsule)
                            }.buttonStyle(.press).accessibilityAddTraits(isOn ? .isSelected : [])
                        }
                    }.padding(.horizontal, 12)
                }.scrollIndicators(.hidden)
                InkRow(chosen: model.draft.words.color) { model.draft.words.color = $0 }
            }
        }
    }
}
/// The page itself does not move for the keyboard, so what belongs above the keyboard moves alone.
private struct OverKeyboard: ViewModifier {
    @State private var height: CGFloat = 0
    func body(content: Content) -> some View {
        content.offset(y: -max(0, height)).animation(.smooth(duration: 0.25), value: height)
            .background {
                GeometryReader { space in
                    Color.clear.onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillChangeFrameNotification)) { news in
                        guard let keyboard = news.userInfo?[UIResponder.keyboardFrameEndUserInfoKey] as? CGRect else { return }
                        height = space.frame(in: .global).maxY + 14 - keyboard.minY
                    }
                }
            }
    }
}

struct InkRow: View {
    var chosen: String
    var choose: (String) -> Void
    var body: some View {
        ScrollView(.horizontal) {
            HStack(spacing: 10) {
                ForEach(StoryWords.inks, id: \.self) { ink in
                    Button {
                        choose(ink)
                    } label: {
                        Circle().fill(Color(server: ink) ?? .white).frame(width: 26, height: 26).overlay { Circle().stroke(.white, lineWidth: chosen == ink ? 3 : 1.2) }
                            .scaleEffect(chosen == ink ? 1.2 : 1).frame(width: 34, height: 40)
                    }.buttonStyle(.plain).accessibilityLabel("Colour \(ink)").accessibilityAddTraits(chosen == ink ? .isSelected : [])
                }
            }.padding(.horizontal, 12)
        }.scrollIndicators(.hidden)
    }
}

/// A slider that stands: thin below, wide above.
struct SizeSlider: View {
    @Binding var value: Double
    var range: ClosedRange<Double>
    private let height: CGFloat = 210
    var body: some View {
        let share = (value - range.lowerBound) / (range.upperBound - range.lowerBound)
        ZStack(alignment: .bottom) {
            UnevenRoundedRectangle(topLeadingRadius: 8, bottomLeadingRadius: 2, bottomTrailingRadius: 2, topTrailingRadius: 8).fill(.white.opacity(0.35)).frame(
                width: 8, height: height)
            Circle().fill(.white).frame(width: 26, height: 26).offset(y: -(height - 26) * share)
        }
        .frame(width: 44, height: height).contentShape(.rect)
        .gesture(
            DragGesture(minimumDistance: 0).onChanged {
                value = range.lowerBound + min(max(1 - ($0.location.y - 13) / (height - 26), 0), 1) * (range.upperBound - range.lowerBound)
            }
        )
        .accessibilityElement().accessibilityLabel("Size").accessibilityValue("\(Int(share * 100)) percent").accessibilityAdjustableAction {
            value = min(max(value + ($0 == .increment ? 5 : -5), range.lowerBound), range.upperBound)
        }
    }
}

/// Drawing with a finger. The lines are kept as points, so they stay sharp on every screen.
private struct DrawingPad: View {
    @Bindable var model: StoryEditorModel
    @State private var ink = StoryWords.inks[0]
    @State private var width = 14.0
    @State private var points: [Double] = []

    var body: some View {
        let isFull = StoryExtras.isFull(model.draft.lines)
        GeometryReader { space in
            ZStack {
                // The finished lines are not drawn again for each point.
                StoryDrawing(lines: model.draft.lines).equatable()
                if !points.isEmpty { StoryDrawing(lines: [.init(color: ink, width: width, points: points)]) }
            }
            .frame(width: space.size.width, height: space.size.height)
                .contentShape(.rect)
                .gesture(
                    DragGesture(minimumDistance: 0).onChanged { drag in
                        guard !isFull, points.count < 4000 else { return }
                        let x = min(max(drag.location.x / space.size.width * 1000, -100), 1100), y = min(max(drag.location.y / space.size.height * 1778, -100), 1900)
                        if points.count < 2 || hypot(x - points[points.count - 2], y - points[points.count - 1]) >= 3 { points += [x, y] }
                    }.onEnded { _ in
                        if !points.isEmpty { model.draft.lines.append(.init(color: ink, width: width, drawn: points)) }; points = []
                    })
        }
        .overlay(alignment: .leading) { SizeSlider(value: $width, range: 4 ... 60).padding(.leading, 10) }
        .overlay(alignment: .top) {
            HStack {
                Button("Undo", systemImage: "arrow.uturn.backward") { if !model.draft.lines.isEmpty { model.draft.lines.removeLast() } }.modifier(CameraKnob()).disabled(model.draft.lines.isEmpty).opacity(
                    model.draft.lines.isEmpty ? 0.4 : 1);
                Spacer();
                Button("Done") { model.isDrawing = false }.font(.strong).foregroundStyle(.white).padding(.horizontal, 18).frame(height: 44).contentShape(.capsule)
                    .buttonStyle(.plain).glassEffect(.regular.interactive(), in: .capsule)
            }.padding(12)
        }
        .overlay(alignment: .bottom) {
            VStack(spacing: 8) {
                if isFull { Text("The drawing is full. Undo a line to draw more.").font(.note).padding(10).background(.black.opacity(0.6), in: .capsule) };
                InkRow(chosen: ink) { ink = $0 }
            }.padding(.bottom, 14)
        }
    }
}
