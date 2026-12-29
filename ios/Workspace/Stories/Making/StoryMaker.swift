import AVFoundation
import CoreTransferable
import Photos
import PhotosUI
import SwiftUI
import WorkspaceCore

/// Sends stories while the person goes on. The circle on Home shows how far it is.
@Observable final class StoryPoster {
    struct Start: Identifiable { let id = UUID(); var feed: StoryFeed; var draft: StoryDraft?; var rest: [StoryDraft] = []; var problem: String? }
    private unowned let person: SignedIn
    private(set) var progress: Double?
    /// The page on which a story is made is open.
    var start: Start?
    init(_ person: SignedIn) { self.person = person }

    func open(_ feed: StoryFeed) { if progress == nil, start == nil { start = Start(feed: feed) } }

    func post(_ drafts: [StoryDraft], feed: StoryFeed) {
        guard progress == nil, !drafts.isEmpty else { return }
        progress = 0.02
        let still = UIApplication.shared.beginBackgroundTask(withName: "Posting a story")
        Task {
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
            UIApplication.shared.endBackgroundTask(still)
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
                StoryCameraView(can: can, take: open, words: can.text ? { edit(StoryDraft(), nil, isTyping: true) } : nil, share: share).transition(.opacity)
            }
        }
        .foregroundStyle(.white).statusBarHidden()
        .onAppear {
            guard !hasBegun else { return }
            defer { hasBegun = true }
            if let draft = start.draft {
                if case .photo(let data) = draft.file { edit(draft, UIImage(data: data)) } else { edit(draft, nil) }
                editor?.problem = start.problem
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

/// The camera, with your photos and the page of words beside it.
struct StoryCameraView: View {
    var can: StoryFeed.Can
    var take: (StoryFind) -> Void
    var words: (() -> Void)?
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
    @State private var isPressed = false
    @State private var zoomBefore: CGFloat = 1

    var body: some View {
        VStack(spacing: 0) {
            ZStack {
                Color(hex: 0x18181B)
                if camera.isReady { CameraScreen(camera: camera) }
                if camera.isScreenLit { RoundedRectangle(cornerRadius: 18).strokeBorder(.white, lineWidth: 58).blur(radius: 14).allowsHitTesting(false) }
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
            .clipShape(.rect(cornerRadius: 18))
            .gesture(MagnifyGesture().onChanged { camera.zoom(to: zoomBefore * $0.magnification) }.onEnded { _ in zoomBefore = camera.zoom })
            .onTapGesture(count: 2) { Task { await flip() } }
            .overlay(alignment: .top) { top }
            .overlay(alignment: .bottom) { readings }
            bottom.frame(height: 132)
        }
        .task { if can.photo || can.video { await camera.open(withSound: can.video) } }
        .onDisappear {
            hold?.cancel(); camera.close()
        }
        .onChange(of: phase) { if phase == .active { Task { await camera.open(withSound: can.video) } } else { Task { await finish() }; camera.close() } }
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
                share(
                    several.compactMap { one in
                        switch one {
                        case .photo(let picture): picture.jpegData(compressionQuality: 0.9).map { StoryDraft(.photo($0)) };
                        case .video(let file): StoryDraft(.video(file))
                        }
                    })
            }
        }
        .sensoryFeedback(.impact(weight: .medium), trigger: camera.isFilming)
    }

    /// How long the film is by now, and how near the camera looks.
    @ViewBuilder private var readings: some View {
        let isNear = abs(camera.zoom - 1) > 0.05
        if isNear || camera.isFilming {
            HStack {
                if camera.isFilming { Text(Duration.seconds(camera.seconds).formatted(.time(pattern: .minuteSecond))) }
                if isNear { Text("\(Double(camera.zoom).formatted(.number.precision(.fractionLength(1))))×") }
            }
            .font(.strong).monospacedDigit().padding(.horizontal, 13).padding(.vertical, 6).background(.black.opacity(0.55), in: .capsule).padding(14)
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

    private var bottom: some View {
        HStack {
            PhotosPicker(
                selection: $chosen, maxSelectionCount: 10, selectionBehavior: .ordered,
                matching: can.photo && can.video ? .any(of: [.images, .videos]) : can.photo ? .images : .videos
            ) {
                Image(systemName: "photo.on.rectangle.angled").font(.system(size: 20, weight: .medium)).frame(width: 52, height: 52).background(
                    Color(hex: 0x27272A), in: .rect(cornerRadius: 15))
            }
            .disabled(isBusy || camera.isFilming).accessibilityLabel("Choose from your photos")
            Spacer()
            if let words {
                Button(action: words) { Text("Aa").font(.viola(20, .semibold)).frame(width: 52, height: 52).background(Color(hex: 0x27272A), in: .rect(cornerRadius: 15)) }
                    .buttonStyle(.press).disabled(camera.isFilming).accessibilityLabel("A story of words")
            }
            Spacer()
            shutter
            Spacer()
            Button {
                Task { await flip() }
            } label: {
                Image(systemName: "arrow.triangle.2.circlepath").font(.system(size: 21, weight: .medium)).frame(width: 52, height: 52).background(Color(hex: 0x27272A), in: .circle)
            }.buttonStyle(.press).disabled(!camera.isReady).accessibilityLabel("Switch camera")
        }
        .padding(.horizontal, 24).overlay { if isBusy { ProgressView("Opening").font(.note).padding(18).background(Color(hex: 0x27272A), in: .rect(cornerRadius: 16)) } }
    }

    private var shutter: some View {
        ZStack {
            Circle().stroke(.white, lineWidth: 4).frame(width: 78, height: 78)
            if camera.isFilming {
                Circle().trim(from: 0, to: min(1, camera.seconds / can.mostSeconds)).stroke(Color(hex: 0xED4956), style: StrokeStyle(lineWidth: 6, lineCap: .round)).rotationEffect(
                    .degrees(-90)
                ).frame(width: 92, height: 92)
            }
            RoundedRectangle(cornerRadius: camera.isFilming ? 9 : 33).fill(camera.isFilming || !can.photo ? Color(hex: 0xED4956) : .white).frame(
                width: camera.isFilming ? 34 : 66, height: camera.isFilming ? 34 : 66
            ).scaleEffect(isPressed && !camera.isFilming ? 0.9 : 1)
        }
        .animation(.snappy(duration: 0.22), value: camera.isFilming).animation(.snappy(duration: 0.15), value: isPressed)
        .frame(width: 96, height: 96).contentShape(.circle)
        .gesture(
            DragGesture(minimumDistance: 0).onChanged { drag in
                if !isPressed { press() }
                if camera.isFilming, can.photo { camera.zoom(to: zoomBefore * pow(2, max(0, -drag.translation.height - 20) / 110)) }
            }.onEnded { _ in lift() }
        )
        .allowsHitTesting(camera.isReady && !isBusy).opacity(camera.isReady ? 1 : 0.4)
        .accessibilityElement().accessibilityAddTraits(.isButton).accessibilityLabel(camera.isFilming ? "Stop filming" : can.photo ? "Take a photo" : "Start filming")
        .accessibilityAction { if camera.isFilming { Task { await finish() } } else if can.photo { Task { await shoot() } } else { film() } }
        .accessibilityAction(named: "Film") { if can.video { film() } }
    }

    private func press() {
        isPressed = true
        zoomBefore = camera.zoom
        // Without photos one tap starts the film and the next one ends it.
        guard can.photo else { return }
        guard can.video else { return }
        hold = Task {
            try? await Task.sleep(for: .milliseconds(320)); if !Task.isCancelled, isPressed { film() }
        }
    }
    private func lift() {
        isPressed = false
        hold?.cancel()
        zoomBefore = camera.zoom
        if camera.isFilming { Task { await finish() } } else if can.photo { Task { await shoot() } } else { film() }
    }
    private func film() {
        Task {
            await camera.film(most: can.mostSeconds) { Task { await finish() } }; if !isPressed, can.photo { await finish() }
        }
    }
    private func flip() async { await camera.flip(); zoomBefore = camera.zoom }
    private func shoot() async {
        let screen = UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.screen }.first, before = screen?.brightness ?? 0.5
        if camera.isScreenLit { screen?.brightness = 1; try? await Task.sleep(for: .milliseconds(350)) }
        let picture = await camera.photo()
        if camera.isScreenLit { screen?.brightness = before }
        if let picture { take(.photo(picture)) } else { problem = "The photo could not be taken. Try again." }
    }
    private func finish() async {
        guard camera.isFilming else { return }
        if let film = await camera.stop() { take(.video(film)) } else { problem = "That was too short. Hold the button a little longer." }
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
                    guard let data = try await item.loadTransferable(type: Data.self), let picture = UIImage(data: data) else { throw Trouble("This photo cannot be opened here.") }
                    found.append(.photo(picture.fitted(2400)))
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

struct CameraKnob: ViewModifier {
    func body(content: Content) -> some View {
        content.labelStyle(.iconOnly).font(.system(size: 18, weight: .semibold)).foregroundStyle(.white).frame(width: 44, height: 44).background(.black.opacity(0.4), in: .circle)
            .contentShape(.circle).buttonStyle(.plain)
    }
}
