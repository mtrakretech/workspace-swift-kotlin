import SwiftUI
import WorkspaceCore

/// What Viola AI remembers: about the person, and about each client.
struct AssistantNotesView: View {
    @Environment(SignedIn.self) private var person
    @State private var client: String?
    @State private var opened: AssistantNote?
    @State private var isNaming = false
    @State private var name = ""

    var body: some View {
        let clients = person.assistant.clients.value ?? []
        Loaded(areas: ["ai"]) {
            try await person.workspace.assistantNotes()
        } content: { all, remote in
            Panel(padding: 14, radius: 18) {
                ChoiceRow(
                    title: "About", options: [.init(id: "", name: "Me")] + clients.map { .init(id: $0.id, name: $0.name, picture: $0.logo, isClient: true) },
                    one: Binding {
                        client ?? ""
                    } set: {
                        client = $0?.isEmpty == false ? $0 : nil
                    })
            }
            let shown = all.filter { note in client.map { note.path.hasPrefix("/clients/\($0)/") } ?? !note.path.hasPrefix("/clients/") }
            if shown.isEmpty {
                Quiet(
                    icon: "brain", title: "Nothing noted yet",
                    words: client == nil ? "Viola AI writes here what you want it to remember." : "Save a good answer from Work, or write a note.")
            }
            ForEach(shown) { note in
                Button {
                    opened = note
                } label: {
                    Panel(padding: 15, radius: 18) {
                        HStack {
                            Image(systemName: "doc.text").foregroundStyle(Look.cream); Text(note.name).font(.strong); Spacer();
                            Image(systemName: "chevron.right").font(.system(size: 12, weight: .semibold)).foregroundStyle(Look.faint)
                        }
                    }
                }.buttonStyle(.press)
            }
        }
        .beside { _, remote in
            Color.clear
                .sheet(item: $opened) { note in
                    NoteSheet(
                        note: note, load: { try await person.workspace.assistantNote(note.path) }, history: { try await person.workspace.assistantRevisions(note.path) },
                        save: { try await person.workspace.saveNote($0, $1) }, restore: { try await person.workspace.restoreNote(note.path, $0) },
                        delete: { try await person.workspace.deleteNote($0) }
                    ) { remote.refreshSoon() }
                }
        }
        .navigationTitle("Notes it remembers").navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button("New note", systemImage: "plus") {
                    name = ""; isNaming = true
                }
            }
        }
        .alert("New note", isPresented: $isNaming) {
            TextField("Name, in English letters", text: $name).autocorrectionDisabled()
            Button("Cancel", role: .cancel) {}
            Button("Write it") {
                if let path = AssistantNote.path(name, client: client) {
                    opened = AssistantNote(path: path)
                } else {
                    person.tell("Use English letters, numbers and - in the name.", isProblem: true)
                }
            }
        }
    }
}

/// One note, with its earlier versions.
struct NoteSheet: View {
    var note: AssistantNote
    var load: () async throws -> AssistantNote
    var history: () async throws -> [AssistantRevision]
    var save: (AssistantNote, String) async throws -> Void
    var restore: ((String) async throws -> Void)?
    var delete: ((AssistantNote) async throws -> Void)?
    var changed: () -> Void
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var now: AssistantNote?
    @State private var head = ""
    @State private var text = ""
    @State private var before = ""
    @State private var versions: [AssistantRevision] = []
    @State private var problem: String?
    @State private var isBusy = false
    @State private var isDeleting = false

