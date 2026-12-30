import PhotosUI
import QuickLook
import SwiftUI
import UniformTypeIdentifiers
import WorkspaceCore

/// Viola AI: one talk, with the others behind the clock.
struct AssistantView: View {
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    @State private var isHistory = false

    var body: some View {
        @Bindable var model = person.assistant
        AssistantTalkView(model: model)
            .navigationTitle(model.title.ifEmpty("Viola AI")).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) { Button("Leave Viola AI", systemImage: "chevron.backward") { navigator.leaveAssistant() }.tint(.white) }
                if !person.access.isClient {
                    ToolbarItem(placement: .principal) {
                        Picker(
                            "Kind of talk",
                            selection: Binding {
                                model.isWork
                            } set: { isOn in
                                withAnimation(.smooth(duration: 0.3)) { model.setWork(isOn) }
                            }
                        ) {
                            Text("Chat").tag(false); Text("Client").tag(true)
                        }.pickerStyle(.segmented).frame(width: 132).disabled(model.isAnswering)
                    }
                }
                // Only in a talk: on the first page there is nothing to leave behind.
                if hasTalk {
                    ToolbarItem(placement: .topBarTrailing) { Button("New talk", systemImage: "square.and.pencil", action: begin).tint(.white).disabled(model.isAnswering) }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Menu("More", systemImage: "ellipsis") {
                        Section {
                            Button("New talk", systemImage: "square.and.pencil", action: begin).disabled(model.isAnswering || !hasTalk)
                            Button("Your talks", systemImage: "clock.arrow.circlepath") { isHistory = true }
                        }
                        if person.access.can("workspace-memory") { Button("Notes it remembers", systemImage: "brain") { navigator.open(.assistantNotes) } }
                        Button("How it answers", systemImage: "text.bubble") { navigator.open(.assistantRules) }
                        if person.access.can("workspace-developer") { Button("Keys for programs", systemImage: "key") { navigator.open(.assistantKeys) } }
                        if person.access.isAdmin { Button("Administration", systemImage: "shield") { navigator.open(.assistantAdmin) } }
                    }.tint(.white)
                }
            }
            .appSheet(isPresented: $isHistory) { AssistantHistoryView(model: model) }
            .task(id: person.moves(of: ["ai"])) { await model.follow() }
            .task(id: person.moves(of: ["clients", "tasks", "people"])) { if !person.access.isClient { await model.clients.refresh() } }
    }

    private var hasTalk: Bool { !person.assistant.isEmpty || person.assistant.talk != nil }
    private func begin() { withAnimation(.smooth) { person.assistant.new() } }
}

private struct AssistantTalkView: View {
    @Bindable var model: AssistantModel
    @Environment(SignedIn.self) private var person
    @State private var place = ScrollPosition(edge: .bottom)
    @State private var isAtEnd = true
    @State private var editing: AssistantMessage?
    @State private var saving: AssistantMessage?
    @State private var paper: AssistantPaper?

