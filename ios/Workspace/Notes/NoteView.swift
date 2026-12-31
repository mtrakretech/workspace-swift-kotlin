import PencilKit
import PhotosUI
import QuickLook
import SwiftUI
import VisionKit
import WorkspaceCore

/// One note: its title, its words with lists, ticks and tables, files, and a drawing over all of it. It saves by itself.
struct NoteView: View {
    var id: String?
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var note: Note?
    @State private var parts: [Part] = []
    @State private var desk = NoteDesk()
    @State private var state = Saving.saved
    @State private var problem: String?
    @State private var waiting: Task<Void, Never>?
    @State private var isDrawing = false
    @State private var canvas = PKCanvasView()
    @State private var boardSize = CGSize.zero
    @State private var isAsking = false
    @State private var adding: Adding?
    @State private var isChoosingPhoto = false
    @State private var isChoosingFile = false
    @State private var photo: PhotosPickerItem?
    @State private var isUploading = false
    @State private var previewed: URL?
    @FocusState private var isTitle: Bool

    private struct Part: Identifiable {
        let id = UUID()
        var blocks: Blocks
        enum Blocks { case lines([NoteLine]), table([[String]]) }
    }
    private enum Saving { case saved, writing, saving, failed(String) }
    private enum Adding: Identifiable { case camera, scan; var id: Self { self } }

    var body: some View {
        ScrollView {
            if note != nil {
                page
            } else if let problem {
                Quiet(icon: "wifi.slash", title: "This note could not be opened", words: problem) { Task { await open() } }
            } else {
                ProgressView().controlSize(.large).frame(maxWidth: .infinity, minHeight: 300)
            }
        }
        .scrollDisabled(isDrawing).scrollDismissesKeyboard(.interactively)
        .safeAreaInset(edge: .bottom) { if desk.writer != nil, !isDrawing { tools } }
        .navigationBarTitleDisplayMode(.inline).navigationBarBackButtonHidden(isDrawing)
        .toolbar { bar }
        .task { if note == nil { await open() } }
        .onDisappear {
            waiting?.cancel(); Task { await save() }
        }
        .confirmationDialog("Delete this note? This cannot be undone.", isPresented: $isAsking, titleVisibility: .visible) {
            Button("Delete note", role: .destructive) { Task { await delete() } }
        }
        .appCover(item: $adding) { what in
            switch what {
            case .camera:
                CameraView { picture in
                    adding = nil; if let data = picture?.fitted(2400).jpegData(compressionQuality: 0.88) { Task { await upload(data, "photo.jpg", "image/jpeg") } }
                }.ignoresSafeArea().swipesBack { adding = nil }
            case .scan:
                ScanView { pdf in
                    adding = nil; if let pdf { Task { await upload(pdf, "scan.pdf", "application/pdf") } }
                }.ignoresSafeArea().swipesBack { adding = nil }
            }
        }
        .photosPicker(isPresented: $isChoosingPhoto, selection: $photo, matching: .images)
        .onChange(of: photo) {
            guard let photo else { return }
            self.photo = nil
            Task {
                if let data = try? await photo.loadTransferable(type: Data.self), let jpeg = UIImage(data: data)?.fitted(2400).jpegData(compressionQuality: 0.88) {
                    await upload(jpeg, "photo.jpg", "image/jpeg")
                }
            }
        }
        .fileImporter(isPresented: $isChoosingFile, allowedContentTypes: [.item]) { result in
            guard case .success(let file) = result else { return }
            let isOpen = file.startAccessingSecurityScopedResource()
            defer { if isOpen { file.stopAccessingSecurityScopedResource() } }
            guard let data = try? Data(contentsOf: file) else { return person.tell("This file could not be opened.", isProblem: true) }
            Task { await upload(data, file.lastPathComponent, UTType(filenameExtension: file.pathExtension)?.preferredMIMEType ?? "application/octet-stream") }
        }
        .quickLookPreview($previewed)
    }

    // MARK: The page

