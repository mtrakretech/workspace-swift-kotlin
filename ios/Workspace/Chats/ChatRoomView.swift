import Observation
import SwiftUI
import WorkspaceCore

/// One conversation.
struct ChatRoomView: View {
    var id: String
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    @State private var draft = ChatDraft()
    @State private var firstUnread: String?
    @State private var isReady = false
    @State private var place = ScrollPosition(idType: String.self)
    @State private var isAtEnd = true
    /// Whether the sound bar was there when the page last came to rest. While it comes and goes the messages hold on to their lower edge.
    @State private var hadSound = false
    /// The sound bar lies over the messages: as part of the head it would push them away under the finger.
    private var soundHigh: CGFloat { player.track != nil && search == nil ? SoundBar.high + ChatHead<EmptyView>.gap : 0 }
    /// The upper edge of what can be read, for a line about 30 high.
    private var topAnchor: UnitPoint { UnitPoint(x: 0.5, y: soundHigh / max(300, scroll.room - 30)) }
    /// The messages are shown once they stand where the reading begins.
    @State private var isPlaced = true
    @State private var scroll = TalkScroll()
    @State private var edge = TalkEdge()
    @State private var lines = TalkLines()
    @State private var pressed: PressedMessage?
    @State private var flashed: String?
    @State private var shownPin = 0
    @State private var hiddenPins: [String] = []
    @State private var chosen: Set<String>?
    @State private var isDeleting: Set<String>?
    @State private var forwarded: Forwarded?
    @State private var taps = Taps()
    @State private var opener = ChatOpener()
    @State private var search: String?
    @State private var hit = 0
    /// The small faces glide from message to message in it.
    @Namespace private var glide
    @FocusState private var isSearching: Bool
    @Environment(\.scenePhase) private var phase

    /// A photo waits a moment before it opens: a second tap makes it a heart.
    private final class Taps { var opening: Task<Void, Never>?, pill = ContinuousClock.now - .seconds(9), heart = ContinuousClock.now - .seconds(9) }
    private struct Forwarded: Identifiable { let id = UUID(); var messages: [ChatMessage] }
    private var desk: ChatDesk { person.chats }
    private var player: ChatPlayer { desk.player }
    @State private var isCalendar = false

    var body: some View {
        ZStack {
            ChatPage(isLow: true)
            // The line over the new messages is known before the first drawing, so the page does not move under the eyes.
            if let chat = desk.chat(id) {
                if isReady, desk.isKnown(id) {
                    room(chat)
                } else if isReady {
                    Quiet(icon: "wifi.slash", title: "This chat could not be loaded", words: desk.problem ?? "Check your connection.", retry: { isReady = false; Task { await begin() } })
                    back
                } else {
                    // Mostly it is on the phone already, and this is never seen.
                    ProgressView().controlSize(.large).tint(.white).transition(.opacity.animation(.default.delay(0.4)))
                    back
                }
            } else if !desk.isReady { ProgressView().controlSize(.large).tint(.white); back } else { Quiet(icon: "bubble.left.and.bubble.right", title: "This chat is gone") { navigator.back() } }
        }
        .background { SwipeBack() }.environment(\.portraitGround, ChatLook.face)
        .toolbarVisibility(.hidden, for: .navigationBar)
        .task(id: desk.chat(id) == nil) { await begin() }
        .onChange(of: phase) { if phase == .active { desk.readShown() } }
        .onChange(of: navigator.chatMessage) { goToAlert() }
        .onChange(of: navigator.chatSearch) { startSearch() }
        .onDisappear {
            desk.draft(draft.editing == nil ? draft.text : "", in: id)
            desk.close(id)
        }
    }

    private var back: some View {
        GlassCircle(title: "Back", icon: "chevron.left", isClear: true) { navigator.back() }.padding(.leading, 16).padding(.top, 2).frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
    }

    /// An alert about a message, while this chat is open already.
    private func goToAlert() {
        guard isReady, navigator.stacks[.chats]?.last == .chat(id: id), let wanted = navigator.chatMessage else { return }
        navigator.chatMessage = nil
        Task {
            await desk.reach(wanted, in: id)
            guard desk.messages(id).contains(where: { $0.id == wanted }) else { return person.tell("This message could not be opened.", isProblem: true) }
            go(to: wanted)
        }
    }

    private func begin() async {
        // An alert may open the app with this chat before the list is here.
        guard desk.chat(id) != nil else { return }
        let unread = desk.chat(id)?.unread ?? 0, first = await desk.open(id)
        guard !Task.isCancelled, !isReady else { return }
        // A message that was found by a search is shown in its place.
        if let wanted = navigator.chatMessage {
            navigator.chatMessage = nil
            await desk.reach(wanted, in: id)
            guard !Task.isCancelled else { return }
            (firstUnread, isReady) = (first, true)
            guard desk.messages(id).contains(where: { $0.id == wanted }) else { return person.tell("This message could not be opened.", isProblem: true) }
            try? await Task.sleep(for: .milliseconds(120))
            return go(to: wanted)
        }
        // With many new messages the reading begins at the first of them.
        let startsAtNew = unread > 6 && first != nil
        (firstUnread, isPlaced, isReady) = (first, !startsAtNew, true)
        guard startsAtNew else { return }
        // The page stands at its end first. Only then it can be moved to a message far above.
        for _ in 0 ..< 12 where scroll.isNearEnd {
            try? await Task.sleep(for: .milliseconds(40))
            isAtEnd = false
            place.scrollTo(id: ChatLine.unread.id, anchor: topAnchor)
        }
        withAnimation(.smooth(duration: 0.15)) { isPlaced = true }
    }