    var body: some View {
        ScrollView {
            if model.isEmpty {
                welcome
            } else {
                LazyVStack(alignment: .leading, spacing: 22) {
                    if model.before != nil { QuietButton(title: model.isLoading ? "Loading" : "Earlier messages", icon: "arrow.up") { Task { await model.older() } } }
                    if !model.alternatives.isEmpty {
                        Menu {
                            ForEach(model.alternatives) { one in
                                Button("\(one.label)\(one.date.map { ", \(Clock.shortDay($0)) \(Clock.time($0))" } ?? "")") { Task { await model.use(one.id) } }
                            }
                        } label: {
                            Label("\(model.alternatives.count) other \(model.alternatives.count == 1 ? "version" : "versions")", systemImage: "arrow.triangle.branch").font(.note)
                                .foregroundStyle(Look.quiet)
                        }.disabled(model.isAnswering)
                    }
                    ForEach(model.messages.filter(\.isShown)) { message in
                        MessageRow(model: model, message: message, edit: { editing = message }, keep: { saving = message }, open: { paper = AssistantPaper(name: $0) })
                    }
                    if let reply = model.reply { ReplyRow(reply: reply) { paper = AssistantPaper(name: $0) } }
                    let linked = Set(model.messages.flatMap { MarkdownBlock.papers(in: $0.content) }), free = model.papers.filter { !linked.contains($0.name) }
                    if !free.isEmpty, model.reply == nil { VStack(alignment: .leading, spacing: 8) { ForEach(free) { one in PaperRow(name: one.name) { paper = one } } } }
                    if model.isUnanswered, let last = model.messages.last { QuietButton(title: "Ask again", icon: "arrow.clockwise") { model.ask(again: last, last.content) } }
                    if let problem = model.problem { Message(text: problem, isProblem: true) }
                }
                .padding(.horizontal, 18).padding(.vertical, 14).frame(maxWidth: 760).frame(maxWidth: .infinity)
            }
        }
        .defaultScrollAnchor(.bottom, for: .initialOffset).defaultScrollAnchor(isAtEnd ? .bottom : .top, for: .sizeChanges)
        .scrollPosition($place).scrollDismissesKeyboard(.interactively)
        .onScrollGeometryChange(for: Bool.self) {
            $0.contentSize.height - $0.visibleRect.maxY < 90
        } action: {
            isAtEnd = $1
        }
        .onChange(of: model.messages.count) { if model.isAnswering { withAnimation(.smooth) { place.scrollTo(edge: .bottom) } } }
        .overlay(alignment: .bottom) {
            if !isAtEnd, !model.isEmpty {
                Button("To the last message", systemImage: "arrow.down") { withAnimation(.smooth) { place.scrollTo(edge: .bottom) } }.labelStyle(.iconOnly).foregroundStyle(.white)
                    .frame(width: 42, height: 42).glassEffect(.regular.interactive(), in: .circle).padding(.bottom, 12).transition(.scale.combined(with: .opacity))
            }
        }
        .animation(.snappy, value: isAtEnd)
        .safeAreaInset(edge: .bottom, spacing: 0) { AssistantComposer(model: model).padding(.horizontal, 14).padding(.bottom, 8).frame(maxWidth: 760) }
        .overlay { if model.isLoading, model.messages.isEmpty { ProgressView().controlSize(.large) } }
        .appSheet(item: $editing) { message in EditSheet(text: message.content) { model.ask(again: message, $0) } }
        .appSheet(item: $saving) { SummarySheet(model: model, message: $0) }
        .appSheet(item: $paper) { one in if let talk = model.talk { PaperSheet(name: one.name, talk: talk) } }
    }

    private var welcome: some View {
        VStack(spacing: 8) {
            ViolaBot(width: 250)
            TypedLines().foregroundStyle(Look.cream)
            if model.isWork, model.client == nil {
                Text("Choose a client. Viola AI then answers with what the team knows about them.").font(.note).foregroundStyle(Look.quiet).multilineTextAlignment(.center)
            }
            if let problem = model.problem ?? model.talks.error { Message(text: problem, isProblem: true).padding(.top, 8) }
        }
        .padding(.horizontal, 24).containerRelativeFrame(.vertical, alignment: .center) { length, _ in max(420, length * 0.92) }.frame(maxWidth: .infinity)
    }
}

// MARK: One message

private struct MessageRow: View {
    var model: AssistantModel
    var message: AssistantMessage
    var edit: () -> Void
    var keep: () -> Void
    var open: (String) -> Void
    @Environment(SignedIn.self) private var person
    @State private var isCopied = false

