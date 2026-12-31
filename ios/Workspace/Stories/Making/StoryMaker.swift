import AVFoundation
import CoreTransferable
import Photos
import PhotosUI
import SwiftUI
import WorkspaceCore

/// Sends stories while the person goes on. The circle on Home shows how far it is.
@Observable final class StoryPoster {
    struct Start: Identifiable { let id = UUID(); var feed: StoryFeed; var draft: StoryDraft?; var rest: [StoryDraft] = []; var problem: String?; var tool: StoryEditorModel.Tool? }
    private unowned let person: SignedIn
    private(set) var progress: Double?
    /// The page on which a story is made is open.
    var start: Start?
    init(_ person: SignedIn) { self.person = person }

    func open(_ feed: StoryFeed) { if progress == nil, start == nil { start = Start(feed: feed) } }

    func post(_ drafts: [StoryDraft], feed: StoryFeed) {
        guard progress == nil, !drafts.isEmpty else { return }
        progress = 0.02
        let still = RestTime("Posting a story")
        Task { [person] in
            var place = 0
            do {
                for draft in drafts {
                    try await send(draft, feed) { self.progress = max(0.02, (Double(place) + $0) / Double(drafts.count)) }
                    if case .video(let file) = draft.file { try? FileManager.default.removeItem(at: file) }
                    place += 1
                }
                person.tell(drafts.count == 1 ? "Your story is on its way." : "Your \(drafts.count) stories are on their way.")
            } catch WorkspaceError.signedOut { person.app.expired() } catch {
                // The one that failed opens again; the ones after it follow when it is posted.
                start = Start(feed: feed, draft: drafts[place], rest: Array(drafts[(place + 1)...]), problem: error.localizedDescription)
            }
            progress = nil
            still.end()
            await person.home.refresh()
        }
    }

    private func send(_ draft: StoryDraft, _ feed: StoryFeed, moved: (Double) -> Void) async throws {
        var upload: String?
        if let file = draft.file {
            let name = UUID().uuidString.lowercased()
            let source: any StorySource =
                switch file {
                case .photo(let data): data;
                case .video(let place): try FileHandle(forReadingFrom: place)
                }
            let size = try source.length(), kind = draft.kind.rawValue
            var offset = 0
            while offset < size {
                let part = try source.part(at: offset, Workspace.storyPart)
                guard !part.isEmpty else { throw WorkspaceError.unreadable }
                // A part can be sent again safely, so one lost connection does not lose the whole upload.
                for attempt in 0 ... 3 {
                    do { try await person.workspace.sendStoryPart(name, kind: kind, offset: offset, size: size, part); break } catch {
                        switch error {
                        case WorkspaceError.offline, WorkspaceError.server: if attempt == 3 { throw error };
                        default: throw error
                        }
                        try await Task.sleep(for: .seconds(1.5 * Double(attempt + 1)))
                    }
                }
                offset += part.count
                moved(min(0.95, Double(offset) / Double(size)))
            }
            upload = name
        }
        try await person.workspace.postStory(draft, upload: upload, can: feed.can)
    }
}
private protocol StorySource { func length() throws -> Int; func part(at offset: Int, _ most: Int) throws -> Data }
extension Data: StorySource {
    fileprivate func length() -> Int { count }
    fileprivate func part(at offset: Int, _ most: Int) -> Data { subdata(in: startIndex + offset ..< Swift.min(endIndex, startIndex + offset + most)) }
}
extension FileHandle: StorySource {
    fileprivate func length() throws -> Int { Int(try seekToEnd()) }
    fileprivate func part(at offset: Int, _ most: Int) throws -> Data { try seek(toOffset: UInt64(offset)); return try read(upToCount: most) ?? Data() }
}

/// What was taken or chosen, before it is a story.
enum StoryFind {
    case photo(UIImage), video(URL)

