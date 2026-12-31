import CoreLocation
import MapKit
import Photos
import SwiftUI
import UniformTypeIdentifiers
import WorkspaceCore

/// What can be sent beside words, in a sheet over the chat: four parts on top, the chosen one under them.
struct ChatAttachView: View {
    enum Part: String, CaseIterable {
        case gallery = "Gallery", file = "File", location = "Location", checklist = "Checklist"
        var icon: String {
            switch self {
            case .gallery: "photo.on.rectangle.angled"
            case .file: "doc.fill"
            case .location: "mappin.and.ellipse"
            case .checklist: "checklist"
            }
        }
    }
    var chat: Chat
    var send: (ChatMessage) -> Void
    @Environment(\.dismiss) private var dismiss
    @Environment(SignedIn.self) private var person
    @State private var part = Part.gallery
    @State private var album = ChatAlbum()
    @State private var chosen: [String] = []
    @State private var caption = ""
    @State private var isPreparing = false
    @State private var size = PresentationDetent.fraction(0.7)

    var body: some View {
        VStack(spacing: 0) {
            ChatSheetHead(title: "Share", words: "To \(chat.name.sided)") { dismiss() }.padding(.bottom, 12)
            tabs
            Group {
                switch part {
                case .gallery: GalleryPart(album: album, chosen: $chosen) { finish([$0], words: "") }
                case .file: FilePart(chat: chat, pickPhotos: { withAnimation(.snappy(duration: 0.3)) { part = .gallery } }, send: { finish($0, words: "") })
                case .location: LocationPart { spot in var one = ChatMessage(from: nil); one.spot = spot; done(one) }
                case .checklist: ChecklistPart { list in var one = ChatMessage(from: nil); one.poll = list; done(one) }
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity).transition(.opacity)
        }
        .animation(.smooth(duration: 0.22), value: part)
        .overlay(alignment: .bottom) { if part == .gallery, !chosen.isEmpty { captionBar.transition(.move(edge: .bottom).combined(with: .opacity)) } }
        .animation(.snappy(duration: 0.28), value: chosen.isEmpty)
        .presentationDetents([.fraction(0.7), .large], selection: $size).presentationDragIndicator(.visible).chatSheet()
    }

    /// Four wide keys, the chosen one lit.
    private var tabs: some View {
        HStack(spacing: 8) {
            ForEach(Part.allCases, id: \.self) { one in
                ChatKey(title: one.rawValue, icon: one.icon, isChosen: part == one) {
                    withAnimation(.snappy(duration: 0.25)) { part = one }
                    if one == .checklist { size = .large }
                }
            }
        }
        .padding(.horizontal, 16).padding(.bottom, 14).sensoryFeedback(.selection, trigger: part)
    }

    private var captionBar: some View {
        HStack(alignment: .bottom, spacing: 8) {
            TextField("Add a caption", text: $caption.limited(to: 1000), prompt: Text("Add a caption").foregroundStyle(ChatLook.soft), axis: .vertical).lineLimit(1 ... 4).font(.viola(17)).sided(like: caption).padding(.horizontal, 16).padding(.vertical, 11).glassEffect(ChatLook.glass, in: .rect(cornerRadius: 22))
            Button {
                isPreparing = true
                Task {
                    let media = await album.media(chosen)
                    isPreparing = false
                    if media.isEmpty { person.tell("These could not be read.", isProblem: true) } else { finish(media, words: caption) }
                }
            } label: {
                ZStack { if isPreparing { ProgressView().tint(Look.onCream) } else { Image(systemName: "arrow.up").font(.system(size: 18, weight: .medium)) } }.foregroundStyle(Look.onCream).frame(width: 44, height: 44).contentShape(.circle)
            }
            .buttonStyle(.plain).glassEffect(.regular.tint(Look.cream).interactive(), in: .circle).disabled(isPreparing).accessibilityLabel("Send \(chosen.count)")
            .overlay(alignment: .topTrailing) { Text("\(chosen.count)").font(.viola(12, .bold)).foregroundStyle(Look.onCream).frame(minWidth: 20, minHeight: 20).background(.white, in: .capsule).offset(x: 4, y: -6).contentTransition(.numericText()) }
        }
        .padding(.horizontal, 14).padding(.bottom, 8)
    }

    private func finish(_ media: [ChatMedia], words: String) {
        let seen = media.filter(\.isSeen), others = media.filter { !$0.isSeen }
        if !seen.isEmpty {
            var one = ChatMessage(from: nil, text: words.trimmingCharacters(in: .whitespacesAndNewlines))
            one.media = seen
            send(one)
        }
        for file in others { var one = ChatMessage(from: nil); one.media = [file]; send(one) }
        dismiss()
    }
    private func done(_ one: ChatMessage) { send(one); dismiss() }
}

/// The newest pictures and videos of this phone.
@Observable
final class ChatAlbum {
    private(set) var all: [PHAsset] = []
    private(set) var isDenied = false
    @ObservationIgnored private let maker = PHCachingImageManager()

