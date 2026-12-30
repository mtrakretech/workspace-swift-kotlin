import SwiftUI
import WorkspaceCore

/// Viola AI's administration, for a super administrator.
struct AssistantAdminView: View {
    @Environment(Navigator.self) private var navigator
    var body: some View {
        ScrollView {
            VStack(spacing: 12) {
                row("person.2", "People", "Who can use Viola AI", .people)
                row("cpu", "Models", "Which model answers whom", .models)
                row("chart.bar", "Use", "Questions, tokens and cost", .use)
                row("brain", "Everybody's notes", "What it remembers of each person", .notes)
                row("folder", "Its own clients", "Notes that belong to no workspace client", .folders)
                row("puzzlepiece.extension", "Apify", "Reads public Instagram profiles", .plugin)
                row("server.rack", "Provider", "Where the models come from", .provider)
            }
            .padding(.horizontal, 20).padding(.vertical, 8).frame(maxWidth: 660).frame(maxWidth: .infinity)
        }
        .navigationTitle("Administration").navigationBarTitleDisplayMode(.inline)
    }
    private func row(_ icon: String, _ title: String, _ words: String, _ part: AssistantPart) -> some View {
        ProfileRow(icon: icon, title: title, words: words) { navigator.open(.assistantPart(part)) }
    }
}

enum AssistantPart: String, Hashable { case people, models, use, notes, folders, plugin, provider }

struct AssistantPartView: View {
    var part: AssistantPart
    var body: some View {
        switch part {
        case .people: AssistantPeople()
        case .models: AssistantModels()
        case .use: AssistantUseView()
        case .notes: AssistantAllNotes()
        case .folders: AssistantFolders()
        case .plugin: AssistantPluginView()
        case .provider: AssistantProviderView()
        }
    }
}

private struct AssistantPeople: View {
    @Environment(SignedIn.self) private var person
    @State private var search = ""
    @State private var status = "all"
    @State private var opened: AssistantAccount?

    var body: some View {
        Loaded(width: 900) {
            try await person.workspace.assistantAccounts()
        } content: { all, remote in
            let waiting = all.filter { $0.status == .pending }
            Choices(all: [("all", "All \(all.count)"), ("PENDING", "Waiting \(waiting.count)"), ("APPROVED", "In use"), ("SUSPENDED", "Stopped")], chosen: $status)
            if waiting.count > 1 {
                QuietButton(title: "Let all \(waiting.count) in", icon: "checkmark") {
                    Task {
                        await person.change("They can use Viola AI now.") { try await person.workspace.changeAssistantAccounts(waiting.map(\.id), status: .approved) };
                        await remote.refresh()
                    }
                }
            }
            let shown = all.filter {
                (status == "all" || $0.status.rawValue == status)
                    && (search.isEmpty || $0.displayName.localizedStandardContains(search) || $0.email.localizedStandardContains(search))
            }
            if shown.isEmpty { Quiet(icon: "person.2", title: "Nobody here") }
            ForEach(shown) { one in
                Button {
                    opened = one
                } label: {
                    Panel(padding: 14, radius: 18) {
                        HStack(spacing: 12) {
                            Portrait(address: nil, name: one.displayName, size: 42)
                            VStack(alignment: .leading, spacing: 3) {
                                Words(one.displayName).font(.strong); Text(one.email).font(.small).foregroundStyle(Look.quiet).lineLimit(1);
                                Text("\(one.talks) talks, \(one.notes) notes").font(.small).foregroundStyle(Look.faint)
                            }
                            Spacer()
                            if one.isAdmin { Tag(text: "Admin", tint: Look.cream) }
                            if one.status != .approved { Tag(text: one.status.title, tint: one.status == .pending ? Look.design : Look.late) }
                        }
                    }
                }
                .buttonStyle(.press)
            }
        }
        .beside { _, remote in
            Color.clear
                .appSheet(item: $opened) { AssistantAccountSheet(account: $0, status: $0.status, isAdmin: $0.isAdmin) { remote.refreshSoon() } }
        }
        .searchable(text: $search, prompt: "Name or email").navigationTitle("People").navigationBarTitleDisplayMode(.inline)
    }
}