    var body: some View {
        NavigationStack {
            Form {
                if let problem { Label(problem, systemImage: "exclamationmark.circle").foregroundStyle(Look.late) }
                if now != nil {
                    Section {
                        TextField("Write what it should remember", text: $text, axis: .vertical).lineLimit(8 ... 60).multilineTextAlignment(
                            text.readsFromRight ? .trailing : .leading)
                    }
                } else if problem == nil {
                    ProgressView().frame(maxWidth: .infinity)
                }
                if !versions.isEmpty, let restore {
                    Section("Earlier versions") {
                        ForEach(versions) { one in
                            Button {
                                run("The earlier version is back.") { try await restore(one.id) }
                            } label: {
                                HStack {
                                    Text(one.date.map { "\(Clock.shortDay($0)), \(Clock.time($0))" } ?? one.version); Spacer(); Text("Use it").foregroundStyle(Look.cream)
                                }
                            }.foregroundStyle(.white)
                        }
                    }
                }
                if now?.version != "new", delete != nil { Section { Button("Delete this note", role: .destructive) { isDeleting = true } } }
            }
            .font(.text).disabled(isBusy).scrollDismissesKeyboard(.interactively)
            .navigationTitle(note.name).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark", role: .close) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    if isBusy {
                        ProgressView()
                    } else {
                        Button("Save", systemImage: "checkmark", role: .confirm) { if let now { run("The note is saved.") { try await save(now, head + text) } } }.disabled(
                            now == nil || text == before || text.isEmpty)
                    }
                }
            }
            .confirmationDialog("Delete this note?", isPresented: $isDeleting, titleVisibility: .visible) {
                Button("Delete", role: .destructive) { if let now, let delete { run("The note is deleted.") { try await delete(now) } } }
            } message: {
                Text("Viola AI forgets it.")
            }
        }
        .interactiveDismissDisabled(text != before)
        .task {
            if note.version == "new" { now = note; return }
            do { let found = try await load(); now = found; (head, text) = AssistantNote.split(found.content ?? ""); before = text } catch { problem = error.localizedDescription }
            versions = (try? await history()) ?? []
        }
    }
    private func run(_ words: String, _ work: @escaping () async throws -> Void) {
        isBusy = true
        Task {
            if await person.change(words, work) { changed(); dismiss() }; isBusy = false
        }
    }
}

/// How Viola AI answers one person: its manner, and what it should know about them.
struct AssistantRulesView: View {
    @Environment(SignedIn.self) private var person
    @State private var chosen: String?
    @State private var people: [AssistantPerson] = []
    @State private var rules: AssistantRules?
    @State private var saved = AssistantRules()
    @State private var problem: String?
    @State private var isBusy = false

    var body: some View {
        Form {
            if let problem { Text(problem).foregroundStyle(Look.late) }
            if people.count > 1 { Section { ChoiceRow(title: "For", options: people.map { .init(id: $0.id, name: $0.displayName) }, one: $chosen) } }
            if let now = rules {
                let bind = Binding {
                    rules ?? now
                } set: {
                    rules = $0
                }
                Section {
                    TextField("For example: short answers, in Kurdish", text: bind.behavior.limited(to: 6000), axis: .vertical).lineLimit(4 ... 20)
                } header: {
                    Text("How it answers")
                }
                Section {
                    TextField("For example: I write the captions for our cafes", text: bind.custom.limited(to: 6000), axis: .vertical).lineLimit(4 ... 20)
                } header: {
                    Text("What it should know")
                } footer: {
                    Text("Up to 6000 letters each.")
                }
            } else if problem == nil {
                ProgressView().frame(maxWidth: .infinity)
            }
        }
        .font(.text).scrollContentBackground(.hidden).scrollDismissesKeyboard(.interactively)
        .navigationTitle("How it answers").navigationBarTitleDisplayMode(.inline)
        .toolbar { ToolbarItem(placement: .confirmationAction) { if isBusy { ProgressView() } else { Button("Save") { save() }.disabled(rules == nil || rules == saved) } } }
        .task(id: chosen) {
            do {
                let answer = try await person.workspace.assistantRules(of: chosen)
                (rules, saved, problem) = (answer.rules, answer.rules, nil)
                if people.isEmpty { people = answer.people; if chosen == nil, !answer.people.isEmpty { chosen = answer.me } }
            } catch is CancellationError {} catch { problem = error.localizedDescription }
        }
    }
    private func save() {
        guard let rules else { return }
        isBusy = true
        Task {
            if await person.change("Viola AI answers that way from now on.", { try await person.workspace.saveAssistantRules(rules, of: chosen) }) { saved = rules }; isBusy = false
        }
    }
}

/// Keys with which other programs use Viola AI.
struct AssistantKeysView: View {
    @Environment(SignedIn.self) private var person
    @State private var isMaking = false
    @State private var made: AssistantKey?
    @State private var ending: AssistantKey?

