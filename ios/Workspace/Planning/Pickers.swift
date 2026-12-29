import PhotosUI
import SwiftUI
import UniformTypeIdentifiers
import WorkspaceCore

/// One line of a form that opens a list with pictures and a search field.
struct ChoiceRow<ID: Hashable>: View {
    struct Option: Identifiable {
        var id: ID
        var name: String
        var picture: String?
        /// A client has a logo, a person a photo in a circle.
        var isClient = false
    }

    var title: String
    var options: [Option]
    var most = 1
    @Binding var chosen: Set<ID>
    @State private var isOpen = false

    var body: some View {
        Button {
            isOpen = true
        } label: {
            HStack(spacing: 12) {
                Text(title).font(.text).foregroundStyle(Look.quiet)
                Spacer(minLength: 8)
                let picked = options.filter { chosen.contains($0.id) }
                if picked.isEmpty {
                    Text("Choose").font(.text).foregroundStyle(Look.faint)
                } else if picked.count == 1 {
                    OptionPicture(picture: picked[0].picture, name: picked[0].name, isClient: picked[0].isClient, size: 28)
                    Words(picked[0].name).font(.text).foregroundStyle(.white).lineLimit(1)
                } else {
                    Faces(people: picked.map { ($0.name, $0.picture) }, size: 28)
                }
                Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Look.faint)
            }
            .frame(minHeight: 36).contentShape(.rect)
        }
        .sheet(isPresented: $isOpen) { ChoiceList(title: title, options: options, most: most, chosen: $chosen) }
    }
}

struct OptionPicture: View {
    var picture: String?
    var name: String
    var isClient: Bool
    var size: CGFloat
    var body: some View { if isClient { Logo(address: picture, name: name, size: size) } else { Portrait(address: picture, name: name, size: size) } }
}

extension ChoiceRow {
    /// For exactly one.
    init(title: String, options: [Option], one: Binding<ID?>) {
        self.init(
            title: title, options: options,
            chosen: Binding {
                one.wrappedValue.map { [$0] } ?? []
            } set: {
                one.wrappedValue = $0.first
            })
    }
}

private struct ChoiceList<ID: Hashable>: View {
    var title: String
    var options: [ChoiceRow<ID>.Option]
    var most: Int
    @Binding var chosen: Set<ID>
    @State private var search = ""
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            List {
                ForEach(options.filter { search.isEmpty || $0.name.localizedStandardContains(search) }) { one in
                    let isChosen = chosen.contains(one.id)
                    Button {
                        if most == 1 {
                            chosen = [one.id]
                            dismiss()
                        } else if isChosen {
                            chosen.remove(one.id)
                        } else if chosen.count < most {
                            chosen.insert(one.id)
                        }
                    } label: {
                        HStack(spacing: 12) {
                            OptionPicture(picture: one.picture, name: one.name, isClient: one.isClient, size: 36)
                            Words(one.name).font(.text).foregroundStyle(.white).lineLimit(1)
                            Spacer()
                            if isChosen { Image(systemName: "checkmark").foregroundStyle(Look.cream) }
                        }
                    }
                    .accessibilityAddTraits(isChosen ? .isSelected : [])
                }
            }
            .searchable(text: $search, placement: .navigationBarDrawer(displayMode: .always), prompt: "Name")
            .navigationTitle(title).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                // Where only one can be chosen a tap has done it already.
                if most == 1 {
                    ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark", role: .close) { dismiss() } }
                } else {
                    ToolbarItem(placement: .confirmationAction) { Button("Done", systemImage: "checkmark", role: .confirm) { dismiss() } }
                }
            }
        }
        .presentationDetents([.medium, .large])
    }
}

/// A calendar day. The workspace's days are Erbil's, wherever the phone is.
struct DayRow: View {
    var title: String
    @Binding var day: Day

    var body: some View {
        DatePicker(
            title,
            selection: Binding {
                day.start
            } set: {
                day = Day(at: $0)
            }, displayedComponents: .date
        ).font(.text)
            .environment(\.timeZone, ErbilTime.zone).environment(\.calendar, ErbilTime.calendar)
    }
}

/// Photos and files on their way to the server.
struct UploadRows: View {
    @Binding var files: [Upload]
    var most = WorkLimits.files
    var picturesOnly = false
    @State private var photos: [PhotosPickerItem] = []
    @State private var isChoosing = false
    @State private var isReading = false
    @State private var problem: String?