private struct AssistantAccountSheet: View {
    var account: AssistantAccount
    @State var status: AssistantAccount.Status
    @State var isAdmin: Bool
    var changed: () -> Void
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var isDeleting = false
    var body: some View {
        FormSheet(
            title: account.displayName, action: "Save", problem: { nil },
            send: {
                try await person.workspace.changeAssistantAccounts([account.id], status: status, isAdmin: isAdmin); person.tell("\(account.displayName)'s access is saved.");
                changed()
            }
        ) {
            Section {
                Picker("Access", selection: $status) { ForEach(AssistantAccount.Status.allCases) { Text($0.title).tag($0) } };
                Toggle("Administers Viola AI", isOn: $isAdmin).tint(Look.gold)
            } footer: {
                Text("Which model this person gets is chosen under Models.")
            }
            Section {
                Button("Delete from Viola AI", role: .destructive) { isDeleting = true }
            } footer: {
                Text("Their workspace account stays.")
            }
        }
        .confirmationDialog("Delete \(account.displayName) from Viola AI?", isPresented: $isDeleting, titleVisibility: .visible) {
            Button("Delete", role: .destructive) {
                Task { if await person.change("The account is deleted.", { try await person.workspace.deleteAssistantAccount(account.id) }) { changed(); dismiss() } }
            }
        } message: {
            Text("Their talks and notes are gone for good.")
        }
    }
}

private struct AssistantModels: View {
    struct Page: Sendable { var brains: [AssistantBrain], choices: AssistantChoices, directory: AssistantDirectory, people: [AssistantAccount] }
    enum Part: Hashable { case team, all }
    @Environment(SignedIn.self) private var person
    @State private var part = Part.team
    @State private var draft: AssistantChoices?
    @State private var added: Set<String> = []
    @State private var search = ""
    @State private var state = "all"
    @State private var count = 40
    @State private var isBusy = false
    @State private var naming: Naming?
    @State private var name = ""
    @State private var number = ""
    private struct Naming: Identifiable { var brain: AssistantBrain?; var id: String { brain?.id ?? "" } }

    var body: some View {
        let workspace = person.workspace
        Loaded(width: 900) {
            async let brains = workspace.assistantBrains(); async let provider = workspace.assistantProvider(); async let directory = workspace.assistantDirectory();
            async let people = workspace.assistantAccounts()
            return try await Page(brains: brains, choices: provider.choices, directory: directory, people: people)
        } content: { page, remote in
            Choices(all: [(.team, "For the team"), (.all, "All models")], chosen: $part)
            if part == .team { team(page, remote) } else { all(page, remote) }
        }
        .beside { _, remote in
            Color.clear
                .alert(
                    naming?.brain == nil ? "Add a model" : "Its name",
                    isPresented: Binding {
                        naming != nil
                    } set: {
                        if !$0 { naming = nil }
                    }, presenting: naming
                ) { one in
                    if one.brain == nil { TextField("provider/model", text: $number).textInputAutocapitalization(.never).autocorrectionDisabled() }
                    TextField("Name", text: $name)
                    Button("Cancel", role: .cancel) {}
                    Button("Save") {
                        run("Saved.", remote) {
                            if let brain = one.brain { try await person.workspace.renameBrain(brain.id, name) } else { try await person.workspace.addBrain(number, name) }
                        }
                    }
                }
        }
        .navigationTitle("Models").navigationBarTitleDisplayMode(.inline)
    }

    private func options(_ page: Page, _ none: String?) -> [ChoiceRow<String>.Option] {
        (none.map { [.init(id: "", name: $0)] } ?? [])
            + page.brains.filter(\.isActive).sorted { (-($0.used ?? 0), $0.title) < (-($1.used ?? 0), $1.title) }.map { .init(id: $0.id, name: $0.title) }
    }
    private func row(_ page: Page, _ title: String, _ none: String?, _ value: Binding<String>) -> some View {
        ChoiceRow(
            title: title, options: options(page, none),
            one: Binding {
                value.wrappedValue
            } set: {
                value.wrappedValue = $0 ?? ""
            })
    }

