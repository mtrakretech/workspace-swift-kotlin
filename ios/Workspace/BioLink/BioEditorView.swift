import SwiftUI
import WorkspaceCore

/// One bio page: what it says and how it looks, with the page itself beside it.
struct BioEditorView: View {
    var slug: String
    @Environment(SignedIn.self) private var person
    @State private var isPreviewing = false
    @State private var isCoding = false
    @State private var showsPage = true
    @State private var isTyping = false

    private var editor: BioEditor { person.bio.editor(slug) }
    private var link: URL { BioSummary.link(slug, editor.page.address, person.workspace.site) }

    var body: some View {
        Group {
            if editor.isLoaded {
                GeometryReader { room in
                    if room.size.width > 760 {
                        HStack(spacing: 0) {
                            settings; ScrollView { small(340).padding(20) }.frame(width: 380)
                        }
                    } else {
                        VStack(spacing: 0) {
                            if showsPage, !isTyping { strip(room.size.height).transition(.move(edge: .top).combined(with: .opacity)) }
                            settings
                        }
                    }
                }
            } else if let problem = editor.problem {
                Quiet(icon: "wifi.slash", title: "This page could not be loaded", words: problem) { Task { await editor.load() } }.frame(maxHeight: .infinity)
            } else {
                ProgressView().controlSize(.large).frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        .navigationTitle(editor.isLoaded ? editor.page.title : "Bio page").navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) { SaveMark(editor: editor) }
            ToolbarItem(placement: .topBarTrailing) {
                Menu("Page", systemImage: "ellipsis") {
                    Button("Open the preview", systemImage: "iphone") { isPreviewing = true }
                    ShareLink("Share", item: link)
                    Button("Copy link", systemImage: "doc.on.doc") {
                        UIPasteboard.general.url = link; person.tell("Link copied.")
                    }
                    Button("QR code", systemImage: "qrcode") { isCoding = true }
                    Button(showsPage ? "Hide the small page" : "Show the small page", systemImage: "rectangle.tophalf.inset.filled") {
                        withAnimation(.snappy) { showsPage.toggle() }
                    }
                }
                .disabled(!editor.isLoaded)
            }
        }
        .task(id: person.moves(of: ["bio"])) {
            await editor.load(); await BioFonts.shared.fetch(for: editor.page, person.workspace)
        }
        .onDisappear { editor.save() }
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillShowNotification)) { _ in withAnimation(.snappy) { isTyping = true } }
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillHideNotification)) { _ in withAnimation(.snappy) { isTyping = false } }
        .appCover(isPresented: $isPreviewing) { BioPreview(page: editor.page) }
        .appSheet(isPresented: $isCoding) {
            QRSheet(title: editor.page.title, slug: slug, address: link, photo: editor.page.photo, text: editor.page[.text], panel: editor.page[.panel])
        }
    }

    private func small(_ width: CGFloat) -> some View {
        Button {
            isPreviewing = true
        } label: {
            SmallBioPage(page: editor.page, width: width).clipShape(.rect(cornerRadius: 26)).overlay { RoundedRectangle(cornerRadius: 26).strokeBorder(Look.line) }
        }
        .buttonStyle(.press).accessibilityLabel("Open the preview")
    }

    /// The page above the settings. It scrolls on its own, so any part of it can stand beside its setting.
    private func strip(_ height: CGFloat) -> some View {
        ScrollView { small(212).padding(.vertical, 12).frame(maxWidth: .infinity) }.scrollIndicators(.hidden).frame(height: max(170, min(300, height * 0.36))).background(
            Look.raisedLow
        )
        .overlay(alignment: .bottom) { Look.line.frame(height: 0.5) }
    }

    private var settings: some View {
        Form {
            switch editor.part {
            case .profile: BioProfileRows(editor: editor)
            case .links: BioLinkRows(editor: editor)
            case .looks: BioLookRows(editor: editor)
            case .numbers: BioNumberRows(editor: editor)
            case .sharing: BioSharingRows(editor: editor)
            case .more: BioMoreRows(editor: editor)
            }
        }
        .id(editor.part).font(.text).scrollContentBackground(.hidden).scrollDismissesKeyboard(.interactively)
        .safeAreaInset(edge: .top, spacing: 0) {
            Choices(
                all: BioEditor.Part.allCases.map { ($0, $0.rawValue) },
                chosen: Binding {
                    editor.part
                } set: {
                    editor.part = $0
                }
            ).padding(.horizontal, 16).padding(.vertical, 8)
        }
    }
}