    /// The messages before the first one here. What is being read stays where it is.
    private func earlier() {
        guard isPlaced, desk.hasMore(id) else { return }
        Task { if await desk.older(id), let top = scroll.topMessage { place.scrollTo(id: top, anchor: .top) } }
    }

    private func room(_ chat: Chat) -> some View {
        let messages = desk.messages(id)
        return talk(chat, messages)
        .overlay {
            if let pressed {
                ChatPressView(
                    pressed: pressed, chat: chat, desk: desk, quoted: pressed.message.replyTo.flatMap { desk.message($0, in: id) },
                    react: { react($0, pressed.message.id) }, act: { act($0, pressed.message, chat) }, close: { self.pressed = nil }
                ).ignoresSafeArea(.keyboard)
            }
        }
        .appSheet(item: $forwarded) { one in
            ChatForwardView(count: one.messages.count) { chats in forward(one.messages, to: chats, from: chat) }
        }
        .modifier(ChatOpening(opener: opener))
        .appSheet(isPresented: $isCalendar) { ChatCalendar(chat: id, shown: scroll.day) { go(to: $0.message, onDay: $0.day) } }
        .confirmationDialog("Delete \(isDeleting?.count == 1 ? "this message" : "\(isDeleting?.count ?? 0) messages")?", isPresented: Binding { isDeleting != nil } set: { if !$0 { isDeleting = nil } }, titleVisibility: .visible) {
            Button("Delete for everyone", role: .destructive) {
                let gone = isDeleting ?? []
                withAnimation(.snappy) { desk.delete(gone, in: id); chosen = nil }
            }
        }
        .onAppear { if draft.text.isEmpty { draft.text = chat.draft } }
    }

