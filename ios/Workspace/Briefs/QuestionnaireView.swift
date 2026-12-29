import PhotosUI
import SwiftUI
import UniformTypeIdentifiers
import WorkspaceCore

/// The words around the questions, which a brief can have in several languages.
struct BriefWords {
    var step = "Step", of = "of", previous = "Previous", next = "Next", submit = "Submit brief", add = "Add another", remove = "Remove", upload = "Choose files",
        noFiles = "No files uploaded yet.", uploadHelp = "", complete = "complete"
    var options: [String: String] = [:]
    var fromRight = false
    func option(_ name: String) -> String { options[name] ?? name }
}

/// A brief page by page. What was answered stays when the screen closes.
struct QuestionnaireView: View {
    var pages: [QuestionPage]
    var words = BriefWords()
    @Binding var answers: BriefAnswers
    @Binding var page: Int
    var files: BriefFiles?
    /// What is missing on a page, before going on.
    var problem: (QuestionPage) -> (key: String, words: String)?
    var submit: () async -> Void
    @State private var missing: (key: String, words: String)?
    @State private var isSending = false

    var body: some View {
        let now = pages[min(page, pages.count - 1)]
        ScrollViewReader { reader in
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    VStack(alignment: .leading, spacing: 10) {
                        HStack {
                            Text("\(words.step) \(page + 1) \(words.of) \(pages.count)").foregroundStyle(Look.cream)
                            Spacer()
                            Text("\(share)% \(words.complete)").foregroundStyle(Look.quiet).monospacedDigit().contentTransition(.numericText())
                        }
                        .font(.small)
                        GeometryReader { room in
                            Capsule().fill(Look.inset).overlay(alignment: .leading) {
                                Capsule().fill(Look.cream).frame(width: room.size.width * Double(page + 1) / Double(pages.count))
                            }
                        }.frame(height: 5)
                        Text(now.title).font(.viola(28, .bold, .title1)).padding(.top, 8)
                        if !now.words.isEmpty { Text(now.words).font(.text).foregroundStyle(Look.quiet) }
                    }
                    .id("top")
                    ForEach(now.parts) { part in
                        Panel(padding: 18, radius: 24) {
                            VStack(alignment: .leading, spacing: 20) {
                                if !part.title.isEmpty {
                                    VStack(alignment: .leading, spacing: 5) {
                                        Text(part.title).font(.title); if !part.words.isEmpty { Text(part.words).font(.note).foregroundStyle(Look.quiet) }
                                    }
                                }
                                ForEach(part.questions) { question in
                                    QuestionField(question: question, words: words, answers: $answers, files: files, problem: missing?.key == question.key ? missing?.words : nil)
                                        .id(question.key)
                                }
                            }
                        }
                    }
                }
                .padding(.horizontal, 16).padding(.vertical, 10).frame(maxWidth: 720).frame(maxWidth: .infinity)
            }
            .scrollDismissesKeyboard(.interactively)
            .safeAreaInset(edge: .bottom) {
                HStack(spacing: 12) {
                    if page > 0 { QuietButton(title: words.previous) { turn(-1, reader) }.frame(maxWidth: 150) }
                    MainButton(title: page == pages.count - 1 ? words.submit : words.next, isBusy: isSending) { press(now, reader) }
                }
                .padding(.horizontal, 16).padding(.bottom, 8).frame(maxWidth: 720).frame(maxWidth: .infinity)
            }
        }
        .environment(\.layoutDirection, words.fromRight ? .rightToLeft : .leftToRight)
        .sensoryFeedback(.error, trigger: missing?.words) { _, now in now != nil }
        .onChange(of: answers) { if missing != nil { missing = nil } }
    }

    private var share: Int {
        let all = pages.flatMap(\.questions).filter { $0.kind != .files }
        return all.isEmpty ? 0 : all.filter(answers.isAnswered).count * 100 / all.count
    }

    private func turn(_ step: Int, _ reader: ScrollViewProxy) {
        missing = nil
        withAnimation(.smooth(duration: 0.3)) { page = max(0, min(pages.count - 1, page + step)) }
        reader.scrollTo("top", anchor: .top)
    }

    private func press(_ now: QuestionPage, _ reader: ScrollViewProxy) {
        if let found = problem(now) {
            withAnimation(.smooth) {
                missing = found; reader.scrollTo(found.key, anchor: .center)
            }
            return
        }
        guard page == pages.count - 1 else { return turn(1, reader) }
        isSending = true
        Task {
            await submit(); isSending = false
        }
    }
}