/// Says whether the last change has reached the server.
private struct SaveMark: View {
    var editor: BioEditor
    @State private var isShown = false

    var body: some View {
        switch editor.state {
        case .saved: Image(systemName: "checkmark").foregroundStyle(Look.done).accessibilityLabel("All changes are saved")
        case .waiting, .saving: ProgressView().accessibilityLabel("Saving")
        case .failed(let problem):
            Button("Not saved", systemImage: "exclamationmark.triangle.fill") { isShown = true }.foregroundStyle(Look.late)
                .alert("Not saved yet", isPresented: $isShown) {
                    Button("Try again") { editor.save() }; Button("Close", role: .cancel) {}
                } message: {
                    Text(problem)
                }
        }
    }
}

/// The page as big as the screen, as on a visitor's phone or computer.
struct BioPreview: View {
    var page: BioPage
    @Environment(\.dismiss) private var dismiss
    @State private var screen = BioPageLook.Screen.phone

    var body: some View {
        GeometryReader { room in
            let height = room.size.height + room.safeAreaInsets.top + room.safeAreaInsets.bottom
            ScrollView([.vertical]) {
                if screen == .phone {
                    BioPageLook(page: page, height: height).frame(maxWidth: 480).padding(.top, room.safeAreaInsets.top)
                } else {
                    SmallBioPage(page: page, screen: .computer, width: room.size.width).padding(.top, room.safeAreaInsets.top)
                }
            }
            .frame(maxWidth: .infinity).background(Color(bio: page[screen == .phone ? .panel : .page])).ignoresSafeArea()
        }
        .overlay(alignment: .bottom) {
            HStack(spacing: 10) {
                Picker("Screen", selection: $screen) { ForEach(BioPageLook.Screen.allCases) { Text($0.rawValue).tag($0) } }.pickerStyle(.segmented).frame(width: 200)
                Button("Close", systemImage: "xmark") { dismiss() }.labelStyle(.iconOnly).foregroundStyle(.white).frame(width: 40, height: 40)
            }
            .padding(8).glassEffect(.regular.tint(.black.opacity(0.5)), in: .capsule).padding(.bottom, 8)
        }
        .swipesBack { dismiss() }
    }
}

/// A picture on the page: from the phone's photos or files, or a client's logo.
struct BioPictureMenu: View {
    var title: String
    var use: LogoArt.Use
    var editor: BioEditor
    @Binding var place: String
    @Environment(SignedIn.self) private var person
    @State private var source: Source?
    @State private var isBusy = false
    @State private var problem: String?

    private enum Source: Identifiable { case files, photos, client; var id: Self { self } }

    var body: some View {
        Menu {
            Button("Photos", systemImage: "photo") { source = .photos }
            Button("Files", systemImage: "folder") { source = .files }
            Button("Client's logo", systemImage: "person.crop.square") { source = .client }
            if !place.isEmpty { Button("Remove", systemImage: "trash", role: .destructive) { place = "" } }
        } label: {
            HStack {
                Text(title); if isBusy { ProgressView() }
            }
        }
        .foregroundStyle(Look.cream).disabled(isBusy)
        .modifier(
            PicturePick(
                isPhotos: Binding {
                    source == .photos
                } set: {
                    if !$0, source == .photos { source = nil }
                },
                isFiles: Binding {
                    source == .files
                } set: {
                    if !$0, source == .files { source = nil }
                }, take: send)
        )
        .appSheet(
            isPresented: Binding {
                source == .client
            } set: {
                if !$0, source == .client { source = nil }
            }
        ) { ClientLogoSheet(use: use, page: editor.page) { place = $0 } }
        if let problem { Text(problem).font(.note).foregroundStyle(Look.late) }
    }

    private func send(_ data: Data, _ name: String, _ type: String) {
        guard data.count <= 10 << 20 else { problem = "The picture must be 10 MB or smaller."; return }
        (isBusy, problem) = (true, nil)
        Task {
            do { place = try await person.workspace.addBioPicture(data, named: name, type: type) } catch { problem = error.localizedDescription }
            isBusy = false
        }
    }
}