    /// The messages. They pass behind the glass of the head and fade away behind the field.
    private func talk(_ chat: Chat, _ messages: [ChatMessage]) -> some View {
        let faces = desk.faces(id)
        return ScrollView {
            LazyVStack(spacing: 9) {
                if desk.hasMore(id) { ProgressView().tint(ChatLook.soft).frame(maxWidth: .infinity).frame(height: 34) }
                ForEach(lines.of(messages, firstUnread: firstUnread)) { line in row(line, chat, faces).padding(.horizontal, 16).id(line.id) }
                ForEach(desk.doing(in: chat)) { DoingBubble(group: $0).padding(.horizontal, 16).transition(.scale(scale: 0.6, anchor: .bottomLeading).combined(with: .opacity)) }
                Color.clear.frame(height: 0).id(Self.end)
            }
            .scrollTargetLayout().padding(.top, 8 + soundHigh)
        }
        .scrollPosition($place).defaultScrollAnchor(.bottom, for: .initialOffset).defaultScrollAnchor(isAtEnd || hadSound != (soundHigh > 0) ? .bottom : .top, for: .sizeChanges).defaultScrollAnchor(.bottom, for: .alignment)
        .scrollDismissesKeyboard(.interactively).scrollIndicators(.never)
        .tapHidesKeyboard { draft.rest() }
        // Only a finger leaves the end. The keyboard, the emoji or a taller answer change the room, and the last message stays in sight.
        .onScrollGeometryChange(for: Bool.self) { $0.contentSize.height - $0.visibleRect.maxY < 60 } action: { scroll.isNearEnd = $1; if $1 || scroll.isMoving { isAtEnd = $1 } }
        .onScrollGeometryChange(for: CGFloat.self) { max(0, $0.contentSize.height - $0.containerSize.height) } action: { scroll.end = $1 }
        .onScrollGeometryChange(for: CGFloat.self) { $0.visibleRect.height - $0.contentInsets.top - $0.contentInsets.bottom } action: { scroll.room = $1 }
        .onScrollTargetVisibilityChange(idType: String.self, threshold: 0.1) { seen in
            let seen = Set(seen)
            guard let first = messages.first(where: { seen.contains($0.id) }) else { return }
            let at = first.at
            scroll.topMessage = first.id
            let day = ErbilTime.calendar.startOfDay(for: at)
            scroll.day = day
            // The day's own line is enough while it can be seen.
            let top = seen.contains(ChatLine.day(day).id) ? nil : day
            if scroll.topDay != top { scroll.topDay = top }
        }
        .onScrollGeometryChange(for: Bool.self) { $0.visibleRect.minY < 900 } action: { if $1 { earlier() } }
        .onScrollPhaseChange { _, now in
            // A scroll that the app makes itself is not a finger.
            let isFinger = now != .idle && now != .animating
            if scroll.isMoving != isFinger { withAnimation(.smooth(duration: isFinger ? 0.15 : 0.6).delay(isFinger ? 0 : 0.7)) { scroll.isMoving = isFinger } }
        }
        .onChange(of: messages.last?.id) {
            guard messages.last?.from == desk.me || isAtEnd else { return }
            goToEnd()
        }
        .onChange(of: desk.doing(in: chat).count) { if isAtEnd { goToEnd() } }
        .onChange(of: draft.isRecording) { if draft.isRecording { player.stop() } }
        .task(id: soundHigh > 0) {
            try? await Task.sleep(for: .milliseconds(500))
            if !Task.isCancelled { hadSound = soundHigh > 0 }
        }
        // The writing bar comes back after a search or a selection, and would cover the last message.
        .onChange(of: search == nil && chosen == nil) { _, isPlain in
            if isPlain { settle(after: 60) }
        }
        // For an answer the keyboard goes and comes back at once, and the messages would be moved up twice, out of sight.
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardDidShowNotification)) { _ in settle() }
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardDidHideNotification)) { _ in settle() }
        .opacity(isPlaced ? 1 : 0)
        .mask { TalkFade(edge: edge, isOn: search == nil).ignoresSafeArea(.container) }
        .overlay(alignment: .top) { if !isAtEnd { FloatingDay(scroll: scroll) { openCalendar() }.padding(.top, soundHigh) } }
        .overlay(alignment: .bottomTrailing) {
            if !isAtEnd {
                GlassCircle(title: "To the last message", icon: "chevron.down", action: goToEnd)
                    .padding(.trailing, 16).padding(.bottom, 8).transition(.scale(scale: 0.5).combined(with: .opacity))
            }
        }
        .animation(.snappy(duration: 0.25), value: isAtEnd)
        // (A safeAreaBar moves the messages twice when the keyboard comes.)
        .safeAreaInset(edge: .top, spacing: 0) { head(chat, messages).padding(.bottom, -soundHigh) }
        .safeAreaInset(edge: .bottom, spacing: 0) { bottom(chat, messages).onGeometryChange(for: CGFloat.self) { $0.frame(in: .global).minY } action: { edge.barTop = $0 } }
    }

    private static let end = "end"
    /// The system's own "bottom edge" counts the keyboard twice and leaves an empty page, so the end is a line of its own.
    private func toEnd() { place.scrollTo(id: Self.end, anchor: .bottom) }

    /// Asking for the same place twice changes nothing, so every try goes a little further. The page stops at its end by itself.
    private func toMeasuredEnd() {
        scroll.further = scroll.further % 5 + 1
        place.scrollTo(y: scroll.end + CGFloat(scroll.further))
    }

    /// A closing sheet or keyboard still changes the room, and from far above the heights in between are only guessed, so the line of the end is missed by a little. Once the page is there its height is known, and the rest of the way is measured.
    private func goToEnd() {
        isAtEnd = true
        withAnimation(.snappy(duration: 0.3)) { toEnd() }
        Task {
            for _ in 0 ..< 3 {
                try? await Task.sleep(for: .milliseconds(350))
                guard isAtEnd, !scroll.isMoving else { return }
                withAnimation(.snappy(duration: 0.25)) { toMeasuredEnd() }
            }
        }
    }

    /// Whoever reads at the end stays there after the room has changed.
    private func settle(after wait: Int = 0) {
        Task {
            try? await Task.sleep(for: .milliseconds(wait))
            guard isPlaced, isAtEnd, !scroll.isMoving else { return }
            withAnimation(.snappy(duration: 0.3)) { toMeasuredEnd() }
            try? await Task.sleep(for: .milliseconds(350))
            guard isAtEnd, !scroll.isMoving else { return }
            withAnimation(.snappy(duration: 0.25)) { toMeasuredEnd() }
        }
    }

    private func hasPinBar(_ chat: Chat) -> Bool { search == nil && !chat.pinned.isEmpty && hiddenPins != chat.pinned.map(\.id) }

    // MARK: Rows

    @ViewBuilder private func row(_ line: ChatLine, _ chat: Chat, _ faces: [String: [Int]]) -> some View {
        switch line {
        case .day(let date): DayCapsule(text: ChatWords.day(date)) { scroll.day = date; openCalendar() }.padding(.vertical, 6)
        case .unread:
            HStack(spacing: 10) {
                Look.cream.opacity(0.25).frame(height: 1)
                Text("Unread Messages").font(.viola(13, .semibold)).foregroundStyle(Look.cream).fixedSize()
                Look.cream.opacity(0.25).frame(height: 1)
            }.padding(.vertical, 8)
        case .note(let one):
            // An English sentence, also with Kurdish words inside.
            Text("\u{200E}\(one.text)").font(.viola(13, .medium)).multilineTextAlignment(.center).foregroundStyle(.white).padding(.horizontal, 11).padding(.vertical, 4)
                .background(ChatLook.other, in: .rect(cornerRadius: 14)).padding(.horizontal, 40).padding(.vertical, 5)
        case .message(let one, let isFirst, _):
            MessageLine(
                message: one, chat: chat, me: desk.me, isFirst: isFirst, readers: faces[one.id] ?? [], glide: glide, quoted: one.replyTo.flatMap { desk.message($0, in: id) }, player: player, isFlashed: flashed == one.id,
                isChosen: chosen.map { $0.contains(one.id) }, isLifted: pressed?.message.id == one.id,
                actions: BubbleActions(
                    react: { taps.pill = .now; react($0, one.id) }, vote: { option in desk.vote(option, on: one.id, in: id) }, openReply: go, openMedia: { open($0, of: one, chat) },
                    openSpot: { spot in
                        var link = URLComponents(string: "https://maps.apple.com/")!
                        link.queryItems = [URLQueryItem(name: "ll", value: "\(spot.latitude),\(spot.longitude)"), URLQueryItem(name: "q", value: spot.name.ifEmpty("Location"))]
                        if let url = link.url { UIApplication.shared.open(url) }
                    }),
                canReply: chat.may(.send, desk.me) && one.state == .sent, sendAgain: { withAnimation(.snappy) { desk.sendAgain(one.id, in: id) } }, reply: { draft.reply(to: one) },
                second: stay, heart: { heart(one) },
                seen: { frame in
                    UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
                    pressed = PressedMessage(message: one, frame: frame, isFirst: isFirst, isSeenList: true)
                },
                reactions: { frame in
                    UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
                    pressed = PressedMessage(message: one, frame: frame, isFirst: isFirst, isOnlyReactions: true)
                },
                hold: { frame in
                    UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
                    pressed = PressedMessage(message: one, frame: frame, isFirst: isFirst)
                },
                choose: { if chosen?.remove(one.id) == nil { chosen?.insert(one.id) } }
            )
            .equatable()
            .padding(.top, isFirst ? 5 : 0)
            .transition(.asymmetric(insertion: .move(edge: .bottom).combined(with: .opacity), removal: .scale(scale: 0.6).combined(with: .opacity)))
        }
    }

    private func open(_ media: ChatMedia, of one: ChatMessage, _ chat: Chat) {
        // The second tap presses the photo too.
        let isSecond = taps.opening != nil || taps.heart.duration(to: .now) < .milliseconds(350)
        taps.opening?.cancel()
        taps.opening = nil
        guard media.isSeen, one.takesReactions(in: chat) else { return opener.open(media, among: one.media, person: person, player: player) }
        guard !isSecond else { return }
        taps.opening = Task {
            try? await Task.sleep(for: .milliseconds(240))
            guard !Task.isCancelled else { return }
            taps.opening = nil
            opener.open(media, among: one.media, person: person, player: player)
        }
    }
    /// A photo that was about to open stays closed.
    private func stay() {
        taps.opening?.cancel()
        taps.opening = nil
    }
    /// True when it has a heart now that it had not before.
    private func heart(_ one: ChatMessage) -> Bool {
        stay()
        taps.heart = .now
        guard taps.pill.duration(to: .now) > .milliseconds(500) else { return false }
        let had = one.reactions.contains { $0.emoji == "❤️" && $0.people.contains(desk.me) }
        react("❤️", one.id)
        return !had
    }
    private func react(_ emoji: String, _ message: String) {
        guard desk.chat(id)?.rules.reactions != ChatRules.Reactions.none else { return }
        withAnimation(.snappy) { desk.react(emoji, to: message, in: id) }
    }

    private func openCalendar() {
        UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
        ChatTap.play()
        isCalendar = true
    }

    /// With a day, its line stands at the top and its messages under it.
    private func go(to message: String, onDay day: Date) {
        isAtEnd = false
        Task {
            await desk.reach(message, in: id)
            guard desk.messages(id).contains(where: { $0.id == message }) else { return person.tell("This day could not be opened.", isProblem: true) }
            // From far away the heights in between are only guessed. Once the page is there, the second try stands exactly.
            for wait in [60, 320, 320] {
                try? await Task.sleep(for: .milliseconds(wait))
                guard !scroll.isMoving else { return }
                withAnimation(wait == 60 ? .smooth(duration: 0.3) : nil) { place.scrollTo(id: ChatLine.day(day).id, anchor: topAnchor) }
            }
            if scroll.isNearEnd { isAtEnd = true }
        }
    }

    private func go(to message: String) {
        isAtEnd = false
        Task {
            // A pinned message or an answered one may be older than what is here.
            await desk.reach(message, in: id)
            withAnimation(.smooth(duration: 0.4)) { place.scrollTo(id: message, anchor: .center) }
            try? await Task.sleep(for: .milliseconds(350))
            if scroll.isNearEnd { isAtEnd = true }
            withAnimation(.smooth(duration: 0.25)) { flashed = message }
            try? await Task.sleep(for: .seconds(1))
            withAnimation(.smooth(duration: 0.6)) { if flashed == message { flashed = nil } }
        }
    }

    private func act(_ what: ChatPressView.Act, _ one: ChatMessage, _ chat: Chat) {
        switch what {
        case .again: desk.sendAgain(one.id, in: id)
        case .reply: draft.reply(to: one)
        case .copy: UIPasteboard.general.string = one.text
        case .edit: draft.edit(one)
        case .pin: withAnimation(.snappy) { desk.pin(one, in: id) }
        case .forward: forwarded = Forwarded(messages: [one])
        case .delete: isDeleting = [one.id]
        case .select: withAnimation(.snappy) { chosen = [one.id] }
        case .save:
            Task {
                do {
                    for photo in one.media where photo.kind == .photo {
                        if let data = await ChatPicture.load(photo.address, side: 4000)?.jpegData(compressionQuality: 0.95) { try await PhotoAlbum.add(photo: data) }
                    }
                    for film in one.media where film.kind == .video {
                        guard let url = URL(string: film.address, relativeTo: AppModel.site)?.absoluteURL else { continue }
                        if url.isFileURL { try await PhotoAlbum.add(film: url); continue }
                        let file = try await Downloads.file(url, named: (film.name as NSString).pathExtension.isEmpty ? "video.mp4" : film.name)
                        defer { try? FileManager.default.removeItem(at: file.deletingLastPathComponent()) }
                        try await PhotoAlbum.add(film: file)
                    }
                    person.tell("Saved to your photos.")
                } catch { person.tell(one.media.contains { $0.kind == .video } ? "The video could not be saved." : "The picture could not be saved.", isProblem: true) }
            }
        }
    }

    private func forward(_ messages: [ChatMessage], to chats: [String], from chat: Chat) {
        // The names are written down here, as the people of this chat may be unknown in the other one.
        let parcel = ChatDesk.Parcel(
            messages: messages.map { one in
                var one = one
                one.forwardedFrom = one.forwardedFrom ?? one.writer(in: chat)
                return one
            })
        ChatTap.play()
        withAnimation(.snappy) { chosen = nil }
        if chats.count == 1, let only = chats.first {
            desk.parcels[only] = parcel
            if only != id { navigator.stacks[.chats] = [.chat(id: only)] }
        } else {
            for one in chats { desk.send(parcel, from: { $0.forwardedFrom ?? "" }, in: one) }
            person.tell("Forwarded to \(chats.count) chats.")
        }
    }

    // MARK: Bars

    /// Liquid Glass up to the edge of the screen, with the messages passing behind it. What lies on it has no glass of its own.
    private func head(_ chat: Chat, _ messages: [ChatMessage]) -> some View {
        ChatHead {
            if let search { searchBar(search, messages) } else { titleBar(chat) }
            if hasPinBar(chat) { pinBar(chat.pinned) }
            if search == nil { SoundBar(player: player, isOnGlass: true, open: goToSound) }
        }
    }

    private func goToSound(_ track: ChatPlayer.Track) {
        guard let message = track.message, let chat = track.chat else { return }
        if chat == id { return go(to: message) }
        navigator.chatMessage = message
        navigator.stacks[.chats] = [.chat(id: chat)]
    }

    /// The picture and the name with who is here in the middle, the way back on the left, the search on the right.
    private func titleBar(_ chat: Chat) -> some View {
        ZStack {
            Button { navigator.open(.chatInfo(id: id)) } label: {
                HStack(spacing: 11) {
                    ChatFace(chat: chat, size: 48)
                    VStack(alignment: .leading, spacing: 1) {
                        Text(chat.name.sided).font(.viola(22, .semibold)).foregroundStyle(.white)
                        if chosen == nil, let doing = desk.doing(in: chat).first {
                            DoingLine(group: doing, size: 14)
                        } else {
                            Text(chosen.map { "\($0.count) selected" } ?? chat.crowd).font(.viola(14, .regular, .footnote)).foregroundStyle(ChatLook.soft).contentTransition(.numericText()).transition(.opacity)
                        }
                    }.lineLimit(1)
                }.contentShape(.rect)
            }
            .buttonStyle(.plain).padding(.horizontal, chosen == nil ? 56 : 90).accessibilityElement(children: .ignore).accessibilityLabel("\(chat.name), \(chosen.map { "\($0.count) selected" } ?? desk.doing(in: chat).first?.words ?? chat.crowd)").accessibilityAddTraits(.isButton)
            HStack {
                if chosen != nil {
                    Button("Cancel") { withAnimation(.snappy) { chosen = nil } }.font(.viola(16, .semibold)).foregroundStyle(Look.cream).padding(.horizontal, 16).frame(height: ChatLook.key).contentShape(.capsule).background(ChatLook.onGlass, in: .capsule).buttonStyle(.press)
                } else {
                    GlassCircle(title: "Back", icon: "chevron.left", isOnGlass: true) { navigator.back() }
                        .overlay(alignment: .topTrailing) {
                            let unread = desk.chats.unread
                            if unread > 0 { Text("\(unread)").font(.viola(12, .semibold)).foregroundStyle(Look.onCream).padding(.horizontal, 5).frame(minWidth: 20, minHeight: 20).background(Look.cream, in: .capsule).offset(x: 4, y: -3).allowsHitTesting(false).accessibilityHidden(true) }
                        }
                }
                Spacer()
                if chosen == nil { GlassCircle(title: "Search", icon: "magnifyingglass", isOnGlass: true) { navigator.chatSearch = id } }
            }
        }
    }

    private func pinBar(_ pins: [ChatMessage]) -> some View {
        let one = pins[max(0, pins.count - 1 - shownPin % pins.count)]
        return HStack(spacing: 10) {
            Button {
                go(to: one.id)
                if pins.count > 1 { withAnimation(.snappy) { shownPin += 1 } }
            } label: {
                HStack(spacing: 10) {
                    VStack(spacing: 2) { ForEach(pins.suffix(4)) { pin in Capsule().fill(Look.cream.opacity(pin.id == one.id ? 1 : 0.35)) } }.frame(width: 2.5).padding(.vertical, 8)
                    if let picture = one.media.first(where: \.isSeen) { ChatPicture(address: picture.preview ?? picture.address, side: 120).frame(width: 34, height: 34).clipShape(.rect(cornerRadius: 6)) }
                    VStack(alignment: .leading, spacing: 1) {
                        Text("Pinned Message\(pins.count > 1 ? " #\((pins.firstIndex(of: one) ?? 0) + 1)" : "")").font(.viola(14.5, .medium))
                        Text(one.summary.sided).font(.note).foregroundStyle(ChatLook.soft).id(one.id).transition(.push(from: .bottom))
                    }.lineLimit(1)
                    Spacer(minLength: 0)
                }.contentShape(.rect)
            }.buttonStyle(.plain)
            Button("Hide", systemImage: "xmark") { withAnimation(.snappy) { hiddenPins = pins.map(\.id) } }.labelStyle(.iconOnly).font(.system(size: 15)).frame(width: 34, height: 44).contentShape(.rect).buttonStyle(.plain)
        }
        .foregroundStyle(.white).padding(.leading, 16).padding(.trailing, 8).frame(height: 48).background(ChatLook.onGlass, in: .capsule).transition(.opacity)
    }

    @ViewBuilder private func bottom(_ chat: Chat, _ messages: [ChatMessage]) -> some View {
        if let chosen {
            HStack {
                let picked = messages.filter { chosen.contains($0.id) }
                GlassCircle(title: "Delete", icon: "trash", isClear: true) { isDeleting = chosen }
                    .disabled(picked.isEmpty || !(chat.may(.manage, desk.me) || picked.allSatisfy { $0.from == desk.me }))
                Spacer()
                GlassCircle(title: "Forward", icon: "arrowshape.turn.up.right", isClear: true) { forwarded = Forwarded(messages: picked) }.disabled(picked.isEmpty)
            }
            .padding(.horizontal, 20).padding(.bottom, 8).transition(.move(edge: .bottom).combined(with: .opacity))
        } else if search == nil {
            if chat.may(.send, desk.me) {
                ChatComposer(chat: chat, draft: draft)
            } else {
                Text("Only administrators can write here").font(.note).foregroundStyle(ChatLook.soft).frame(maxWidth: .infinity).frame(height: 48).glassEffect(ChatLook.glass, in: .capsule).padding(.horizontal, 14).padding(.bottom, 8)
            }
        }
    }

    // MARK: Search

    private func startSearch() {
        guard navigator.chatSearch == id else { return }
        navigator.chatSearch = nil
        (search, hit) = ("", 0)
        isSearching = true
        // The search looks through the whole conversation.
        Task { await desk.reach(nil, in: id) }
    }

    private func searchBar(_ words: String, _ messages: [ChatMessage]) -> some View {
        let found = words.isEmpty ? [] : messages.filter { !$0.isNote && ($0.text.localizedStandardContains(words) || $0.poll?.question.localizedStandardContains(words) == true) }
        func move(_ by: Int) {
            guard !found.isEmpty else { return }
            hit = (hit + by + found.count) % found.count
            go(to: found[found.count - 1 - hit].id)
        }
        return HStack(spacing: 8) {
            HStack(spacing: 8) {
                Image(systemName: "magnifyingglass").foregroundStyle(ChatLook.soft)
                TextField("Search in this chat", text: Binding { words } set: { if search != nil { search = $0; hit = 0 } }, prompt: Text("Search in this chat").foregroundStyle(ChatLook.soft)).font(.text).focused($isSearching).task { try? await Task.sleep(for: .milliseconds(450)); isSearching = true }.submitLabel(.search).onSubmit { move(0) }.onChange(of: words) { move(0) }.sided(like: words)
                if words.isEmpty { Button("Go to a day", systemImage: "calendar") { openCalendar() }.labelStyle(.iconOnly).font(.system(size: 18)).foregroundStyle(ChatLook.soft).frame(width: 34, height: ChatLook.key).contentShape(.rect).buttonStyle(.plain).padding(.trailing, -8) }
                if !words.isEmpty { Text(found.isEmpty ? "None" : "\(hit + 1) of \(found.count)").font(.note).foregroundStyle(ChatLook.soft).fixedSize() }
            }
            .padding(.horizontal, 15).frame(height: ChatLook.key).background(ChatLook.onGlass, in: .capsule)
            GlassCircle(title: "Earlier one", icon: "chevron.up", isOnGlass: true) { move(1) }.disabled(found.count < 2)
            GlassCircle(title: "Later one", icon: "chevron.down", isOnGlass: true) { move(-1) }.disabled(found.count < 2)
            GlassCircle(title: "Close the search", icon: "xmark", isOnGlass: true) { isSearching = false; withAnimation(.snappy) { search = nil } }
        }
    }
}

