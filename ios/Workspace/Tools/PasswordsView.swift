import SwiftUI
import UniformTypeIdentifiers
import WorkspaceCore

/// The accounts the team shares, one row for each service. A password shows only after a press, and never in the app switcher.
struct PasswordsView: View {
    @Environment(SignedIn.self) private var person
    @State private var search = ""
    @State private var opened: Opened?
    @State private var isAdding = false

    /// A service, and the account in it that the search meant.
    private struct Opened: Identifiable {
        var service: LoginGroup
        var account: Int?
        var id: String { service.id }
    }

    var body: some View {
        Loaded(areas: ["updates"]) {
            LoginGroup.groups(of: try await person.workspace.logins())
        } content: { all, _ in
            let list = all.map { (service: $0, found: $0.found(search)) }.filter { !$0.found.isEmpty }
            if all.isEmpty { Quiet(icon: "key", title: "No saved accounts yet").padding(.top, 60) } else if list.isEmpty { Quiet(icon: "magnifyingglass", title: "Nothing found") }
            ForEach(list, id: \.service.id) { one in
                Button {
                    opened = Opened(service: one.service, account: one.found.first?.id)
                } label: {
                    ServiceRow(service: one.service, found: one.found)
                }
                .buttonStyle(.press)
            }
        }
        .beside { all, remote in
            // Closes with the list fresh from the server.
            Color.clear.onChange(of: isAdding) { if !isAdding { remote.refreshSoon() } }.onChange(of: opened == nil) { if opened == nil { remote.refreshSoon() } }
                #if DEBUG
            .task(id: Demo.cards.part) {
                if Demo.cards.part == "password-accounts" || Demo.cards.part == "password-another" { opened = all.first.map { Opened(service: $0) } }
                if Demo.cards.part == "password-found" { opened = all.first.map { Opened(service: $0, account: 5) } }
                if Demo.cards.part == "password-one" { opened = all.last.map { Opened(service: $0) } }
            }
                #endif
        }
        .hiddenWhenAway()
        .searchable(text: $search, prompt: "Name or email")
        .navigationTitle("Password Manager").navigationBarTitleDisplayMode(.inline)
        .toolbar { if person.access.isAdmin { ToolbarItem(placement: .topBarTrailing) { Button("Add account", systemImage: "plus") { isAdding = true } } } }
        .appSheet(item: $opened) { ServiceSheet(service: $0.service, chosen: $0.account) }
        .appSheet(isPresented: $isAdding) { LoginForm(login: Login()) }
        .task { await person.seen(.passwords) }
    }
}

extension View {
    /// The app switcher keeps a picture of the screen, so nothing of an account may stand there.
    fileprivate func hiddenWhenAway() -> some View { modifier(HiddenWhenAway()) }
}

private struct HiddenWhenAway: ViewModifier {
    @Environment(\.scenePhase) private var phase
    func body(content: Content) -> some View {
        content.overlay {
            if phase != .active { Look.night.ignoresSafeArea().overlay { Image(systemName: "key.fill").font(.system(size: 40)).foregroundStyle(Look.faint) } }
        }
    }
}

private struct ServiceRow: View {
    var service: LoginGroup
    var found: [Login]

    var body: some View {
        let first = found.first ?? Login(), count = service.logins.count
        Panel(padding: 14, radius: 18) {
            HStack(spacing: 14) {
                ServiceIcon(url: service.url, name: service.name)
                VStack(alignment: .leading, spacing: 3) {
                    Words(service.name).font(.strong).foregroundStyle(.white)
                    // A search for an email shows the email it found.
                    if count == 1 || found.count < count {
                        if !first.email.isEmpty { Text(first.email).font(.note).foregroundStyle(Look.quiet).lineLimit(1) }
                    } else {
                        Text(service.logins.map(\.email).filter { !$0.isEmpty }.joined(separator: ", ")).font(.note).foregroundStyle(Look.quiet).lineLimit(1)
                    }
                    if count > 1 {
                        Label("\(count) accounts", systemImage: "person.2.fill").labelStyle(TightLabel()).font(.small).foregroundStyle(Look.cream)
                    } else if let who = first.createdBy {
                        HStack(spacing: 6) {
                            Portrait(address: first.createdByAvatar, name: who, size: 18); Text("Added by \(who)")
                        }.font(.small).foregroundStyle(Look.faint)
                    }
                }
                Spacer(minLength: 0)
                Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Look.faint)
            }
        }
    }
}

/// The accounts of a service beside each other. The chosen one is cream.
private struct AccountSwitch: View {
    var logins: [Login]
    @Binding var chosen: Int?

