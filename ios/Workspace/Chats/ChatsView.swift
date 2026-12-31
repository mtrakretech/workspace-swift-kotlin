import SwiftUI
import WorkspaceCore

/// Big titles over a pile of cards, one for every chat.
struct ChatsView: View {
    enum Tab: String, CaseIterable { case team = "Team", clients = "Clients", archive = "Archived" }
    /// Cards stand, fade away where they are, or wait below to come up.
    private enum Stage { case standing, gone, waiting }
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    @Environment(\.accessibilityReduceMotion) private var isCalm
    /// The title that is lit, and the one whose cards are shown: the cards follow a moment later.
    @State private var tab = Tab.team
    @State private var shownTab = Tab.team
    @State private var stage = Stage.standing
    @State private var words = ""
    /// From the moment new cards come until they have settled.
    @State private var isApart = false
    @State private var isSearch = false
    /// The button brings the keyboard too, pulling the list down only the field.
    @State private var isTyping = false
    @State private var chosen: Set<String> = []
    @State private var isNew = false
    @State private var isStorage = false
    @State private var leaving: Set<String>?
    /// The card that is pulled to a side. It is a card of its own then, and nothing looks out behind its corners.
    @State private var pulled: String?
    /// What the search found in the messages, and the words it was for.
    @State private var found: [ChatFound] = []
    @State private var foundFor = ""
    @State private var searchProblem: String?
    private var wanted: String { words.trimmingCharacters(in: .whitespacesAndNewlines) }
    private var isLooking: Bool { wanted.count > 1 && foundFor != wanted && searchProblem == nil }
    private var desk: ChatDesk { person.chats }
    private var isEditing: Bool { navigator.isChoosingChats }
    private var isArchive: Bool { shownTab == .archive }

    private func chats(_ tab: Tab, words: String = "") -> [Chat] {
        // A search looks through both titles, and a client has only one.
        desk.chats.shown(in: tab == .archive || !words.isEmpty || person.access.isClient ? .all : tab == .team ? .team : .clients, isArchive: tab == .archive, words: words)
    }
    private var tabs: [Tab] {
        let all: [Tab] = person.access.isClient ? [.team] : [.team, .clients]
        return all + (tab == .archive || desk.chats.contains(where: \.isArchived) ? [.archive] : [])
    }