/// What changes with every bit of scrolling is kept out of the page, so only the day on top is drawn again and not the messages.
@Observable
final class TalkScroll {
    var topDay: Date?
    /// The day that is being read, for the calendar.
    @ObservationIgnored var day: Date?
    /// A finger moves the messages.
    var isMoving = false
    @ObservationIgnored var isNearEnd = true
    /// How far down the page stands when its end is in sight.
    @ObservationIgnored var end: CGFloat = 0
    @ObservationIgnored var further = 0
    /// How much of the page can be seen at once.
    @ObservationIgnored var room: CGFloat = 0
    /// The first message in sight.
    @ObservationIgnored var topMessage: String?
}

/// The conversation with its days and names, worked out once for every change of it.
final class TalkLines {
    private var messages: [ChatMessage]?, firstUnread: String?, made: [ChatLine] = []
    func of(_ messages: [ChatMessage], firstUnread: String?) -> [ChatLine] {
        if self.messages != messages || self.firstUnread != firstUnread {
            (self.messages, self.firstUnread, made) = (messages, firstUnread, ChatLine.lines(messages, firstUnread: firstUnread))
        }
        return made
    }
}

private struct FloatingDay: View {
    var scroll: TalkScroll
    var press: () -> Void
    var body: some View {
        ZStack { if scroll.isMoving, let day = scroll.topDay { DayCapsule(text: ChatWords.day(day), isFloating: true, press: press).padding(.top, 4).transition(.opacity) } }
    }
}