    func load() async {
        let answer = await PHPhotoLibrary.requestAuthorization(for: .readWrite)
        isDenied = answer == .denied || answer == .restricted
        guard !isDenied, all.isEmpty else { return }
        let options = PHFetchOptions()
        options.sortDescriptors = [NSSortDescriptor(key: "creationDate", ascending: false)]
        options.predicate = NSPredicate(format: "mediaType == %d OR mediaType == %d", PHAssetMediaType.image.rawValue, PHAssetMediaType.video.rawValue)
        options.fetchLimit = 600
        let found = PHAsset.fetchAssets(with: options)
        all = found.objects(at: IndexSet(integersIn: 0 ..< found.count))
    }

    func small(_ one: PHAsset, side: CGFloat) async -> UIImage? { await picture(one, side: side, isQuick: true) }

    private func picture(_ one: PHAsset, side: CGFloat, isQuick: Bool) async -> UIImage? {
        let options = PHImageRequestOptions()
        // One answer only, so the waiting below ends exactly once.
        (options.deliveryMode, options.isNetworkAccessAllowed, options.resizeMode) = (.highQualityFormat, true, isQuick ? .fast : .exact)
        return await withCheckedContinuation { done in
            maker.requestImage(for: one, targetSize: CGSize(width: side, height: side), contentMode: isQuick ? .aspectFill : .aspectFit, options: options) { @Sendable picture, _ in done.resume(returning: picture) }
        }
    }

    func media(_ ids: [String]) async -> [ChatMedia] {
        var made: [ChatMedia] = []
        for id in ids {
            guard let one = all.first(where: { $0.localIdentifier == id }) else { continue }
            if one.mediaType == .video {
                guard let from = PHAssetResource.assetResources(for: one).first(where: { $0.type == .video }) else { continue }
                let file = ChatFiles.new(from.originalFilename), options = PHAssetResourceRequestOptions()
                options.isNetworkAccessAllowed = true
                guard (try? await PHAssetResourceManager.default().writeData(for: from, toFile: file, options: options)) != nil, let film = await ChatFiles.film(file) else { continue }
                made.append(film)
            } else if let picture = await picture(one, side: 2400, isQuick: false), let photo = await ChatFiles.photo(picture) {
                made.append(photo)
            }
        }
        return made
    }
}

private struct GalleryPart: View {
    var album: ChatAlbum
    @Binding var chosen: [String]
    var taken: (ChatMedia) -> Void
    @State private var isTaking = false
    private static let gap: CGFloat = 8
    private let columns = Array(repeating: GridItem(.flexible(), spacing: gap), count: 3)

    var body: some View {
        ScrollView {
            VStack(spacing: Self.gap) {
                if let first = album.all.first {
                    HStack(alignment: .top, spacing: Self.gap) {
                        tile(first, side: 760).containerRelativeFrame(.horizontal) { room, _ in Self.small(room) * 2 + Self.gap }
                        VStack(spacing: Self.gap) {
                            camera.aspectRatio(1, contentMode: .fit)
                            if album.all.count > 1 { tile(album.all[1]) }
                        }.containerRelativeFrame(.horizontal) { room, _ in Self.small(room) }
                    }
                    LazyVGrid(columns: columns, spacing: Self.gap) { ForEach(album.all.dropFirst(2), id: \.localIdentifier) { tile($0) } }
                } else {
                    camera.frame(height: 130)
                }
            }
            .padding(.horizontal, 16).padding(.bottom, 80)
            if album.isDenied { Quiet(icon: "photo.on.rectangle", title: "No access to your photos", words: "Allow it in Settings to send pictures.").padding(.top, 30) }
        }
        .scrollIndicators(.never).task { await album.load() }
        .appCover(isPresented: $isTaking) { CameraView { picture in
            isTaking = false
            Task { if let picture, let photo = await ChatFiles.photo(picture.fitted(2400)) { taken(photo) } }
        }.ignoresSafeArea() }
    }