/// The files of a brief that go to the server on their own.
struct BriefFiles {
    struct File: Identifiable { var id: Int; var name: String }
    var of: (String) -> [File]
    var isBusy: Bool
    var add: (String, Upload) -> Void
    var remove: (Int) -> Void
}

private struct QuestionField: View {
    var question: Question
    var words: BriefWords
    @Binding var answers: BriefAnswers
    var files: BriefFiles?
    var problem: String?

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            if question.kind != .confirm {
                Text("\(question.label)\(Text(question.isRequired ? " *" : "").foregroundStyle(Look.cream))").font(.strong).fixedSize(horizontal: false, vertical: true)
            }
            input
            if let problem { Label(problem, systemImage: "exclamationmark.circle").labelStyle(TightLabel()).font(.note).foregroundStyle(Look.late).transition(.opacity) }
        }
    }

    @ViewBuilder private var input: some View {
        let key = question.key
        switch question.kind {
        case .line: line($answers[text: key])
        case .paragraph: line($answers[text: key], axis: .vertical).lineLimit(3 ... 10)
        case .url: plain(line($answers[text: key])).keyboardType(.URL).textContentType(.URL)
        case .phone: line($answers[text: key]).keyboardType(.phonePad).textContentType(.telephoneNumber)
        case .email: plain(line($answers[text: key])).keyboardType(.emailAddress).textContentType(.emailAddress)
        case .one(let options):
            tiles(options) {
                answers[text: key] == $0
            } press: {
                answers[text: key] = answers[text: key] == $0 && !question.isRequired ? "" : $0
            }
        case .many(let options):
            tiles(options) {
                answers[list: key].contains($0)
            } press: { one in
                let now = answers[list: key]
                answers[list: key] = now.contains(one) ? now.filter { $0 != one } : options.filter { now.contains($0) || $0 == one }
            }
        case .three:
            ForEach(0 ..< 3, id: \.self) { place in
                HStack(spacing: 12) {
                    Text("\(place + 1)").font(.strong).foregroundStyle(Look.cream).frame(width: 32, height: 32).background(Look.inset, in: .circle)
                    line(
                        Binding {
                            let all = answers[list: key]; return place < all.count ? all[place] : ""
                        } set: { new in
                            var all = answers[list: key]
                            while all.count < 3 { all.append("") }
                            all[place] = new
                            answers[list: key] = all
                        })
                }
            }
        case .list: lines(key)
        case .links: accounts(key)
        case .ratings(let options):
            VStack(spacing: 8) {
                ForEach(options, id: \.self) { option in
                    let now = answers[numbers: key][option] ?? 0
                    HStack(spacing: 4) {
                        Text(words.option(option)).font(.text).frame(maxWidth: .infinity, alignment: .leading)
                        ForEach(1 ... 5, id: \.self) { score in
                            Button {
                                answers[numbers: key][option] = now == score ? nil : score
                            } label: {
                                Image(systemName: score <= now ? "star.fill" : "star").font(.system(size: 17)).foregroundStyle(score <= now ? Look.cream : Look.faint).frame(
                                    width: 30, height: 40)
                            }.buttonStyle(.plain)
                        }
                    }
                    .padding(.leading, 14).padding(.trailing, 6).background(Look.inset, in: .rect(cornerRadius: 14)).accessibilityElement().accessibilityLabel(words.option(option))
                    .accessibilityValue("\(now) of 5")
                    .accessibilityAdjustableAction { way in answers[numbers: key][option] = min(5, max(1, now + (way == .increment ? 1 : -1))) }
                }
            }
        case .ranking(let options): ranking(key, options)
        case .pictures: PictureAnswers(pictures: $answers[pictures: key])
        case .files: FileAnswers(key: key, words: words, files: files)
        case .confirm:
            let isOn = answers[yes: key]
            Button {
                withAnimation(.snappy) { answers[yes: key].toggle() }
            } label: {
                HStack(spacing: 14) {
                    Image(systemName: isOn ? "checkmark.circle.fill" : "circle").font(.system(size: 26)).foregroundStyle(isOn ? Look.cream : Look.faint)
                    Text(question.label).font(.strong).foregroundStyle(.white).multilineTextAlignment(.leading).frame(maxWidth: .infinity, alignment: .leading)
                }
                .padding(16).background(isOn ? Look.cream.opacity(0.1) : Look.inset, in: .rect(cornerRadius: 18)).overlay {
                    RoundedRectangle(cornerRadius: 18).strokeBorder(isOn ? Look.cream.opacity(0.5) : problem == nil ? Look.line : Look.late)
                }
            }
            .buttonStyle(.press).accessibilityAddTraits(isOn ? .isSelected : [])
        }
    }

    private func line(_ text: Binding<String>, axis: Axis = .horizontal) -> some View {
        TextField(question.hint, text: text, prompt: Text(question.hint).foregroundStyle(Look.faint), axis: axis).font(.text).padding(.horizontal, 15).padding(.vertical, 13).frame(
            minHeight: 50
        )
        .background(Color(hex: 0x141517), in: .rect(cornerRadius: 16)).overlay { RoundedRectangle(cornerRadius: 16).strokeBorder(problem == nil ? Look.line : Look.late) }
        .accessibilityLabel(question.label)
    }
    private func plain(_ field: some View) -> some View { field.textInputAutocapitalization(.never).autocorrectionDisabled() }

    private func tiles(_ options: [String], isOn: @escaping (String) -> Bool, press: @escaping (String) -> Void) -> some View {
        LazyVGrid(columns: [GridItem(.adaptive(minimum: options.contains { $0.count > 22 } ? 260 : 138), spacing: 8)], spacing: 8) {
            ForEach(options, id: \.self) { option in
                let isOn = isOn(option)
                Button {
                    withAnimation(.snappy(duration: 0.2)) { press(option) }
                } label: {
                    HStack(spacing: 8) {
                        Text(words.option(option)).font(.note).foregroundStyle(isOn ? Look.cream : .white).multilineTextAlignment(.leading).frame(
                            maxWidth: .infinity, alignment: .leading)
                        Image(systemName: isOn ? "checkmark.circle.fill" : "circle").font(.system(size: 18)).foregroundStyle(isOn ? Look.cream : Look.faint)
                    }
                    .padding(.horizontal, 13).padding(.vertical, 10).frame(minHeight: 48).frame(maxHeight: .infinity).background(
                        isOn ? Look.cream.opacity(0.12) : Look.inset, in: .rect(cornerRadius: 15)
                    ).overlay { RoundedRectangle(cornerRadius: 15).strokeBorder(isOn ? Look.cream.opacity(0.5) : .white.opacity(0.08)) }
                }
                .buttonStyle(.press).accessibilityAddTraits(isOn ? .isSelected : [])
            }
        }
    }

    private func lines(_ key: String) -> some View {
        let all = answers[list: key].isEmpty ? [""] : answers[list: key]
        return VStack(alignment: .leading, spacing: 8) {
            ForEach(all.indices, id: \.self) { place in
                HStack(spacing: 6) {
                    plain(
                        line(
                            Binding {
                                place < answers[list: key].count ? answers[list: key][place] : ""
                            } set: { new in
                                var now = answers[list: key].isEmpty ? [""] : answers[list: key]
                                if place < now.count { now[place] = new }
                                answers[list: key] = now
                            }))
                    if all.count > 1 {
                        minus {
                            var now = answers[list: key]; if place < now.count { now.remove(at: place) }; answers[list: key] = now
                        }
                    }
                }
            }
            plus { answers[list: key] = all + [""] }
        }
    }

    private func accounts(_ key: String) -> some View {
        let known = answers[accounts: key], all = known.isEmpty ? [SocialAccount("Instagram"), SocialAccount("TikTok"), SocialAccount("LinkedIn")] : known
        func change(_ place: Int, _ how: (inout SocialAccount) -> Void) { var now = all; if place < now.count { how(&now[place]) }; answers[accounts: key] = now }
        return VStack(alignment: .leading, spacing: 8) {
            ForEach(all.indices, id: \.self) { place in
                VStack(spacing: 6) {
                    HStack {
                        Picker(
                            "Platform",
                            selection: Binding {
                                all[place].platform
                            } set: { new in
                                change(place) { $0.platform = new }
                            }
                        ) { ForEach(SocialAccount.platforms, id: \.self) { Text(words.option($0)).tag($0) } }.pickerStyle(.menu).tint(Look.cream)
                        Spacer()
                        if all.count > 1 {
                            minus {
                                var now = all; now.remove(at: place); answers[accounts: key] = now
                            }
                        }
                    }
                    plain(
                        line(
                            Binding {
                                all[place].address
                            } set: { new in
                                change(place) { $0.address = new }
                            })
                    ).keyboardType(.URL)
                }
                .padding(8).background(Look.inset, in: .rect(cornerRadius: 18))
            }
            plus { answers[accounts: key] = all + [SocialAccount(SocialAccount.platforms.first { name in !all.contains { $0.platform == name } } ?? "Other")] }
        }
    }

    /// Pressing gives the next place; pressing again takes it away and closes the gap.
    private func ranking(_ key: String, _ options: [String]) -> some View {
        let now = answers[numbers: key]
        return LazyVGrid(columns: [GridItem(.adaptive(minimum: 138), spacing: 8)], spacing: 8) {
            ForEach(options, id: \.self) { option in
                let place = now[option]
                Button {
                    var new = now
                    if let place { new[option] = nil; for (name, other) in new where other > place { new[name] = other - 1 } } else { new[option] = (now.values.max() ?? 0) + 1 }
                    withAnimation(.snappy(duration: 0.2)) { answers[numbers: key] = new }
                } label: {
                    HStack(spacing: 10) {
                        Text(place.map(String.init) ?? "").font(.strong).foregroundStyle(Look.onCream).frame(width: 26, height: 26).background(
                            place == nil ? AnyShapeStyle(Look.line) : AnyShapeStyle(Look.cream), in: .circle)
                        Text(words.option(option)).font(.note).foregroundStyle(.white).lineLimit(1).minimumScaleFactor(0.8)
                        Spacer(minLength: 0)
                    }
                    .padding(.horizontal, 12).frame(minHeight: 48).background(place == nil ? Look.inset : Look.cream.opacity(0.12), in: .rect(cornerRadius: 15))
                }
                .buttonStyle(.press).accessibilityLabel(words.option(option)).accessibilityValue(place.map { "Place \($0)" } ?? "Not ranked")
            }
        }
    }

    private func plus(_ press: @escaping () -> Void) -> some View {
        Button(words.add, systemImage: "plus") { withAnimation(.snappy) { press() } }.labelStyle(TightLabel()).font(.note).foregroundStyle(Look.cream).frame(minHeight: 40)
    }
    private func minus(_ press: @escaping () -> Void) -> some View {
        Button(words.remove, systemImage: "minus.circle") { withAnimation(.snappy) { press() } }.labelStyle(.iconOnly).font(.system(size: 20)).foregroundStyle(Look.quiet).frame(
            width: 40, height: 44
        ).buttonStyle(.plain)
    }
}

