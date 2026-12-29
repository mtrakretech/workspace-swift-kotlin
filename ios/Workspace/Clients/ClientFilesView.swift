import PhotosUI
import QuickLook
import SwiftUI
import WorkspaceCore

struct ClientFilesView: View {
    var id: Int
    var section: ClientSection
    @Environment(SignedIn.self) private var person
    @State private var search = ""
    @State private var previewed: URL?
    @State private var opening: Int?
    @State private var deleting: ClientAsset?

    var body: some View {
        let model = person.clients.client(id)
        ScrollView {
            LazyVStack(spacing: 12) {
                if let page = model.page.value {
                    if let problem = model.page.error { OldNews(problem: problem) }
                    let all = page.inside(section)
                    let shown = all.filter { $0.fits(search) }
                    let brief = section == .brief ? page.client.description ?? "" : ""
                    let hasLogo = section == .logos && page.client.logoUrl != nil
                    if !brief.isEmpty { Panel { Paragraph(brief).font(.text) } }
                    if hasLogo { mainLogo(page) }
                    if person.access.canUploadAssets {
                        ForEach(model.sending.filter { $0.section == section }) { SendingRow(item: $0, model: model) }
                        if section.holdsEntries { EntryForm(id: id, section: section) }
                        AddFiles { model.send($0, to: section) }
                    }
                    if all.isEmpty, brief.isEmpty, !hasLogo {
                        Quiet(icon: section.icon, title: section.holdsEntries ? "No \(section.rawValue.lowercased()) yet" : "No files yet")
                    } else if shown.isEmpty, !search.isEmpty {
                        Quiet(icon: "magnifyingglass", title: "Nothing fits that")
                    }
                    ForEach(shown.filter(\.isEntry)) { entry($0) }
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 156), spacing: 12)], spacing: 12) {
                        ForEach(shown.filter { !$0.isEntry }) { file($0, page) }
                    }
                } else if let problem = model.page.error {
                    Quiet(icon: "wifi.slash", title: "These files could not be loaded", words: problem, retry: model.page.refreshSoon)
                } else {
                    ProgressView().controlSize(.large).frame(minHeight: 240)
                }
            }
            .padding(.horizontal, 16).padding(.vertical, 8).frame(maxWidth: 1000).frame(maxWidth: .infinity)
        }
        .searchable(text: $search, prompt: "Name, or png, pdf")
        .scrollDismissesKeyboard(.interactively)
        .refreshable { await model.page.refresh() }
        .navigationTitle(section.rawValue).navigationBarTitleDisplayMode(.inline)
        // The system's own viewer: it zooms, plays, prints, shares and saves.
        .quickLookPreview($previewed)
        .confirmationDialog(
            "Delete this?",
            isPresented: Binding {
                deleting != nil
            } set: {
                if !$0 { deleting = nil }
            }, titleVisibility: .visible, presenting: deleting
        ) { asset in
            Button("Delete", role: .destructive) { Task { await model.delete(asset) } }
            Button("Keep it", role: .cancel) {}
        } message: { asset in
            Text("\(asset.name) is deleted for everyone, and cannot be brought back.")
        }
        .task { if model.page.value == nil { await model.open() } }
    }

    private func open(_ path: String, named name: String, mark: Int) {
        guard opening == nil, let address = URL(string: path, relativeTo: AppModel.site)?.absoluteURL else { return }
        opening = mark
        Task {
            defer { opening = nil }
            do { previewed = try await Downloads.file(address, named: name) } catch { person.tell("This file could not be opened.", isProblem: true) }
        }
    }

    private func mainLogo(_ page: ClientPage) -> some View {
        Panel(padding: 14) {
            HStack(spacing: 14) {
                Logo(address: page.client.logoUrl, name: page.client.name, size: 64)
                Text("Main logo").font(.title)
                Spacer()
                if page.canDownload, let path = page.client.logoPath {
                    Button("Open the main logo", systemImage: "arrow.down.circle") {
                        open(person.workspace.originalLogo(of: id), named: (path as NSString).lastPathComponent, mark: -1)
                    }
                    .labelStyle(.iconOnly).buttonStyle(.glass).buttonBorderShape(.circle)
                }
            }
        }
    }

    private func file(_ asset: ClientAsset, _ page: ClientPage) -> some View {
        Button {
            // A film goes through the server's own copy, which every iPhone can play.
            open(
                asset.kind == .video ? person.workspace.assetMedia(asset, of: id) : person.workspace.assetFile(asset, of: id),
                named: asset.kind == .video ? (asset.name as NSString).deletingPathExtension + ".mp4" : asset.name, mark: asset.id)
        } label: {
            Panel(padding: 0, radius: 22) {
                ZStack {
                    Look.inset
                    if asset.kind == .image, page.canDownload {
                        Thumbnail(address: person.workspace.assetMedia(asset, of: id, small: true), ending: asset.ending)
                    } else if asset.kind == .video || asset.kind == .audio {
                        Image(systemName: asset.kind == .video ? "play.rectangle" : "waveform").font(.system(size: 32)).foregroundStyle(Look.cream)
                    } else {
                        Text(asset.ending).font(.heading).foregroundStyle(Look.cream)
                    }
                    if opening == asset.id { ProgressView().controlSize(.large).padding(16).glassEffect(.regular, in: .circle) }
                }
                .aspectRatio(1.25, contentMode: .fit)
                Words(asset.shownName).font(.small).lineLimit(2, reservesSpace: true).padding(12)
            }
            .foregroundStyle(.white).clipShape(.rect(cornerRadius: 22))
        }
        .buttonStyle(.press).disabled(!page.canDownload)
        .contextMenu { if person.access.isAdmin { Button("Delete", systemImage: "trash", role: .destructive) { deleting = asset } } }
    }

    @ViewBuilder
    private func entry(_ asset: ClientAsset) -> some View {
        // Only a web address is opened, whatever else stands in the text.
        let address = section == .links ? asset.content.flatMap { $0.hasPrefix("https://") || $0.hasPrefix("http://") ? URL(string: $0) : nil } : nil
        Panel {
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 4) {
                    Paragraph(asset.name).font(.title)
                    if let address {
                        Text(address.absoluteString).font(.small).foregroundStyle(Look.quiet).lineLimit(1)
                    } else if let words = asset.content {
                        Paragraph(words).font(.note).foregroundStyle(Look.quiet).textSelection(.enabled)
                    }
                }
                if let address {
                    Link(destination: address) { Image(systemName: "arrow.up.right.square").font(.system(size: 20)).frame(width: 44, height: 44) }.tint(Look.cream)
                        .accessibilityLabel("Open \(asset.name)")
                }
                if person.access.isAdmin {
                    Button("Delete \(asset.name)", systemImage: "trash") { deleting = asset }.labelStyle(.iconOnly).foregroundStyle(Look.quiet).frame(width: 44, height: 44)
                }
            }
        }
    }
}

