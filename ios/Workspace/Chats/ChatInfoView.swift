import PhotosUI
import SwiftUI
import WorkspaceCore

/// About one chat: its picture, who is in it, and everything that was sent.
struct ChatInfoView: View {
    enum Part: String, CaseIterable { case members = "Members", media = "Media", files = "Files", voice = "Voice", links = "Links" }
    var id: String
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    @State private var part = Part.members
    @State private var isWide = false
    @State private var isTight = false
    @State private var isEditing = false
    @State private var isAdding = false
    @State private var isLeaving = false
    @State private var opener = ChatOpener()
    private var desk: ChatDesk { person.chats }
    private var player: ChatPlayer { desk.player }

    var body: some View {
        ZStack { if let chat = desk.chat(id) { page(chat) } else { Color.clear } }
            .background { ChatPage(isLow: true) }.background { SwipeBack() }.environment(\.portraitGround, ChatLook.face)
            .toolbarVisibility(.hidden, for: .navigationBar)
            // The pictures, files and links of the whole conversation, not only of its last page.
            .task(id: part) { if part != .members { await desk.reach(nil, in: id) } }
    }

    private func page(_ chat: Chat) -> some View {
        let messages = desk.messages(id).reversed().filter { !$0.isNote }
        let media = messages.flatMap(\.media)
        return ScrollView {
            LazyVStack(spacing: 14, pinnedViews: .sectionHeaders) {
                header(chat)
                buttons(chat).padding(.horizontal, 16)
                Section {
                    Group {
                        switch part {
                        case .members: members(chat)
                        case .media: grid(media.filter(\.isSeen))
                        case .files: rows(messages, chat) { $0.kind == .file || $0.kind == .music }
                        case .voice: rows(messages, chat) { $0.kind == .voice }
                        case .links: links(messages)
                        }
                    }
                    .id(part).transition(.opacity).frame(minHeight: 420, alignment: .top).contentShape(.rect)
                    .gesture(SidePull(isLeftOnly: part == .members, moved: { _ in }, ended: { way in if abs(way) > 60 { step(way < 0 ? 1 : -1) } }))
                } header: { tabs }
            }.padding(.bottom, 40)
        }
        .scrollIndicators(.never)
        .onScrollGeometryChange(for: CGFloat.self) { $0.contentOffset.y + $0.contentInsets.top } action: { _, y in
            // Pulled down, the round picture grows into the whole width.
            if y < -40, !isWide { withAnimation(.snappy(duration: 0.36)) { isWide = true } } else if y > 24, isWide { withAnimation(.snappy(duration: 0.36)) { isWide = false } }
            if (y > 210) != isTight { withAnimation(.snappy(duration: 0.25)) { isTight = y > 210 } }
        }
        .sensoryFeedback(.impact(weight: .light), trigger: isWide)
        .safeAreaInset(edge: .top, spacing: 0) { bar(chat, media) }
        .safeAreaInset(edge: .bottom, spacing: 0) {
            SoundBar(player: player) { track in
                guard let message = track.message, let chat = track.chat else { return }
                navigator.chatMessage = message
                if chat == id { navigator.back() } else { navigator.stacks[.chats] = [.chat(id: chat)] }
            }.padding(.horizontal, 16).padding(.bottom, 6)
        }
        .appSheet(isPresented: $isEditing) { ChatEditView(id: id) }
        .appSheet(isPresented: $isAdding) { AddPeopleView(chat: chat) }
        .modifier(ChatOpening(opener: opener))
        .confirmationDialog("Leave “\(chat.name)”?", isPresented: $isLeaving, titleVisibility: .visible) {
            Button("Leave and delete", role: .destructive) { navigator.stacks[.chats] = []; desk.leave([id]) }
        }
    }

    private func step(_ by: Int) {
        guard let now = Part.allCases.firstIndex(of: part), Part.allCases.indices.contains(now + by) else { return }
        withAnimation(.snappy(duration: 0.28)) { part = Part.allCases[now + by] }
    }