    @ViewBuilder private func team(_ page: Page, _ remote: Remote<Page>) -> some View {
        let now = draft ?? page.choices,
            bind = Binding {
                draft ?? page.choices
            } set: {
                draft = $0
            }
        let main = page.brains.first { $0.id == now.chat.everyone }?.title ?? now.chat.everyone
        Text("A person's own model comes first, then their role's, then everybody's.").font(.note).foregroundStyle(Look.quiet)
        Panel(padding: 15, radius: 20) {
            VStack(alignment: .leading, spacing: 8) {
                Text("Everybody").font(.title); row(page, "Chat", nil, bind.chat.everyone); row(page, "Client", "As in Chat (\(main))", bind.work.everyone);
                row(page, "When it fails", "Nothing else", bind.backup)
            }
        }
        SectionTitle(text: "By role", count: nil)
        ForEach(page.directory.ranked) { role in
            Panel(padding: 15, radius: 20) {
                VStack(alignment: .leading, spacing: 8) {
                    Text(role.name).font(.strong); row(page, "Chat", "As everybody", part(bind.chat.roles, role.slug));
                    if role.slug != "client" { row(page, "Client", "As everybody", part(bind.work.roles, role.slug)) }
                }
            }
        }
        SectionTitle(text: "By person", count: nil)
        let own = page.people.filter { added.contains($0.id) || now.chat.people[$0.id]?.isEmpty == false || now.work.people[$0.id]?.isEmpty == false }
        ForEach(own) { one in
            Panel(padding: 15, radius: 20) {
                VStack(alignment: .leading, spacing: 8) {
                    HStack {
                        Words(one.displayName).font(.strong); Spacer();
                        Button("Remove") {
                            added.remove(one.id); var next = now; next.chat.people[one.id] = nil; next.work.people[one.id] = nil; draft = next
                        }.font(.note).foregroundStyle(Look.late)
                    }
                    row(page, "Chat", "As their role", part(bind.chat.people, one.id)); row(page, "Client", "As their role", part(bind.work.people, one.id))
                }
            }
        }
        Panel(padding: 14, radius: 18) {
            ChoiceRow(
                title: "Add a person", options: page.people.filter { one in !own.contains { $0.id == one.id } }.map { .init(id: $0.id, name: $0.displayName) },
                one: Binding {
                    String?.none
                } set: {
                    if let id = $0 { added.insert(id) }
                })
        }
        if let draft, draft != page.choices {
            MainButton(title: "Save", icon: "checkmark", isBusy: isBusy) {
                isBusy = true
                Task {
                    if await person.change("New messages use these models now.", { try await person.workspace.saveAssistantChoices(draft) }) {
                        await remote.refresh(); self.draft = nil; added = []
                    }; isBusy = false
                }
            }
            QuietButton(title: "Leave it as it was") {
                self.draft = nil; added = []
            }
        }
    }
    private func part(_ all: Binding<[String: String]>, _ key: String) -> Binding<String> {
        Binding {
            all.wrappedValue[key] ?? ""
        } set: {
            all.wrappedValue[key] = $0.isEmpty ? nil : $0
        }
    }

    @ViewBuilder private func all(_ page: Page, _ remote: Remote<Page>) -> some View {
        let used = page.choices.used
        HStack(spacing: 10) {
            QuietButton(title: isBusy ? "Asking" : "Get new ones", icon: "arrow.clockwise") { run("The list is new.", remote) { try await person.workspace.fetchBrains() } }
            QuietButton(title: "Add one", icon: "plus") {
                (name, number) = ("", ""); naming = Naming()
            }
        }
        Field(label: "Search") { TextField("Name or provider", text: $search).autocorrectionDisabled().textInputAutocapitalization(.never) }
        Choices(all: [("all", "All"), ("on", "On"), ("off", "Off"), ("used", "In use")], chosen: $state)
        let shown = page.brains.filter { one in
            (search.isEmpty || one.title.localizedStandardContains(search) || one.id.localizedStandardContains(search))
                && (state == "all" || (state == "used" ? used.contains(one.id) : one.isActive == (state == "on")))
        }
        HStack {
            Text("\(shown.count) \(shown.count == 1 ? "model" : "models")").font(.note).foregroundStyle(Look.quiet); Spacer();
            Menu("Switch them all") {
                Button("On") { run("They are on.", remote) { try await person.workspace.turnBrains(Array(shown.map(\.id).prefix(1000)), isOn: true) } };
                Button("Off, except those in use") { run("They are off.", remote) { try await person.workspace.turnBrains(Array(shown.map(\.id).prefix(1000)), isOn: false) } }
            }.font(.note).foregroundStyle(Look.cream).disabled(shown.isEmpty || isBusy)
        }
        ForEach(shown.prefix(count)) { one in
            Panel(padding: 14, radius: 17) {
                HStack(spacing: 12) {
                    Button {
                        (name, number) = (one.name ?? "", one.id); naming = Naming(brain: one)
                    } label: {
                        VStack(alignment: .leading, spacing: 3) {
                            HStack(spacing: 7) {
                                Text(one.title).font(.strong).multilineTextAlignment(.leading); if used.contains(one.id) { Tag(text: "In use") }
                            };
                            Text([one.id, one.used.flatMap { $0 > 0 ? "\($0) answers in 30 days" : nil }].compactMap(\.self).joined(separator: ", ")).font(.small).foregroundStyle(
                                Look.quiet
                            ).multilineTextAlignment(.leading)
                        }.frame(maxWidth: .infinity, alignment: .leading).contentShape(.rect)
                    }.buttonStyle(.press)
                    Toggle(
                        one.title,
                        isOn: Binding {
                            one.isActive
                        } set: { isOn in
                            run(nil, remote) { try await person.workspace.turnBrains([one.id], isOn: isOn) }
                        }
                    ).labelsHidden().tint(Look.gold).disabled(isBusy || (one.isActive && used.contains(one.id)))
                }
            }
        }
        if shown.count > count { QuietButton(title: "Show more") { count += 40 } }
    }
    private func run(_ words: String?, _ remote: Remote<Page>, _ work: @escaping () async throws -> Void) {
        isBusy = true
        Task {
            await person.change(words, work); await remote.refresh(); isBusy = false
        }
    }
}