/// A small picture of a file, or its ending when the phone cannot draw it.
private struct Thumbnail: View {
    var address: String
    var ending: String
    @State private var picture: UIImage?
    @State private var failed = false

    var body: some View {
        ZStack {
            if let picture {
                Image(uiImage: picture).resizable().scaledToFit().padding(10)
            } else if failed {
                Text(ending).font(.heading).foregroundStyle(Look.cream)
            } else {
                ProgressView()
            }
        }
        .task(id: address) {
            picture = await Pictures.shared.picture(address, side: 480)
            failed = picture == nil
        }
    }
}

private struct SendingRow: View {
    var item: ClientModel.Sending
    var model: ClientModel

    var body: some View {
        Panel(padding: 14) {
            HStack(spacing: 10) {
                Words(item.file.name).font(.strong).lineLimit(1)
                Spacer()
                if item.problem == nil {
                    Text(item.part, format: .percent.precision(.fractionLength(0))).font(.small).foregroundStyle(Look.quiet).monospacedDigit()
                } else {
                    Button("Send again", systemImage: "arrow.clockwise") { model.retry(item) }.foregroundStyle(Look.cream)
                    Button("Remove", systemImage: "xmark") { model.remove(item) }.foregroundStyle(Look.quiet)
                }
            }
            .labelStyle(.iconOnly)
            if let problem = item.problem {
                Text(problem).font(.small).foregroundStyle(Look.late).padding(.top, 6)
            } else {
                ProgressView(value: item.part).tint(Look.cream).padding(.top, 10)
            }
        }
    }
}

private struct AddFiles: View {
    var add: ([AssetFile]) -> Void
    @Environment(SignedIn.self) private var person
    @State private var photos: [PhotosPickerItem] = []
    @State private var isChoosing = false
    @State private var isReading = false