    var body: some View {
        ForEach(files) { file in
            HStack(spacing: 12) {
                if file.isImage, let small = UIImage(data: file.data)?.preparingThumbnail(of: CGSize(width: 108, height: 108)) {
                    Image(uiImage: small).resizable().scaledToFill().frame(width: 36, height: 36).clipShape(.rect(cornerRadius: 9))
                } else {
                    Image(systemName: "doc").foregroundStyle(Look.cream).frame(width: 36, height: 36)
                }
                Words(file.name).font(.text).lineLimit(1)
                Spacer()
                Text(Int64(file.data.count), format: .byteCount(style: .file)).font(.small).foregroundStyle(Look.quiet)
                Button("Remove \(file.name)", systemImage: "xmark.circle.fill") { files.removeAll { $0.id == file.id } }.labelStyle(.iconOnly).buttonStyle(.plain).foregroundStyle(
                    Look.quiet)
            }
        }
        if files.count < most {
            HStack(spacing: 18) {
                PhotosPicker(selection: $photos, maxSelectionCount: most - files.count, matching: picturesOnly ? .images : .any(of: [.images, .videos])) {
                    Label(picturesOnly ? "Add pictures" : "Photos", systemImage: "photo")
                }
                .font(.text)
                if !picturesOnly { Button("Files", systemImage: "folder") { isChoosing = true }.font(.text) }
                Spacer()
                if isReading { ProgressView() }
            }
            .buttonStyle(.borderless)
            .onChange(of: photos) { read(photos) }
            .fileImporter(isPresented: $isChoosing, allowedContentTypes: [.item], allowsMultipleSelection: true) { read($0) }
        }
        if let problem { Text(problem).font(.note).foregroundStyle(Look.late) }
    }

    private func read(_ items: [PhotosPickerItem]) {
        guard !items.isEmpty else { return }
        (isReading, problem) = (true, nil)
        Task {
            for item in items {
                let type = item.supportedContentTypes.first
                guard let data = try? await item.loadTransferable(type: Data.self) else {
                    problem = "One of them could not be opened."
                    continue
                }
                let place = files.count + 1
                if type?.conforms(to: .movie) == true {
                    add(Upload(name: "video-\(place).\(type?.preferredFilenameExtension ?? "mov")", type: type?.preferredMIMEType ?? "video/quicktime", data: data))
                } else if let picture = await Self.jpeg(data) {
                    add(Upload(name: "photo-\(place).jpg", type: "image/jpeg", data: picture))
                } else {
                    problem = "One of them could not be opened."
                }
            }
            (isReading, photos) = (false, [])
        }
    }

    private func read(_ result: Result<[URL], any Error>) {
        guard case .success(let places) = result else { return }
        problem = nil
        for place in places {
            let isOpen = place.startAccessingSecurityScopedResource()
            defer { if isOpen { place.stopAccessingSecurityScopedResource() } }
            guard let size = try? place.resourceValues(forKeys: [.fileSizeKey]).fileSize, size <= WorkLimits.fileSize else {
                problem = "Each file must be 50 MB or smaller."
                continue
            }
            guard let data = try? Data(contentsOf: place) else { continue }
            add(Upload(name: place.lastPathComponent, type: UTType(filenameExtension: place.pathExtension)?.preferredMIMEType ?? "application/octet-stream", data: data))
        }
    }

    private func add(_ file: Upload) { if files.count < most { files.append(file) } }

    /// The iPhone's own photo format is not one the server reads. At most 3000 points wide, which keeps a photo well under its limit.
    @concurrent private static func jpeg(_ data: Data) async -> Data? {
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceCreateThumbnailWithTransform: true, kCGImageSourceThumbnailMaxPixelSize: 3000
        ]
        guard let source = CGImageSourceCreateWithData(data as CFData, nil), let image = CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary) else { return nil }
        return UIImage(cgImage: image).jpegData(compressionQuality: 0.88)
    }
}

/// Web addresses, each on a line of its own, with an empty one waiting at the end.
struct LinkRows: View {
    @Binding var links: [String]

    var body: some View {
        ForEach(links.indices, id: \.self) { place in
            TextField(
                "https://",
                text: Binding {
                    place < links.count ? links[place] : ""
                } set: {
                    if place < links.count { links[place] = $0 }
                }
            )
            .font(.text).keyboardType(.URL).textContentType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
        }
        .onDelete { links.remove(atOffsets: $0) }
        .onChange(of: links) { if links.last?.isEmpty != true, links.count < WorkLimits.links { links.append("") } }
    }
}

/// Post, Prepare, both or Production, with the days that go with it.
struct DaysRows: View {
    @Binding var days: WorkDays