    private func bar(_ chat: Chat, _ media: [ChatMedia]) -> some View {
        ZStack {
            if isTight {
                VStack(spacing: 0) { Text(chat.name.sided).font(.title).lineLimit(1); Text(count(chat, media)).font(.viola(13)).foregroundStyle(ChatLook.soft) }.padding(.horizontal, 80).transition(.move(edge: .bottom).combined(with: .opacity))
            }
            HStack {
                GlassCircle(title: "Back", icon: "chevron.left", isClear: true) { navigator.back() }
                Spacer()
                if chat.may(.changeInfo, desk.me) { Button("Edit") { isEditing = true }.font(.viola(16, .semibold)).foregroundStyle(Look.cream).padding(.horizontal, 16).frame(height: ChatLook.key).contentShape(.capsule).buttonStyle(.plain).glassEffect(.regular.interactive(), in: .capsule) }
            }
        }.frame(height: ChatLook.key).padding(.horizontal, 16).padding(.top, 2).padding(.bottom, 6).background { ChatLook.dusk.opacity(isTight ? 0.96 : 0).ignoresSafeArea() }
    }

    private func count(_ chat: Chat, _ media: [ChatMedia]) -> String {
        func of(_ number: Int, _ one: String) -> String { "\(number) \(one)\(number == 1 ? "" : "s")" }
        switch part {
        case .members: return chat.crowd
        case .media:
            let films = media.count { $0.kind == .video }
            return of(media.count { $0.kind == .photo }, "photo") + (films > 0 ? ", " + of(films, "video") : "")
        case .files: return of(media.count { $0.kind == .file || $0.kind == .music }, "file")
        case .voice: return of(media.count { $0.kind == .voice }, "voice message")
        case .links: return "Links"
        }
    }

    private func header(_ chat: Chat) -> some View {
        VStack(spacing: 12) {
            FaceCloud(chat: chat, size: isWide ? 260 : 108, isAlone: isWide).onTapGesture { withAnimation(.snappy(duration: 0.36)) { isWide.toggle() } }
            Text(chat.name.sided).font(.viola(34, .bold)).multilineTextAlignment(.center)
            if !chat.about.isEmpty { Text(chat.about.sided).font(.viola(17)).foregroundStyle(ChatLook.soft).multilineTextAlignment(.center) }
            Text(chat.crowd).font(.viola(15)).foregroundStyle(ChatLook.soft)
        }.padding(.horizontal, 24).frame(maxWidth: .infinity).padding(.top, 2)
    }

    private func buttons(_ chat: Chat) -> some View {
        HStack(spacing: 8) {
            ChatKey(title: chat.isMuted ? "Unmute" : "Mute", icon: chat.isMuted ? "bell.slash.fill" : "bell.fill", isChosen: chat.isMuted) { withAnimation(.snappy) { desk.mute(id) } }
            ChatKey(title: "Search", icon: "magnifyingglass") { navigator.back(); navigator.chatSearch = id }
            if chat.may(.add, desk.me) { ChatKey(title: "Add", icon: "person.badge.plus") { isAdding = true } }
            if chat.kind == .group { ChatKey(title: "Leave", icon: "rectangle.portrait.and.arrow.right") { isLeaving = true } }
        }
    }

    private var tabs: some View {
        ChatTitles(all: Part.allCases, chosen: $part) { $0.rawValue }.padding(.vertical, 2).background { ChatLook.dusk.opacity(isTight ? 0.96 : 0) }
    }