    var body: some View {
        ScrollViewReader { reader in
            ScrollView(.horizontal) {
                GlassEffectContainer(spacing: 8) {
                    HStack(spacing: 8) {
                        ForEach(Array(logins.enumerated()), id: \.element.id) { place, one in
                            let isOn = one.id == chosen, name = !one.email.isEmpty ? one.email : one.name.isEmpty ? "Account \(place + 1)" : one.name
                            Button {
                                withAnimation(.snappy(duration: 0.3)) { chosen = one.id }
                            } label: {
                                HStack(spacing: 8) {
                                    Text("\(place + 1)").font(.small).monospacedDigit().foregroundStyle(isOn ? Look.cream : .white).frame(width: 24, height: 24)
                                        .background(isOn ? Look.onCream : .white.opacity(0.14), in: .circle)
                                    Text(name).font(.strong).foregroundStyle(isOn ? Look.onCream : .white).lineLimit(1)
                                }
                                .padding(.leading, 10).padding(.trailing, 16).frame(minHeight: 44).contentShape(.capsule)
                            }
                            .buttonStyle(.plain).glassEffect(isOn ? .regular.tint(Look.cream).interactive() : .regular.interactive(), in: .capsule)
                            .accessibilityLabel(name).accessibilityValue("Account \(place + 1) of \(logins.count)").accessibilityAddTraits(isOn ? .isSelected : [])
                        }
                    }
                }
            }
            .scrollIndicators(.hidden).scrollClipDisabled().sensoryFeedback(.selection, trigger: chosen)
            .onAppear { reader.scrollTo(chosen, anchor: .center) }
            .onChange(of: chosen) { withAnimation(.snappy(duration: 0.3)) { reader.scrollTo(chosen, anchor: .center) } }
        }
    }
}

/// One service: its accounts to switch between, and everything that is saved about the chosen one.
private struct ServiceSheet: View {
    @State var service: LoginGroup
    @State var chosen: Int?
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    @State private var isShown = false
    @State private var writing: Writing?
    @State private var isAsking = false
    @State private var isDeleting = false

    private enum Writing: String, Identifiable { case edit, another; var id: String { rawValue } }

    init(service: LoginGroup, chosen: Int?) {
        self.service = service
        // Plain "=" would be lost here: an optional state has its nil already.
        _chosen = State(initialValue: chosen ?? service.logins.first?.id)
    }

    private var login: Login { service.logins.first { $0.id == chosen } ?? service.logins.first ?? Login() }

    var body: some View {
        let login = login, isMany = service.logins.count > 1
        FittedSheet {
            HStack(spacing: 14) {
                ServiceIcon(url: service.url, name: service.name, size: 54)
                VStack(alignment: .leading, spacing: 3) {
                    Words(service.name).font(.heading)
                    if isMany {
                        Text("\(service.logins.count) accounts").font(.small).foregroundStyle(Look.cream).contentTransition(.numericText())
                    } else if let who = login.createdBy {
                        Text("Added by \(who)").font(.small).foregroundStyle(Look.quiet)
                    }
                }
            }
            if isMany { AccountSwitch(logins: service.logins, chosen: $chosen) }
            VStack(spacing: 10) {
                if isMany, login.name != service.name, !login.name.isEmpty { value("Name", login.name) }
                if !login.url.isEmpty {
                    value("Website", login.url, icon: "arrow.up.right") { if let site = URL(string: login.url), ["https", "http"].contains(site.scheme) { openURL(site) } }
                }
                if !login.email.isEmpty { value("Email or username", login.email) }
                if !login.password.isEmpty { value("Password", login.password, isSecret: true, icon: isShown ? "eye.slash" : "eye") { isShown.toggle() } }
                if !login.codes.isEmpty { value("Recovery codes", login.codes, isSecret: true) }
                if !login.twoFactor.isEmpty { value("Two-step details", login.twoFactor, isSecret: true) }
                if isMany, let who = login.createdBy {
                    HStack(spacing: 6) {
                        Portrait(address: login.createdByAvatar, name: who, size: 18); Text("Added by \(who)")
                    }.font(.small).foregroundStyle(Look.quiet).frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 14)
                }
            }
            .id(login.id).transition(.opacity)
            if person.access.isAdmin {
                VStack(spacing: 10) {
                    HStack(spacing: 10) {
                        QuietButton(title: "Edit", icon: "pencil") { writing = .edit }
                        QuietButton(title: "Delete", icon: "trash", tint: Look.late) { isAsking = true }
                            .confirmationDialog(
                                "Delete \(isMany && !login.email.isEmpty ? "\(login.email) from \(service.name)" : login.name)? This cannot be undone.", isPresented: $isAsking,
                                titleVisibility: .visible
                            ) {
                                Button("Delete account", role: .destructive) { Task { await delete(login) } }
                            }
                    }
                    QuietButton(title: "Add another account", icon: "plus", tint: Look.cream) { writing = .another }
                }
                .disabled(isDeleting)
            }
        }
        .hiddenWhenAway()
        #if DEBUG
        .task(id: Demo.cards.part) { if Demo.cards.part == "password-another" { writing = .another } }
        #endif
        // Another account starts with its secrets hidden.
        .onChange(of: chosen) { isShown = false }
        .appSheet(item: $writing) { what in
            LoginForm(login: what == .edit ? login : service.another, service: what == .edit ? nil : service) { saved in Task { await reload(after: saved) } }
        }
    }

    private func value(_ name: String, _ text: String, isSecret: Bool = false, icon: String? = nil, press: (() -> Void)? = nil) -> some View {
        Inset {
            HStack(spacing: 4) {
                VStack(alignment: .leading, spacing: 4) {
                    Text(name).font(.small).foregroundStyle(Look.quiet)
                    Text(isSecret && !isShown ? "••••••••••" : text).font(isSecret && isShown ? .system(size: 16, design: .monospaced) : .text).lineLimit(isShown ? nil : 2)
                        .privacySensitive(isSecret).accessibilityLabel(isSecret && !isShown ? "Hidden" : text)
                }
                Spacer(minLength: 0)
                if let icon, let press {
                    Button(isSecret ? (isShown ? "Hide \(name)" : "Show \(name)") : "Open \(name)", systemImage: icon, action: press).labelStyle(.iconOnly).foregroundStyle(
                        Look.quiet
                    )
                    .frame(width: 44, height: 44)
                }
                Button("Copy \(name)", systemImage: "doc.on.doc") { copy(text, name, isSecret) }.labelStyle(.iconOnly).foregroundStyle(Look.cream).frame(width: 44, height: 44)
            }
        }
    }

    /// A secret leaves the clipboard after two minutes and never goes to the person's other devices.
    private func copy(_ text: String, _ name: String, _ isSecret: Bool) {
        UIPasteboard.general.setItems([[UTType.utf8PlainText.identifier: text]], options: isSecret ? [.localOnly: true, .expirationDate: Date.now.addingTimeInterval(120)] : [:])
        person.tell("\(name) copied.")
    }

    private func delete(_ login: Login) async {
        guard let id = login.id, !isDeleting else { return }
        isDeleting = true
        defer { isDeleting = false }
        do {
            try await person.workspace.deleteLogin(id)
            person.tell("The account is deleted.")
            guard service.logins.count > 1, let place = service.logins.firstIndex(where: { $0.id == id }) else { return dismiss() }
            withAnimation(.smooth(duration: 0.3)) {
                service.logins.remove(at: place)
                chosen = service.logins[min(place, service.logins.count - 1)].id
            }
        } catch { person.tell(error.localizedDescription, isProblem: true) }
    }

    /// The server gives a new account its number and does not say it, so the list is read again. A changed website can also
    /// move an account to another service.
    private func reload(after saved: Login) async {
        if let place = service.logins.firstIndex(where: { $0.id == saved.id }) { service.logins[place] = saved }
        let known = Set(service.logins.compactMap(\.id))
        guard let logins = try? await person.workspace.logins() else { return dismiss() }
        let id = saved.id ?? logins.filter { $0.email == saved.email && !known.contains($0.id ?? 0) }.compactMap(\.id).max() ?? chosen
        guard let now = LoginGroup.groups(of: logins).first(where: { $0.logins.contains { $0.id == id } }) else { return dismiss() }
        withAnimation(.smooth(duration: 0.3)) { (service, chosen) = (now, id) }
    }
}