    private static func small(_ room: CGFloat) -> CGFloat { max(0, (room - 32 - gap * 2) / 3) }

    private var camera: some View {
        Button { isTaking = true } label: {
            RoundedRectangle(cornerRadius: 22, style: .continuous).fill(ChatLook.cards[0]).overlay {
                VStack(spacing: 8) { Image(systemName: "camera.fill").font(.system(size: 24)); Text("Camera").font(.viola(13, .medium)) }.foregroundStyle(Look.cream)
            }.contentShape(.rect)
        }
        .buttonStyle(.plain).disabled(!UIImagePickerController.isSourceTypeAvailable(.camera)).accessibilityLabel("Camera")
    }

    private func tile(_ one: PHAsset, side: CGFloat = 380) -> some View {
        GalleryTile(album: album, one: one, number: chosen.firstIndex(of: one.localIdentifier).map { $0 + 1 }, side: side) {
            if let place = chosen.firstIndex(of: one.localIdentifier) { chosen.remove(at: place) } else if chosen.count < 10 { chosen.append(one.localIdentifier) }
        }
    }
}

private struct GalleryTile: View {
    var album: ChatAlbum
    var one: PHAsset
    var number: Int?
    var side: CGFloat = 380
    var press: () -> Void
    @State private var picture: UIImage?

    var body: some View {
        Button(action: press) {
            ChatLook.other.aspectRatio(1, contentMode: .fit).overlay { if let picture { Image(uiImage: picture).resizable().scaledToFill() } }.clipShape(.rect(cornerRadius: 22))
                .overlay { if number != nil { RoundedRectangle(cornerRadius: 22, style: .continuous).strokeBorder(Look.cream, lineWidth: 3) } }
                .scaleEffect(number == nil ? 1 : 0.94)
                .overlay(alignment: .topTrailing) {
                    ZStack {
                        Circle().fill(number == nil ? AnyShapeStyle(.black.opacity(0.2)) : AnyShapeStyle(Look.cream)); Circle().strokeBorder(number == nil ? .white : Look.cream, lineWidth: 1.5)
                        if let number { Text("\(number)").font(.viola(13, .bold)).foregroundStyle(Look.onCream) }
                    }.frame(width: 25, height: 25).padding(8)
                }
                .overlay(alignment: .bottomTrailing) { if one.mediaType == .video { Text(ChatWords.length(one.duration)).font(.viola(12, .medium)).foregroundStyle(.white).padding(.horizontal, 6).padding(.vertical, 2).background(.black.opacity(0.5), in: .capsule).padding(8) } }
                .contentShape(.rect)
        }
        .buttonStyle(.plain).animation(.snappy(duration: 0.2), value: number).accessibilityLabel(one.mediaType == .video ? "Video" : "Photo").accessibilityAddTraits(number == nil ? [] : .isSelected)
        .task(id: one.localIdentifier) { picture = await album.small(one, side: side) }
    }
}

/// Files of the phone, and the ones that were sent here before.
private struct FilePart: View {
    var chat: Chat
    var pickPhotos: () -> Void
    var send: ([ChatMedia]) -> Void
    @Environment(SignedIn.self) private var person
    @State private var isPicking = false

