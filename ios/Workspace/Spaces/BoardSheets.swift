import QuickLook
import SwiftUI
import WorkspaceCore

/// One card, opened: its name, words, files, links and colour.
struct CardSheet: View {
    var model: BoardModel
    var card: SpaceCard
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var title = ""
    @State private var text = ""
    @State private var colour = "#c2c2c2"
    @State private var selection: TextSelection?
    @State private var files: [Upload] = []
    @State private var link = ""
    @State private var pictures: Gallery?
    @State private var previewed: URL?
    @State private var loading: String?
    @State private var isDeleting = false
    @State private var isBusy = false
    private struct Gallery: Identifiable { let id = UUID(); var all: [PictureViewer.Picture], shown: Int }

    /// The card as it is now: files that were just added show at once.
    private var now: SpaceCard { model.board?.card(card.id) ?? card }
    private var canEdit: Bool { model.board?.canEdit == true }

    private var address: URL {
        let board = person.workspace.site.appending(path: "clients-calendar/spaces/\(model.id)")
        return URL(string: "#node-\(card.id)", relativeTo: board)?.absoluteURL ?? board
    }

    @ViewBuilder private var joined: some View {
        let wires = model.wires.filter { $0.from == card.id || $0.to == card.id }
        if !wires.isEmpty {
            Section("Joined with") {
                ForEach(wires) { wire in
                    LabeledContent(name(of: wire.from == card.id ? wire.to : wire.from)) {
                        Button("Cut", systemImage: "scissors") { model.cut(wire) }.labelStyle(.iconOnly).foregroundStyle(Look.late)
                    }
                }
            }
        }
    }