    private var page: some View {
        VStack(alignment: .leading, spacing: 14) {
            TextField(
                "Title",
                text: Binding {
                    note?.title ?? ""
                } set: {
                    note?.title = $0; changed()
                }, axis: .vertical
            ).font(.viola(28, .bold, .title1)).focused($isTitle).submitLabel(.next)
            if let files = note?.files, !files.isEmpty {
                FlowRow(spacing: 8) { ForEach(files) { file in chip(file) } }
            }
            ZStack(alignment: .topLeading) {
                VStack(alignment: .leading, spacing: 10) {
                    ForEach(parts) { part in
                        switch part.blocks {
                        case .lines(let lines): NoteWriter(start: lines, desk: desk) { set(part.id, .lines($0)) }.frame(maxWidth: .infinity, alignment: .leading)
                        case .table(let rows): NoteTable(rows: rows, change: { set(part.id, .table($0)) }) { remove(part.id) }
                        }
                    }
                }
                .frame(minHeight: 560, alignment: .top)
                if let data = note?.sketch, let picture = UIImage(data: data) {
                    Image(uiImage: picture).resizable().scaledToFit().frame(maxWidth: .infinity, alignment: .top).allowsHitTesting(false).accessibilityLabel(
                        "A drawing over the note")
                }
                if isDrawing { DrawingBoard(canvas: canvas) }
            }
            .onGeometryChange(for: CGSize.self) {
                $0.size
            } action: {
                boardSize = $0
            }
        }
        .padding(.horizontal, 20).padding(.vertical, 10).frame(maxWidth: 760).frame(maxWidth: .infinity)
    }

    private func chip(_ file: Note.File) -> some View {
        Button {
            fetch(file)
        } label: {
            Label {
                Words(file.name).lineLimit(1)
            } icon: {
                Image(systemName: (UTType(filenameExtension: (file.name as NSString).pathExtension)?.conforms(to: .image) ?? false) ? "photo" : "doc")
            }.labelStyle(TightLabel()).font(.note).foregroundStyle(.white).padding(.horizontal, 12).frame(minHeight: 38).background(Look.inset, in: .rect(cornerRadius: 12))
        }
        .buttonStyle(.press).contextMenu {
            Button("Remove \(file.name)", systemImage: "trash", role: .destructive) {
                note?.files.removeAll { $0.id == file.id }; changed()
            }
        }
    }

    @ToolbarContentBuilder private var bar: some ToolbarContent {
        if isDrawing {
            ToolbarItem(placement: .cancellationAction) { Button("Cancel") { isDrawing = false } }
            ToolbarItem(placement: .confirmationAction) { Button("Done", systemImage: "checkmark", role: .confirm, action: keepDrawing) }
        } else {
            ToolbarItem(placement: .principal) {
                Group {
                    switch state {
                    case .saved: Text(note.map { Day(at: $0.updated) == Day(at: .now) ? Clock.time($0.updated) : Clock.shortDay($0.updated) } ?? "")
                    case .writing, .saving: Text("Saving…")
                    case .failed: Text("Not saved").foregroundStyle(Look.late)
                    }
                }
                .font(.small).foregroundStyle(Look.quiet)
            }
            ToolbarItem(placement: .topBarTrailing) {
                Menu("More", systemImage: "ellipsis") {
                    Button("Photo", systemImage: "photo") { isChoosingPhoto = true }
                    if UIImagePickerController.isSourceTypeAvailable(.camera) { Button("Camera", systemImage: "camera") { adding = .camera } }
                    if VNDocumentCameraViewController.isSupported { Button("Scan", systemImage: "doc.viewfinder") { adding = .scan } }
                    Button("File", systemImage: "paperclip") { isChoosingFile = true }
                    Divider()
                    Button("Table", systemImage: "tablecells") {
                        parts.append(Part(blocks: .table([["", ""], ["", ""]]))); parts.append(Part(blocks: .lines([NoteLine()]))); changed()
                    }
                    Button("Draw", systemImage: "pencil.tip.crop.circle") { startDrawing() }
                    if note?.sketch != nil {
                        Button("Remove the drawing", systemImage: "eraser", role: .destructive) {
                            note?.sketch = nil; changed()
                        }
                    }
                    Divider()
                    ShareLink(item: "\(note?.title ?? "")\n\(NoteText.plain(note?.body ?? ""))")
                    Button("Delete", systemImage: "trash", role: .destructive) { isAsking = true }
                }
                .disabled(note == nil || isUploading)
            }
        }
    }