    var body: some View {
        let shown = chats(shownTab, words: words), hasPins = shown.contains(where: \.isPinned)
        let places = Dictionary(shown.enumerated().map { ($1.id, $0) }) { first, _ in first }
        List {
            Group {
                ForEach(shown.filter(\.isPinned)) { row($0, at: places[$0.id] ?? 0, among: shown, hasPins: hasPins) }.onMove { desk.movePinned(shown.filter(\.isPinned).map(\.id), from: $0, to: $1) }.moveDisabled(!isEditing)
                ForEach(shown.filter { !$0.isPinned }) { row($0, at: places[$0.id] ?? 0, among: shown, hasPins: hasPins) }.moveDisabled(true)
                if !desk.isReady {
                    if let problem = desk.problem { Quiet(icon: "wifi.slash", title: "The chats could not be loaded", words: problem, retry: desk.refreshSoon).padding(.vertical, 60) } else { ProgressView().tint(.white).frame(maxWidth: .infinity).padding(.vertical, 90) }
                } else if shown.isEmpty, found.isEmpty, !isLooking, searchProblem == nil { Text(words.isEmpty ? "No chats here" : "Nothing found").font(.text).foregroundStyle(.white.opacity(0.7)).frame(maxWidth: .infinity).padding(.vertical, 60) }
                if wanted.count > 1, desk.isReady, !isEditing { messages }
                if desk.isSample, words.isEmpty { Text("These are invented chats to try the design.\nNothing you do here is sent to anybody.").font(.small).multilineTextAlignment(.center).foregroundStyle(.white.opacity(0.65)).frame(maxWidth: .infinity).padding(.vertical, 18).opacity(stage == .standing ? 1 : 0).animation(.smooth(duration: 0.25).delay(stage == .standing ? 0.7 : 0), value: stage) }
            }
            .listRowInsets(EdgeInsets()).listRowSeparator(.hidden).listRowBackground(Color.clear)
        }
        .listStyle(.plain).scrollContentBackground(.hidden).scrollIndicators(.never).environment(\.defaultMinListRowHeight, 10)
        .environment(\.editMode, .constant(isEditing ? .active : .inactive))
        .contentMargins(.bottom, Dock.height + 20, for: .scrollContent)
        .onScrollGeometryChange(for: CGFloat.self) { $0.contentOffset.y + $0.contentInsets.top } action: { _, y in
            // The search comes out when the list is pulled down, and goes away with the first scroll.
            if y < -46, !isSearch { withAnimation(.snappy(duration: 0.3)) { isSearch = true } } else if y > 70, isSearch, words.isEmpty { withAnimation(.snappy(duration: 0.3)) { isSearch = false; isTyping = false } }
        }
        // Only the list: a tap into the field itself keeps the keyboard.
        .scrollDismissesKeyboard(.interactively).tapHidesKeyboard()
        .safeAreaInset(edge: .top, spacing: 0) { top }
        .overlay(alignment: .bottom) { if isEditing { tools.transition(.move(edge: .bottom).combined(with: .opacity)) } }
        .background {
            ChatPage()
        }
        .animation(.snappy(duration: 0.3), value: isEditing).environment(\.portraitGround, ChatLook.face)
        .toolbarVisibility(.hidden, for: .navigationBar)
        .appSheet(isPresented: $isStorage) { ChatStorageView() }
        .appSheet(isPresented: $isNew) { NewGroupView { id in navigator.open(.chat(id: id)) } }
        .confirmationDialog("Leave \(leaving?.count == 1 ? "this chat" : "\(leaving?.count ?? 0) chats")?", isPresented: Binding { leaving != nil } set: { if !$0 { leaving = nil } }, titleVisibility: .visible) {
            Button("Leave and delete", role: .destructive) { withAnimation(.snappy) { desk.leave(leaving ?? []) }; stopEditing() }
        }
        .onChange(of: tabs) { if !tabs.contains(tab) { choose(.team) } }
        .onAppear { desk.isListed = true; desk.lookWhoIsDoing() }
        .onDisappear { desk.isListed = false; navigator.isChoosingChats = false }
        .task(id: wanted) { await look() }
        // Quick taps on two titles: only the last one brings its cards.
        .task(id: tab) {
            guard tab != shownTab else { isApart = false; return stage = .standing }
            if isCalm { return shownTab = tab }
            stage = .gone
            try? await Task.sleep(for: .milliseconds(150))
            guard !Task.isCancelled else { return }
            stage = .waiting
            isApart = true
            shownTab = tab
            try? await Task.sleep(for: .milliseconds(40))
            guard !Task.isCancelled else { return }
            stage = .standing
            try? await Task.sleep(for: .milliseconds(850))
            if !Task.isCancelled { isApart = false }
        }
    }

    /// Looks through the messages once the writing rests.
    private func look() async {
        let words = wanted
        searchProblem = nil
        guard words.count > 1 else { return (found, foundFor) = ([], "") }
        try? await Task.sleep(for: .milliseconds(350))
        guard !Task.isCancelled else { return }
        do {
            let all = try await desk.find(words)
            if !Task.isCancelled { withAnimation(.smooth(duration: 0.2)) { (found, foundFor) = (all, words) } }
        } catch {
            if !Task.isCancelled { withAnimation(.smooth(duration: 0.2)) { (found, searchProblem) = ([], error.localizedDescription) } }
        }
    }