    private func members(_ chat: Chat) -> some View {
        LazyVStack(spacing: 0) {
            if chat.may(.add, desk.me) {
                Button { isAdding = true } label: { HStack(spacing: 13) { Image(systemName: "person.badge.plus").font(.system(size: 19)).frame(width: 44); Text("Add Members").font(.text); Spacer() }.foregroundStyle(Look.cream).padding(.horizontal, 16).frame(height: 54).contentShape(.rect) }.buttonStyle(.plain)
            }
            ForEach(chat.people.sorted { ($0.isOnline ? 0 : 1, $0.name) < ($1.isOnline ? 0 : 1, $1.name) }) { one in
                PersonRow(one: one).contextMenu {
                    if chat.may(.manage, desk.me), one.id != desk.me, one.standing != .owner {
                        if !one.isClient { Button(one.standing == .admin ? "Remove as administrator" : "Make administrator", systemImage: "star") { desk.set(one.id, as: one.standing == .admin ? .member : .admin, in: id) } }
                        if chat.kind != .team { Button("Remove from the group", systemImage: "person.badge.minus", role: .destructive) { withAnimation(.snappy) { desk.remove(one, from: id) } } }
                    }
                }
            }
        }.chatCard().padding(.horizontal, 16)
    }

    @ViewBuilder private func grid(_ media: [ChatMedia]) -> some View {
        if media.isEmpty { nothing("No photos or videos yet", "photo.on.rectangle") } else {
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 8), count: 3), spacing: 8) {
                ForEach(media) { one in
                    Button { opener.open(one, among: media, person: person, player: player) } label: {
                        ChatPicture(address: one.preview ?? one.address, side: 420).aspectRatio(1, contentMode: .fit).overlay(alignment: .bottomTrailing) { if let seconds = one.seconds { Text(ChatWords.length(seconds)).font(.viola(12, .medium)).foregroundStyle(.white).padding(.horizontal, 6).padding(.vertical, 2).background(.black.opacity(0.5), in: .capsule).padding(6) } }
                            .clipShape(.rect(cornerRadius: 18)).contentShape(.rect)
                    }.buttonStyle(.plain).accessibilityLabel(one.kind == .video ? "Video" : "Photo")
                }
            }.padding(.horizontal, 16)
        }
    }
    /// Each with who sent it and when.
    @ViewBuilder private func rows(_ messages: [ChatMessage], _ chat: Chat, _ fits: @escaping (ChatMedia) -> Bool) -> some View {
        let all = messages.flatMap { one in one.media.filter(fits).map { (media: $0, message: one) } }
        if all.isEmpty { nothing(part == .voice ? "No voice messages yet" : "No files yet", part == .voice ? "mic" : "doc") } else {
            LazyVStack(alignment: .leading, spacing: 18) {
                ForEach(all, id: \.media.id) { one in
                    VStack(alignment: .leading, spacing: 7) {
                        HStack(spacing: 6) {
                            Text(desk.name(of: one.message, in: chat).sided).font(.viola(14, .semibold)).foregroundStyle(one.message.from.map(ChatLook.name) ?? Look.cream)
                            Text(ChatWords.moment(one.message.at)).font(.viola(13)).foregroundStyle(ChatLook.soft)
                        }.lineLimit(1)
                        if one.media.kind == .voice { VoiceRow(media: one.media, player: player) } else { FileRow(media: one.media, player: player, way: one.media.waiting.map { ChatWay(percent: $0, isBroken: one.media.isBroken) }) { opener.open(one.media, among: all.map(\.media), person: person, player: player) } }
                    }
                }
            }.frame(maxWidth: .infinity, alignment: .leading).padding(16).chatCard().padding(.horizontal, 16)
        }
    }
    @ViewBuilder private func links(_ messages: [ChatMessage]) -> some View {
        let all = messages.flatMap(\.links)
        if all.isEmpty { nothing("No links yet", "link") } else {
            VStack(alignment: .leading, spacing: 14) {
                ForEach(Array(all.enumerated()), id: \.offset) { _, url in
                    Link(destination: url) { HStack(spacing: 12) { Text((url.host() ?? "?").prefix(1).uppercased()).font(.title).foregroundStyle(Look.onCream).frame(width: 44, height: 44).background(Look.cream, in: .circle); VStack(alignment: .leading, spacing: 2) { Text(url.host() ?? "").font(.strong).foregroundStyle(.white); Text(url.absoluteString).font(.note).foregroundStyle(Look.cream).lineLimit(1) }; Spacer(minLength: 0) } }
                }
            }.padding(16).chatCard().padding(.horizontal, 16)
        }
    }
    private func nothing(_ title: String, _ icon: String) -> some View { VStack(spacing: 10) { Image(systemName: icon).font(.system(size: 34, weight: .light)); Text(title).font(.note) }.foregroundStyle(ChatLook.faint).frame(maxWidth: .infinity).padding(.top, 60) }
}