    var body: some View {
        HStack(spacing: 10) {
            PhotosPicker(selection: $photos, maxSelectionCount: 30, matching: .any(of: [.images, .videos])) { PhotosLabel() }
            Button {
                isChoosing = true
            } label: {
                Label("Files", systemImage: "folder").font(.strong).frame(maxWidth: .infinity, minHeight: 28)
            }
            if isReading { ProgressView() }
        }
        .buttonStyle(.glass).buttonBorderShape(.capsule)
        .onChange(of: photos) { read() }
        .fileImporter(isPresented: $isChoosing, allowedContentTypes: [.item, .folder], allowsMultipleSelection: true) { result in
            guard case .success(let places) = result else { return }
            copy(places)
        }
    }

    private func read() {
        guard !photos.isEmpty else { return }
        let chosen = photos
        (photos, isReading) = ([], true)
        Task {
            var files: [AssetFile] = []
            for item in chosen { if let picked = try? await item.loadTransferable(type: PickedFile.self), let file = AssetFile(picked.place) { files.append(file) } }
            isReading = false
            finish(files, of: chosen.count)
        }
    }

    private func copy(_ places: [URL]) {
        isReading = true
        Task {
            var files: [AssetFile] = []
            for place in places { files += await Self.copies(of: place) }
            isReading = false
            finish(files, of: places.count)
        }
    }

    private func finish(_ files: [AssetFile], of count: Int) {
        if files.count < count { person.tell("Some of them could not be opened.", isProblem: true) }
        if !files.isEmpty { add(files) }
    }

    /// The chosen file, or everything inside a chosen folder with its place in there.
    @concurrent private static func copies(of place: URL) async -> [AssetFile] {
        let isOpen = place.startAccessingSecurityScopedResource()
        defer { if isOpen { place.stopAccessingSecurityScopedResource() } }
        guard let copy = try? PickedFile.copy(place) else { return [] }
        guard (try? copy.resourceValues(forKeys: [.isDirectoryKey]).isDirectory) == true else { return AssetFile(copy).map { [$0] } ?? [] }
        let root = copy.deletingLastPathComponent().standardizedFileURL.path()
        let inside = FileManager.default.enumerator(at: copy, includingPropertiesForKeys: [.isRegularFileKey], options: .skipsHiddenFiles)?.allObjects as? [URL] ?? []
        return inside.filter { (try? $0.resourceValues(forKeys: [.isRegularFileKey]).isRegularFile) == true }.compactMap { file in
            let path = file.standardizedFileURL.path().replacingOccurrences(of: root, with: "").trimmingCharacters(in: CharacterSet(charactersIn: "/"))
            return AssetFile(file, relativePath: path.removingPercentEncoding ?? path)
        }
    }
}

private struct EntryForm: View {
    var id: Int
    var section: ClientSection
    @Environment(SignedIn.self) private var person
    @State private var name = ""
    @State private var content = ""
    @State private var problem: String?
    @State private var isBusy = false

    var body: some View {
        let isLink = section == .links
        Panel {
            VStack(alignment: .leading, spacing: 10) {
                if isLink { field(TextField("https://", text: $content).keyboardType(.URL).textContentType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()) }
                field(TextField(isLink ? "Title, if you want one" : "Title", text: $name))
                if !isLink { field(TextField("Note", text: $content, axis: .vertical).sided(like: content).lineLimit(3 ... 10)) }
                if let problem { Text(problem).font(.small).foregroundStyle(Look.late) }
                MainButton(title: isLink ? "Add the link" : "Add the note", isBusy: isBusy, action: save).disabled(content.isEmpty || (!isLink && name.isEmpty))
            }
        }
    }

    private func field(_ text: some View) -> some View {
        text.font(.text).padding(.horizontal, 14).padding(.vertical, 12).background(Look.inset, in: .rect(cornerRadius: 16)).overlay {
            RoundedRectangle(cornerRadius: 16).strokeBorder(Look.line)
        }
    }

    private func save() {
        (isBusy, problem) = (true, nil)
        Task {
            defer { isBusy = false }
            do {
                try await person.workspace.addEntry(name, content: content, to: id, section: section)
                (name, content) = ("", "")
                person.clients.client(id).page.refreshSoon()
            } catch WorkspaceError.signedOut {
                person.app.expired()
            } catch {
                problem = error.localizedDescription
            }
        }
    }
}

private struct PhotosLabel: View { var body: some View { Label("Photos", systemImage: "photo").font(.strong).frame(maxWidth: .infinity, minHeight: 28) } }