    var body: some View {
        let before = person.chats.messages(chat.id).reversed().flatMap { one in one.media.filter { [.file, .music].contains($0.kind) }.map { ($0, one.at) } }
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                HStack(spacing: 8) { key("Choose a file", "folder.fill") { isPicking = true }; key("From the gallery", "photo.fill", pickPhotos) }
                if !before.isEmpty {
                    Text("In this chat").font(.viola(23, .bold)).padding(.leading, 6).padding(.top, 6).padding(.bottom, -8)
                    VStack(spacing: 0) {
                        ForEach(before, id: \.0.id) { file, at in
                            Button {
                                send([file.again])
                            } label: {
                                HStack(spacing: 12) {
                                    Image(systemName: file.kind == .file ? "doc.fill" : "play.fill").foregroundStyle(Look.onCream).frame(width: 42, height: 42).background(Look.cream, in: .circle)
                                    VStack(alignment: .leading, spacing: 2) { Text(file.name.sided).font(.strong).lineLimit(1); Text("\(ChatWords.size(file.bytes)) • \(ChatWords.when(at))").font(.note).foregroundStyle(ChatLook.soft) }
                                    Spacer(minLength: 0)
                                }.padding(.horizontal, 12).frame(height: 60).contentShape(.rect)
                            }.buttonStyle(.plain)
                        }
                    }.background(ChatLook.cards[0], in: .rect(cornerRadius: ChatLook.round))
                }
            }.padding(.horizontal, 16).padding(.top, 2).padding(.bottom, 30)
        }
        .scrollIndicators(.never)
        .fileImporter(isPresented: $isPicking, allowedContentTypes: [.item], allowsMultipleSelection: true) { answer in
            guard case .success(let places) = answer else { return }
            Task {
                var files: [ChatMedia] = []
                for place in places { if let file = await ChatFiles.file(place) { files.append(file) } }
                if files.isEmpty { person.tell("This file could not be read.", isProblem: true) } else { send(files) }
            }
        }
    }
    private func key(_ title: String, _ icon: String, _ press: @escaping () -> Void) -> some View {
        Button(action: press) {
            VStack(alignment: .leading, spacing: 0) { Image(systemName: icon).font(.system(size: 24)).foregroundStyle(Look.cream); Spacer(minLength: 0); Text(title).font(.viola(16, .medium)).foregroundStyle(.white) }
                .padding(16).frame(maxWidth: .infinity, alignment: .leading).frame(height: 112).background(ChatLook.cards[0], in: .rect(cornerRadius: ChatLook.round)).contentShape(.rect)
        }.buttonStyle(.plain)
    }
}

/// Asks once where the phone is.
@Observable
private final class Whereabouts: NSObject, CLLocationManagerDelegate {
    private(set) var isDenied = false
    @ObservationIgnored private let manager = CLLocationManager()
    func ask() { manager.delegate = self; manager.requestWhenInUseAuthorization() }
    nonisolated func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        let isDenied = [.denied, .restricted].contains(manager.authorizationStatus)
        Task { @MainActor in self.isDenied = isDenied }
    }
}

/// The map under a fixed pin.
private struct LocationPart: View {
    var send: (ChatSpot) -> Void
    @State private var whereabouts = Whereabouts()
    @State private var camera = MapCameraPosition.userLocation(fallback: .region(MKCoordinateRegion(center: CLLocationCoordinate2D(latitude: 36.1911, longitude: 44.0092), latitudinalMeters: 5000, longitudinalMeters: 5000)))
    @State private var middle = CLLocationCoordinate2D(latitude: 36.1911, longitude: 44.0092)
    @State private var name = ""

    var body: some View {
        Map(position: $camera) { UserAnnotation() }
            .mapControls { MapUserLocationButton() }
            .onMapCameraChange(frequency: .onEnd) { middle = $0.region.center }
            .overlay { Image(systemName: "mappin").font(.system(size: 38)).foregroundStyle(Look.reel).offset(y: -18).allowsHitTesting(false) }
            .clipShape(.rect(cornerRadius: 24)).padding(.horizontal, 16)
            .safeAreaInset(edge: .bottom) {
                HStack(spacing: 8) {
                    TextField("Name of the place", text: $name.limited(to: 80), prompt: Text("Name of the place").foregroundStyle(ChatLook.soft)).font(.text).sided(like: name).padding(.horizontal, 16).frame(height: 44).background(ChatLook.cards[0], in: .capsule)
                    GlassCircle(title: "Send this place", icon: "arrow.up", isMain: true) { send(ChatSpot(latitude: middle.latitude, longitude: middle.longitude, name: name.trimmingCharacters(in: .whitespaces))) }
                }.padding(.horizontal, 16).padding(.top, 10).padding(.bottom, 8)
            }
            .task { whereabouts.ask() }
    }
}

