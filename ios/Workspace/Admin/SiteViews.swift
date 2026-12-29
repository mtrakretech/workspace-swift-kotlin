import SwiftUI
import WorkspaceCore

/// SEO: what the workspace's own website says in a browser tab and when its link is sent.
struct SiteWordsView: View {
    @Environment(SignedIn.self) private var person
    @State private var words: SiteWords?
    @State private var saved: SiteWords?
    @State private var icon: Upload?
    @State private var image: Upload?
    @State private var problem: String?
    @State private var isBusy = false

    var body: some View {
        Form {
            if let problem { Label(problem, systemImage: "exclamationmark.circle").font(.note).foregroundStyle(Look.late) }
            if let now = words {
                let bind = Binding {
                    words ?? now
                } set: {
                    words = $0
                }
                Section {
                    VStack(alignment: .leading, spacing: 0) {
                        Color(bio: now.colour).aspectRatio(1200 / 630, contentMode: .fit).overlay { SitePictureView(upload: image, address: now.image) }.clipped()
                        HStack(spacing: 10) {
                            SitePictureView(upload: icon, address: now.icon).frame(width: 26, height: 26).clipShape(.rect(cornerRadius: 6));
                            VStack(alignment: .leading, spacing: 2) {
                                Text(now.title).font(.strong).lineLimit(1); Text(now.about.ifEmpty("No description yet")).font(.small).foregroundStyle(Look.quiet).lineLimit(2)
                            }
                        }.padding(14)
                    }
                    .listRowInsets(EdgeInsets())
                } footer: {
                    Text("How a link to the workspace looks when somebody sends it.")
                }
                Section("Words") {
                    TextField("Title", text: bind.title.limited(to: 120)).named("Title")
                    TextField("Description", text: bind.about.limited(to: 500), axis: .vertical).lineLimit(2 ... 6).named("Description")
                    TextField("For people who cannot see it", text: bind.imageWords.limited(to: 300)).named("What the share picture shows")
                    TextField("https://", text: bind.address).keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled().named("Main address")
                }
                Section("Pictures") {
                    PictureChoice(title: "Tab icon", side: 512) { icon = $0 }
                    PictureChoice(title: "Share picture", side: 1600) { image = $0 }
                    ColourRow(title: "Colour of the browser", colour: bind.colour)
                }
                Section { Toggle("Search engines may show it", isOn: bind.isFound).tint(Look.gold) }
            } else if problem == nil {
                ProgressView().frame(maxWidth: .infinity)
            }
        }
        .font(.text).scrollContentBackground(.hidden).scrollDismissesKeyboard(.interactively)
        .navigationTitle("SEO Viola").navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .confirmationAction) {
                if isBusy { ProgressView() } else { Button("Save") { save() }.disabled(words == nil || (words == saved && icon == nil && image == nil)) }
            }
        }
        .task { if words == nil { do { words = try await person.workspace.siteWords(); saved = words } catch { problem = error.localizedDescription } } }
    }

    private func save() {
        guard let words else { return }
        if words.title.trimmingCharacters(in: .whitespaces).isEmpty { problem = "Write a title."; return }
        (isBusy, problem) = (true, nil)
        Task {
            do {
                let now = try await person.workspace.saveSiteWords(words, icon: icon, image: image)
                (self.words, saved, icon, image) = (now, now, nil, nil)
                person.tell("The website's words are saved.")
            } catch { problem = error.localizedDescription }
            isBusy = false
        }
    }
}

private struct SitePictureView: View {
    var upload: Upload?
    var address: String
    @State private var picture: UIImage?
    var body: some View {
        ZStack {
            if let shown = upload.flatMap({ UIImage(data: $0.data) }) ?? picture {
                Image(uiImage: shown).resizable().scaledToFill()
            } else {
                Image(systemName: "photo").foregroundStyle(Look.faint)
            }
        }
        .task(id: address) { picture = await Pictures.shared.picture(address, side: 900) }
    }
}

