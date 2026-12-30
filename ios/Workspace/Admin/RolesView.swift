import SwiftUI
import WorkspaceCore

/// Roles: a name for a kind of person, and what they may do.
struct RolesView: View {
    @Environment(SignedIn.self) private var person
    @State private var opened: Opened?
    private struct Opened: Identifiable { var role: WorkspaceRole?; var id: Int { role?.id ?? 0 } }

    var body: some View {
        Loaded(areas: ["people"], width: 900) {
            try await person.workspace.roles()
        } content: { page, remote in
            ForEach(page.roles.filter { !$0.isPlain }) { role in RoleCard(role: role) { opened = Opened(role: role) } }
        }
        .beside { page, remote in
            Color.clear
                .appSheet(item: $opened) { RoleSheet(role: $0.role, groups: page.groups) { remote.refreshSoon() } }
        }
        .navigationTitle("Roles").navigationBarTitleDisplayMode(.inline)
        .toolbar { ToolbarItem(placement: .topBarTrailing) { Button("New role", systemImage: "plus") { opened = Opened() } } }
    }
}

/// One role. What it may do unfolds under its number.
private struct RoleCard: View {
    var role: WorkspaceRole
    var change: () -> Void
    @State private var isOpen = false

    var body: some View {
        Panel(padding: 16, radius: 20) {
            HStack(alignment: .top, spacing: 13) {
                Image(systemName: role.isAdmin ? "lock" : "person").foregroundStyle(Look.cream).frame(width: 36, height: 36).background(Look.inset, in: .circle)
                VStack(alignment: .leading, spacing: 4) {
                    Words(role.name).font(.title)
                    if let about = role.description, !about.isEmpty { Text(about).font(.note).foregroundStyle(Look.quiet) }
                }
                Spacer(minLength: 0)
                if role.canChange {
                    Button("Change \(role.name)", systemImage: "pencil", action: change).labelStyle(.iconOnly).foregroundStyle(Look.quiet).frame(width: 40, height: 40)
                        .contentShape(.rect)
                }
            }
            Button {
                withAnimation(.smooth(duration: 0.28)) { isOpen.toggle() }
            } label: {
                Label(role.isAdmin ? "May do everything" : "\(role.permissions.count) \(role.permissions.count == 1 ? "permission" : "permissions")", systemImage: "key")
                    .labelStyle(TightLabel())
                    .font(.small).foregroundStyle(isOpen ? Look.cream : Look.quiet).padding(.horizontal, 13).frame(minHeight: 32)
                    .background(isOpen ? Look.cream.opacity(0.12) : Look.inset, in: .capsule).contentShape(.capsule)
            }
            .disabled(role.permissions.isEmpty).accessibilityValue(isOpen ? "Open" : "Closed").padding(.top, 12)
            if isOpen {
                FlowRow {
                    ForEach(role.permissions) { one in
                        Text(one.name).font(.small).foregroundStyle(Color(hex: 0x6EE7B7)).padding(.horizontal, 11).padding(.vertical, 6).background(
                            Look.done.opacity(0.14), in: .capsule)
                    }
                }
                .padding(.top, 12).transition(.opacity)
            }
        }
        .buttonStyle(.plain)
    }
}

private struct RoleSheet: View {
    var role: WorkspaceRole?
    var groups: [RolesPage.Group]
    var changed: () -> Void
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var name = ""
    @State private var about = ""
    @State private var chosen: Set<Int> = []
    @State private var isDeleting = false

    var body: some View {
        FormSheet(
            title: role == nil ? "New role" : "Role", action: "Save",
            problem: {
                RolesPage.slug(name).isEmpty && role == nil
                    ? "Give the role a name with English letters." : name.trimmingCharacters(in: .whitespaces).isEmpty ? "Give the role a name." : nil
            },
            send: {
                try await person.workspace.saveRole(role?.id, name: name, about: about, permissions: chosen)
                person.tell("The role is saved.")
                changed()
            }
        ) {
            Section {
                TextField("Manager", text: $name).named("Name"); TextField("Optional", text: $about, axis: .vertical).sided(like: about).lineLimit(1 ... 4).named("What this role is for")
            }
            ForEach(groups) { group in
                Section {
                    ForEach(group.permissions) { one in
                        Toggle(
                            one.name,
                            isOn: Binding {
                                chosen.contains(one.id)
                            } set: {
                                if $0 { chosen.insert(one.id) } else { chosen.remove(one.id) }
                            }
                        ).tint(Look.gold)
                    }
                } header: {
                    let ids = Set(group.permissions.map(\.id)), hasAll = ids.isSubset(of: chosen)
                    HStack {
                        Text(group.id); Spacer();
                        Button(hasAll ? "None" : "All") { withAnimation(.snappy) { if hasAll { chosen.subtract(ids) } else { chosen.formUnion(ids) } } }.font(.small)
                    }
                }
            }
            if let role, role.canDelete {
                Section {
                    Button("Delete this role", role: .destructive) { isDeleting = true }
                } footer: {
                    Text("People who have it lose what it allows.")
                }
            }
        }
        .onAppear { if let role { (name, about, chosen) = (role.name, role.description ?? "", Set(role.permissions.map(\.id))) } }
        .confirmationDialog("Delete the role \(role?.name ?? "")?", isPresented: $isDeleting, titleVisibility: .visible) {
            Button("Delete the role", role: .destructive) {
                guard let role else { return };
                Task {
                    if await person.change("The role is deleted.", { try await person.workspace.deleteRole(role.id) }) { dismiss() }; changed()
                }
            }
        } message: {
            Text("People who have it lose what it allows. This cannot be undone.")
        }
    }
}