    static func video(_ file: URL, can: StoryFeed.Can) async throws -> URL {
        let film = AVURLAsset(url: file), seconds = try await film.load(.duration).seconds
        guard seconds.isFinite else { throw Trouble("This video cannot be opened here.") }
        if seconds > can.mostSeconds + 0.9 { throw Trouble("This video is \(Int(seconds.rounded())) seconds. The limit is \(Int(can.mostSeconds)).") }
        let size = try file.resourceValues(forKeys: [.fileSizeKey]).fileSize ?? 0, most = can.mostMegabytes << 20
        guard size > most else { return file }
        // Too heavy as it is, so the phone makes it lighter first.
        let light = URL.temporaryDirectory.appending(path: "story-\(UUID().uuidString).mp4")
        guard let work = AVAssetExportSession(asset: film, presetName: AVAssetExportPreset1920x1080) else { throw Trouble("This video is larger than \(can.mostMegabytes) MB.") }
        try await work.export(to: light, as: .mp4)
        guard try light.resourceValues(forKeys: [.fileSizeKey]).fileSize ?? 0 <= most else { throw Trouble("This video is larger than \(can.mostMegabytes) MB.") }
        return light
    }
}
struct Trouble: LocalizedError { var errorDescription: String?; init(_ words: String) { errorDescription = words } }

/// A video from the photo library, copied so that it stays while it is being posted.
struct ChosenFilm: Transferable {
    var place: URL
    static var transferRepresentation: some TransferRepresentation {
        FileRepresentation(importedContentType: .movie) { found in
            let place = URL.temporaryDirectory.appending(path: "story-\(UUID().uuidString).\(found.file.pathExtension)")
            try FileManager.default.copyItem(at: found.file, to: place)
            return ChosenFilm(place: place)
        }
    }
}

/// The whole page: first the camera or your photos, then the editor.
struct StoryMaker: View {
    var start: StoryPoster.Start
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var editor: StoryEditorModel?
    /// The camera starts when it is on the page, so it waits until it is clear that a camera is wanted.
    @State private var hasBegun = false

    var body: some View {
        let can = start.feed.can
        ZStack {
            Color(hex: 0x0B0F12).ignoresSafeArea()
            if let editor {
                StoryEditor(
                    model: editor, leave: { if can.photo || can.video { withAnimation(.smooth(duration: 0.25)) { self.editor = nil } } else { dismiss() } },
                    share: { draft in share([draft] + start.rest) }
                )
                .transition(.opacity)
            } else if hasBegun {
                StoryCameraView(can: can, take: open, share: share).swipesBack(follows: false) { dismiss() }.transition(.opacity)
            }
        }
        .foregroundStyle(.white).statusBarHidden()
        .onAppear {
            guard !hasBegun else { return }
            defer { hasBegun = true }
            if let draft = start.draft {
                if case .photo(let data) = draft.file { edit(draft, UIImage(data: data)) } else { edit(draft, nil) }
                editor?.problem = start.problem
                editor?.open(start.tool)
            } else if !can.photo, !can.video {
                edit(StoryDraft(), nil, isTyping: true)
            }
        }
    }
    private func open(_ find: StoryFind) {
        switch find {
        case .photo(let picture): edit(StoryDraft(.photo(Data())), picture)
        case .video(let file): edit(StoryDraft(.video(file)), nil)
        }
    }
    private func edit(_ draft: StoryDraft, _ picture: UIImage?, isTyping: Bool = false) {
        withAnimation(.smooth(duration: 0.25)) { editor = StoryEditorModel(person, can: start.feed.can, draft: draft, picture: picture) }
        if isTyping { editor?.isTyping = true }
    }
    private func share(_ drafts: [StoryDraft]) { dismiss(); person.poster.post(drafts, feed: start.feed) }
}

/// The camera, with your photos beside it.
struct StoryCameraView: View {
    var can: StoryFeed.Can
    var take: (StoryFind) -> Void
    var share: ([StoryDraft]) -> Void
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var phase
    @Environment(\.openURL) private var openURL
    @State private var camera = StoryCamera()
    @State private var chosen: [PhotosPickerItem] = []
    @State private var isBusy = false
    @State private var problem: String?
    @State private var several: [StoryFind] = []
    @State private var hold: Task<Void, Never>?
    @State private var press = Press.none
    @State private var isShooting = false
    @GestureState private var isDown = false
    @State private var isTouching = false
    @State private var zoomBefore: CGFloat = 1
    /// What the finger on the button is doing. For a moment it can still become a photo or a film.
    private enum Press { case none, waiting, filming }