    private var tools: some View {
        HStack(spacing: 2) {
            ScrollView(.horizontal) {
                HStack(spacing: 2) {
                    tool("Heading", "textformat.size", desk.kind == .heading) { desk.writer?.turn(into: .heading) }
                    tool("Bold", "bold", desk.isBold) { desk.writer?.mark(NoteLook.bold) }
                    tool("Italic", "italic", desk.isItalic) { desk.writer?.mark(NoteLook.italic) }
                    tool("Underline", "underline", desk.isUnderlined) { desk.writer?.mark(NoteLook.underlined) }
                    tool("Checklist", "checklist", [.check(true), .check(false)].contains(desk.kind)) { desk.writer?.turn(into: .check(false)) }
                    tool("Bulleted list", "list.bullet", desk.kind == .bullet) { desk.writer?.turn(into: .bullet) }
                    tool("Numbered list", "list.number", desk.kind == .number) { desk.writer?.turn(into: .number) }
                    tool("Undo", "arrow.uturn.backward", false) { desk.writer?.undo() }
                }
            }
            .scrollIndicators(.hidden)
            tool("Close the keyboard", "keyboard.chevron.compact.down", false) { desk.writer?.close() }
        }
        .padding(5).glassEffect(.regular, in: .capsule).padding(.horizontal, 12).padding(.bottom, 8)
    }

    private func tool(_ name: String, _ icon: String, _ isOn: Bool, _ press: @escaping () -> Void) -> some View {
        Button(name, systemImage: icon, action: press).labelStyle(.iconOnly).font(.system(size: 17, weight: .medium)).foregroundStyle(isOn ? Look.onCream : .white).frame(
            width: 42, height: 42
        ).background { if isOn { Circle().fill(Look.cream) } }.contentShape(.circle).buttonStyle(.plain).accessibilityAddTraits(isOn ? .isSelected : [])
    }

    // MARK: Changing and saving

    private func open() async {
        guard let id else {
            note = Note()
            fill()
            isTitle = true
            return
        }
        do {
            guard let found = try await person.workspace.notes().first(where: { $0.id == id }) else { problem = "It was deleted on another device."; return }
            (note, problem) = (found, nil)
            fill()
        } catch is CancellationError {} catch { problem = error.localizedDescription }
    }

    private func fill() {
        var parts: [Part] = [], lines: [NoteLine] = []
        for block in NoteText.blocks(note?.body ?? "") {
            switch block {
            case .line(let line): lines.append(line)
            case .table(let rows):
                if !lines.isEmpty { parts.append(Part(blocks: .lines(lines))) }
                parts.append(Part(blocks: .table(rows)))
                lines = []
            }
        }
        // There is always a line to write in after a table.
        parts.append(Part(blocks: .lines(lines.isEmpty ? [NoteLine()] : lines)))
        self.parts = parts
    }

    private func set(_ id: UUID, _ blocks: Part.Blocks) {
        guard let place = parts.firstIndex(where: { $0.id == id }) else { return }
        parts[place].blocks = blocks
        changed()
    }

    private func remove(_ id: UUID) {
        parts.removeAll { $0.id == id }
        changed()
    }

    /// Saves shortly after the last letter.
    private func changed() {
        note?.body = NoteText.body(
            parts.flatMap { part -> [NoteBlock] in
                switch part.blocks {
                case .lines(let lines): lines.map(NoteBlock.line)
                case .table(let rows): [.table(rows)]
                }
            })
        note?.touch()
        state = .writing
        waiting?.cancel()
        waiting = Task {
            try? await Task.sleep(for: .seconds(1.5))
            if !Task.isCancelled { await save() }
        }
    }