    var body: some View {
        NavigationStack {
            Form {
                Section { TextField(card.kind.title, text: $title.limited(to: 255)).font(.title).disabled(!canEdit) }
                if card.kind.isWritten { words } else { references }
                if canEdit {
                    Section { ColourRow(title: "Colour of its lines", colour: $colour) }
                    joined
                    Section {
                        if card.kind.isWritten {
                            Button("Duplicate", systemImage: "plus.square.on.square") {
                                run("A copy is beside it.") { try await person.workspace.duplicateCard(card.id, in: model.id) }
                            }
                            Button("Save to the library", systemImage: "books.vertical") {
                                let words = title.trimmingCharacters(in: .whitespaces).ifEmpty(String(text.prefix(40))).ifEmpty(card.kind.title);
                                run("It is in the library.") { try await person.workspace.keepCard(card.id, as: words, in: model.id) }
                            }
                        }
                        ShareLink("Share a link to it", item: address)
                        Button("Delete", systemImage: "trash", role: .destructive) { isDeleting = true }
                    }
                }
            }
            .font(.text).scrollDismissesKeyboard(.interactively).disabled(isBusy)
            .navigationTitle(card.kind.title).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark", role: .close) { dismiss() } }
                if canEdit {
                    ToolbarItem(placement: .confirmationAction) { if isBusy { ProgressView() } else { Button("Save", systemImage: "checkmark", role: .confirm) { save() } } }
                }
            }
            .confirmationDialog("Delete this card?", isPresented: $isDeleting, titleVisibility: .visible) {
                Button("Delete", role: .destructive) { run(nil) { try await person.workspace.deleteCard(card.id, in: model.id) } }
            } message: {
                Text(now.assets.isEmpty ? "Its lines go away too." : "Its files and lines go away too.")
            }
            .quickLookPreview($previewed)
            .fullScreenCover(item: $pictures) { PictureViewer(pictures: $0.all, shown: $0.shown) }
        }
        .presentationDetents([.large])
        .onAppear { (title, text, colour) = (card.title ?? "", card.content ?? "", card.colour) }
    }

    private func name(of id: Int) -> String {
        guard let other = model.board?.card(id) else { return "Card" }
        return other.kind == .task ? model.board?.tasks.first { $0.id == other.task }.map { "\($0.client?.name ?? "Task"), \($0.typeName)" } ?? "Task" : other.name
    }

    private var words: some View {
        Section {
            if canEdit {
                HStack(spacing: 10) {
                    Button("Bold", systemImage: "bold") { mark("**") }; Button("Italic", systemImage: "italic") { mark("*") }; Spacer()
                }.labelStyle(.iconOnly).buttonStyle(.bordered)
            }
            TextField("Write here", text: $text.limited(to: 10_000), selection: $selection, axis: .vertical).lineLimit(8 ... 40).multilineTextAlignment(
                text.readsFromRight ? .trailing : .leading
            ).disabled(!canEdit)
        } footer: {
            if canEdit { Text("Two stars make **bold** words and one star *leaning* ones.") }
        }
    }

    private var references: some View {
        Group {
            let shown = now.assets, images = shown.filter(\.isPicture)
            if !images.isEmpty {
                Section {
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 96), spacing: 8)], spacing: 8) {
                        ForEach(images) { one in
                            Button {
                                pictures = Gallery(all: images.map { .address($0.url) }, shown: images.firstIndex(of: one) ?? 0)
                            } label: {
                                AssetPicture(address: one.url).frame(height: 96).clipShape(.rect(cornerRadius: 11))
                            }.buttonStyle(.press).accessibilityLabel(one.name)
                        }
                    }
                }
            }
            let others = shown.filter { !$0.isPicture }
            if !others.isEmpty || card.fileName != nil || card.content?.isEmpty == false {
                Section("Files and links") {
                    if let name = card.fileName { file(name, "/clients-calendar/spaces/files/\(card.id)") }
                    if let link = card.content, let url = URL(string: link), !link.isEmpty { Link(destination: url) { Label(link, systemImage: "link").lineLimit(1) } }
                    ForEach(others) { one in
                        if one.isFile {
                            file(one.name, one.url)
                        } else if let url = URL(string: one.url) {
                            Link(destination: url) { Label(one.name, systemImage: "link").lineLimit(1) }
                        }
                    }
                }
            }
            if canEdit {
                Section {
                    UploadRows(files: $files, most: 20)
                } header: {
                    Text("Add files")
                } footer: {
                    Text("Up to 20 at once, 50 MB each.")
                }
                Section("Add a link") { TextField("https://", text: $link).keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled() }
            }
        }
    }

    private func file(_ name: String, _ address: String) -> some View {
        Button {
            guard loading == nil, let url = person.workspace.http.resolve(address) else { return }
            loading = address
            Task {
                do { previewed = try await Downloads.file(url, named: name) } catch { person.tell("This file could not be opened.", isProblem: true) }; loading = nil
            }
        } label: {
            HStack {
                Label(name, systemImage: "doc").lineLimit(1); Spacer(); if loading == address { ProgressView() }
            }
        }
    }

    private func mark(_ sign: String) {
        guard case .selection(let range)? = selection?.indices, range.upperBound <= text.endIndex else { text += sign + sign; return }
        let inside = String(text[range]), start = text.distance(from: text.startIndex, to: range.lowerBound)
        text.replaceSubrange(range, with: sign + inside + sign)
        selection = TextSelection(insertionPoint: text.index(text.startIndex, offsetBy: min(text.count, start + sign.count + inside.count)))
    }

    private func run(_ words: String?, _ work: @escaping () async throws -> Void) {
        isBusy = true
        Task {
            if await model.send(words, work) { dismiss() }; isBusy = false
        }
    }

    private func save() {
        var others: [String: JSON] = [:]
        let name = title.trimmingCharacters(in: .whitespaces), address = link.trimmingCharacters(in: .whitespaces)
        if name != (card.title ?? "") { others["title"] = name.isEmpty ? .null : .string(name) }
        if colour.lowercased() != card.colour.lowercased() { others["wire_color"] = .string(colour) }
        if !address.isEmpty, URL(string: address)?.scheme?.hasPrefix("http") != true { return person.tell("A link starts with https://", isProblem: true) }
        isBusy = true
        Task {
            var isSaved = await model.write(card, card.kind.isWritten ? text : card.content ?? "", others)
            if isSaved, !files.isEmpty || !address.isEmpty {
                isSaved = await model.send { try await person.workspace.addAssets(files, link: address.isEmpty ? nil : address, to: card.id, in: model.id) }
            }
            if isSaved { dismiss() }
            isBusy = false
        }
    }
}

/// A calendar task, made or changed from the board.
struct SpaceTaskSheet: View {
    var model: BoardModel
    var board: SpaceBoard
    var card: SpaceCard?
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var wish = SpaceTaskWish(day: Day(at: .now))
    @State private var isRemoving = false