private struct PictureChoice: View {
    var title: String
    var side: CGFloat
    var take: (Upload) -> Void
    @State private var isPhotos = false
    @State private var isFiles = false
    var body: some View {
        Menu("Change the \(title.lowercased())") {
            Button("Photos", systemImage: "photo") { isPhotos = true }; Button("Files", systemImage: "folder") { isFiles = true }
        }.foregroundStyle(Look.cream)
            .modifier(
                PicturePick(isPhotos: $isPhotos, isFiles: $isFiles) { data, _, type in
                    guard let image = UIImage(data: data)?.fitted(side) else { return }
                    if type == "image/png", let png = image.pngData(), png.count < 2 << 20 {
                        take(Upload(name: "picture.png", type: "image/png", data: png))
                    } else if let jpeg = image.jpegData(compressionQuality: 0.88) {
                        take(Upload(name: "picture.jpg", type: "image/jpeg", data: jpeg))
                    }
                })
    }
}

/// Storage: what this phone keeps, and for an administrator what the server keeps.
struct StorageView: View {
    @Environment(SignedIn.self) private var person
    @State private var report: StorageReport?
    @State private var problem: String?
    @State private var kept = 0

    var body: some View {
        List {
            Section {
                LabeledContent("Pictures and answers", value: Int64(kept).formatted(.byteCount(style: .file)))
                Button("Clear it") {
                    Pictures.shared.clear(); URLCache.shared.removeAllCachedResponses();
                    Task {
                        try? await Task.sleep(for: .seconds(0.5)); kept = Self.size(); person.tell("This phone's storage is cleared.")
                    }
                }.disabled(kept == 0)
            } header: {
                Text("On this phone")
            } footer: {
                Text("Only copies, so screens open fast. They come back when you need them.")
            }
            if person.access.isAdmin {
                Section {
                    if let report {
                        let most = max(1, report.rows.compactMap(\.bytes).max() ?? 1)
                        ForEach(report.rows) { row in
                            VStack(alignment: .leading, spacing: 7) {
                                HStack {
                                    Text(row.label.replacingOccurrences(of: " Calendar", with: "")); Spacer();
                                    Text(row.bytes.map { Int64($0).formatted(.byteCount(style: .file)) } ?? "Unknown").font(.strong).monospacedDigit()
                                }
                                if let bytes = row.bytes {
                                    Capsule().fill(Look.inset).frame(height: 6).overlay {
                                        GeometryReader { room in Capsule().fill(Look.cream).frame(width: max(4, room.size.width * CGFloat(bytes) / CGFloat(most))) }
                                    }
                                }
                                Text(row.guidance).font(.small).foregroundStyle(Look.quiet)
                            }
                            .padding(.vertical, 4)
                        }
                    } else if let problem {
                        Text(problem).foregroundStyle(Look.late)
                    } else {
                        ProgressView().frame(maxWidth: .infinity)
                    }
                } header: {
                    Text("On the server")
                } footer: {
                    Text("The calendar's files. Databases, backups and the other tools are not counted.")
                }
            }
        }
        .font(.text).scrollContentBackground(.hidden)
        .navigationTitle("Storage").navigationBarTitleDisplayMode(.inline)
        .task {
            kept = Self.size()
            if person.access.isAdmin { do { report = try await person.workspace.storage() } catch { problem = error.localizedDescription } }
        }
    }

    private static func size() -> Int {
        guard let files = FileManager.default.enumerator(at: .cachesDirectory, includingPropertiesForKeys: [.totalFileAllocatedSizeKey]) else { return 0 }
        return files.reduce(0) { $0 + (((($1 as? URL)?.resourceValue(.totalFileAllocatedSizeKey) as Int?)) ?? 0) }
    }
}

private extension URL {
    func resourceValue(_ key: URLResourceKey) -> Int? { (try? resourceValues(forKeys: [key]))?.totalFileAllocatedSize }
}