    var body: some View {
        ZStack {
            // The picture takes the whole screen, and every button floats over it.
            ZStack {
                Color(hex: 0x18181B)
                if camera.isReady { CameraScreen(camera: camera) }
                if camera.isScreenLit { RoundedRectangle(cornerRadius: 50).strokeBorder(.white, lineWidth: 58).blur(radius: 14).allowsHitTesting(false) }
                Color.black.opacity(isShooting ? 0.4 : 0).animation(.easeOut(duration: 0.12), value: isShooting).allowsHitTesting(false)
                if let words = problem ?? camera.problem {
                    VStack(spacing: 14) {
                        Text(words).font(.text).multilineTextAlignment(.center)
                        if problem == nil {
                            Button("Open Settings") { if let place = URL(string: UIApplication.openSettingsURLString) { openURL(place) } }.font(.strong).foregroundStyle(Look.cream)
                        }
                    }
                    .padding(22).background(Color(hex: 0x27272A), in: .rect(cornerRadius: 18)).padding(34)
                }
            }
            .ignoresSafeArea()
            .gesture(MagnifyGesture().onChanged { camera.zoom(to: zoomBefore * $0.magnification) }.onEnded { _ in zoomBefore = camera.zoom })
            .onTapGesture(count: 2) { Task { await flip() } }
            VStack(spacing: 0) {
                top
                Spacer(minLength: 0).allowsHitTesting(false)
                readings
                bottom.frame(height: 124)
            }
        }
        .task { if can.photo || can.video { await camera.open(withSound: can.video) } }
        .onDisappear {
            hold?.cancel(); camera.drop(); camera.close()
        }
        .onChange(of: phase) {
            if phase == .active {
                Task { await camera.open(withSound: can.video) }
            } else {
                hold?.cancel()
                press = .none
                if camera.isFilming { Task { await finish(); camera.close() } } else { camera.drop(); camera.close() }
            }
        }
        .onChange(of: chosen) { if !chosen.isEmpty { let items = chosen; chosen = []; Task { await read(items) } } }
        .confirmationDialog(
            "\(several.count) chosen",
            isPresented: Binding {
                !several.isEmpty
            } set: {
                if !$0 { several = [] }
            }, titleVisibility: .visible
        ) {
            let photos = several.compactMap { if case .photo(let picture) = $0 { picture } else { nil } }
            if photos.count == several.count, photos.count < 7 { Button("One collage") { take(.photo(collage(photos))) } }
            Button("Share \(several.count) stories") {
                let all = several
                Task {
                    isBusy = true
                    var drafts: [StoryDraft] = []
                    for one in all {
                        switch one {
                        case .photo(let picture): if let data = await StoryImage.jpeg(picture) { drafts.append(StoryDraft(.photo(data))) }
                        case .video(let file): drafts.append(StoryDraft(.video(file)))
                        }
                    }
                    isBusy = false
                    share(drafts)
                }
            }
        }
        .sensoryFeedback(.impact(weight: .medium), trigger: camera.isFilming)
    }

    /// How near the camera looks, and how long the film is by now.
    @ViewBuilder private var readings: some View {
        let isNear = abs(camera.zoom - 1) > 0.05
        if isNear || camera.isFilming {
            HStack {
                if camera.isFilming { FilmTime(camera: camera) }
                if isNear { Text("\(Double(camera.zoom).formatted(.number.precision(.fractionLength(1))))×") }
            }
            .font(.strong).monospacedDigit().padding(.horizontal, 14).padding(.vertical, 7).glassEffect(.regular, in: .capsule).padding(14)
        }
    }

    private var top: some View {
        HStack {
            Button("Close", systemImage: "xmark") { dismiss() }.modifier(CameraKnob())
            Spacer()
            if camera.isReady {
                Button(camera.light.title, systemImage: camera.light.icon) {
                    let all = StoryCamera.Light.allCases; camera.light = all[((all.firstIndex(of: camera.light) ?? 0) + 1) % all.count]
                }.modifier(CameraKnob())
            }
        }
        .padding(12).opacity(camera.isFilming ? 0 : 1)
    }