    @ViewBuilder private var messages: some View {
        if let searchProblem {
            Text(searchProblem).font(.text).foregroundStyle(.white.opacity(0.7)).multilineTextAlignment(.center).frame(maxWidth: .infinity).padding(.horizontal, 40).padding(.vertical, 30)
        } else if isLooking, found.isEmpty {
            ProgressView().tint(.white).frame(maxWidth: .infinity).padding(.vertical, 30)
        } else if !found.isEmpty {
            Text("Messages").font(.viola(22, .semibold)).foregroundStyle(.white).frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 26).padding(.top, 26).padding(.bottom, 10).accessibilityAddTraits(.isHeader)
            ForEach(found) { one in
                if let chat = desk.chat(one.chat) {
                    Button {
                        ChatTap.play()
                        navigator.chatMessage = one.id
                        navigator.open(.chat(id: one.chat))
                    } label: { FoundRow(one: one.message, words: one.excerpt(foundFor), chat: chat, me: desk.me) }
                    .buttonStyle(CardStyle()).padding(.horizontal, 22).padding(.bottom, 8)
                }
            }
        }
    }

    private func choose(_ one: Tab) { chosen = []; withAnimation(.smooth(duration: 0.25)) { tab = one } }
    private func stopEditing() { withAnimation(.snappy(duration: 0.3)) { navigator.isChoosingChats = false; chosen = [] } }

    // MARK: The top

    private var top: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 8) {
                assistant
                Spacer(minLength: 4)
                GlassCircle(title: "Search", icon: isSearch ? "xmark" : "magnifyingglass") { withAnimation(.snappy(duration: 0.3)) { isTyping = !isSearch; isSearch.toggle(); words = "" } }
                if isEditing {
                    Button("Done") { stopEditing() }.font(.viola(16, .semibold)).foregroundStyle(Look.cream).padding(.horizontal, 16).frame(height: ChatLook.key).contentShape(.capsule).buttonStyle(.plain).glassEffect(.regular.interactive(), in: .capsule)
                } else {
                    Menu {
                        if !person.access.isClient { Button("New group", systemImage: "person.2.badge.plus") { isNew = true } }
                        Button("Manage", systemImage: "checkmark.circle") { withAnimation(.snappy(duration: 0.3)) { navigator.isChoosingChats = true } }
                        Button("Storage", systemImage: "internaldrive") { isStorage = true }
                    } label: {
                        Image(systemName: person.access.isClient ? "ellipsis" : "plus").font(.system(size: 17, weight: .medium)).foregroundStyle(.white).frame(width: ChatLook.key, height: ChatLook.key).contentShape(.circle)
                    }
                    .buttonStyle(.plain).glassEffect(.regular.interactive(), in: .circle).accessibilityLabel("More")
                }
            }
            .padding(.horizontal, 18)
            if isSearch { ChatSearchField(words: Binding { words } set: { if isSearch { words = $0 } }, isTyping: isTyping).padding(.horizontal, 18).padding(.top, 12).transition(.move(edge: .top).combined(with: .opacity)) }
            SoundBar(player: desk.player) { track in
                guard let chat = track.chat else { return }
                navigator.chatMessage = track.message
                navigator.open(.chat(id: chat))
            }.padding(.horizontal, 18).padding(.top, desk.player.track == nil ? 0 : 12)
            titles.padding(.top, 18)
        }
        .animation(.snappy(duration: 0.3), value: desk.player.track == nil)
        .padding(.top, 2).padding(.bottom, 18)
        .background { LinearGradient(colors: [.black, ChatLook.dusk], startPoint: .top, endPoint: .bottom).ignoresSafeArea(edges: .top) }
    }

    /// The titles are the choice: a tap lights one and brings its cards.
    private var titles: some View {
        ScrollViewReader { place in
            ScrollView(.horizontal) {
                HStack(alignment: .top, spacing: 16) {
                    ForEach(tabs, id: \.self) { one in
                        let count = chats(one).unread
                        Button { choose(one) } label: {
                            HStack(alignment: .top, spacing: 4) {
                                Text(person.access.isClient && one == .team ? "Chats" : one.rawValue).font(.viola(41, .bold))
                                if count > 0 { Text("\(count)").font(.viola(15, .semibold)).foregroundStyle(Look.cream).padding(.top, 7).accessibilityLabel("\(count) unread") }
                            }.foregroundStyle(.white).opacity(tab == one ? 1 : 0.45).fixedSize().contentShape(.rect)
                        }.buttonStyle(.plain).accessibilityAddTraits(tab == one ? .isSelected : []).id(one)
                    }
                }.padding(.horizontal, 22)
            }
            .scrollIndicators(.never)
            .onChange(of: tab) { withAnimation(.smooth(duration: 0.35)) { place.scrollTo(tab, anchor: .center) } }
        }.sensoryFeedback(.selection, trigger: tab)
    }

    private var assistant: some View {
        Button {
            ChatTap.play()
            navigator.open(.violaAI)
        } label: {
            HStack(spacing: 8) { ViolaFace().fill(Look.cream).frame(width: 20, height: 20); Text("Viola AI").font(.viola(16, .semibold)).foregroundStyle(.white) }.padding(.horizontal, 16).frame(height: ChatLook.key).contentShape(.capsule)
        }
        .buttonStyle(.plain).glassEffect(.regular.interactive(), in: .capsule).accessibilityLabel("Viola AI")
    }

    // MARK: Cards

    private func row(_ chat: Chat, at place: Int, among shown: [Chat], hasPins: Bool) -> some View {
        let here = pulled.flatMap { id in shown.firstIndex { $0.id == id } }
        return Button {
            if isEditing { if chosen.remove(chat.id) == nil { chosen.insert(chat.id) } } else { ChatTap.play(); navigator.open(.chat(id: chat.id)) }
        } label: {
            ChatCard(chat: chat, me: desk.me, doing: desk.doing(in: chat).first, place: place, isLast: place == shown.count - 1, isClear: here == place || here.map { $0 + 1 } == place, isWhole: here == place || here.map { $0 - 1 } == place, under: isApart ? 96 : 0, isChosen: isEditing ? chosen.contains(chat.id) : nil)
        }
        .buttonStyle(CardStyle())
        .onGeometryChange(for: Bool.self) { abs($0.frame(in: .global).minX - 22) > 1 } action: { isAway in
            if isAway, !isEditing { pulled = chat.id } else if pulled == chat.id { pulled = nil }
        }
        .padding(.horizontal, 22)
        // The pinned ones have a handle there, and all cards stay equally wide.
        .padding(.trailing, isEditing && !chat.isPinned && hasPins ? 44 : 0)
        .opacity(stage == .standing ? 1 : 0).offset(y: stage == .waiting ? 62 + CGFloat(min(place, 6)) * 34 : 0)
        .animation(stage == .standing ? .smooth(duration: 0.48).delay(Double(min(place, 6)) * 0.05) : stage == .gone ? .easeOut(duration: 0.14) : nil, value: stage)
        .swipeActions(edge: .leading) {
            let isUnread = chat.unread > 0 || chat.isMarkedUnread
            Button(isUnread ? "Read" : "Unread", systemImage: isUnread ? "checkmark.message.fill" : "message.badge.fill") { if isUnread { desk.read([chat.id]) } else { desk.markUnread(chat.id) } }.tint(Color(hex: 0x8A7B56))
            Button(chat.isPinned ? "Unpin" : "Pin", systemImage: chat.isPinned ? "pin.slash.fill" : "pin.fill") { withAnimation(.snappy) { desk.pin(chat.id) } }.tint(Color(hex: 0x6D6144))
        }
        .swipeActions(edge: .trailing) {
            Button(chat.isArchived ? "Unarchive" : "Archive", systemImage: "archivebox.fill") { withAnimation(.snappy) { desk.archive([chat.id], !chat.isArchived) } }.tint(Color(hex: 0x564C34))
            if chat.kind == .group { Button("Leave", systemImage: "trash.fill") { leaving = [chat.id] }.tint(Color(hex: 0xD8404A)) }
            Button(chat.isMuted ? "Unmute" : "Mute", systemImage: chat.isMuted ? "speaker.wave.2.fill" : "speaker.slash.fill") { withAnimation(.snappy) { desk.mute(chat.id) } }.tint(Color(hex: 0x6D6144))
        }
    }

    private var tools: some View {
        let picked = desk.chats.filter { chosen.contains($0.id) }
        return HStack {
            tool(chosen.isEmpty ? "Read All" : "Read") { desk.read(chosen.isEmpty ? Set(desk.chats.map(\.id)) : chosen); stopEditing() }
            Spacer()
            tool(isArchive ? "Unarchive" : "Archive") { withAnimation(.snappy) { desk.archive(chosen, !isArchive) }; stopEditing() }.disabled(chosen.isEmpty)
            Spacer()
            // The team and the clients keep their chats.
            tool("Delete") { leaving = chosen }.disabled(picked.isEmpty || picked.contains { $0.kind != .group })
        }.padding(.horizontal, 18).padding(.bottom, 10)
    }
    private func tool(_ title: String, _ press: @escaping () -> Void) -> some View { ToolCapsule(title: title, press: press) }
}