    private func save() async {
        guard case .writing = state, let note else { return }
        state = .saving
        do {
            _ = try await person.workspace.save(note)
            if case .saving = state { state = .saved }
        } catch {
            state = .failed(error.localizedDescription)
            person.tell("The note is not saved. \(error.localizedDescription)", isProblem: true)
        }
    }

    private func delete() async {
        waiting?.cancel()
        state = .saved
        guard let note else { return }
        do {
            _ = try await person.workspace.deleteNote(note.id)
            person.tell("The note is deleted.")
            dismiss()
        } catch { person.tell(error.localizedDescription, isProblem: true) }
    }

    // MARK: Files and drawing

    private func upload(_ data: Data, _ name: String, _ type: String) async {
        guard data.count <= 10 * 1024 * 1024 else { return person.tell("A file can be 10 MB at most.", isProblem: true) }
        guard (note?.files.count ?? 0) < 50 else { return person.tell("This note already has 50 files.", isProblem: true) }
        isUploading = true
        defer { isUploading = false }
        do {
            let file = try await person.workspace.addNoteFile(data, named: name, type: type)
            note?.files.append(file)
            changed()
        } catch { person.tell(error.localizedDescription, isProblem: true) }
    }

    private func fetch(_ file: Note.File) {
        Task {
            do { previewed = try await Downloads.file(AppModel.site.appending(path: "clients-calendar/workspace/note-attachments/\(file.id)"), named: file.name) } catch {
                person.tell("This file could not be opened.", isProblem: true)
            }
        }
    }

    private func startDrawing() {
        desk.writer?.close()
        canvas = PKCanvasView()
        isDrawing = true
    }

    /// The new strokes go onto the old drawing, as one picture that every device shows.
    private func keepDrawing() {
        isDrawing = false
        guard !canvas.drawing.strokes.isEmpty, boardSize.width > 0 else { return }
        let old = note?.sketch.flatMap(UIImage.init),
            size = CGSize(width: boardSize.width, height: max(boardSize.height, old.map { $0.size.height * boardSize.width / $0.size.width } ?? 0))
        let format = UIGraphicsImageRendererFormat()
        (format.scale, format.opaque) = (2, false)
        let picture = UIGraphicsImageRenderer(size: size, format: format).image { _ in
            if let old { old.draw(in: CGRect(x: 0, y: 0, width: size.width, height: old.size.height * size.width / old.size.width)) }
            UITraitCollection(userInterfaceStyle: .dark).performAsCurrent { canvas.drawing.image(from: CGRect(origin: .zero, size: size), scale: 2).draw(at: .zero) }
        }
        // The server takes one and a half million letters for a drawing.
        guard let png = picture.pngData(), png.count < 1_100_000 else { return person.tell("This drawing is too large to save.", isProblem: true) }
        note?.sketch = png
        changed()
    }
}

/// A small table whose cells are written in place.
private struct NoteTable: View {
    @State var rows: [[String]]
    var change: ([[String]]) -> Void
    var remove: () -> Void

