import SwiftUI
import WorkspaceCore

/// Users: who can sign in, what they are, and who still waits for a yes.
struct MembersView: View {
    enum Part: Hashable { case team, clients }
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    @State private var part = Part.team
    @State private var state = "all"
    @State private var search = ""
    @State private var opened: Opened?
    private struct Opened: Identifiable { var member: AccountMember?; var id: Int { member?.id ?? 0 } }

    var body: some View {
        Loaded(areas: ["people"], width: 900, keeps: true) {
            try await person.workspace.members()
        } content: { page, remote in
            let clients = page.users.filter { $0.isClient && !$0.isWaiting }, team = page.users.filter { !$0.isClient && !$0.isWaiting }
            if !page.waiting.isEmpty {
                SectionTitle(text: "Waiting for a yes", count: page.waiting.count)
                ForEach(page.waiting) { member in waiting(member) }
            }
            Choices(all: [(.team, "Team \(team.count)"), (.clients, "Clients \(clients.count)")], chosen: $part)
            let shown = (part == .team ? team : clients).filter {
                (state == "all" || $0.isActive == (state == "on")) && (search.isEmpty || $0.name.localizedStandardContains(search) || $0.email.localizedStandardContains(search))
            }
            if shown.isEmpty { Quiet(icon: "person.2", title: search.isEmpty ? "Nobody here" : "Nobody found") }
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 320), spacing: 10)], spacing: 10) {
                ForEach(shown) { member in
                    Button {
                        opened = Opened(member: member)
                    } label: {
                        row(member)
                    }.buttonStyle(.press)
                }
            }
        }
        .beside { page, remote in
            Color.clear
                .appSheet(item: $opened) {
                    MemberSheet(member: $0.member, page: page) {
                        remote.refreshSoon(); person.waiting.refreshSoon()
                    }
                }
        }
        .searchable(text: $search, prompt: "Name or email")
        .navigationTitle("Users").navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Menu("More", systemImage: "ellipsis") {
                    Picker("Show", selection: $state) {
                        Text("Everybody").tag("all"); Text("Can sign in").tag("on"); Text("Switched off").tag("off")
                    }
                    Button("Email and access", systemImage: "envelope") { navigator.open(.mailSettings) }
                }
            }
            ToolbarItem(placement: .topBarTrailing) { Button("New account", systemImage: "plus") { opened = Opened() } }
        }
    }

    private func waiting(_ member: AccountMember) -> some View {
        Panel(padding: 15, radius: 20, line: Look.cream.opacity(0.4)) {
            HStack(spacing: 13) {
                Portrait(address: member.avatarUrl, name: member.name, size: 46)
                VStack(alignment: .leading, spacing: 3) {
                    Words(member.name).font(.strong); Text(member.email).font(.small).foregroundStyle(Look.quiet).lineLimit(1)
                }
                Spacer()
                Button {
                    opened = Opened(member: member)
                } label: {
                    Text("Review").font(.strong).foregroundStyle(Look.onCream).padding(.horizontal, 16).frame(height: 38).background(Look.cream, in: .capsule)
                }.buttonStyle(.press)
            }
        }
    }

    private func row(_ member: AccountMember) -> some View {
        Panel(padding: 14, radius: 18) {
            HStack(spacing: 13) {
                Portrait(address: member.avatarUrl, name: member.name, size: 46)
                VStack(alignment: .leading, spacing: 3) {
                    Words(member.name).font(.strong).lineLimit(1)
                    Text(member.email).font(.small).foregroundStyle(Look.quiet).lineLimit(1)
                    Text(
                        member.isClient
                            ? ([member.client?.name].compactMap(\.self) + member.businesses.map(\.name)).joined(separator: ", ").ifEmpty("No client yet") : member.roleWords
                    ).font(.small).foregroundStyle(member.isAdmin ? Look.cream : Look.faint).lineLimit(1)
                }
                Spacer(minLength: 0)
                if !member.isActive { Tag(text: "Off", tint: Look.faint) }
                Image(systemName: "chevron.right").font(.system(size: 12, weight: .semibold)).foregroundStyle(Look.faint)
            }
        }
        .opacity(member.isActive ? 1 : 0.7)
    }
}