/// A message that was found: its chat, who wrote it, and the words.
private struct FoundRow: View {
    var one: ChatMessage
    var words: String
    var chat: Chat
    var me: Int

    var body: some View {
        HStack(spacing: 13) {
            ChatFace(chat: chat, size: 44)
            VStack(alignment: .leading, spacing: 3) {
                HStack(spacing: 8) {
                    Text(chat.name.sided).font(.viola(16, .semibold)).foregroundStyle(.white).frame(maxWidth: .infinity, alignment: .leading)
                    Text(ChatWords.listed(one.at)).font(.viola(13)).foregroundStyle(ChatLook.soft).fixedSize()
                }.lineLimit(1)
                Text((one.from == me ? "You" : one.writer(in: chat)).sided).font(.viola(14, .medium)).foregroundStyle(Look.cream).lineLimit(1)
                Text(words.sided).font(.viola(15)).foregroundStyle(.white.opacity(0.85)).lineLimit(2).multilineTextAlignment(.leading)
            }
        }
        .padding(.horizontal, 16).padding(.vertical, 13).background(ChatLook.cards[0], in: .rect(cornerRadius: 22)).contentShape(.rect).accessibilityElement(children: .combine)
    }
}

private struct ToolCapsule: View {
    var title: String
    var press: () -> Void
    @Environment(\.isEnabled) private var isEnabled
    var body: some View { Button(title, action: press).font(.viola(16, .medium)).foregroundStyle(.white.opacity(isEnabled ? 1 : 0.4)).padding(.horizontal, 17).frame(height: 46).contentShape(.capsule).buttonStyle(.plain).glassEffect(.regular.interactive(), in: .capsule) }
}