private struct AssistantUseView: View {
    @Environment(SignedIn.self) private var person
    @State private var days = 30
    @State private var isByPerson = true
    var body: some View {
        Loaded(days) {
            try await person.workspace.assistantUse(days: days)
        } content: { use, _ in
            Choices(all: [(7, "7 days"), (30, "30 days"), (90, "90 days")], chosen: $days)
            HStack(spacing: 8) {
                Figure(name: "Questions", value: use.questions.formatted(), tint: .white);
                Figure(name: "Tokens", value: use.tokens.formatted(.number.notation(.compactName)), tint: Look.cream);
                Figure(name: "Cost", value: use.cost.formatted(.currency(code: "USD")), tint: Look.done)
            }
            Choices(all: [(true, "By person"), (false, "By model")], chosen: $isByPerson)
            let rows = isByPerson ? use.people : use.models, most = max(1, rows.map(\.tokens).max() ?? 1)
            if rows.isEmpty { Quiet(icon: "chart.bar", title: "Nobody asked anything") }
            ForEach(rows) { row in
                Panel(padding: 14, radius: 17) {
                    VStack(alignment: .leading, spacing: 8) {
                        HStack(alignment: .firstTextBaseline) {
                            Words(row.title).font(.strong).lineLimit(1); Spacer(); Text(row.tokens.formatted(.number.notation(.compactName))).font(.strong).monospacedDigit()
                        }
                        GeometryReader { room in
                            Capsule().fill(Look.inset).overlay(alignment: .leading) {
                                Capsule().fill(Look.cream).frame(width: max(4, room.size.width * CGFloat(row.tokens) / CGFloat(most)))
                            }
                        }.frame(height: 6)
                        Text("\(row.questions) \(row.questions == 1 ? "question" : "questions")\(row.cost > 0 ? ", \(row.cost.formatted(.currency(code: "USD")))" : "")").font(
                            .small
                        ).foregroundStyle(Look.quiet)
                    }
                }
            }
            if !use.recent.isEmpty {
                SectionTitle(text: "Last questions", count: nil);
                ForEach(use.recent.prefix(30)) { one in
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Words(one.person).font(.note); Text(one.model).font(.small).foregroundStyle(Look.faint).lineLimit(1)
                        }; Spacer();
                        VStack(alignment: .trailing, spacing: 2) {
                            Text(one.tokens.formatted()).font(.note).monospacedDigit();
                            if let date = one.date { Text("\(Clock.shortDay(date)), \(Clock.time(date))").font(.small).foregroundStyle(Look.faint) }
                        }
                    }.padding(.horizontal, 6)
                }
            }
        }
        .navigationTitle("Use").navigationBarTitleDisplayMode(.inline)
    }
}