/// One account: name, photo, role and what it is joined with.
private struct MemberSheet: View {
    var member: AccountMember?
    var page: MembersPage
    var changed: () -> Void
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var wish = MemberWish()
    @State private var photo: Upload?
    @State private var clock: [ClockPerson]?
    @State private var clockProblem = false
    @State private var isPhotos = false
    @State private var isFiles = false
    @State private var isDeleting = false
    /// How many GB the phone of this person may keep, and what is chosen: nothing stands for a number of one's own.
    @State private var storage: Int?
    @State private var storageChoice: Int?
    @State private var storageWords = ""
    private static let storages = [5, 20, 50, 100]
    private var storageWish: Int? { storageChoice ?? ChatLimits.gigabytes(storageWords) }

    var body: some View {
        let isClient = wish.isClient(page.roles)
        FormSheet(
            title: member == nil ? "New account" : member?.isWaiting == true ? "Let them in" : "Account", action: "Save",
            problem: { wish.problem(isNew: member == nil, page.roles) ?? (storage != nil && storageWish == nil ? "Write a number from 1 to 1000." : nil) }, send: save
        ) {
            Section {
                HStack(spacing: 16) {
                    if let photo, let image = UIImage(data: photo.data) {
                        Image(uiImage: image).resizable().scaledToFill().frame(width: 64, height: 64).clipShape(.circle)
                    } else {
                        Portrait(address: member?.avatarUrl, name: wish.name, size: 64)
                    }
                    Menu(photo == nil && member?.avatarUrl == nil ? "Add a photo" : "Change the photo") {
                        Button("Photos", systemImage: "photo") { isPhotos = true }; Button("Files", systemImage: "folder") { isFiles = true }
                    }.foregroundStyle(Look.cream)
                        .modifier(PicturePick(isPhotos: $isPhotos, isFiles: $isFiles) { data, name, type in take(data, name, type) })
                }
                TextField("Name", text: $wish.name).textContentType(.name).named("Name")
                TextField("Email", text: $wish.email).keyboardType(.emailAddress).textInputAutocapitalization(.never).autocorrectionDisabled().named("Email")
                if member == nil { SecureField("Password, 6 signs or more", text: $wish.password).textContentType(.newPassword) }
            }
            Section {
                Toggle("Can sign in", isOn: $wish.isActive).tint(Look.gold)
            } footer: {
                if member?.isWaiting == true { Text("Choose a role, then switch this on to let \(member?.name ?? "them") in.") }
            }
            Section {
                ForEach(page.roles.filter { !$0.isPlain }) { role in
                    Button {
                        withAnimation(.snappy) { wish.turn(role, page.roles) }
                    } label: {
                        HStack {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(role.name).foregroundStyle(.white); if let about = role.description, !about.isEmpty { Text(about).font(.small).foregroundStyle(Look.quiet) }
                            }; Spacer(); if wish.roles.contains(role.id) { Image(systemName: "checkmark").foregroundStyle(Look.cream) }
                        }
                    }
                    .accessibilityAddTraits(wish.roles.contains(role.id) ? .isSelected : [])
                }
            } header: {
                Text("Role")
            } footer: {
                Text("A client's account has no other role.")
            }
            if isClient {
                Section("Client") {
                    Picker("Belongs to", selection: $wish.clientId) {
                        Text("Choose").tag(Int?.none); ForEach(page.clients) { Text($0.name).tag(Int?.some($0.id)) }
                    }
                    NavigationLink {
                        BusinessPicker(clients: page.clients.filter { $0.id != wish.clientId }, chosen: $wish.businesses)
                    } label: {
                        LabeledContent("Also sees", value: wish.businesses.isEmpty ? "Nobody else" : "\(wish.businesses.count) more")
                    }
                }
            } else {
                Section {
                    if let clock {
                        Picker("Person on the clock", selection: $wish.employeeId) {
                            Text("Not joined").tag(String?.none)
                            if let now = wish.employeeId, !clock.contains(where: { $0.id == now }) { Text("Now joined, number \(now)").tag(String?.some(now)) }
                            ForEach(clock.filter { one in !page.users.contains { $0.id != member?.id && $0.employeeId == one.id } }) { Text($0.name).tag(String?.some($0.id)) }
                        }
                    } else if clockProblem {
                        Text("The clock does not answer now. What is joined stays.").foregroundStyle(Look.quiet)
                    } else {
                        ProgressView()
                    }
                } header: {
                    Text("Attendance")
                } footer: {
                    Text("People who are joined with another account are left out.")
                }
            }
            if storage != nil {
                Section {
                    Picker("Phone may keep", selection: $storageChoice) {
                        ForEach(Self.storages, id: \.self) { Text("\($0) GB").tag(Int?.some($0)) }
                        Text("Own number").tag(Int?.none)
                    }
                    if storageChoice == nil { TextField("GB", text: $storageWords.limited(to: 4)).keyboardType(.numberPad).named("GB") }
                } header: {
                    Text("Chat storage on phone")
                } footer: {
                    Text("How much of the chats’ photos, videos and files this person’s phone keeps. The oldest go first.")
                }
            }
            Section {
                TextField("@name, @other", text: $wish.telegram).textInputAutocapitalization(.never).autocorrectionDisabled()
            } header: {
                Text("Telegram")
            } footer: {
                Text("Messages in Telegram mention this person by these names.")
            }
            if let member, !member.isAdmin { Section { Button("Delete this account", role: .destructive) { isDeleting = true } } }
        }
        .onAppear { if let member { wish = MemberWish(member); if member.isWaiting { wish.isActive = true } } }
        .task {
            // Older servers do not know it, and then the choice is not there.
            guard person.access.isAdmin, let member, let now = try? await person.workspace.chatStorage()[member.id] else { return }
            (storageChoice, storageWords, storage) = (Self.storages.contains(now) ? now : nil, "\(now)", now)
        }
        .task { do { clock = try await person.workspace.clockPeople() } catch { clockProblem = true } }
        .confirmationDialog("Delete \(member?.name ?? "")?", isPresented: $isDeleting, titleVisibility: .visible) {
            Button("Delete the account", role: .destructive) {
                guard let member else { return };
                Task {
                    if await person.change("\(member.name)'s account is deleted.", { try await person.workspace.deleteMember(member.id) }) { dismiss() }; changed()
                }
            }
        } message: {
            Text(
                "The account, its attendance, reminders and messages are deleted. Tasks stay in the calendar and move to a teammate, to who made them, or to you. This cannot be undone."
            )
        }
    }

    private func take(_ data: Data, _ name: String, _ type: String) {
        // The server takes 2 MB at most.
        guard let image = UIImage(data: data)?.fitted(900), let small = image.jpegData(compressionQuality: 0.88) else { return }
        photo = Upload(name: "photo.jpg", type: "image/jpeg", data: small)
    }

    private func save() async throws {
        if let member {
            try await person.workspace.saveMember(member.id, wish, page.roles, photo: photo)
            if let storage, let new = storageWish, new != storage {
                try await person.workspace.setChatStorage(member.id, to: new)
                self.storage = new
            }
        } else {
            try await person.workspace.addMember(wish, page.roles, photo: photo)
        }
        person.tell(member == nil ? "The account is ready." : member?.isWaiting == true && wish.isActive ? "\(wish.name) can sign in now." : "The account is saved.")
        changed()
    }
}

private struct BusinessPicker: View {
    var clients: [MembersPage.Business]
    @Binding var chosen: Set<Int>
    @State private var search = ""

    var body: some View {
        List(clients.filter { search.isEmpty || $0.name.localizedStandardContains(search) }) { client in
            Button {
                if !chosen.insert(client.id).inserted { chosen.remove(client.id) }
            } label: {
                HStack(spacing: 12) {
                    Logo(address: client.logo, name: client.name, size: 36); Text(client.name).foregroundStyle(.white); Spacer();
                    if chosen.contains(client.id) { Image(systemName: "checkmark").foregroundStyle(Look.cream) }
                }
            }
        }
        .searchable(text: $search, placement: .navigationBarDrawer(displayMode: .always), prompt: "Client").navigationTitle("Also sees").navigationBarTitleDisplayMode(.inline)
    }
}