private struct ChecklistPart: View {
    var send: (ChatPoll) -> Void
    @State private var title = ""
    @State private var tasks = [""]
    @FocusState private var written: Int?

    var body: some View {
        let list = ChatPoll(question: title.trimmingCharacters(in: .whitespacesAndNewlines), options: tasks, showsVoters: true, allowsMany: false, isChecklist: true)
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                TextField("What is it for?", text: $title.limited(to: 250), prompt: Text("What is it for?").foregroundStyle(ChatLook.faint), axis: .vertical).font(.viola(22, .semibold)).sided(like: title).padding(.horizontal, 6).padding(.vertical, 8)
                ForEach(tasks.indices, id: \.self) { place in
                    HStack(spacing: 12) {
                        Image(systemName: tasks[place].isEmpty ? "plus" : "circle").font(.system(size: 17)).foregroundStyle(Look.cream).frame(width: 24)
                        TextField("Task", text: $tasks.row(place, or: "").limited(to: 100), prompt: Text(place == tasks.count - 1 ? "Add a task" : "Task").foregroundStyle(ChatLook.soft)).font(.text).sided(like: tasks[place]).focused($written, equals: place)
                            .submitLabel(.next).onSubmit { written = min(tasks.count - 1, place + 1) }
                    }.padding(.horizontal, 16).frame(height: 54).background(ChatLook.cards[0], in: .rect(cornerRadius: 20))
                }
                Text("You can add \(ChatPoll.most - list.options.count) more tasks.").font(.viola(13)).foregroundStyle(ChatLook.soft).padding(.leading, 6)
                MainButton(title: "Send") { send(list) }.disabled(!list.isReady).padding(.top, 8)
            }.padding(.horizontal, 16).padding(.bottom, 30)
        }
        .scrollIndicators(.never).scrollDismissesKeyboard(.interactively)
        // There is always one empty row at the end until twelve are written.
        .onChange(of: tasks) { if tasks.last?.isEmpty == false, tasks.count < ChatPoll.most { tasks.append("") } }
    }
}

struct ChatSearchField: View {
    @Binding var words: String
    /// Brings the keyboard at once.
    var isTyping = false
    @FocusState private var isFocused: Bool
    var body: some View {
        HStack(spacing: 8) {
            Image(systemName: "magnifyingglass").foregroundStyle(ChatLook.soft)
            TextField("Search", text: $words, prompt: Text("Search").foregroundStyle(ChatLook.soft)).font(.text).autocorrectionDisabled().focused($isFocused).task { if isTyping { try? await Task.sleep(for: .milliseconds(320)); isFocused = true } }.sided(like: words)
            if !words.isEmpty { Button("Clear", systemImage: "xmark.circle.fill") { words = "" }.labelStyle(.iconOnly).foregroundStyle(ChatLook.soft).buttonStyle(.plain) }
        }.padding(.horizontal, 14).frame(height: 44).background(ChatLook.cards[0], in: .capsule)
    }
}

struct PersonRow: View {
    var one: ChatPerson
    /// Nothing where people are not chosen.
    var isChosen: Bool?
    var isMe = false
    var body: some View {
        HStack(spacing: 13) {
            if let isChosen { Image(systemName: isChosen ? "checkmark.circle.fill" : "circle").font(.system(size: 23, weight: .light)).foregroundStyle(isChosen ? Look.cream : ChatLook.faint) }
            Portrait(address: one.photo, name: one.name, size: 44, ring: .clear)
            VStack(alignment: .leading, spacing: 2) {
                Text(one.name.sided).font(.viola(16.5, .medium)).foregroundStyle(.white).lineLimit(1)
                Text(ChatWords.presence(one)).font(.note).foregroundStyle(one.isOnline ? Look.cream : ChatLook.soft)
            }
            Spacer(minLength: 0)
            if let tag = one.tag ?? (one.isClient ? "Client" : one.standing == .admin ? "Admin" : nil) { Text(tag).font(.note).foregroundStyle(one.standing == .member ? ChatLook.soft : Look.cream) }
        }.padding(.horizontal, 16).frame(height: 60).contentShape(.rect)
    }
}