    var body: some View {
        if message.role == .user {
            VStack(alignment: .trailing, spacing: 7) {
                if !message.files.isEmpty { FileShelf(files: message.files) }
                Paragraph(message.content, isWide: false).font(.text).textSelection(.enabled).fixedSize(horizontal: false, vertical: true).padding(.horizontal, 16).padding(
                    .vertical, 12
                )
                .background(Look.cream.opacity(0.11), in: .rect(cornerRadius: 20))
                .contextMenu { actions }
            }
            .padding(.leading, 44).frame(maxWidth: .infinity, alignment: .trailing)
        } else {
            VStack(alignment: .leading, spacing: 12) {
                if let seconds = message.seconds { Text(seconds == 1 ? "1 second" : "\(seconds) seconds").font(.small).foregroundStyle(Look.faint) }
                if !message.files.isEmpty { FileShelf(files: message.files, isLarge: true) }
                if !message.content.isEmpty { MarkdownView(text: message.content, openPaper: open) }
                ForEach(MarkdownBlock.papers(in: message.content), id: \.self) { name in PaperRow(name: name) { open(name) } }
                HStack(spacing: 4) {
                    icon(isCopied ? "Copied" : "Copy", isCopied ? "checkmark" : "doc.on.doc", copy)
                    icon(model.spoken == message.id ? "Stop reading" : "Read aloud", model.spoken == message.id ? "stop.fill" : "speaker.wave.2") { model.speak(message) }
                    ShareLink(item: message.content) { Image(systemName: "square.and.arrow.up").frame(width: 38, height: 34) }.accessibilityLabel("Share")
                    if message.number != nil {
                        Menu {
                            actions
                        } label: {
                            Image(systemName: "ellipsis").frame(width: 38, height: 34)
                        }.accessibilityLabel("More")
                    }
                }
                .font(.system(size: 14)).foregroundStyle(Look.quiet).buttonStyle(.plain).padding(.leading, -10)
            }
        }
    }
    private func icon(_ title: String, _ name: String, _ press: @escaping () -> Void) -> some View {
        Button(title, systemImage: name, action: press).labelStyle(.iconOnly).frame(width: 38, height: 34).contentShape(.rect)
    }
    private func copy() {
        UIPasteboard.general.string = message.content; isCopied = true;
        Task {
            try? await Task.sleep(for: .seconds(1.6)); isCopied = false
        }
    }

    @ViewBuilder private var actions: some View {
        if message.role == .user {
            Button("Copy", systemImage: "doc.on.doc", action: copy);
            if message.number != nil { Button("Edit and ask again", systemImage: "pencil", action: edit).disabled(model.isAnswering) }
        }
        if message.number != nil { Button("New talk from here", systemImage: "arrow.triangle.branch") { Task { await model.fork(at: message) } }.disabled(model.isAnswering) }
        if message.role == .assistant, model.isWork || person.access.can("workspace-memory") { Button("Save to a client's notes", systemImage: "brain", action: keep) }
    }
}

private struct ReplyRow: View {
    var reply: AssistantReply
    var open: (String) -> Void
    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            if !reply.files.isEmpty { FileShelf(files: reply.files, isLarge: true) }
            if !reply.text.isEmpty { MarkdownView(text: reply.text, openPaper: open) }
            if let activity = reply.activity ?? (reply.text.isEmpty ? .thinking : nil) {
                if activity == .picture { PictureWait() }
                Waiting(text: activity.title)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading).accessibilityElement(children: .contain)
    }
}

/// A light goes through the words while it thinks.
private struct Waiting: View {
    var text: String
    @Environment(\.accessibilityReduceMotion) private var isStill
    var body: some View {
        TimelineView(.animation(minimumInterval: 1 / 30, paused: isStill)) { time in
            let way = time.date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: 1.7) / 1.7 * 1.8 - 0.4
            Text(text).font(.strong).foregroundStyle(
                isStill
                    ? AnyShapeStyle(Look.quiet)
                    : AnyShapeStyle(
                        LinearGradient(
                            stops: [
                                .init(color: Look.faint, location: max(0, min(1, way - 0.28))), .init(color: Look.cream, location: max(0, min(1, way))),
                                .init(color: Look.faint, location: max(0, min(1, way + 0.28)))
                            ], startPoint: .leading, endPoint: .trailing)))
        }
    }
}

