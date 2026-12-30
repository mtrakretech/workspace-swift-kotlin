import CoreText
import SwiftUI
import UniformTypeIdentifiers
import WorkspaceCore

/// Font: gives font files new names, shows them with the person's own words, and keeps them for the team.
struct FontStudioView: View {
    struct Item: Identifiable {
        let id = UUID()
        var name: String
        var original: Data
        var edited: Data
        var before: Data?
        var problem: String?
        var isChosen = true
        var isChanged: Bool { edited != original }
    }

    @Environment(SignedIn.self) private var person
    @State private var items: [Item] = []
    @State private var names: [Int: String] = [:]
    @State private var words = "The quick brown fox, مرحبا بالعالم"
    @State private var size = 34.0
    @State private var readsFromRight = false
    @State private var isImporting = false
    @State private var isBusy = false
    @State private var allNames = false
    @State private var library: Remote<[SharedFont]>?
    @State private var presetName = ""
    @State private var isNaming = false
    @AppStorage("font-presets") private var savedPresets = Data()

    private var chosen: [Item] { items.filter(\.isChosen) }
    private var presets: [String: [Int: String]] { (try? JSONDecoder().decode([String: [Int: String]].self, from: savedPresets)) ?? [:] }

    var body: some View {
        Form {
            files
            if !items.isEmpty { rename; preview }
            shared
        }
        .font(.text).scrollContentBackground(.hidden).scrollDismissesKeyboard(.interactively)
        .navigationTitle("Font").navigationBarTitleDisplayMode(.inline)
        .toolbar { ToolbarItem(placement: .topBarTrailing) { if isBusy { ProgressView() } else { Button("Add fonts", systemImage: "plus") { isImporting = true } } } }
        .fileImporter(
            isPresented: $isImporting, allowedContentTypes: [.font, .zip] + ["ttf", "otf", "woff", "woff2", "ttc", "otc"].compactMap { UTType(filenameExtension: $0) },
            allowsMultipleSelection: true
        ) { add($0) }
        .task {
            if library == nil { let workspace = person.workspace; library = Remote(person.app) { try await workspace.sharedFonts() } }
            await library?.refresh()
        }
        .alert("Name for this preset", isPresented: $isNaming) {
            TextField("Like “Viola 2027”", text: $presetName)
            Button("Save") { keepPreset() }
            Button("Cancel", role: .cancel) {}
        }
    }

    // MARK: The files

    private var files: some View {
        Section {
            if items.isEmpty {
                Button {
                    isImporting = true
                } label: {
                    VStack(spacing: 10) {
                        Image(systemName: "textformat").font(.system(size: 30)).foregroundStyle(Look.cream)
                        Text("Add fonts or a ZIP").font(.title)
                        Text("TTF and OTF files can get new names. Your own files stay as they are.").font(.note).foregroundStyle(Look.quiet).multilineTextAlignment(.center)
                    }
                    .frame(maxWidth: .infinity).padding(.vertical, 22)
                }
                .buttonStyle(.plain)
            }
            ForEach($items) { $item in
                VStack(alignment: .leading, spacing: 6) {
                    HStack(spacing: 12) {
                        Button("Choose \(item.name)", systemImage: item.isChosen ? "checkmark.circle.fill" : "circle") { item.isChosen.toggle() }.labelStyle(.iconOnly).buttonStyle(
                            .plain
                        ).font(.system(size: 22)).foregroundStyle(item.isChosen ? Look.cream : Look.faint).accessibilityAddTraits(item.isChosen ? .isSelected : [])
                        TextField("File name", text: $item.name).textInputAutocapitalization(.never).autocorrectionDisabled()
                        if item.isChanged { Tag(text: "Renamed", tint: Look.done) }
                        FileOut(name: item.name, data: item.edited)
                    }
                    if let problem = item.problem { Text(problem).font(.small).foregroundStyle(Look.design) }
                }
            }
            .onDelete { items.remove(atOffsets: $0) }
            if !items.isEmpty {
                HStack(spacing: 9) {
                    ShareFileButton(title: "ZIP", icon: "square.and.arrow.up") {
                        Paper.file(ZipFile.make(chosen.map { (FontFile.safe($0.name), $0.edited) }), named: "viola-fonts.zip")
                    }
                    QuietButton(title: "Keep for the team", icon: "person.2") { share() }
                }
                .disabled(chosen.isEmpty || isBusy).listRowInsets(EdgeInsets(top: 10, leading: 0, bottom: 10, trailing: 0)).listRowBackground(Color.clear)
            }
        } header: {
            if !items.isEmpty {
                HStack {
                    Text(chosen.count == items.count ? "\(items.count) \(items.count == 1 ? "font" : "fonts")" : "\(chosen.count) of \(items.count) chosen"); Spacer();
                    Button(chosen.count == items.count ? "Choose none" : "Choose all") {
                        let all = chosen.count < items.count; for one in items.indices { items[one].isChosen = all }
                    }.font(.small)
                }
            }
        }
    }