private struct AddPeopleView: View {
    var chat: Chat
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var chosen: Set<Int> = []
    var body: some View {
        VStack(spacing: 14) {
            ChatSheetHead(title: "Add Members", words: "To \(chat.name.sided)") { dismiss() }
            let left = person.chats.people.filter(chat.canTake)
            if left.isEmpty { Quiet(icon: "person.2", title: "Everybody is here already") } else {
                PeopleList(people: left, chosen: $chosen)
                MainButton(title: chosen.isEmpty ? "Add" : "Add \(chosen.count) \(chosen.count == 1 ? "person" : "people")") { withAnimation(.snappy) { person.chats.add(chosen, to: chat.id) }; dismiss() }.disabled(chosen.isEmpty).padding(.horizontal, 16).padding(.bottom, 8)
            }
        }.chatSheet()
    }
}

/// The name, the picture and the rules of a group.
struct ChatEditView: View {
    var id: String
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var name = ""
    @State private var about = ""
    @State private var photo: String?
    @State private var rules = ChatRules()
    @State private var admins: Set<Int> = []
    @State private var picked: PhotosPickerItem?
    private var desk: ChatDesk { person.chats }

    var body: some View {
        NavigationStack {
            if let chat = desk.chat(id) { form(chat) }
        }
        .chatSheet()
        .onAppear { if let chat = desk.chat(id) { (name, about, photo, rules) = (chat.name, chat.about, chat.photo, chat.rules); admins = Set(chat.people.filter { $0.standing == .admin }.map(\.id)) } }
    }