private struct AssistantAllNotes: View {
    @Environment(SignedIn.self) private var person
    @State private var chosen: String?
    var body: some View {
        Loaded {
            try await person.workspace.assistantAccounts()
        } content: { people, _ in
            Panel(padding: 14, radius: 18) { ChoiceRow(title: "Person", options: people.map { .init(id: $0.id, name: $0.displayName) }, one: $chosen) }
            if let id = chosen { PersonNotes(owner: id, people: people).id(id) } else { Quiet(icon: "brain", title: "Choose a person") }
        }
        .navigationTitle("Everybody's notes").navigationBarTitleDisplayMode(.inline)
    }
}

private struct PersonNotes: View {
    var owner: String
    var people: [AssistantAccount]
    @Environment(SignedIn.self) private var person
    @State private var notes: [AssistantOwnedNote]?
    @State private var audits: [AssistantAudit] = []
    @State private var problem: String?
    @State private var opened: AssistantOwnedNote?
    @State private var copying: AssistantOwnedNote?
    @State private var targets: Set<String> = []
    @State private var isTidying = false

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            if let problem { Message(text: problem, isProblem: true) }
            if let notes {
                if notes.isEmpty { Quiet(icon: "brain", title: "Nothing noted yet") }
                ForEach(notes) { one in
                    Panel(padding: 14, radius: 17) {
                        HStack {
                            Button {
                                opened = one
                            } label: {
                                VStack(alignment: .leading, spacing: 3) {
                                    Text(one.note.name).font(.strong); Text(one.path).font(.small).foregroundStyle(Look.faint).lineLimit(1)
                                }.frame(maxWidth: .infinity, alignment: .leading).contentShape(.rect)
                            }.buttonStyle(.press)
                            if one.isShared == true { Tag(text: "Shared") }
                            Menu("More", systemImage: "ellipsis") {
                                Button(one.isShared == true ? "Stop sharing" : "Share with the team", systemImage: "person.2") {
                                    Task {
                                        await person.change("Saved.") { try await person.workspace.shareNote(one.path, one.isShared != true, of: owner) }; await load()
                                    }
                                }
                                Button("Copy to others", systemImage: "doc.on.doc") {
                                    targets = []; copying = one
                                }
                            }
                            .labelStyle(.iconOnly).foregroundStyle(Look.quiet).frame(width: 36, height: 36)
                        }
                    }
                }
                if !notes.isEmpty {
                    QuietButton(title: isTidying ? "Tidying" : "Tidy up", icon: "sparkles") {
                        isTidying = true;
                        Task {
                            await person.change("The notes are tidy.") { try await person.workspace.tidyNotes(of: owner) }; await load(); isTidying = false
                        }
                    }.disabled(isTidying)
                }
                if !audits.isEmpty {
                    SectionTitle(text: "Last changes", count: nil);
                    ForEach(audits.prefix(20)) { one in
                        HStack {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(one.path).font(.note).lineLimit(1);
                                Text(one.action.lowercased().replacingOccurrences(of: "_", with: " ")).font(.small).foregroundStyle(Look.faint)
                            }; Spacer(); if let date = one.date { Text("\(Clock.shortDay(date)), \(Clock.time(date))").font(.small).foregroundStyle(Look.faint) }
                        }.padding(.horizontal, 6)
                    }
                }
            } else if problem == nil {
                ProgressView().frame(maxWidth: .infinity, minHeight: 120)
            }
        }
        .task { await load() }
        .appSheet(item: $opened) { one in
            NoteSheet(
                note: one.note, load: { try await person.workspace.note(one.path, of: owner) }, history: { try await person.workspace.revisions(one.path, of: owner) },
                save: { try await person.workspace.saveNote($0, $1, of: owner) }, restore: { try await person.workspace.restoreNote(one.path, $0, of: owner) }
            ) { Task { await load() } }
        }
        .appSheet(item: $copying) { one in
            FormSheet(
                title: "Copy to others", action: "Copy", problem: { targets.isEmpty ? "Choose at least one person." : nil },
                send: {
                    try await person.workspace.copyNote(one.path, of: owner, to: targets.sorted()); person.tell("The note is copied.")
                }
            ) {
                Section {
                    ForEach(people.filter { $0.id != owner }) { other in
                        Toggle(
                            other.displayName,
                            isOn: Binding {
                                targets.contains(other.id)
                            } set: {
                                if $0 { targets.insert(other.id) } else { targets.remove(other.id) }
                            }
                        ).tint(Look.gold)
                    }
                } footer: {
                    Text("A note with the same name is replaced.")
                }
            }
        }
    }
    private func load() async {
        do { notes = try await person.workspace.notes(of: owner); problem = nil } catch is CancellationError {} catch { problem = error.localizedDescription };
        audits = (try? await person.workspace.audits(of: owner)) ?? []
    }
}

