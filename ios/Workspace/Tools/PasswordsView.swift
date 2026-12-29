import SwiftUI
import UniformTypeIdentifiers
import WorkspaceCore

/// The accounts the team shares. A password shows only after a press, and never in the app switcher.
struct PasswordsView: View {
    @Environment(SignedIn.self) private var person
    @Environment(\.scenePhase) private var phase
    @State private var search = ""
    @State private var opened: Login?
    @State private var editing: Login?

    var body: some View {
        Loaded(areas: ["updates"]) {
            try await person.workspace.logins()
        } content: { all, remote in
            let list = all.filter { search.isEmpty || $0.name.localizedStandardContains(search) || $0.email.localizedStandardContains(search) }
            if all.isEmpty { Quiet(icon: "key", title: "No saved accounts yet").padding(.top, 60) } else if list.isEmpty { Quiet(icon: "magnifyingglass", title: "Nothing found") }
            ForEach(list, id: \.id) { one in
                Button {
                    opened = one
                } label: {
                    Panel(padding: 14, radius: 18) {
                        HStack(spacing: 14) {
                            ServiceIcon(login: one)
                            VStack(alignment: .leading, spacing: 3) {
                                Words(one.name).font(.strong).foregroundStyle(.white)
                                if !one.email.isEmpty { Text(one.email).font(.note).foregroundStyle(Look.quiet).lineLimit(1) }
                                if let who = one.createdBy {
                                    HStack(spacing: 6) {
                                        Portrait(address: one.createdByAvatar, name: who, size: 18); Text("Added by \(who)")
                                    }.font(.small).foregroundStyle(Look.faint)
                                }
                            }
                            Spacer(minLength: 0)
                            Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Look.faint)
                        }
                    }
                }
                .buttonStyle(.press)
            }
            // Closes with the list fresh from the server.
        }
        .beside { _, remote in
            Color.clear.onChange(of: editing == nil) { if editing == nil { remote.refreshSoon() } }.onChange(of: opened == nil) { if opened == nil { remote.refreshSoon() } }
        }
        .overlay { if phase != .active { Look.night.ignoresSafeArea().overlay { Image(systemName: "key.fill").font(.system(size: 40)).foregroundStyle(Look.faint) } } }
        .searchable(text: $search, prompt: "Name or email")
        .navigationTitle("Password Manager").navigationBarTitleDisplayMode(.inline)
        .toolbar { if person.access.isAdmin { ToolbarItem(placement: .topBarTrailing) { Button("Add account", systemImage: "plus") { editing = Login() } } } }
        .sheet(
            item: Binding {
                opened.map(Shown.init)
            } set: {
                opened = $0?.login
            }
        ) { LoginSheet(login: $0.login) }
        .sheet(
            item: Binding {
                editing.map(Shown.init)
            } set: {
                editing = $0?.login
            }
        ) { LoginForm(login: $0.login) }
        .task { await person.seen(.passwords) }
    }

    private struct Shown: Identifiable {
        var login: Login
        var id: Int { login.id ?? 0 }
    }
}

private struct ServiceIcon: View {
    var login: Login
    var size: CGFloat = 46
    var body: some View { Logo(address: login.icon, name: login.name, size: size * 0.56).frame(width: size, height: size).background(Look.inset, in: .rect(cornerRadius: 14)) }
}

private struct LoginSheet: View {
    @State var login: Login
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    @State private var isShown = false
    @State private var isEditing = false
    @State private var isAsking = false