    var body: some View {
        VStack(alignment: .trailing, spacing: 6) {
            ScrollView(.horizontal) {
                Grid(horizontalSpacing: 0, verticalSpacing: 0) {
                    ForEach(rows.indices, id: \.self) { row in
                        GridRow {
                            ForEach(rows[row].indices, id: \.self) { column in
                                TextField(
                                    "",
                                    text: Binding {
                                        row < rows.count && column < rows[row].count ? rows[row][column] : ""
                                    } set: {
                                        if row < rows.count, column < rows[row].count { rows[row][column] = $0; change(rows) }
                                    }, axis: .vertical
                                )
                                .font(.text).padding(10).frame(minWidth: 110, minHeight: 44, alignment: .topLeading).border(.white.opacity(0.14), width: 0.5)
                            }
                        }
                    }
                }
                .clipShape(.rect(cornerRadius: 10))
            }
            .scrollBounceBehavior(.basedOnSize, axes: .horizontal)
            Menu("Table", systemImage: "ellipsis.circle") {
                Button("Add a row", systemImage: "plus") {
                    rows.append(Array(repeating: "", count: rows.first?.count ?? 1)); change(rows)
                }.disabled(rows.count >= 20)
                Button("Add a column", systemImage: "plus") {
                    rows = rows.map { $0 + [""] }; change(rows)
                }.disabled((rows.first?.count ?? 0) >= 10)
                if rows.count > 1 {
                    Button("Remove the last row", systemImage: "minus") {
                        rows.removeLast(); change(rows)
                    }
                }
                if (rows.first?.count ?? 0) > 1 {
                    Button("Remove the last column", systemImage: "minus") {
                        rows = rows.map { Array($0.dropLast()) }; change(rows)
                    }
                }
                Button("Remove the table", systemImage: "trash", role: .destructive, action: remove)
            }
            .labelStyle(.iconOnly).foregroundStyle(Look.quiet)
        }
    }
}

private struct DrawingBoard: UIViewRepresentable {
    var canvas: PKCanvasView

    final class Helper {
        let tools = PKToolPicker(toolItems: [
            PKToolPickerInkingItem(type: .pen, color: NoteLook.cream, width: 4), PKToolPickerInkingItem(type: .marker), PKToolPickerInkingItem(type: .pencil),
            PKToolPickerEraserItem(type: .vector), PKToolPickerLassoItem(), PKToolPickerRulerItem()
        ])
    }
    func makeCoordinator() -> Helper { Helper() }

    func makeUIView(context: Context) -> PKCanvasView {
        canvas.backgroundColor = .clear
        canvas.isOpaque = false
        canvas.drawingPolicy = .anyInput
        canvas.overrideUserInterfaceStyle = .dark
        canvas.tool = PKInkingTool(.pen, color: NoteLook.cream, width: 4)
        context.coordinator.tools.colorUserInterfaceStyle = .dark
        context.coordinator.tools.setVisible(true, forFirstResponder: canvas)
        context.coordinator.tools.addObserver(canvas)
        Task { canvas.becomeFirstResponder() }
        return canvas
    }
    func updateUIView(_ canvas: PKCanvasView, context: Context) {}
}

/// The phone's own scanner. All pages become one PDF.
struct ScanView: UIViewControllerRepresentable {
    var finish: (Data?) -> Void

    final class Helper: NSObject, VNDocumentCameraViewControllerDelegate {
        var finish: (Data?) -> Void
        init(_ finish: @escaping (Data?) -> Void) { self.finish = finish }
        func documentCameraViewController(_ camera: VNDocumentCameraViewController, didFinishWith scan: VNDocumentCameraScan) {
            let pages = (0 ..< scan.pageCount).map { scan.imageOfPage(at: $0).fitted(1800) }
            finish(
                UIGraphicsPDFRenderer(bounds: CGRect(x: 0, y: 0, width: 595, height: 842)).pdfData { file in
                    for page in pages {
                        let share = min(595 / page.size.width, 842 / page.size.height), size = CGSize(width: page.size.width * share, height: page.size.height * share)
                        file.beginPage()
                        page.draw(in: CGRect(x: (595 - size.width) / 2, y: (842 - size.height) / 2, width: size.width, height: size.height))
                    }
                })
        }
        func documentCameraViewControllerDidCancel(_ camera: VNDocumentCameraViewController) { finish(nil) }
        func documentCameraViewController(_ camera: VNDocumentCameraViewController, didFailWithError error: any Error) { finish(nil) }
    }

    func makeCoordinator() -> Helper { Helper(finish) }
    func makeUIViewController(context: Context) -> VNDocumentCameraViewController {
        let camera = VNDocumentCameraViewController()
        camera.delegate = context.coordinator
        return camera
    }
    func updateUIViewController(_ camera: VNDocumentCameraViewController, context: Context) {}
}