    var body: some View {
        Picker("Plan", selection: $days.mode) { ForEach(TaskMode.choices, id: \.self) { Text($0.label).tag($0) } }.font(.text)
        if days.mode == .prepare || days.mode == .both { DayRow(title: TaskPhase.prepare.label, day: $days.prepare) }
        if days.mode == .post || days.mode == .both { DayRow(title: TaskPhase.post.label, day: $days.post) }
        if days.mode == .production { DayRow(title: TaskPhase.production.label, day: $days.production) }
    }
}

struct WeekdayRow: View {
    @Binding var chosen: Set<Int>
    private static let names = ["Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"]
    private static let full = ["Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday"]

    var body: some View {
        HStack(spacing: 6) {
            ForEach(1 ... 7, id: \.self) { day in
                let isOn = chosen.contains(day)
                Button(Self.names[day - 1]) { chosen.formSymmetricDifference([day]) }.buttonStyle(.plain).font(.small).lineLimit(1).minimumScaleFactor(0.7)
                    .foregroundStyle(isOn ? Look.onCream : .white).frame(maxWidth: .infinity, minHeight: 40).background(isOn ? Look.cream : Look.inset, in: .rect(cornerRadius: 12))
                    .accessibilityLabel(Self.full[day - 1]).accessibilityAddTraits(isOn ? .isSelected : [])
            }
        }
        .sensoryFeedback(.selection, trigger: chosen)
    }
}

/// A form in a sheet: Cancel, a button that saves, and what is wrong in the server's or our own words.
struct FormSheet<Content: View>: View {
    var title: String
    var action: String
    /// Asked when the person presses the button.
    var problem: () -> String?
    var send: () async throws -> Void
    @ViewBuilder var content: Content
    @Environment(AppModel.self) private var app
    @Environment(\.dismiss) private var dismiss
    @State private var isBusy = false
    @State private var shown: String?

    var body: some View {
        NavigationStack {
            Form {
                if let shown { Label(shown, systemImage: "exclamationmark.circle").font(.note).foregroundStyle(Look.late) }
                content
            }
            .disabled(isBusy).scrollDismissesKeyboard(.interactively)
            .navigationTitle(title).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel", systemImage: "xmark", role: .cancel) { dismiss() }.disabled(isBusy) }
                ToolbarItem(placement: .confirmationAction) {
                    if isBusy { ProgressView() } else { Button(action, action: save).buttonStyle(.glassProminent).tint(Look.cream).foregroundStyle(Look.onCream) }
                }
            }
            .animation(.smooth(duration: 0.25), value: shown)
        }
        .interactiveDismissDisabled()
        .sensoryFeedback(.error, trigger: shown) { _, now in now != nil }
    }

    private func save() {
        shown = problem()
        guard shown == nil, !isBusy else { return }
        isBusy = true
        Task {
            do {
                try await send()
                dismiss()
            } catch WorkspaceError.signedOut {
                app.expired()
            } catch {
                shown = error.localizedDescription
            }
            isBusy = false
        }
    }
}

/// The days that Production and Reports look at: a month, or any two days.
struct DayRange: Hashable {
    var from: Day
    var to: Day
    init(_ from: Day, _ to: Day) { (self.from, self.to) = (min(from, to), max(from, to)) }
    init(_ month: Month) { self.init(month.first, month.last) }

    /// The month these days are, when they are exactly one.
    var month: Month? {
        let month = Month(of: from)
        return DayRange(month) == self ? month : nil
    }

    func step(_ months: Int) -> DayRange { DayRange((month ?? Month(of: from)).adding(months)) }
    var words: String { month.map { Clock.month($0.first.start) } ?? "\(Clock.day(from.start)) to \(Clock.day(to.start))" }
}

struct DaysSheet: View {
    @State var range: DayRange
    var choose: (DayRange) -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            Form {
                DayRow(
                    title: "From",
                    day: Binding {
                        range.from
                    } set: {
                        range = .init($0, max($0, range.to))
                    })
                DayRow(
                    title: "Through",
                    day: Binding {
                        range.to
                    } set: {
                        range = .init(min($0, range.from), $0)
                    })
                Button("This month") { range = .init(.now) }.font(.text)
            }
            .navigationTitle("Which days").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel", systemImage: "xmark", role: .cancel) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Show", systemImage: "checkmark", role: .confirm) {
                        choose(range)
                        dismiss()
                    }
                }
            }
        }
        .presentationDetents([.medium])
    }
}