struct DayCapsule: View {
    var text: String
    /// Over the messages it is glass, so that it never melts into one of them.
    var isFloating = false
    /// Opens the calendar.
    var press: () -> Void
    var body: some View {
        let words = Text(text).font(.viola(13, .semibold)).foregroundStyle(.white).padding(.horizontal, 14).padding(.vertical, 6)
        Button(action: press) { Group { if isFloating { words.glassEffect(ChatLook.glass.interactive(), in: .capsule) } else { words.background(ChatLook.other, in: .capsule) } }.padding(8).contentShape(.rect).padding(-8) }
            .buttonStyle(.press).frame(maxWidth: .infinity).accessibilityHint("Opens the calendar")
    }
}

/// A bubble in its place: the face beside it, pulled to the left for an answer, held for the menu.
private struct MessageLine: View {
    var message: ChatMessage
    var chat: Chat
    var me: Int
    var isFirst: Bool
    /// Those who have read up to here.
    var readers: [Int]
    var glide: Namespace.ID
    var quoted: ChatMessage?
    var player: ChatPlayer
    var isFlashed: Bool
    /// Nothing while no messages are being chosen.
    var isChosen: Bool?
    var isLifted: Bool
    var actions: BubbleActions
    var canReply: Bool
    var sendAgain: () -> Void
    var reply: () -> Void
    var second: () -> Void
    var heart: () -> Bool
    var seen: (CGRect) -> Void
    var reactions: (CGRect) -> Void
    var hold: (CGRect) -> Void
    var choose: () -> Void
    @State private var size = CGSize.zero
    @State private var pull: CGFloat = 0
    @State private var hearts = 0
    @State private var spot = BubbleSpot()
    private static let far: CGFloat = 56