private struct AssistantFolders: View {
    @Environment(SignedIn.self) private var person
    @State private var isNaming = false
    @State private var name = ""
    @State private var opened: AssistantFolder?
    var body: some View {
        Loaded {
            try await person.workspace.assistantFolders()
        } content: { folders, remote in
            if folders.isEmpty { Quiet(icon: "folder", title: "No clients here", words: "Workspace clients are not listed. Their notes are under Notes it remembers.") }
            ForEach(folders) { one in
                Button {
                    opened = one
                } label: {
                    Panel(padding: 15, radius: 18) {
                        HStack {
                            Image(systemName: "folder").foregroundStyle(Look.cream); Words(one.name).font(.strong); Spacer(); if one.isShared { Tag(text: "Shared") };
                            Image(systemName: "chevron.right").font(.system(size: 12, weight: .semibold)).foregroundStyle(Look.faint)
                        }
                    }
                }.buttonStyle(.press)
            }
            QuietButton(title: "New client", icon: "plus") {
                name = ""; isNaming = true
            }
            .alert("New client", isPresented: $isNaming) {
                TextField("Name", text: $name); Button("Cancel", role: .cancel) {};
                Button("Save") {
                    let words = name.trimmingCharacters(in: .whitespaces);
                    if !words.isEmpty {
                        Task {
                            await person.change("\(words) is ready.") { try await person.workspace.addAssistantFolder(words) }; await remote.refresh()
                        }
                    }
                }
            }
        }
        .beside { _, remote in
            Color.clear
                .appSheet(item: $opened) { FolderSheet(folder: $0, isShared: $0.isShared) { remote.refreshSoon() } }
        }
        .navigationTitle("Its own clients").navigationBarTitleDisplayMode(.inline)
    }
}

private struct FolderSheet: View {
    var folder: AssistantFolder
    @State var isShared: Bool
    var changed: () -> Void
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var notes: [AssistantNote]?
    @State private var opened: AssistantNote?
    var body: some View {
        NavigationStack {
            List {
                Section {
                    Toggle(
                        "The team sees it",
                        isOn: Binding {
                            isShared
                        } set: { isOn in
                            isShared = isOn;
                            Task {
                                if !(await person.change("Saved.", { try await person.workspace.shareAssistantFolder(folder.id, isOn) })) { isShared = !isOn }; changed()
                            }
                        }
                    ).tint(Look.gold)
                }
                Section("Notes") {
                    if let notes {
                        if notes.isEmpty { Text("Nothing noted yet").foregroundStyle(Look.quiet) };
                        ForEach(notes) { one in Button(one.name) { opened = one }.foregroundStyle(.white) }
                    } else {
                        ProgressView()
                    }
                }
            }
            .font(.text).navigationTitle(folder.name).navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark", role: .close) { dismiss() } } }
            .appSheet(item: $opened) { one in
                NoteSheet(note: one, load: { one }, history: { [] }, save: { try await person.workspace.saveFolderNote($0, $1, in: folder.id) }) { Task { await load() } }
            }
        }
        .task { await load() }
    }
    private func load() async {
        do { notes = try await person.workspace.folderNotes(folder.id) } catch is CancellationError {} catch {
            notes = notes ?? []; person.tell(error.localizedDescription, isProblem: true)
        }
    }
}