/// Where the new picture will be.
private struct PictureWait: View {
    var body: some View {
        TimelineView(.animation(minimumInterval: 1 / 30)) { time in
            let now = time.date.timeIntervalSinceReferenceDate
            Canvas { canvas, size in
                for row in 0 ..< 13 {
                    for column in 0 ..< 13 {
                        let x = (Double(column) + 0.5) * size.width / 13, y = (Double(row) + 0.5) * size.height / 13,
                            wave = 0.5 + 0.5 * sin(now * 2.2 + Double(column + row) * 0.45), side = 2 + 4 * wave
                        canvas.fill(Path(ellipseIn: CGRect(x: x - side / 2, y: y - side / 2, width: side, height: side)), with: .color(Look.cream.opacity(0.12 + 0.5 * wave)))
                    }
                }
            }
        }
        .frame(maxWidth: 300).aspectRatio(1, contentMode: .fit).background(Look.inset, in: .rect(cornerRadius: 20)).accessibilityHidden(true)
    }
}

/// Pictures and files of a message.
private struct FileShelf: View {
    var files: [AssistantFile]
    var isLarge = false
    @Environment(SignedIn.self) private var person
    @State private var shown: Shown?
    @State private var previewed: URL?
    private struct Shown: Identifiable { var id: Int; var all: [PictureViewer.Picture] }

    var body: some View {
        let pictures = files.filter(\.isPicture)
        VStack(alignment: .leading, spacing: 8) {
            ForEach(Array(pictures.enumerated()), id: \.element.id) { place, one in
                let share = one.width.flatMap { width in one.height.map { CGFloat(width) / CGFloat(max(1, $0)) } } ?? 1
                Button {
                    shown = Shown(id: place, all: pictures.map { .address($0.address) })
                } label: {
                    AssetPicture(address: one.address).aspectRatio(max(0.5, min(2, share)), contentMode: .fit).frame(maxWidth: isLarge ? 340 : 190).clipShape(
                        .rect(cornerRadius: 17))
                }
                .buttonStyle(.press).accessibilityLabel(one.originalName)
            }
            ForEach(files.filter { !$0.isPicture }) { one in
                Button {
                    Task {
                        guard let url = person.workspace.http.resolve(one.address + "?download=1") else { return };
                        do { previewed = try await Downloads.file(url, named: one.originalName) } catch { person.tell("This file could not be opened.", isProblem: true) }
                    }
                } label: {
                    Label(one.originalName, systemImage: "doc").font(.note).lineLimit(1).padding(.horizontal, 13).frame(height: 40).background(Look.inset, in: .capsule)
                }.buttonStyle(.press)
            }
        }
        .appCover(item: $shown) { PictureViewer(pictures: $0.all, shown: $0.id) }.quickLookPreview($previewed)
    }
}

struct PaperRow: View {
    var name: String
    var open: () -> Void
    var body: some View {
        Button(action: open) {
            HStack(spacing: 13) {
                Text((name as NSString).pathExtension.uppercased().prefix(4)).font(.small).foregroundStyle(Look.onCream).frame(width: 44, height: 50).background(
                    Look.cream, in: .rect(cornerRadius: 9))
                VStack(alignment: .leading, spacing: 3) {
                    Text(name).font(.strong).lineLimit(2).multilineTextAlignment(.leading); Text("Open, change or share").font(.small).foregroundStyle(Look.quiet)
                }
                Spacer(minLength: 0)
                Image(systemName: "chevron.right").font(.system(size: 12, weight: .semibold)).foregroundStyle(Look.faint)
            }
            .padding(11).background(Look.inset, in: .rect(cornerRadius: 17)).overlay { RoundedRectangle(cornerRadius: 17).strokeBorder(Look.line) }
        }
        .buttonStyle(.press)
    }
}

// MARK: Writing