private struct CardStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View { configuration.label.brightness(configuration.isPressed ? 0.06 : 0).animation(.smooth(duration: 0.15), value: configuration.isPressed) }
}

/// A chat on its card. The card under it looks out behind the round corners of the next one.
private struct ChatCard: View {
    var chat: Chat
    var me: Int
    var doing: ChatDoing.Group?
    var place: Int
    var isLast: Bool
    /// Behind its round corners the page is seen and not the card above.
    var isClear: Bool
    /// Round below too.
    var isWhole: Bool
    /// How far it goes on under the next card while the cards are apart.
    var under: CGFloat
    /// Nothing while no chats are being chosen.
    var isChosen: Bool?
    private static let round: CGFloat = 38

    var body: some View {
        VStack(spacing: 0) {
            HStack(alignment: .top) {
                ChatFace(chat: chat, size: 64)
                Spacer()
                Image(systemName: isChosen == nil ? "chevron.right" : "checkmark").font(.system(size: 14, weight: .bold)).foregroundStyle(isChosen == false ? .clear : Look.onCream).frame(width: 36, height: 36)
                    .background(isChosen == false ? .clear : Look.cream, in: .circle).overlay { if isChosen == false { Circle().strokeBorder(Look.cream.opacity(0.8), lineWidth: 1.5) } }
                    // The clear check mark would be read as "selected".
                    .animation(nil, value: isChosen == nil).accessibilityHidden(true)
            }
            Spacer(minLength: 8)
            HStack(spacing: 14) {
                ChatPreview(chat: chat, me: me, tone: .white.opacity(0.72), doing: doing).frame(maxWidth: .infinity, alignment: .leading)
                if let last = chat.last {
                    HStack(spacing: 4) { if last.from == me { Ticks(message: last) }; Text(ChatWords.listed(last.at)) }.font(.viola(15)).foregroundStyle(.white.opacity(0.72)).fixedSize()
                }
            }.frame(height: 22)
            HStack(spacing: 6) {
                Text(chat.name.sided).font(.viola(22, .semibold)).lineLimit(1)
                if chat.isPinned { Image(systemName: "pin.fill").font(.system(size: 12)).rotationEffect(.degrees(45)).opacity(0.7).accessibilityLabel("Pinned") }
                if chat.isMuted { Image(systemName: "speaker.slash.fill").font(.system(size: 12)).opacity(0.7).accessibilityLabel("Muted") }
                Spacer(minLength: 10)
                let isNew = chat.unread > 0 || chat.isMarkedUnread
                Text(chat.unread > 0 ? "\(chat.unread) new" : isNew ? "New" : "Read").font(.viola(22, .semibold)).foregroundStyle(isNew && !chat.isMuted ? Look.cream : .white.opacity(isNew ? 0.8 : 0.55)).contentTransition(.numericText()).fixedSize()
            }.frame(height: 32)
        }
        .foregroundStyle(.white).padding(.horizontal, 22).padding(.top, 21).padding(.bottom, 16).frame(height: 172)
        .background {
            let end = isLast || isWhole || isChosen != nil ? Self.round : 0, own = ChatLook.card(place)
            UnevenRoundedRectangle(topLeadingRadius: Self.round, bottomLeadingRadius: end, bottomTrailingRadius: end, topTrailingRadius: Self.round, style: .continuous)
                .fill(LinearGradient(colors: [own, own.mix(with: ChatLook.cards[0], by: 0.12)], startPoint: .top, endPoint: .bottom))
                .padding(.bottom, isLast ? 0 : -under)
                .background(alignment: .top) { if place > 0, isChosen == nil { ChatLook.card(place - 1).mix(with: ChatLook.cards[0], by: 0.12).frame(height: Self.round * 1.6).opacity(isClear ? 0 : 1) } }
                .animation(.smooth(duration: 0.18), value: isClear).animation(.smooth(duration: 0.18), value: isWhole)
        }
        .contentShape(.rect).accessibilityElement(children: .combine).accessibilityAddTraits(isChosen == true ? .isSelected : [])
    }
}