    var body: some View {
        FittedSheet {
            HStack(spacing: 14) {
                ServiceIcon(login: login, size: 54)
                VStack(alignment: .leading, spacing: 3) {
                    Words(login.name).font(.heading); if let who = login.createdBy { Text("Added by \(who)").font(.small).foregroundStyle(Look.quiet) }
                }
            }
            VStack(spacing: 10) {
                if !login.url.isEmpty {
                    value("Website", login.url, icon: "arrow.up.right") { if let site = URL(string: login.url), ["https", "http"].contains(site.scheme) { openURL(site) } }
                }
                if !login.email.isEmpty { value("Email or username", login.email) }
                if !login.password.isEmpty { value("Password", login.password, isSecret: true, icon: isShown ? "eye.slash" : "eye") { isShown.toggle() } }
                if !login.codes.isEmpty { value("Recovery codes", login.codes, isSecret: true) }
                if !login.twoFactor.isEmpty { value("Two-step details", login.twoFactor, isSecret: true) }
            }
            if person.access.isAdmin {
                HStack(spacing: 10) {
                    QuietButton(title: "Edit", icon: "pencil") { isEditing = true }
                    QuietButton(title: "Delete", icon: "trash", tint: Look.late) { isAsking = true }
                        .confirmationDialog("Delete \(login.name)? This cannot be undone.", isPresented: $isAsking, titleVisibility: .visible) {
                            Button("Delete account", role: .destructive) { Task { await delete() } }
                        }
                }
            }
        }
        .sheet(isPresented: $isEditing) { LoginForm(login: login) { login = $0 } }
    }

    private func value(_ name: String, _ text: String, isSecret: Bool = false, icon: String? = nil, press: (() -> Void)? = nil) -> some View {
        Inset {
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 4) {
                    Text(name).font(.small).foregroundStyle(Look.quiet)
                    Text(isSecret && !isShown ? "••••••••••" : text).font(isSecret && isShown ? .system(size: 16, design: .monospaced) : .text).lineLimit(isShown ? nil : 2)
                        .privacySensitive(isSecret)
                }
                Spacer(minLength: 0)
                if let icon, let press { Button(name, systemImage: icon, action: press).labelStyle(.iconOnly).foregroundStyle(Look.quiet).frame(width: 36, height: 44) }
                Button("Copy \(name)", systemImage: "doc.on.doc") { copy(text, name, isSecret) }.labelStyle(.iconOnly).foregroundStyle(Look.cream).frame(width: 36, height: 44)
            }
        }
    }

    /// A secret leaves the clipboard after two minutes and never goes to the person's other devices.
    private func copy(_ text: String, _ name: String, _ isSecret: Bool) {
        UIPasteboard.general.setItems([[UTType.utf8PlainText.identifier: text]], options: isSecret ? [.localOnly: true, .expirationDate: Date.now.addingTimeInterval(120)] : [:])
        person.tell("\(name) copied.")
    }

    private func delete() async {
        guard let id = login.id else { return }
        do {
            try await person.workspace.deleteLogin(id)
            person.tell("The account is deleted.")
            dismiss()
        } catch { person.tell(error.localizedDescription, isProblem: true) }
    }
}

private struct LoginForm: View {
    @State var login: Login
    var saved: ((Login) -> Void)?
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var isBusy = false
    @State private var problem: String?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    if let problem { Message(text: problem, isProblem: true) }
                    Field(label: "Service name") { TextField("Instagram", text: $login.name) }
                    Field(label: "Website") { plain(TextField("https://", text: $login.url)).keyboardType(.URL) }
                    Field(label: "Email or username") { plain(TextField("team@example.com", text: $login.email)).keyboardType(.emailAddress) }
                    Field(label: "Password") { SecretInput(text: $login.password) }
                    Field(label: "Recovery codes") { plain(TextField("", text: $login.codes, axis: .vertical)).lineLimit(1 ... 6).padding(.vertical, 14) }
                    Field(label: "Two-step details") { plain(TextField("", text: $login.twoFactor, axis: .vertical)).lineLimit(1 ... 6).padding(.vertical, 14) }
                    MainButton(title: "Save account", isBusy: isBusy) { Task { await save() } }.disabled(login.name.trimmingCharacters(in: .whitespaces).isEmpty)
                }
                .padding(20)
            }
            .navigationTitle(login.id == nil ? "Add account" : "Edit account").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark", role: .cancel) { dismiss() } } }
        }
        .interactiveDismissDisabled(isBusy)
    }

    private func plain(_ field: some View) -> some View { field.textInputAutocapitalization(.never).autocorrectionDisabled() }

    private func save() async {
        (isBusy, problem) = (true, nil)
        defer { isBusy = false }
        do {
            try await person.workspace.save(login)
            person.tell("Saved.")
            saved?(login)
            dismiss()
        } catch { problem = error.localizedDescription }
    }
}