    /// The button stands in the middle: what is beside it takes the same room on both sides.
    private var bottom: some View {
        HStack(spacing: 0) {
            PhotosPicker(
                selection: $chosen, maxSelectionCount: 10, selectionBehavior: .ordered,
                matching: can.photo && can.video ? .any(of: [.images, .videos]) : can.photo ? .images : .videos
            ) {
                Image(systemName: "photo.on.rectangle.angled").font(.system(size: 20, weight: .medium)).frame(width: 54, height: 54).contentShape(.circle)
            }
            .buttonStyle(.plain).glassEffect(.regular.interactive(), in: .circle).disabled(isBusy || camera.isFilming).opacity(camera.isFilming ? 0 : 1)
            .accessibilityLabel("Choose from your photos").frame(maxWidth: .infinity, alignment: .leading)
            shutter
            Button {
                Task { await flip() }
            } label: {
                Image(systemName: "arrow.triangle.2.circlepath").font(.system(size: 21, weight: .medium)).frame(width: 54, height: 54).contentShape(.circle)
            }
            .buttonStyle(.plain).glassEffect(.regular.interactive(), in: .circle).disabled(!camera.isReady).accessibilityLabel("Switch camera")
            .frame(maxWidth: .infinity, alignment: .trailing)
        }
        .padding(.horizontal, 28).overlay { if isBusy { ProgressView("Opening").font(.note).padding(18).background(Color(hex: 0x27272A), in: .rect(cornerRadius: 16)) } }
        .animation(.smooth(duration: 0.2), value: camera.isFilming)
    }

    private var shutter: some View {
        ZStack {
            Circle().stroke(.white, lineWidth: 4).frame(width: 78, height: 78)
            if camera.isFilming { FilmRing(camera: camera, most: can.mostSeconds) }
            RoundedRectangle(cornerRadius: camera.isFilming ? 9 : 33).fill(camera.isFilming || !can.photo ? Color(hex: 0xED4956) : .white).frame(
                width: camera.isFilming ? 34 : 66, height: camera.isFilming ? 34 : 66
            ).scaleEffect(isDown && !camera.isFilming ? 0.86 : 1)
        }
        .animation(.snappy(duration: 0.2), value: camera.isFilming).animation(.snappy(duration: 0.12), value: isDown)
        .frame(width: 96, height: 96).contentShape(.circle)
        .gesture(
            DragGesture(minimumDistance: 0).updating($isDown) { _, now, _ in
                now = true
            }.onChanged { drag in
                began()
                if press == .filming, camera.isFilming { camera.zoom(to: zoomBefore * pow(2, max(0, -drag.translation.height - 20) / 110)) }
            }.onEnded { _ in ended() }
        )
        // This also tells when the system takes the finger away, so a film never runs on alone. The value comes as `now`:
        // `isDown` itself already reads as false in here on iOS 27, and then no press ever began.
        .onChange(of: isDown) { _, now in if !now { ended() } }
        .allowsHitTesting(camera.isReady && !isBusy).opacity(camera.isReady ? 1 : 0.4)
        .accessibilityElement().accessibilityAddTraits(.isButton).accessibilityLabel(camera.isFilming ? "Stop filming" : can.photo ? "Take a photo" : "Start filming")
        .accessibilityAction { if camera.isFilming { Task { await finish() } } else if can.photo { Task { await shoot() } } else { film() } }
        .accessibilityAction(named: "Film") { if can.video { film() } }
    }