private struct AssistantComposer: View {
    @Bindable var model: AssistantModel
    @Environment(SignedIn.self) private var person
    @State private var isPhotos = false
    @State private var isFiles = false
    @State private var photos: [PhotosPickerItem] = []
    @FocusState private var isWriting: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            VStack(alignment: .leading, spacing: 0) {
                if model.isWork { ClientChip(model: model).padding([.leading, .top], 9).transition(.opacity.combined(with: .scale(scale: 0.9, anchor: .leading))) }
                if !model.files.isEmpty || model.isAttaching {
                    ScrollView(.horizontal) {
                        HStack(spacing: 8) {
                            ForEach(model.files) { file in chip(file) }; if model.isAttaching { ProgressView().frame(width: 44, height: 44) }
                        }.padding(.horizontal, 12).padding(.top, 11)
                    }.scrollIndicators(.hidden)
                }
                if let making = model.making {
                    Button {
                        withAnimation(.snappy) { model.making = nil }
                    } label: {
                        Label(making == .picture ? "Make a picture" : "Make a PDF", systemImage: "xmark").labelStyle(TightLabel()).font(.small).foregroundStyle(Look.onCream)
                            .padding(.horizontal, 12).frame(height: 30).background(Look.cream, in: .capsule)
                    }.buttonStyle(.press).padding([.leading, .top], 11)
                }
                HStack(alignment: .bottom, spacing: 2) {
                    Menu("Add", systemImage: "plus") {
                        Button("Photos", systemImage: "photo") { isPhotos = true }
                        Button("Files", systemImage: "folder") { isFiles = true }
                        Button("Make a picture", systemImage: "sparkles") {
                            withAnimation(.snappy) { model.making = .picture }; isWriting = true
                        }
                        Button("Make a PDF", systemImage: "doc.richtext") {
                            withAnimation(.snappy) { model.making = .pdf }; isWriting = true
                        }
                    }
                    .labelStyle(.iconOnly).font(.system(size: 18, weight: .medium)).foregroundStyle(.white).frame(width: 40, height: 40).padding(5).disabled(model.isAnswering)
                    TextField("Ask Viola AI…", text: $model.draft.limited(to: 20_000), axis: .vertical).lineLimit(1 ... 7).font(.text).padding(.vertical, 14).focused($isWriting)
                        .sided(like: model.draft)
                    Button {
                        if model.isAnswering { model.stop() } else { isWriting = false; model.send() }
                    } label: {
                        let isOn = model.canSend || model.isAnswering
                        Image(systemName: model.isAnswering ? "stop.fill" : "arrow.up").font(.system(size: model.isAnswering ? 13 : 16, weight: .bold)).contentTransition(
                            .symbolEffect(.replace)
                        )
                        .foregroundStyle(isOn ? Look.onCream : Look.quiet).frame(width: 38, height: 38).background(
                            isOn ? AnyShapeStyle(Look.cream) : AnyShapeStyle(Look.inset), in: .circle)
                    }
                    .buttonStyle(.press).disabled(!model.canSend && !model.isAnswering).padding(6).accessibilityLabel(model.isAnswering ? "Stop" : "Send")
                }
            }
            .glassEffect(.regular, in: .rect(cornerRadius: 26))
        }
        .photosPicker(isPresented: $isPhotos, selection: $photos, maxSelectionCount: 5, matching: .images)
        .fileImporter(isPresented: $isFiles, allowedContentTypes: [.item], allowsMultipleSelection: true) { result in
            guard case .success(let places) = result else { return }
            model.attach(places.compactMap(Self.read))
        }
        .onChange(of: photos) {
            guard !photos.isEmpty else { return }
            let chosen = photos
            photos = []
            Task {
                var all: [Upload] = []
                for (place, one) in chosen.enumerated() {
                    if let data = try? await one.loadTransferable(type: Data.self), let image = UIImage(data: data),
                        let small = image.fitted(2400).jpegData(compressionQuality: 0.88)
                    {
                        all.append(Upload(name: "photo-\(place + 1).jpg", type: "image/jpeg", data: small))
                    }
                }
                model.attach(all)
            }
        }
    }

    private static func read(_ place: URL) -> Upload? {
        let isOpen = place.startAccessingSecurityScopedResource()
        defer { if isOpen { place.stopAccessingSecurityScopedResource() } }
        guard let data = try? Data(contentsOf: place), data.count <= 40 << 20 else { return nil }
        return Upload(name: place.lastPathComponent, type: UTType(filenameExtension: place.pathExtension)?.preferredMIMEType ?? "application/octet-stream", data: data)
    }

    private func chip(_ file: AssistantFile) -> some View {
        HStack(spacing: 9) {
            if file.isPicture {
                AssetPicture(address: file.address).frame(width: 34, height: 34).clipShape(.rect(cornerRadius: 8))
            } else {
                Image(systemName: file.isReady ? "doc" : "exclamationmark.triangle").foregroundStyle(file.isReady ? Look.cream : Look.late)
            }
            VStack(alignment: .leading, spacing: 1) {
                Text(file.originalName).font(.small).lineLimit(1).frame(maxWidth: 130, alignment: .leading);
                if file.processing == true {
                    Text("Being read").font(.small).foregroundStyle(Look.quiet)
                } else if !file.isReady {
                    Text("Can't be read").font(.small).foregroundStyle(Look.late)
                }
            }
            Button("Remove", systemImage: "xmark") { withAnimation(.snappy) { model.remove(file) } }.labelStyle(.iconOnly).font(.system(size: 10, weight: .bold)).foregroundStyle(
                Look.quiet
            ).frame(width: 24, height: 24)
        }
        .padding(.leading, 6).padding(.trailing, 4).frame(height: 46).background(Look.inset, in: .rect(cornerRadius: 13))
    }
}