private struct RowStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View { configuration.label.background(.white.opacity(configuration.isPressed ? 0.1 : 0)) }
}

/// A chat on one line, where messages are sent on to it.
struct ChatRow: View {
    var chat: Chat
    var me: Int
    /// Nothing while no chats are being chosen.
    var isChosen: Bool?

    var body: some View {
        HStack(spacing: 14) {
            if let isChosen { Image(systemName: isChosen ? "checkmark.circle.fill" : "circle").font(.system(size: 24, weight: .light)).foregroundStyle(isChosen ? Look.cream : ChatLook.faint).transition(.move(edge: .leading).combined(with: .opacity)) }
            ChatFace(chat: chat, size: 58)
            VStack(alignment: .leading, spacing: 4) {
                HStack(spacing: 5) {
                    Text(chat.name.sided).font(.viola(17, .semibold)).foregroundStyle(.white)
                    if chat.isPinned { Image(systemName: "pin.fill").font(.system(size: 11)).rotationEffect(.degrees(45)).foregroundStyle(ChatLook.faint).accessibilityLabel("Pinned") }
                    if chat.isMuted { Image(systemName: "speaker.slash.fill").font(.system(size: 11)).foregroundStyle(ChatLook.faint).accessibilityLabel("Muted") }
                }.lineLimit(1)
                ChatPreview(chat: chat, me: me)
            }.frame(maxWidth: .infinity, alignment: .leading)
            VStack(alignment: .trailing, spacing: 5) {
                if chat.unread > 0 || chat.isMarkedUnread {
                    Text(chat.unread > 0 ? "\(chat.unread)" : " ").font(.viola(12, .semibold)).foregroundStyle(chat.isMuted ? .white : Look.onCream).padding(.horizontal, chat.unread > 9 ? 6 : 0).frame(minWidth: 20, minHeight: 20)
                        .background(chat.isMuted ? .white.opacity(0.25) : Look.cream, in: .capsule).contentTransition(.numericText()).accessibilityLabel("\(max(1, chat.unread)) unread")
                }
                if let last = chat.last {
                    HStack(spacing: 4) {
                        if last.from == me { Ticks(message: last).foregroundStyle(Look.cream) }
                        Text(ChatWords.listed(last.at)).font(.viola(13)).foregroundStyle(ChatLook.soft)
                    }
                }
            }.fixedSize()
        }
        .padding(.horizontal, 16).padding(.vertical, 12).frame(minHeight: 82).contentShape(.rect)
    }
}