    private var rename: some View {
        Section {
            ForEach(allNames ? FontFile.names : Array(FontFile.names.prefix(4)), id: \.id) { name in
                LabeledContent(name.title) {
                    TextField(
                        "Stays",
                        text: Binding {
                            names[name.id] ?? ""
                        } set: {
                            names[name.id] = $0.isEmpty ? nil : $0
                        }
                    ).multilineTextAlignment(.trailing).autocorrectionDisabled()
                }
            }
            Button(allNames ? "Show fewer names" : "Show all \(FontFile.names.count) names") { withAnimation { allNames.toggle() } }
            HStack(spacing: 9) {
                MainButton(title: "Rename") { apply() }
                if chosen.contains(where: { $0.before != nil }) {
                    QuietButton(title: "Undo") {
                        for one in items.indices where items[one].isChosen {
                            if let before = items[one].before { (items[one].edited, items[one].before, items[one].problem) = (before, nil, nil) }
                        }
                    }
                }
            }
            .listRowInsets(EdgeInsets(top: 10, leading: 0, bottom: 10, trailing: 0)).listRowBackground(Color.clear)
            Menu {
                ForEach(presets.keys.sorted(), id: \.self) { name in
                    Button(name) {
                        names = presets[name] ?? [:]; allNames = true
                    }
                }
                if !names.isEmpty {
                    Button("Keep these names as a preset", systemImage: "plus") {
                        presetName = ""; isNaming = true
                    }
                }
                if !presets.isEmpty {
                    Menu("Delete a preset", systemImage: "trash") {
                        ForEach(presets.keys.sorted(), id: \.self) { name in
                            Button(name, role: .destructive) {
                                var all = presets; all[name] = nil; savedPresets = (try? JSONEncoder().encode(all)) ?? Data()
                            }
                        }
                    }
                }
            } label: {
                Label("Presets", systemImage: "bookmark")
            }
            .disabled(presets.isEmpty && names.isEmpty)
        } header: {
            Text("New names")
        } footer: {
            Text("Only the names that you fill in change, in every language of the font, for the chosen fonts.")
        }
    }

    private var preview: some View {
        Section("Try it") {
            if let item = chosen.first ?? items.first {
                Text(words).font(FontTry.font(item.edited, size)).frame(maxWidth: .infinity, alignment: readsFromRight ? .trailing : .leading).multilineTextAlignment(
                    readsFromRight ? .trailing : .leading
                ).padding(.vertical, 10)
                Text(item.name).font(.small).foregroundStyle(Look.faint)
            }
            TextField("Your words", text: $words, axis: .vertical).lineLimit(1 ... 4)
            HStack {
                Text("Size").font(.note).foregroundStyle(Look.quiet); Slider(value: $size, in: 12 ... 100) { Text("Size") }.tint(Look.cream);
                Text("\(Int(size))").font(.note).monospacedDigit().frame(width: 34, alignment: .trailing)
            }
            Toggle("From right to left", isOn: $readsFromRight).tint(Look.gold)
        }
    }

    private var shared: some View {
        Section("The team's fonts") {
            if let fonts = library?.value {
                if fonts.isEmpty { Text("No fonts are kept yet.").foregroundStyle(Look.quiet) }
                ForEach(fonts) { font in
                    HStack {
                        Text(font.name).lineLimit(1)
                        Spacer()
                        Menu("Get \(font.name)", systemImage: "arrow.down.circle") {
                            Button("Renamed font") { fetch(font, isEdited: true) }; Button("Original") { fetch(font, isEdited: false) }
                        }.labelStyle(.iconOnly)
                    }
                }
            } else if let problem = library?.error {
                Text(problem).foregroundStyle(Look.late)
            } else {
                ProgressView().frame(maxWidth: .infinity)
            }
        }
        .appSheet(item: $fetched) { ShareSheet(items: [$0.id]).presentationDetents([.medium, .large]).ignoresSafeArea() }
    }
    @State private var fetched: ShareFileButton.SharedFile?

    // MARK: Work