    var body: some View {
        Loaded {
            try await person.workspace.assistantKeys()
        } content: { keys, remote in
            if let value = made?.value {
                Panel(padding: 17, radius: 20, line: Look.cream.opacity(0.4)) {
                    VStack(alignment: .leading, spacing: 11) {
                        Text("Copy this key now").font(.title)
                        Text("It is shown only this once.").font(.note).foregroundStyle(Look.quiet)
                        Text(value).font(.system(.footnote, design: .monospaced)).textSelection(.enabled).padding(12).frame(maxWidth: .infinity, alignment: .leading).background(
                            Look.inset, in: .rect(cornerRadius: 12)
                        ).privacySensitive()
                        MainButton(title: "Copy", icon: "doc.on.doc") {
                            UIPasteboard.general.setItems([["public.utf8-plain-text": value]], options: [.localOnly: true, .expirationDate: Date.now.addingTimeInterval(180)]);
                            person.tell("Copied for three minutes.")
                        }
                    }
                }
            }
            if keys.isEmpty { Quiet(icon: "key", title: "No keys yet", words: "Another program needs one to use Viola AI for you.") }
            ForEach(keys) { key in
                Panel(padding: 15, radius: 18) {
                    HStack(alignment: .top) {
                        VStack(alignment: .leading, spacing: 5) {
                            Text(key.name).font(.strong)
                            Text("\(key.prefix)…").font(.system(.caption, design: .monospaced)).foregroundStyle(Look.quiet)
                            Text(key.scopes.compactMap { scope in AssistantKey.scopes.first { $0.id == scope }?.title }.joined(separator: ", ")).font(.small).foregroundStyle(
                                Look.faint)
                            if !key.isOff { Text(key.ends.map { "Until \(Clock.day($0))" } ?? "Without an end").font(.small).foregroundStyle(Look.faint) }
                        }
                        Spacer()
                        if key.isOff { Tag(text: "Off", tint: Look.faint) } else { Button("End") { ending = key }.font(.strong).foregroundStyle(Look.late) }
                    }
                }
                .opacity(key.isOff ? 0.6 : 1)
            }
        }
        .beside { _, remote in
            Color.clear
                .sheet(isPresented: $isMaking) {
                    KeySheet {
                        made = $0; remote.refreshSoon()
                    }
                }
                .confirmationDialog(
                    "End this key?",
                    isPresented: Binding {
                        ending != nil
                    } set: {
                        if !$0 { ending = nil }
                    }, titleVisibility: .visible, presenting: ending
                ) { key in
                    Button("End it", role: .destructive) {
                        Task {
                            await person.change("The key is off.") { try await person.workspace.endAssistantKey(key.id) }; await remote.refresh()
                        }
                    }
                } message: { _ in
                    Text("Programs that use it stop working at once.")
                }
        }
        .navigationTitle("Keys for programs").navigationBarTitleDisplayMode(.inline)
        .toolbar { ToolbarItem(placement: .topBarTrailing) { Button("New key", systemImage: "plus") { isMaking = true } } }
        .onDisappear { made = nil }
    }
}

private struct KeySheet: View {
    var made: (AssistantKey) -> Void
    @Environment(SignedIn.self) private var person
    @State private var name = "My program"
    @State private var scopes = Set(AssistantKey.scopes.prefix(5).map(\.id))
    @State private var isForever = false
    var body: some View {
        FormSheet(
            title: "New key", action: "Make", problem: { name.trimmingCharacters(in: .whitespaces).isEmpty ? "Give it a name." : scopes.isEmpty ? "Choose what it may do." : nil },
            send: { made(try await person.workspace.makeAssistantKey(name, AssistantKey.scopes.map(\.id).filter(scopes.contains), isForever: isForever)) }
        ) {
            Section { TextField("Name", text: $name.limited(to: 100)) }
            Section("What it may do") {
                ForEach(AssistantKey.scopes.filter { person.access.isAdmin || !$0.id.hasPrefix("admin:") }, id: \.id) { one in
                    Toggle(
                        one.title,
                        isOn: Binding {
                            scopes.contains(one.id)
                        } set: {
                            if $0 { scopes.insert(one.id) } else { scopes.remove(one.id) }
                        }
                    ).tint(Look.gold)
                }
            }
            Section {
                Toggle("Never ends", isOn: $isForever).tint(Look.gold)
            } footer: {
                Text("Otherwise it ends after 90 days.")
            }
        }
    }
}