    var body: some View {
        VStack(alignment: .trailing, spacing: 5) {
            line
            if !readers.isEmpty { Button { seen(spot.frame) } label: { SeenFaces(people: readers, chat: chat, glide: glide).padding(9).contentShape(.rect).padding(-9) }.buttonStyle(.plain).disabled(isChosen != nil).accessibilityHint("Shows who has seen it, and when").transition(.opacity.animation(.easeOut(duration: 0.12))) }
        }
        .animation(.smooth(duration: 0.55, extraBounce: 0.12), value: readers)
    }

    @ViewBuilder private var line: some View {
        let isMine = message.from == me, canReact = message.takesReactions(in: chat) && isChosen == nil
        // Once I reacted, my reaction under the picture is enough.
        let hasKey = canReact && message.media.contains(where: \.isSeen) && !message.reactions.contains { $0.people.contains(me) }
        HStack(alignment: .bottom, spacing: 8) {
            if let isChosen {
                Image(systemName: isChosen ? "checkmark.circle.fill" : "circle").font(.system(size: 24, weight: .light)).foregroundStyle(isChosen ? AnyShapeStyle(Look.cream) : AnyShapeStyle(.white.opacity(0.5)))
                    .frame(width: 30).frame(maxHeight: .infinity).transition(.move(edge: .leading).combined(with: .opacity))
            }
            if isMine { Spacer(minLength: 76) }
            VStack(alignment: .trailing, spacing: 4) {
                ChatBubble(message: message, chat: chat, me: me, isFirst: isFirst, quoted: quoted, player: player, actions: actions)
                    .onGeometryChange(for: CGSize.self) { $0.size } action: { size = $0 }
                    .onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: { spot.frame = $0 }
                    .contentShape(.rect)
                    // A picture or file inside is pressed too. It must not open when the finger is lifted.
                    .disabled(isLifted)
                    .gesture(Hold(isOn: isChosen == nil) { origin in hold(CGRect(origin: origin, size: size)) })
                    .gesture(Twice(isOn: canReact, second: second) { if heart() { hearts += 1 } })
                    .opacity(isLifted ? 0 : 1)
                    .accessibilityAction(named: "More") { hold(CGRect(origin: CGPoint(x: 60, y: 300), size: size)) }
                    .accessibilityAction(named: "Heart") { if canReact { _ = heart() } }
                    .overlay { HeartBurst(count: hearts) }
                    // It hangs at the corner, away from the time that stands on the picture.
                    .overlay { if hasKey, !isLifted { GeometryReader { room in ReactKey { reactions(room.frame(in: .global)) }.offset(x: isMine ? 6 : room.size.width - 44, y: room.size.height - 7) } } }
                    .padding(.bottom, hasKey ? 20 : 0)
                if message.state == .failed {
                    Button(action: sendAgain) { Label("Not sent. Send again", systemImage: "arrow.clockwise").font(.viola(13, .medium)).foregroundStyle(Look.late).padding(.horizontal, 6).frame(height: 30).contentShape(.rect) }.buttonStyle(.press)
                }
            }
            if !isMine { Spacer(minLength: 76) }
        }
        .background { if isFlashed { Look.cream.opacity(0.16).padding(.horizontal, -14).padding(.vertical, -2) } }
        .offset(x: pull)
        .overlay(alignment: .trailing) {
            let part = min(1, -pull / Self.far)
            Image(systemName: "arrowshape.turn.up.left.fill").font(.system(size: 14)).foregroundStyle(.white).frame(width: 32, height: 32).background(.white.opacity(0.18), in: .circle)
                .scaleEffect(part).opacity(part).offset(x: -4 + min(0, pull + Self.far) * 0.3)
        }
        .gesture(
            SidePull(isOn: canReply && isChosen == nil, moved: { way in pull = way < -Self.far ? -Self.far + (way + Self.far) * 0.2 : min(0, way) },
                     ended: { way in
                if way < -Self.far { reply() }
                withAnimation(.snappy(duration: 0.3, extraBounce: 0.15)) { pull = 0 }
            })
        )
        .sensoryFeedback(.impact(weight: .medium), trigger: pull < -Self.far) { _, now in now }
        .overlay { if isChosen != nil { Color.clear.contentShape(.rect).onTapGesture { withAnimation(.snappy(duration: 0.2)) { choose() } } } }
    }
}

