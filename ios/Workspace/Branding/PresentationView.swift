import PhotosUI
import SwiftUI
import UniformTypeIdentifiers
import WorkspaceCore

/// One presentation: its files in their order, its music and its links.
struct PresentationView: View {
    var id: String
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var remote: Remote<PresentationPage>?
    @State private var order: [String]?
    @State private var isEditing = false
    @State private var isLinking = false
    @State private var isShowing = false
    @State private var isArchiving = false
    @State private var isPicking = false
    @State private var isPhotos = false
    @State private var isMusic = false
    @State private var photos: [PhotosPickerItem] = []
    @State private var progress: (name: String, at: Int, of: Int)?

    var body: some View {
        List {
            if let page = remote?.value {
                if let problem = remote?.error { OldNews(problem: problem) }
                head(page)
                files(page)
                music(page)
                links(page)
                Section {
                    Button("Archive the presentation", systemImage: "archivebox", role: .destructive) { isArchiving = true }
                } footer: {
                    Text("It leaves the list, and all of its links close.")
                }
            } else if let problem = remote?.error {
                Quiet(icon: "wifi.slash", title: "This could not be loaded", words: problem, retry: remote?.refreshSoon).listRowBackground(Color.clear)
            } else {
                ProgressView().controlSize(.large).frame(maxWidth: .infinity, minHeight: 240).listRowBackground(Color.clear)
            }
        }
        .font(.text).scrollContentBackground(.hidden).refreshable { await remote?.refresh() }
        .navigationTitle(remote?.value?.presentation.title ?? "Presentation").navigationBarTitleDisplayMode(.inline)
        .toolbar { ToolbarItem(placement: .topBarTrailing) { Button("Details", systemImage: "pencil") { isEditing = true }.disabled(remote?.value == nil) } }
        .task(id: person.moves(of: ["branding"])) {
            if remote == nil { let workspace = person.workspace, id = id; remote = Remote(person.app) { try await workspace.presentation(id) } }
            await remote?.refresh()
        }
        .sheet(isPresented: $isEditing) { if let page = remote?.value { PresentationDetailsSheet(presentation: page.presentation) { _ in remote?.refreshSoon() } } }
        .sheet(isPresented: $isLinking) { PresentationLinkSheet(presentationId: id, title: remote?.value?.presentation.title ?? "", link: nil) { remote?.refreshSoon() } }
        .fullScreenCover(isPresented: $isShowing) { if let page = remote?.value { PresentationShow(page: page) } }
        .confirmationDialog("Archive this presentation?", isPresented: $isArchiving, titleVisibility: .visible) {
            Button("Archive", role: .destructive) {
                Task { if await person.change("The presentation is archived.", { try await person.workspace.archivePresentation(id) }) { dismiss() } }
            }
        } message: {
            Text("Its links close, and clients can no longer open it.")
        }
        .photosPicker(isPresented: $isPhotos, selection: $photos, maxSelectionCount: 40, selectionBehavior: .ordered, matching: .images)
        .onChange(of: photos) { sendPhotos() }
        .fileImporter(isPresented: $isPicking, allowedContentTypes: [.pdf, .jpeg, .png, .webP, .gif], allowsMultipleSelection: true) { sendFiles($0) }
    }

    private func head(_ page: PresentationPage) -> some View {
        Section {
            VStack(alignment: .leading, spacing: 14) {
                if !page.presentation.client.isEmpty { Words(page.presentation.client).font(.note).foregroundStyle(Look.cream) }
                if !page.presentation.notes.isEmpty { Paragraph(page.presentation.notes).font(.note).foregroundStyle(Look.quiet) }
                HStack(spacing: 10) {
                    QuietButton(title: "Show", icon: "play.fill") { isShowing = true }.disabled(page.pages.isEmpty)
                    MainButton(title: "New link", icon: "link") { isLinking = true }.disabled(page.pages.isEmpty)
                }
            }
            .listRowInsets(EdgeInsets(top: 6, leading: 2, bottom: 6, trailing: 2)).listRowBackground(Color.clear)
        }
    }

    private func files(_ page: PresentationPage) -> some View {
        let ids = order ?? page.pages.map(\.id), known = Dictionary(uniqueKeysWithValues: page.pages.map { ($0.id, $0) })
        return Section {
            if ids.isEmpty { Text("Add a PDF or pictures. They show in the order that you give them here.").foregroundStyle(Look.quiet) }
            ForEach(ids.compactMap { known[$0] }) { file in
                HStack(spacing: 13) {
                    FilePicture(file: file)
                    VStack(alignment: .leading, spacing: 3) {
                        Words(file.name).font(.strong).lineLimit(1)
                        Text("\(file.kind == .pdf ? "PDF" : file.pageOf != nil ? "Page of a PDF" : "Picture"), \(Int64(file.size).formatted(.byteCount(style: .file)))").font(
                            .small
                        ).foregroundStyle(Look.quiet)
                    }
                }
            }
            .onMove { from, to in
                var next = ids
                next.move(fromOffsets: from, toOffset: to)
                order = next
                Task {
                    await person.change("The order is saved.") { try await person.workspace.orderPresentation(id, next) }; await remote?.refresh(); order = nil
                }
            }
            .onDelete { gone in
                let file = gone.first.map { ids[$0] }
                order = ids.filter { $0 != file }
                Task {
                    if let file { await person.change("The file is removed.") { try await person.workspace.removePresentationFile(id, file) } }; await remote?.refresh();
                    order = nil
                }
            }
            if let progress {
                HStack(spacing: 12) {
                    ProgressView(); Text("Sending \(progress.at) of \(progress.of): \(progress.name)").font(.note).lineLimit(1).truncationMode(.middle)
                }
            } else {
                Menu {
                    Button("Files", systemImage: "folder") {
                        isMusic = false; isPicking = true
                    }; Button("Photos", systemImage: "photo") { isPhotos = true }
                } label: {
                    Label("Add PDFs or pictures", systemImage: "plus")
                }.foregroundStyle(Look.cream)
            }
        } header: {
            Text("Files and their order")
        } footer: {
            Text(ids.count > 1 ? "Hold a file and drag it to another place. Swipe one away to remove it." : "A PDF can be 150 MB, a picture 25 MB.")
        }
    }