/// Whose talk this is, small and inside the box it belongs to. It is fixed once the talk has begun.
private struct ClientChip: View {
    @Bindable var model: AssistantModel
    @State private var isOpen = false

    var body: some View {
        let one = model.client, isFixed = model.talk != nil
        Button {
            isOpen = true
        } label: {
            HStack(spacing: 7) {
                if let one {
                    Logo(address: one.logo, name: one.name, size: 22)
                    Words(one.name).lineLimit(1)
                } else {
                    Image(systemName: "building.2").font(.system(size: 13))
                    Text("Choose a client")
                }
                if !isFixed { Image(systemName: "chevron.down").font(.system(size: 10, weight: .bold)).opacity(0.7) }
            }
            .font(.note).foregroundStyle(one == nil ? Look.onCream : .white).padding(.horizontal, 12).frame(height: 36).frame(maxWidth: 260, alignment: .leading).fixedSize()
            .background(one == nil ? AnyShapeStyle(Look.cream) : AnyShapeStyle(.white.opacity(0.1)), in: .capsule).frame(minHeight: 44).contentShape(.rect)
        }
        .buttonStyle(.press).disabled(isFixed).accessibilityLabel("Client").accessibilityValue(one?.name ?? "None")
        .appSheet(isPresented: $isOpen) {
            ChoiceList(
                title: "Client", options: (model.clients.value ?? []).map { .init(id: $0.id, name: $0.name, picture: $0.logo, isClient: true) }, most: 1,
                chosen: Binding {
                    model.client.map { [$0.id] } ?? []
                } set: { ids in
                    withAnimation(.smooth(duration: 0.25)) { model.client = model.clients.value?.first { ids.contains($0.id) } }
                })
        }
    }
}

private struct EditSheet: View {
    @State var text: String
    var send: (String) -> Void
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        FormSheet(
            title: "Your message", action: "Ask", problem: { text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "Write something." : nil },
            send: { send(text.trimmingCharacters(in: .whitespacesAndNewlines)) }
        ) {
            Section {
                TextField("", text: $text.limited(to: 20_000), axis: .vertical).sided(like: text).lineLimit(4 ... 20)
            } footer: {
                Text("Viola AI answers again. What came after it stays under the other versions.")
            }
        }
    }
}

/// A short version of an answer, read by a person before it becomes a client's note.
private struct SummarySheet: View {
    var model: AssistantModel
    var message: AssistantMessage
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var client: String?
    @State private var summary: AssistantSummary?
    @State private var problem: String?
    @State private var isBusy = false