private struct LoginForm: View {
    @State var login: Login
    /// Where another account is added.
    var service: LoginGroup?
    var saved: ((Login) -> Void)?
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var isBusy = false
    @State private var problem: String?
    @FocusState private var isAtEmail: Bool

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    if let service {
                        HStack(spacing: 14) {
                            ServiceIcon(url: service.url, name: service.name, size: 54)
                            VStack(alignment: .leading, spacing: 3) {
                                Words(service.name).font(.heading)
                                Text(service.logins.count == 1 ? "1 account is saved" : "\(service.logins.count) accounts are saved").font(.small).foregroundStyle(Look.quiet)
                            }
                        }
                    }
                    if let problem { Message(text: problem, isProblem: true) }
                    Field(label: "Service name") { TextField("Instagram", text: $login.name) }
                    Field(label: "Website") { plain(TextField("https://", text: $login.url)).keyboardType(.URL) }
                    Field(label: "Email or username") { plain(TextField("team@example.com", text: $login.email)).keyboardType(.emailAddress).focused($isAtEmail) }
                    Field(label: "Password") { SecretInput(text: $login.password) }
                    Field(label: "Recovery codes") { plain(TextField("", text: $login.codes, axis: .vertical)).lineLimit(1 ... 6).padding(.vertical, 14) }
                    Field(label: "Two-step details") { plain(TextField("", text: $login.twoFactor, axis: .vertical)).lineLimit(1 ... 6).padding(.vertical, 14) }
                    MainButton(title: "Save account", isBusy: isBusy) { Task { await save() } }.disabled(login.name.trimmingCharacters(in: .whitespaces).isEmpty)
                }
                .padding(20)
            }
            .navigationTitle(service != nil ? "Another account" : login.id == nil ? "Add account" : "Edit account").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark", role: .cancel) { dismiss() } } }
        }
        .hiddenWhenAway().interactiveDismissDisabled(isBusy)
        // The name and the website are there already.
        .onAppear { isAtEmail = service != nil }
    }

    private func plain(_ field: some View) -> some View { field.textInputAutocapitalization(.never).autocorrectionDisabled() }

    private func save() async {
        guard !isBusy else { return }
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