    private func music(_ page: PresentationPage) -> some View {
        Section("Music") {
            Picker(
                "Plays in the background",
                selection: Binding {
                    page.presentation.soundId
                } set: { sound in
                    Task {
                        await person.change(sound == nil ? "No music any more." : "The music is chosen.") { try await person.workspace.choosePresentationSound(id, sound) };
                        await remote?.refresh()
                    }
                }
            ) {
                Text("None").tag(String?.none); ForEach(page.sounds) { Text($0.name).tag(String?.some($0.id)) }
            }
            Button("Add a sound file", systemImage: "music.note") { isMusic = true }.disabled(progress != nil)
                .fileImporter(isPresented: $isMusic, allowedContentTypes: [.mp3, .mpeg4Audio, UTType(filenameExtension: "ogg") ?? .audio]) { sendFiles($0.map { [$0] }) }
        }
    }

    @ViewBuilder private func links(_ page: PresentationPage) -> some View {
        Section {
            if page.links.isEmpty { Text("No links yet.").foregroundStyle(Look.quiet) }
            ForEach(page.links) { link in
                PresentationLinkRow(link: link) { remote?.refreshSoon() }.listRowInsets(EdgeInsets(top: 5, leading: 0, bottom: 5, trailing: 0)).listRowBackground(Color.clear)
                    .listRowSeparator(.hidden)
            }
        } header: {
            Text("Client links")
        }
    }

    // MARK: Sending

    private func sendFiles(_ result: Result<[URL], any Error>) {
        guard case .success(let places) = result else { return }
        var files: [Upload] = []
        for place in places {
            let isOpen = place.startAccessingSecurityScopedResource()
            defer { if isOpen { place.stopAccessingSecurityScopedResource() } }
            let type = UTType(filenameExtension: place.pathExtension)?.preferredMIMEType ?? "application/octet-stream",
                size = (try? place.resourceValues(forKeys: [.fileSizeKey]).fileSize) ?? 0
            guard size <= BrandingLimits.most(type) else {
                person.tell("\(place.lastPathComponent) is too big. A PDF can be 150 MB, a picture 25 MB, a sound 20 MB.", isProblem: true); continue
            }
            if let data = try? Data(contentsOf: place, options: .mappedIfSafe) { files.append(Upload(name: place.lastPathComponent, type: type, data: data)) }
        }
        send(files)
    }

    private func sendPhotos() {
        let chosen = photos
        guard !chosen.isEmpty else { return }
        photos = []
        Task {
            var files: [Upload] = []
            for (place, one) in chosen.enumerated() {
                guard let data = try? await one.loadTransferable(type: Data.self) else { continue }
                let type = one.supportedContentTypes.first { [.png, .jpeg, .webP, .gif].contains($0) }
                if let type, let mime = type.preferredMIMEType {
                    files.append(Upload(name: "page-\(place + 1).\(type.preferredFilenameExtension ?? "jpg")", type: mime, data: data))
                } else if let jpeg = UIImage(data: data)?.jpegData(compressionQuality: 0.92) {
                    files.append(Upload(name: "page-\(place + 1).jpg", type: "image/jpeg", data: jpeg))
                }
            }
            send(files)
        }
    }

    /// One after the other, in the chosen order.
    private func send(_ files: [Upload]) {
        guard !files.isEmpty, progress == nil else { return }
        Task {
            var problem: String?
            for (place, file) in files.enumerated() {
                progress = (file.name, place + 1, files.count)
                do { try await person.workspace.addPresentationFile(id, file.data, named: file.name, type: file.type) } catch {
                    problem = "\(file.name): \(error.localizedDescription)"; break
                }
            }
            progress = nil
            if let problem { person.tell(problem, isProblem: true) } else { person.tell(files.count == 1 ? "The file is added." : "\(files.count) files are added.") }
            await remote?.refresh()
        }
    }
}

private struct FilePicture: View {
    var file: PresentationFile
    @Environment(SignedIn.self) private var person
    @State private var picture: UIImage?

    var body: some View {
        ZStack {
            Look.inset
            if let picture {
                Image(uiImage: picture).resizable().scaledToFill()
            } else {
                Image(systemName: file.kind == .pdf ? "doc.richtext" : "photo").foregroundStyle(Look.cream)
            }
        }
        .frame(width: 52, height: 44).clipShape(.rect(cornerRadius: 10))
        .task { if file.kind == .image { picture = await Pictures.shared.picture(person.workspace.presentationFile(file).absoluteString, side: 160) } }
    }
}