/// Pictures that travel inside the answer, made small enough for it.
private struct PictureAnswers: View {
    @Binding var pictures: [BriefPicture]
    @State private var chosen: [PhotosPickerItem] = []
    @State private var isReading = false

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            if !pictures.isEmpty {
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 84), spacing: 8)], spacing: 8) {
                    ForEach(pictures) { one in
                        Color(hex: 0x141517).overlay { if let image = UIImage(data: one.data) { Image(uiImage: image).resizable().scaledToFit().padding(4) } }.aspectRatio(
                            1, contentMode: .fit
                        ).clipShape(.rect(cornerRadius: 14))
                            .overlay(alignment: .topTrailing) {
                                Button("Remove \(one.name)", systemImage: "xmark.circle.fill") { pictures.removeAll { $0.id == one.id } }.labelStyle(.iconOnly).font(
                                    .system(size: 20)
                                ).foregroundStyle(.white, .black.opacity(0.6)).padding(5).buttonStyle(.plain)
                            }
                    }
                }
            }
            if pictures.count < 10 {
                let isReading = isReading
                PhotosPicker(selection: $chosen, maxSelectionCount: 10 - pictures.count, matching: .images) {
                    AddPicturesLabel(isReading: isReading)
                }
                .buttonStyle(.plain)
            }
        }
        .onChange(of: chosen) {
            guard !chosen.isEmpty else { return }
            isReading = true
            Task {
                for item in chosen {
                    if let data = try? await item.loadTransferable(type: Data.self), let jpeg = UIImage(data: data)?.fitted(1600).jpegData(compressionQuality: 0.85) {
                        pictures.append(BriefPicture(name: "example-\(pictures.count + 1).jpg", data: jpeg))
                    }
                }
                (chosen, isReading) = ([], false)
            }
        }
    }
}