/// The last words of a chat, after the small face of who wrote them.
struct ChatPreview: View {
    var chat: Chat
    var me: Int
    var tone = ChatLook.soft
    /// Who is writing there right now.
    var doing: ChatDoing.Group?

    var body: some View {
        if let doing {
            DoingPill(group: doing).offset(y: -5).id(doing.what).transition(.blurReplace)
        } else if !chat.draft.isEmpty {
            Text("\(Text("Draft: ").foregroundStyle(Look.late))\(chat.draft.sided)").font(.viola(15)).foregroundStyle(tone).lineLimit(1)
        } else if let last = chat.last {
            HStack(spacing: 7) {
                if let from = last.from {
                    let one = chat.person(from), name = from == me ? "You" : last.writer(in: chat)
                    Portrait(address: one?.photo, name: one?.name ?? name, size: 20, ring: .clear).accessibilityLabel(name)
                }
                if last.forwardedFrom != nil { Image(systemName: "arrowshape.turn.up.right.fill").font(.system(size: 11)).foregroundStyle(ChatLook.faint) }
                ForEach(last.media.filter(\.isSeen).prefix(3)) { ChatPicture(address: $0.preview ?? $0.address, side: 60).frame(width: 18, height: 18).clipShape(.rect(cornerRadius: 4)) }
                if last.media.first?.kind == .voice { Image(systemName: "mic.fill").font(.system(size: 12)).foregroundStyle(ChatLook.faint) }
                Text(last.summary.sided).foregroundStyle(tone)
            }.font(.viola(15)).lineLimit(1)
        }
    }
}

/// Where messages go to.
struct ChatForwardView: View {
    var count: Int
    var send: ([String]) -> Void
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var words = ""
    @State private var folder = [Chat].Folder.all
    @State private var chosen: [String]?

    var body: some View {
        let chats = person.chats.chats.shown(in: folder, words: words).filter { $0.may(.send, person.chats.me) }
        VStack(spacing: 10) {
            ChatSheetHead(title: "Forward", words: count == 1 ? "1 message" : "\(count) messages") { dismiss() } extra: {
                let isReady = chosen?.isEmpty == false
                Button(chosen == nil ? "Select" : isReady ? "Send" : "Cancel") { if let chosen, isReady { finish(chosen) } else { withAnimation(.snappy) { chosen = chosen == nil ? [] : nil } } }
                    .font(.viola(16, .semibold)).foregroundStyle(isReady ? Look.onCream : .white).padding(.horizontal, 16).frame(height: ChatLook.key).contentShape(.capsule).buttonStyle(.plain)
                    .glassEffect(isReady ? .regular.tint(Look.cream).interactive() : .regular.interactive(), in: .capsule)
            }
            ChatSearchField(words: $words).padding(.horizontal, 16)
            if !person.access.isClient { ChatTitles(all: [Chat].Folder.allCases, chosen: $folder) { $0 == .all ? "All" : $0.rawValue } }
            ScrollView {
                LazyVStack(spacing: 0) {
                    ForEach(chats) { chat in
                        Button {
                            if chosen == nil { finish([chat.id]) } else if let place = chosen?.firstIndex(of: chat.id) { chosen?.remove(at: place) } else { chosen?.append(chat.id) }
                        } label: {
                            ChatRow(chat: chat, me: person.chats.me, isChosen: chosen.map { $0.contains(chat.id) })
                        }.buttonStyle(RowStyle())
                    }
                }.chatCard().clipShape(.rect(cornerRadius: ChatLook.round)).padding(.horizontal, 16).padding(.bottom, 20)
                if chats.isEmpty { Text("Nothing found").font(.text).foregroundStyle(ChatLook.soft).padding(.top, 40) }
            }.scrollIndicators(.never)
        }
        .chatSheet()
    }
    private func finish(_ ids: [String]) { dismiss(); send(ids) }
}