    var body: some View {
        let task = board.tasks.first { $0.id == card?.task }
        FormSheet(
            title: card == nil ? "New task" : "Task", action: "Save", problem: { wish.problem },
            send: {
                if let card { try await person.workspace.changeSpaceTask(card.id, wish, in: model.id) } else { try await person.workspace.addSpaceTask(wish, in: model.id) }
                person.tell(card == nil ? "The task is in the calendar and on the board." : "The task is saved.")
                await model.refresh()
            }
        ) {
            Section {
                ChoiceRow(title: "Client", options: board.clients.map { .init(id: $0.id, name: $0.name, picture: $0.picture, isClient: true) }, one: $wish.client)
                ChoiceRow(title: "Who does it", options: board.employees.map { .init(id: $0.id, name: $0.name, picture: $0.picture) }, one: $wish.person)
                Picker("Kind of work", selection: $wish.type) {
                    Text("Choose").tag(Int?.none); ForEach(board.workTypes) { Text($0.name).tag(Int?.some($0.id)) }
                }
                DayRow(title: "Day", day: $wish.day)
                if card == nil { Picker("This day is for", selection: $wish.phase) { ForEach(SpaceTaskWish.Phase.allCases) { Text($0.title).tag($0) } } }
            }
            if let card, board.canEdit {
                Section {
                    Button("Take it off the board", role: .destructive) { isRemoving = true }
                } footer: {
                    Text("The task stays in the calendar.")
                }
                .confirmationDialog("Take this task off the board?", isPresented: $isRemoving, titleVisibility: .visible) {
                    Button("Take it off", role: .destructive) { Task { if await model.send(nil, { try await person.workspace.deleteCard(card.id, in: model.id) }) { dismiss() } } }
                } message: {
                    Text("The task stays in the calendar.")
                }
            }
        }
        .onAppear { if let task { wish = SpaceTaskWish(task, today: Day(at: .now)) } }
    }
}

/// Pieces that somebody saved from a board.
struct PieceList: View {
    var model: BoardModel
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            List(model.board?.library ?? []) { piece in
                Button {
                    let place = model.middle; Task { if await model.send(nil, { try await person.workspace.addPiece(piece.id, at: place, in: model.id) }) { dismiss() } }
                } label: {
                    Label(piece.title, systemImage: SpaceCard.Kind(rawValue: piece.kind)?.icon ?? "textformat").foregroundStyle(.white)
                }
            }
            .font(.text).disabled(model.isBusy)
            .overlay {
                if model.board?.library.isEmpty != false { Quiet(icon: "books.vertical", title: "Nothing saved yet", words: "Open a card and choose Save to the library.") }
            }
            .navigationTitle("Library").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark", role: .close) { dismiss() } } }
        }
        .presentationDetents([.medium, .large])
    }
}

/// Viola AI writes a text, and a person decides whether it becomes a card.
struct SpaceWriter: View {
    var model: BoardModel
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var wish = ""
    @State private var text = ""
    @State private var problem: String?
    @State private var running: Task<Void, Never>?

    var body: some View {
        NavigationStack {
            Form {
                Section("What should it write?") { TextField("Describe the text you need", text: $wish, axis: .vertical).lineLimit(3 ... 10) }
                Section {
                    Button(running == nil ? text.isEmpty ? "Write it" : "Write it again" : "Stop", systemImage: running == nil ? "sparkles" : "stop.fill") {
                        if let running { running.cancel() } else { write() }
                    }.disabled(running == nil && wish.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }
                if let problem { Text(problem).foregroundStyle(Look.late) }
                if !text.isEmpty {
                    Section("Its text") {
                        TextField("", text: $text, axis: .vertical).lineLimit(4 ... 30).multilineTextAlignment(text.readsFromRight ? .trailing : .leading).disabled(running != nil)
                    }
                }
            }
            .font(.text).scrollDismissesKeyboard(.interactively).navigationTitle("Write with Viola AI").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Close", systemImage: "xmark", role: .close) {
                        running?.cancel(); dismiss()
                    }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Add to the board", systemImage: "checkmark", role: .confirm) {
                        let place = model.middle, words = String(text.prefix(10_000));
                        Task { if await model.send(nil, { try await person.workspace.addCard(.text, words, at: place, in: model.id) }) { dismiss() } }
                    }.disabled(text.isEmpty || running != nil || model.isBusy)
                }
            }
        }
        .presentationDetents([.large])
    }

    private func write() {
        (text, problem) = ("", nil)
        running = Task {
            var reply = AssistantReply()
            do {
                for try await line in try await person.workspace.ask(AssistantQuestion(wish)) { reply.take(line); text = reply.text };
                problem = reply.problem ?? (reply.isDone ? nil : "The answer stopped before its end.")
            } catch is CancellationError {} catch { problem = error.localizedDescription }
            running = nil
        }
    }
}