private struct AssistantPluginView: View {
    @Environment(SignedIn.self) private var person
    @State private var plugin: AssistantPlugin?
    @State private var roles: [AssistantDirectory.Role] = []
    @State private var problem: String?
    @State private var isBusy = false
    var body: some View {
        Form {
            if let problem { Text(problem).foregroundStyle(Look.late) }
            if let now = plugin {
                let bind = Binding {
                    plugin ?? now
                } set: {
                    plugin = $0
                }
                Section {
                    Toggle("Reads public Instagram profiles", isOn: bind.isOn).tint(Look.gold)
                } footer: {
                    Text("Only public profiles. Every look can cost up to $0.10 at Apify, and is never paid twice by itself.")
                }
                Section("Who may ask for it") {
                    ForEach(roles) { role in
                        Toggle(
                            role.name,
                            isOn: Binding {
                                now.roles.contains(role.slug)
                            } set: {
                                if $0 { plugin?.roles.insert(role.slug) } else { plugin?.roles.remove(role.slug) }
                            }
                        ).tint(Look.gold)
                    }
                }
                Section {
                    ForEach(now.keys.indices, id: \.self) { one in
                        VStack(alignment: .leading) {
                            HStack {
                                TextField("Name", text: bind.keys.row(one, or: .init(id: "")).id).textInputAutocapitalization(.never).autocorrectionDisabled();
                                Button("Remove", systemImage: "trash", role: .destructive) { if plugin?.keys.indices.contains(one) == true { plugin?.keys.remove(at: one) } }.labelStyle(.iconOnly)
                            }; SecretInput(text: bind.keys.row(one, or: .init(id: "")).token)
                        }
                    }
                    if now.keys.count < 5 { Button("Add a key", systemImage: "plus") { plugin?.keys.append(.init(id: "key-\(now.keys.count + 1)")) } }
                } header: {
                    Text("Keys")
                } footer: {
                    Text("The first one is used. A saved key is never shown; leave it empty to keep it.")
                }
            } else if problem == nil {
                ProgressView().frame(maxWidth: .infinity)
            }
        }
        .font(.text).buttonStyle(.borderless).scrollContentBackground(.hidden).scrollDismissesKeyboard(.interactively).navigationTitle("Apify").navigationBarTitleDisplayMode(
            .inline
        )
        .toolbar { ToolbarItem(placement: .confirmationAction) { if isBusy { ProgressView() } else { Button("Save") { save() }.disabled(plugin == nil) } } }
        .task {
            if plugin == nil {
                do {
                    async let one = person.workspace.assistantPlugin(); async let all = person.workspace.assistantDirectory();
                    (plugin, roles) = (try await one, try await all.ranked)
                } catch { problem = error.localizedDescription }
            }
        }
    }
    private func save() {
        guard let plugin else { return }
        if let wrong = plugin.problem { problem = wrong; return }
        (isBusy, problem) = (true, nil)
        Task {
            if await person.change("The plugin is saved.", { try await person.workspace.saveAssistantPlugin(plugin) }) {
                self.plugin = (try? await person.workspace.assistantPlugin()) ?? plugin
            }; isBusy = false
        }
    }
}

private struct AssistantProviderView: View {
    @Environment(SignedIn.self) private var person
    @State private var provider: AssistantProvider?
    @State private var key = ""
    @State private var problem: String?
    @State private var isBusy = false
    var body: some View {
        Form {
            if let problem { Text(problem).foregroundStyle(Look.late) }
            if let now = provider {
                let bind = Binding {
                    provider ?? now
                } set: {
                    provider = $0
                }
                Section("Address") { TextField("https://", text: bind.address).keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled() }
                Section {
                    SecretInput(text: $key)
                } header: {
                    Text("Key")
                } footer: {
                    Text(now.hint.isEmpty ? "No key is saved." : "A key is saved. Write a new one only to change it.")
                }
                Section { Stepper("Files up to \(now.mostMegabytes) MB", value: bind.mostMegabytes, in: 1 ... 100) }
            } else if problem == nil {
                ProgressView().frame(maxWidth: .infinity)
            }
        }
        .font(.text).scrollContentBackground(.hidden).scrollDismissesKeyboard(.interactively).navigationTitle("Provider").navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .confirmationAction) {
                if isBusy { ProgressView() } else { Button("Save") { save() }.disabled(URL(string: provider?.address ?? "")?.scheme?.hasPrefix("http") != true) }
            }
        }
        .task { if provider == nil { do { provider = try await person.workspace.assistantProvider() } catch { problem = error.localizedDescription } } }
    }
    private func save() {
        guard let provider else { return }
        isBusy = true
        Task {
            if await person.change(
                "The provider is saved.",
                {
                    try await person.workspace.saveAssistantProvider(
                        provider.address, key: key.trimmingCharacters(in: .whitespacesAndNewlines), mostMegabytes: provider.mostMegabytes)
                })
            {
                key = ""
            }; isBusy = false
        }
    }
}