/// First the people, then the name.
struct NewGroupView: View {
    var made: (String) -> Void
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var chosen: Set<Int> = []
    @State private var name = ""
    @State private var isNaming = false
    @FocusState private var isWriting: Bool

    var body: some View {
        VStack(spacing: 12) {
            ChatSheetHead(title: "New Group", words: isNaming ? "Give the group a name" : chosen.isEmpty ? "Choose members for the group" : "\(chosen.count + 1) members", icon: isNaming ? "chevron.left" : "xmark") { if isNaming { withAnimation(.snappy) { isNaming = false } } else { dismiss() } }
            if isNaming {
                VStack(spacing: 18) {
                    Group { if name.allSatisfy(\.isWhitespace) { Image(systemName: "person.2.fill").font(.system(size: 32)) } else { Text(name.initials).font(.viola(34, .semibold)) } }
                        .foregroundStyle(Look.onCream).frame(width: 96, height: 96).background(Look.cream, in: .circle)
                    TextField("Name of the group", text: $name.limited(to: 60), prompt: Text("Name of the group").foregroundStyle(ChatLook.soft)).font(.text).focused($isWriting).sided(like: name).padding(.horizontal, 18).frame(height: 52).background(ChatLook.cards[0], in: .capsule)
                    Spacer()
                }.padding(16).transition(.move(edge: .trailing).combined(with: .opacity))
            } else {
                PeopleList(people: person.chats.people.filter { $0.id != person.chats.me }, chosen: $chosen).transition(.move(edge: .leading).combined(with: .opacity))
            }
            let clean = name.trimmingCharacters(in: .whitespacesAndNewlines)
            MainButton(title: isNaming ? "Make the group" : "Next") {
                if isNaming { let id = person.chats.make(name: clean, with: chosen, account: person.account); dismiss(); made(id) } else { withAnimation(.snappy) { isNaming = true }; isWriting = true }
            }.disabled(isNaming ? clean.isEmpty : chosen.isEmpty).padding(.horizontal, 16).padding(.bottom, 8)
        }.chatSheet()
    }
}

struct PeopleList: View {
    var people: [ChatPerson]
    @Binding var chosen: Set<Int>
    @State private var words = ""
    var body: some View {
        VStack(spacing: 8) {
            ChatSearchField(words: $words).padding(.horizontal, 16)
            ScrollView {
                LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 6), count: 4), spacing: 18) {
                    ForEach(people.filter { words.isEmpty || $0.name.localizedStandardContains(words) }) { one in
                        Button { withAnimation(.snappy(duration: 0.2)) { if chosen.remove(one.id) == nil { chosen.insert(one.id) } } } label: { face(one, isChosen: chosen.contains(one.id)) }
                            .buttonStyle(.press).accessibilityElement(children: .combine).accessibilityAddTraits(chosen.contains(one.id) ? .isSelected : [])
                    }
                }.padding(.horizontal, 14).padding(.vertical, 10)
            }.scrollIndicators(.never)
        }
    }

    private func face(_ one: ChatPerson, isChosen: Bool) -> some View {
        VStack(spacing: 6) {
            Portrait(address: one.photo, name: one.name, size: 64, ring: .clear)
                .overlay { if isChosen { Circle().fill(.black.opacity(0.8)); Circle().strokeBorder(Look.cream, lineWidth: 2); Image(systemName: "checkmark").font(.system(size: 24, weight: .bold)).foregroundStyle(Look.cream) } }
                .overlay(alignment: .bottomTrailing) { if one.isOnline { Circle().fill(Look.cream).frame(width: 13, height: 13).overlay { Circle().stroke(ChatLook.sheet, lineWidth: 2.5) }.offset(x: -2, y: -2).accessibilityLabel("online") } }
            VStack(spacing: 1) {
                Text(one.name.sided).font(.viola(13.5, .medium)).foregroundStyle(.white).lineLimit(1)
                Text(one.tag ?? (one.isClient ? "Client" : ChatWords.presence(one))).font(.viola(11.5)).foregroundStyle(ChatLook.soft).lineLimit(1)
            }
        }.frame(maxWidth: .infinity).contentShape(.rect)
    }
}