    private func form(_ chat: Chat) -> some View {
        var shown = chat
        (shown.name, shown.photo) = (name, photo)
        return Form {
            Section {
                VStack(spacing: 10) {
                    ChatFace(chat: shown, size: 104)
                    PhotosPicker(selection: $picked, matching: .images) { Text(photo == nil ? "Set Photo" : "Change Photo").font(.text).foregroundStyle(Look.cream) }
                }.frame(maxWidth: .infinity)
            }.listRowBackground(Color.clear)
            Section {
                TextField("Name", text: $name.limited(to: 60)).sided(like: name).disabled(chat.kind == .client).foregroundStyle(chat.kind == .client ? ChatLook.soft : .white)
                TextField("Description", text: $about.limited(to: 250), axis: .vertical).sided(like: about)
            } footer: { if chat.kind == .client { Text("The name comes from Client Assets.") } }.listRowBackground(ChatLook.cards[0])
            if chat.may(.manage, desk.me) {
                Section {
                    link("Permissions", "key.fill", "\([rules.canSend, rules.canSendMedia, rules.canAdd, rules.canPin, rules.canChangeInfo].count { $0 })/5") { permissions }
                    link("Reactions", "heart.fill", rules.reactions == .all ? "All" : rules.reactions == .some ? "Some" : "Off") { reactions }
                    link("Administrators", "star.fill", "\(admins.count + chat.people.count { $0.standing == .owner })") { administrators }
                }.listRowBackground(ChatLook.cards[0])
                Section { Toggle("New people see old messages", isOn: $rules.seesHistory).tint(Look.done) }.listRowBackground(ChatLook.cards[0])
            }
        }
        .font(.text).scrollContentBackground(.hidden).navigationTitle("Edit").navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .cancellationAction) { Button("Cancel", systemImage: "xmark") { dismiss() }.tint(.white) }
            ToolbarItem(placement: .confirmationAction) { Button("Save", systemImage: "checkmark", action: save).buttonStyle(.glassProminent).tint(Look.cream).foregroundStyle(Look.onCream).disabled(name.trimmingCharacters(in: .whitespaces).isEmpty) }
        }
        .onChange(of: picked) {
            Task { if let data = try? await picked?.loadTransferable(type: Data.self), let picture = UIImage(data: data), let made = await ChatFiles.photo(picture.fitted(800)) { photo = made.address } }
        }
    }

    private func save() {
        withAnimation(.snappy) { desk.change(id, name: name.trimmingCharacters(in: .whitespaces), about: about.trimmingCharacters(in: .whitespacesAndNewlines), photo: photo, rules: rules) }
        if let chat = desk.chat(id), chat.may(.manage, desk.me) {
            for one in chat.people where one.standing != .owner { desk.set(one.id, as: admins.contains(one.id) ? .admin : .member, in: id) }
        }
        dismiss()
    }

    private func link<Page: View>(_ title: String, _ icon: String, _ value: String, @ViewBuilder page: @escaping () -> Page) -> some View {
        NavigationLink {
            page().font(.text).scrollContentBackground(.hidden).background(ChatLook.sheet).navigationTitle(title).navigationBarTitleDisplayMode(.inline)
        } label: {
            HStack(spacing: 13) { Image(systemName: icon).font(.system(size: 14)).foregroundStyle(Look.onCream).frame(width: 32, height: 32).background(Look.cream, in: .circle); Text(title); Spacer(); Text(value).foregroundStyle(ChatLook.soft) }
        }
    }

    private var permissions: some View {
        Form {
            Section("What can members do?") {
                Toggle("Send Messages", isOn: $rules.canSend); Toggle("Send Media", isOn: $rules.canSendMedia).disabled(!rules.canSend); Toggle("Add Members", isOn: $rules.canAdd); Toggle("Pin Messages", isOn: $rules.canPin); Toggle("Change Group Info", isOn: $rules.canChangeInfo)
            }.tint(Look.done).listRowBackground(ChatLook.cards[0])
            Section {
                VStack(spacing: 8) {
                    HStack { ForEach(ChatRules.pauses, id: \.self) { Text(ChatWords.pause($0)).font(.viola(12)).foregroundStyle($0 == rules.pause ? Look.cream : ChatLook.soft).frame(maxWidth: .infinity) } }
                    Slider(value: Binding { Double(ChatRules.pauses.firstIndex(of: rules.pause) ?? 0) } set: { rules.pause = ChatRules.pauses[Int($0.rounded())] }, in: 0 ... Double(ChatRules.pauses.count - 1), step: 1).tint(Look.cream)
                }
            } header: { Text("Slow Mode") } footer: { Text("How long a member waits between two messages.") }.listRowBackground(ChatLook.cards[0])
        }
    }
    private var reactions: some View {
        Form {
            Picker("Reactions", selection: $rules.reactions) { Text("All emoji").tag(ChatRules.Reactions.all); Text("The seven quick ones").tag(ChatRules.Reactions.some); Text("No reactions").tag(ChatRules.Reactions.none) }.pickerStyle(.inline).labelsHidden().tint(Look.cream).listRowBackground(ChatLook.cards[0])
        }
    }
    private var administrators: some View {
        Form {
            Section {
                ForEach(desk.chat(id)?.people ?? []) { one in
                    Toggle(isOn: Binding { one.standing == .owner || admins.contains(one.id) } set: { isOn in if isOn { admins.insert(one.id) } else { admins.remove(one.id) } }) {
                        HStack(spacing: 12) { Portrait(address: one.photo, name: one.name, size: 38, ring: .clear); VStack(alignment: .leading) { Text(one.name.sided); if one.standing == .owner { Text("Owner").font(.note).foregroundStyle(Look.cream) } } }
                    }.disabled(one.standing == .owner || one.isClient).tint(Look.done).alignmentGuide(.listRowSeparatorLeading) { $0[.leading] + 50 }
                }
            } footer: { Text("Administrators may do everything in this chat.") }.listRowBackground(ChatLook.cards[0])
        }
    }
}