    var body: some View {
        NavigationStack {
            Form {
                if let problem { Label(problem, systemImage: "exclamationmark.circle").foregroundStyle(Look.late) }
                Section {
                    ChoiceRow(title: "Client", options: (model.clients.value ?? []).map { .init(id: $0.id, name: $0.name, picture: $0.logo, isClient: true) }, one: $client).disabled(isBusy)
                }
                if let summary {
                    Section {
                        MarkdownView(text: summary.summary)
                    } header: {
                        Text("What will be saved")
                    } footer: {
                        Text(model.isWork ? "The team can use it in Client." : "Only your own talks use it.")
                    }
                } else if isBusy {
                    Section {
                        HStack {
                            ProgressView(); Text("Making it short").foregroundStyle(Look.quiet)
                        }
                    }
                }
            }
            .font(.text).navigationTitle("Save to notes").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark", role: .close) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button("Save", systemImage: "checkmark", role: .confirm) { save() }.disabled(summary?.approval == nil || isBusy) }
            }
        }
        .presentationDetents([.medium, .large])
        .onAppear { client = model.client?.id }
        .task(id: client) {
            summary = nil
            guard let client, let number = message.number else { return }
            (isBusy, problem) = (true, nil)
            do { summary = try await person.workspace.summary(of: number, for: client, isWork: model.isWork) } catch is CancellationError { return } catch {
                problem = error.localizedDescription
            }
            isBusy = false
        }
    }
    private func save() {
        guard let client, let number = message.number, let approval = summary?.approval else { return }
        isBusy = true
        Task {
            if await person.change("The notes are saved.", { try await person.workspace.saveSummary(approval, of: number, for: client, isWork: model.isWork) }) { dismiss() };
            isBusy = false
        }
    }
}

// MARK: The other talks

private struct AssistantHistoryView: View {
    var model: AssistantModel
    @Environment(\.dismiss) private var dismiss
    @State private var search = ""
    @State private var renaming: AssistantTalk?
    @State private var name = ""
    @State private var deleting: AssistantTalk?

    var body: some View {
        NavigationStack {
            List {
                let talks = (model.talks.value ?? []).filter { search.isEmpty || $0.title.localizedStandardContains(search) }
                ForEach(groups(talks), id: \.title) { group in
                    Section(group.title) {
                        ForEach(group.talks) { talk in
                            Button {
                                dismiss(); Task { await model.open(talk.id) }
                            } label: {
                                HStack {
                                    VStack(alignment: .leading, spacing: 3) {
                                        Words(talk.title).font(.text).foregroundStyle(.white).lineLimit(1);
                                        if let id = talk.workspaceClientId {
                                            Text(model.clients.value?.first { $0.id == id }?.name ?? "Client").font(.small).foregroundStyle(Look.cream)
                                        }
                                    }; Spacer(); if talk.id == model.talk { Image(systemName: "checkmark").foregroundStyle(Look.cream) }
                                }
                            }
                            .swipeActions {
                                Button("Delete", systemImage: "trash", role: .destructive) { deleting = talk };
                                Button("Rename", systemImage: "pencil") { rename(talk) }.tint(Look.gold)
                            }
                            .contextMenu {
                                Button("Rename", systemImage: "pencil") { rename(talk) }; Button("Delete", systemImage: "trash", role: .destructive) { deleting = talk }
                            }
                        }
                    }
                }
            }
            .overlay {
                if model.talks.value?.isEmpty == true {
                    Quiet(icon: "bubble.left.and.bubble.right", title: "No talks yet")
                } else if model.talks.value == nil {
                    if let problem = model.talks.error {
                        Quiet(icon: "wifi.slash", title: "This could not be loaded", words: problem, retry: model.talks.refreshSoon)
                    } else {
                        ProgressView()
                    }
                }
            }
            .searchable(text: $search, placement: .navigationBarDrawer(displayMode: .always), prompt: "Search your talks").refreshable { await model.talks.refresh() }
            .navigationTitle("Your talks").navigationBarTitleDisplayMode(.inline).disabled(model.isAnswering)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark", role: .close) { dismiss() } } }
            .alert(
                "Rename",
                isPresented: Binding {
                    renaming != nil
                } set: {
                    if !$0 { renaming = nil }
                }, presenting: renaming
            ) { talk in
                TextField("Name", text: $name.limited(to: 200))
                Button("Cancel", role: .cancel) {}
                Button("Save") {
                    let words = name.trimmingCharacters(in: .whitespaces); if !words.isEmpty { Task { await model.rename(talk.id, words) } }
                }
            }
            .confirmationDialog(
                "Delete this talk?",
                isPresented: Binding {
                    deleting != nil
                } set: {
                    if !$0 { deleting = nil }
                }, titleVisibility: .visible, presenting: deleting
            ) { talk in
                Button("Delete", role: .destructive) { Task { await model.delete(talk.id) } }
            } message: { _ in
                Text("Its messages and files are gone for good.")
            }
        }
        .task { await model.talks.refresh() }
    }
    private func rename(_ talk: AssistantTalk) { name = talk.title; renaming = talk }
    private func groups(_ talks: [AssistantTalk]) -> [(title: String, talks: [AssistantTalk])] {
        let today = Day(at: .now)
        let parts = Dictionary(grouping: talks) { talk -> Int in
            guard let date = talk.changed else { return 3 }
            let days = Day(at: date).days(to: today)
            return days <= 0 ? 0 : days == 1 ? 1 : days < 7 ? 2 : 3
        }
        return ["Today", "Yesterday", "This week", "Earlier"].enumerated().compactMap { place, title in parts[place].map { (title, $0) } }
    }
}