private struct FileAnswers: View {
    var key: String
    var words: BriefWords
    var files: BriefFiles?
    @State private var isChoosing = false

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            let all = files?.of(key) ?? []
            if all.isEmpty { Text(words.noFiles).font(.note).foregroundStyle(Look.faint) }
            ForEach(all) { file in
                HStack(spacing: 10) {
                    Image(systemName: "doc").foregroundStyle(Look.cream)
                    Words(file.name).font(.note).lineLimit(1)
                    Spacer()
                    Button(words.remove, systemImage: "xmark.circle.fill") { files?.remove(file.id) }.labelStyle(.iconOnly).foregroundStyle(Look.quiet).buttonStyle(.plain)
                }
                .padding(.horizontal, 14).frame(minHeight: 46).background(Look.inset, in: .rect(cornerRadius: 14))
            }
            HStack(spacing: 12) {
                QuietButton(title: words.upload, icon: "paperclip") { isChoosing = true }.frame(maxWidth: 230)
                if files?.isBusy == true { ProgressView() }
            }
            if !words.uploadHelp.isEmpty { Text(words.uploadHelp).font(.small).foregroundStyle(Look.faint) }
        }
        .fileImporter(
            isPresented: $isChoosing,
            allowedContentTypes: [.image, .pdf, .zip, UTType("com.microsoft.word.doc") ?? .data, UTType("org.openxmlformats.wordprocessingml.document") ?? .data],
            allowsMultipleSelection: true
        ) { result in
            guard case .success(let places) = result else { return }
            for place in places {
                let isOpen = place.startAccessingSecurityScopedResource()
                defer { if isOpen { place.stopAccessingSecurityScopedResource() } }
                if let data = try? Data(contentsOf: place) {
                    files?.add(
                        key,
                        Upload(name: place.lastPathComponent, type: UTType(filenameExtension: place.pathExtension)?.preferredMIMEType ?? "application/octet-stream", data: data))
                }
            }
        }
    }
}

private struct AddPicturesLabel: View {
    var isReading: Bool
    var body: some View {
        HStack(spacing: 10) {
            if isReading { ProgressView() } else { Image(systemName: "photo.badge.plus") }; Text("Choose pictures")
        }.font(.strong).foregroundStyle(Look.cream).frame(maxWidth: .infinity, minHeight: 56).background(Look.cream.opacity(0.07), in: .rect(cornerRadius: 16)).overlay {
            RoundedRectangle(cornerRadius: 16).strokeBorder(Look.cream.opacity(0.35), style: StrokeStyle(lineWidth: 1, dash: [5, 4]))
        }
    }
}