nonisolated extension ChatMessage {
    fileprivate func takesReactions(in chat: Chat) -> Bool { state == .sent && chat.rules.reactions != .none }
}

/// Where a bubble stands on the screen. It moves with every scroll, so nothing is drawn again for it.
private final class BubbleSpot { var frame = CGRect.zero }

/// A large heart that comes up over the message and goes again.
private struct HeartBurst: View {
    var count: Int
    private struct Look { var size = 0.2, seen = 0.0 }
    var body: some View {
        // It plays each time the number changes, and nothing is seen in between.
        Text("❤️").font(.system(size: 60)).fixedSize().keyframeAnimator(initialValue: Look(), trigger: count) { $0.scaleEffect($1.size).opacity($1.seen) } keyframes: { _ in
            KeyframeTrack(\.size) { SpringKeyframe(1, duration: 0.42, spring: .bouncy(duration: 0.32, extraBounce: 0.2)); CubicKeyframe(1.35, duration: 0.26) }
            KeyframeTrack(\.seen) { LinearKeyframe(1, duration: 0.08); LinearKeyframe(1, duration: 0.36); LinearKeyframe(0, duration: 0.24) }
        }
        .allowsHitTesting(false).accessibilityHidden(true)
    }
}

/// The small key at the lower corner of a photo or video.
private struct ReactKey: View {
    var press: () -> Void
    var body: some View {
        Button(action: press) {
            ZStack {
                Image(systemName: "face.smiling.inverse").font(.system(size: 15, weight: .medium)).offset(x: -2, y: 1)
                Image(systemName: "plus").font(.system(size: 7.5, weight: .heavy)).offset(x: 9.5, y: -5)
            }
            .foregroundStyle(ChatLook.soft).frame(width: 34, height: 24).background(ChatLook.other, in: .capsule).padding(2).background(ChatLook.dusk, in: .capsule).padding(8).contentShape(.rect).padding(-8)
        }
        .buttonStyle(.press).accessibilityLabel("React")
    }
}