    /// A finger comes and goes once, however often the gesture tells of it.
    private func began() {
        guard !isTouching else { return }
        isTouching = true
        down()
    }
    private func ended() {
        guard isTouching else { return }
        isTouching = false
        up()
    }
    private func down() {
        zoomBefore = camera.zoom
        // Without photos one tap starts the film and the next one ends it.
        guard can.photo, press == .none, !camera.isFilming, !isShooting else { return }
        press = .waiting
        guard can.video else { return }
        // Filmed from the first moment. When the finger leaves soon it was a photo, and the film is dropped.
        camera.arm()
        hold = Task {
            try? await Task.sleep(for: .milliseconds(180))
            guard !Task.isCancelled, press == .waiting else { return }
            press = .filming
            camera.film(most: can.mostSeconds) { Task { await finish() } }
        }
    }
    private func up() {
        hold?.cancel()
        zoomBefore = camera.zoom
        let before = press
        press = .none
        switch before {
        case .waiting:
            camera.drop()
            Task { await shoot() }
        case .filming:
            guard camera.isFilming else { return }
            // Too short to be a film, so a photo was meant.
            if camera.seconds < 0.5 { camera.drop(); Task { await shoot() } } else { Task { await finish() } }
        case .none:
            guard !can.photo else { return }
            if camera.isFilming { Task { await finish() } } else { film() }
        }
    }
    private func film() {
        camera.arm()
        camera.film(most: can.mostSeconds) { Task { await finish() } }
    }
    private func flip() async { await camera.flip(); zoomBefore = camera.zoom }
    private func shoot() async {
        guard !isShooting else { return }
        isShooting = true
        defer { isShooting = false }
        let screen = UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.screen }.first, before = screen?.brightness ?? 0.5
        if camera.isScreenLit { screen?.brightness = 1; try? await Task.sleep(for: .milliseconds(350)) }
        let picture = await camera.photo()
        if camera.isScreenLit { screen?.brightness = before }
        if let picture { take(.photo(picture)) } else if phase == .active { problem = "The photo could not be taken. Try again." }
    }
    private func finish() async {
        guard camera.isFilming else { return }
        if let film = await camera.stop() { take(.video(film)) } else if phase == .active { if can.photo { await shoot() } else { problem = "The film could not be kept. Try again." } }
    }

    private func read(_ items: [PhotosPickerItem]) async {
        (isBusy, problem) = (true, nil)
        defer { isBusy = false }
        do {
            var found: [StoryFind] = []
            for item in items {
                if item.supportedContentTypes.contains(where: { $0.conforms(to: .movie) }) {
                    guard let film = try await item.loadTransferable(type: ChosenFilm.self) else { throw Trouble("This video cannot be opened here.") }
                    found.append(.video(try await StoryFind.video(film.place, can: can)))
                } else {
                    guard let data = try await item.loadTransferable(type: Data.self), let picture = await StoryImage.read(data, side: 2400) else { throw Trouble("This photo cannot be opened here.") }
                    found.append(.photo(picture))
                }
            }
            if found.count == 1 { take(found[0]) } else { several = found }
        } catch { problem = error.localizedDescription }
    }
    private func collage(_ photos: [UIImage]) -> UIImage {
        let format = UIGraphicsImageRendererFormat()
        (format.scale, format.opaque) = (1, true)
        return UIGraphicsImageRenderer(size: CGSize(width: StoryCollage.width, height: StoryCollage.height), format: format).image { context in
            for (photo, cell) in zip(photos, StoryCollage.cells(photos.count)) {
                let place = CGRect(x: cell.x, y: cell.y, width: cell.w, height: cell.h), share = max(place.width / photo.size.width, place.height / photo.size.height)
                let size = CGSize(width: photo.size.width * share, height: photo.size.height * share)
                context.cgContext.saveGState()
                context.cgContext.clip(to: place)
                photo.draw(in: CGRect(x: place.midX - size.width / 2, y: place.midY - size.height / 2, width: size.width, height: size.height))
                context.cgContext.restoreGState()
            }
        }
    }
}

/// Only these two are drawn again while the film runs.
private struct FilmTime: View {
    var camera: StoryCamera
    var body: some View { Text(Duration.seconds(camera.seconds).formatted(.time(pattern: .minuteSecond))) }
}
private struct FilmRing: View {
    var camera: StoryCamera
    var most: Double
    var body: some View {
        Circle().trim(from: 0, to: min(1, camera.seconds / max(1, most))).stroke(Color(hex: 0xED4956), style: StrokeStyle(lineWidth: 6, lineCap: .round)).rotationEffect(.degrees(-90))
            .frame(width: 92, height: 92).animation(.linear(duration: 0.06), value: camera.seconds)
    }
}

struct CameraKnob: ViewModifier {
    func body(content: Content) -> some View {
        content.labelStyle(.iconOnly).font(.system(size: 18, weight: .semibold)).foregroundStyle(.white).frame(width: 44, height: 44)
            .contentShape(.circle).buttonStyle(.plain).glassEffect(.regular.interactive(), in: .circle)
    }
}