/// A file that Viola AI made: look at it, change its text, share it.
struct PaperSheet: View {
    var name: String
    var talk: String
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var paper: AssistantPaper?
    @State private var text = ""
    @State private var problem: String?
    @State private var previewed: URL?
    @State private var shared: Shared?
    @State private var isBusy = false
    private struct Shared: Identifiable { var id: URL }

    var body: some View {
        NavigationStack {
            Form {
                if let problem { Label(problem, systemImage: "exclamationmark.circle").foregroundStyle(Look.late) }
                Section {
                    Button("Look at it", systemImage: "eye") { fetch { previewed = $0 } }
                    Button("Share or save it", systemImage: "square.and.arrow.up") { fetch { shared = Shared(id: $0) } }
                }
                .disabled(isBusy)
                if paper != nil {
                    Section {
                        TextField("", text: $text, axis: .vertical).font(.system(.footnote, design: .monospaced)).lineLimit(8 ... 60).autocorrectionDisabled()
                            .textInputAutocapitalization(.never)
                    } header: {
                        Text("Its text")
                    } footer: {
                        if paper?.isMade == true { Text("The file is made from this text.") }
                    }
                } else if problem == nil {
                    ProgressView().frame(maxWidth: .infinity)
                }
            }
            .font(.text).navigationTitle(name).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark", role: .close) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    if isBusy { ProgressView() } else { Button("Save", systemImage: "checkmark", role: .confirm) { save() }.disabled(paper == nil || text == paper?.content) }
                }
            }
            .quickLookPreview($previewed).appSheet(item: $shared) { ShareSheet(items: [$0.id]) }
        }
        .task { do { paper = try await person.workspace.assistantPaper(name, in: talk); text = paper?.content ?? "" } catch { problem = error.localizedDescription } }
    }
    private func fetch(_ done: @escaping (URL) -> Void) {
        isBusy = true
        Task {
            do { done(try await Downloads.file(person.workspace.paperAddress(name, in: talk), named: name)) } catch {
                person.tell("This file could not be made. Try again.", isProblem: true)
            }; isBusy = false
        }
    }
    private func save() {
        isBusy = true
        Task {
            if await person.change("The file is saved.", { try await person.workspace.savePaper(name, text, in: talk) }) { paper?.content = text }; isBusy = false
        }
    }
}