    private func add(_ result: Result<[URL], any Error>) {
        guard case .success(let places) = result else { return }
        var files: [(name: String, data: Data)] = []
        for place in places {
            let isOpen = place.startAccessingSecurityScopedResource()
            defer { if isOpen { place.stopAccessingSecurityScopedResource() } }
            if let data = try? Data(contentsOf: place) { files.append((place.lastPathComponent, data)) }
        }
        isBusy = true
        Task {
            do {
                let found = try await Self.fonts(in: files)
                withAnimation { items += found.map { Item(name: FontFile.safe($0.name), original: $0.data, edited: $0.data) } }
                if found.isEmpty { person.tell("There are no fonts in these files.", isProblem: true) }
            } catch { person.tell(error.localizedDescription, isProblem: true) }
            isBusy = false
        }
    }

    @concurrent private static func fonts(in files: [(name: String, data: Data)]) async throws -> [(name: String, data: Data)] {
        func isFont(_ name: String) -> Bool { ["ttf", "otf", "woff", "woff2", "ttc", "otc", "eot"].contains((name as NSString).pathExtension.lowercased()) }
        let found = try files.flatMap { file in
            (file.name as NSString).pathExtension.lowercased() == "zip"
                ? try ZipFile.read(file.data, most: 100 << 20, wants: isFont) { try ($0 as NSData).decompressed(using: .zlib) as Data } : isFont(file.name) ? [file] : []
        }
        if let big = found.first(where: { $0.data.count > 20 << 20 }) { throw FontFile.Problem(errorDescription: "\(big.name) is over 20 MB.") }
        guard found.count <= 100 else { throw FontFile.Problem(errorDescription: "A ZIP can bring 100 fonts at a time.") }
        return found
    }

    private func apply() {
        let wanted = names.compactMapValues {
            let plain = $0.trimmingCharacters(in: .whitespaces); return plain.isEmpty ? nil : plain
        }
        if let problem = FontFile.problem(wanted) { return person.tell(problem, isProblem: true) }
        guard !chosen.isEmpty else { return person.tell("Choose the fonts first.", isProblem: true) }
        var worked = 0
        for one in items.indices where items[one].isChosen {
            do {
                let next = try FontFile.rename(items[one].edited, wanted)
                (items[one].before, items[one].edited, items[one].problem) = (items[one].edited, next, nil)
                worked += 1
            } catch { items[one].problem = error.localizedDescription }
        }
        if worked > 0 {
            person.tell(worked == 1 ? "1 font has its new names." : "\(worked) fonts have their new names.")
        } else {
            person.tell("None of the chosen fonts could be renamed.", isProblem: true)
        }
    }

    private func keepPreset() {
        let name = presetName.trimmingCharacters(in: .whitespaces)
        guard !name.isEmpty else { return }
        var all = presets
        all[name] = names
        savedPresets = (try? JSONEncoder().encode(all)) ?? savedPresets
    }

    private func share() {
        let fonts = chosen
        isBusy = true
        Task {
            await person.change(fonts.count == 1 ? "The font is kept for the team." : "\(fonts.count) fonts are kept for the team.") {
                for font in fonts { try await person.workspace.shareFont(FontFile.safe(font.name), original: font.original, edited: font.edited) }
            }
            await library?.refresh()
            isBusy = false
        }
    }

    private func fetch(_ font: SharedFont, isEdited: Bool) {
        Task {
            do { fetched = ShareFileButton.SharedFile(id: try await Downloads.file(person.workspace.sharedFont(font, isEdited: isEdited), named: font.name)) } catch {
                person.tell("This font could not be loaded.", isProblem: true)
            }
        }
    }
}

private struct FileOut: View {
    var name: String
    var data: Data
    @State private var file: ShareFileButton.SharedFile?
    var body: some View {
        Button("Share \(name)", systemImage: "square.and.arrow.up") { file = Paper.file(data, named: FontFile.safe(name)).map(ShareFileButton.SharedFile.init) }.labelStyle(
            .iconOnly
        ).buttonStyle(.plain).foregroundStyle(Look.cream)
            .appSheet(item: $file) { ShareSheet(items: [$0.id]).presentationDetents([.medium, .large]).ignoresSafeArea() }
    }
}

/// Fonts from their files, without installing them.
private enum FontTry {
    private static var made: (data: Data, font: CTFontDescriptor)?
    static func font(_ data: Data, _ size: Double) -> Font {
        if made?.data != data { made = CTFontManagerCreateFontDescriptorFromData(data as CFData).map { (data, $0) } }
        guard let made else { return .system(size: size) }
        return Font(CTFontCreateWithFontDescriptor(made.font, size, nil))
    }
}