/// The mail server behind codes and approvals.
struct MailSettingsView: View {
    @Environment(SignedIn.self) private var person
    @State private var settings: MailSettings?
    @State private var problem: String?
    @State private var isBusy = false
    @State private var testTo = ""

    var body: some View {
        Form {
            if let problem { Label(problem, systemImage: "exclamationmark.circle").font(.note).foregroundStyle(Look.late) }
            if let now = settings {
                let bind = Binding {
                    settings ?? now
                } set: {
                    settings = $0
                }
                Section {
                    TextField("smtp.example.com", text: bind.host).keyboardType(.URL).named("Server")
                    Picker("Connection", selection: bind.port) {
                        Text("587, STARTTLS").tag(587); Text("465, TLS").tag(465)
                    }
                    TextField("User name", text: bind.username).named("User name")
                    SecretInput(text: bind.password).named("Password")
                    TextField("Sender's email", text: bind.from).keyboardType(.emailAddress).named("Sender's email")
                } header: {
                    Text("Mail server")
                } footer: {
                    Text(now.hasPassword ? "The password is saved. Write a new one only to change it." : "Write the app password of the mailbox.")
                }
                Section {
                    TextField("admin@example.com, other@example.com", text: bind.notify, axis: .vertical)
                } header: {
                    Text("Who hears of new accounts")
                } footer: {
                    Text("New accounts start as clients and wait for an administrator's yes.")
                }
                ForEach(now.templates.indices, id: \.self) { one in
                    Section {
                        TextField("Name", text: bind.templates.row(one, or: .init(name: "", subject: "", body: "")).name).named("Name")
                        TextField("Subject", text: bind.templates.row(one, or: .init(name: "", subject: "", body: "")).subject).named("Subject")
                        TextField("Text", text: bind.templates.row(one, or: .init(name: "", subject: "", body: "")).body, axis: .vertical).lineLimit(3 ... 12).named("Text")
                        Button(now.selected == one ? "In use" : "Use this text", systemImage: now.selected == one ? "checkmark.circle.fill" : "circle") { settings?.selected = one }
                        if now.templates.count > 1 {
                            Button("Remove", role: .destructive) {
                                guard settings?.templates.indices.contains(one) == true else { return }
                                settings?.templates.remove(at: one); if now.selected >= one, now.selected > 0 { settings?.selected -= 1 }
                            }
                        }
                    } header: {
                        Text("Email with the code \(one + 1)")
                    } footer: {
                        if one == 0 { Text("{{name}} becomes the person's name, and {{code}} the code.") }
                    }
                }
                Section {
                    if now.templates.count < 20 {
                        Button("Add another text", systemImage: "plus") {
                            settings?.templates.append(.init(name: "New text", subject: "Your Viola code", body: "Hello {{name}}, your code is {{code}}."))
                        }
                    }
                }
                .textInputAutocapitalization(.sentences)
                Section {
                    TextField("Email address", text: $testTo).keyboardType(.emailAddress)
                    Button("Send a test email") {
                        run {
                            try await person.workspace.testMail(to: testTo); person.tell("The test email is on its way.")
                        }
                    }.disabled(isBusy || !testTo.contains("@"))
                } header: {
                    Text("Test")
                } footer: {
                    Text("The test uses what is saved. Save first.")
                }
            } else if problem == nil {
                ProgressView().frame(maxWidth: .infinity)
            }
        }
        .textInputAutocapitalization(.never).autocorrectionDisabled().font(.text).scrollContentBackground(.hidden).scrollDismissesKeyboard(.interactively)
        .navigationTitle("Email and access").navigationBarTitleDisplayMode(.inline)
        .toolbar { ToolbarItem(placement: .confirmationAction) { if isBusy { ProgressView() } else { Button("Save") { save() }.disabled(settings == nil) } } }
        .task { if settings == nil { do { settings = try await person.workspace.mailSettings() } catch { problem = error.localizedDescription } } }
    }

    private func save() {
        guard let settings else { return }
        if let wrong = settings.problem { problem = wrong; return }
        run {
            try await person.workspace.saveMailSettings(settings)
            self.settings = try await person.workspace.mailSettings()
            person.tell("The email settings are saved.")
        }
    }
    private func run(_ work: @escaping () async throws -> Void) {
        (isBusy, problem) = (true, nil)
        Task {
            do { try await work() } catch { problem = error.localizedDescription }; isBusy = false
        }
    }
}