/// Small round pictures at the right edge: how far each of the others has read.
private struct SeenFaces: View {
    var people: [Int]
    var chat: Chat
    var glide: Namespace.ID
    @Environment(\.accessibilityReduceMotion) private var isStill
    private static let most = 8

    var body: some View {
        HStack(spacing: 3) {
            if people.count > Self.most { Text("+\(people.count - Self.most)").font(.viola(11, .medium)).foregroundStyle(ChatLook.soft).padding(.trailing, 2) }
            ForEach(people.suffix(Self.most), id: \.self) { id in
                Portrait(address: chat.person(id)?.photo, name: chat.person(id)?.name ?? "", size: 17, ring: .clear).environment(\.portraitGround, ChatLook.name(id).mix(with: .black, by: 0.4))
                    // Who has read further glides from the message above to the next one.
                    .matchedGeometryEffect(id: isStill ? "\(id) \(people)" : "\(id)", in: glide).transition(.opacity.animation(.easeOut(duration: 0.12)))
            }
        }
        .accessibilityElement(children: .ignore).accessibilityLabel("Seen by \(people.compactMap { chat.person($0)?.name }.joined(separator: ", "))")
    }
}

/// A message is drawn again only when something in it changed.
extension MessageLine: Equatable {
    nonisolated static func == (one: MessageLine, next: MessageLine) -> Bool {
        one.message == next.message && one.isFirst == next.isFirst && one.readers == next.readers && one.isFlashed == next.isFlashed && one.isChosen == next.isChosen && one.isLifted == next.isLifted
            && one.canReply == next.canReply && one.me == next.me && one.quoted == next.quoted && one.chat.people == next.chat.people && one.chat.rules == next.chat.rules
    }
}
