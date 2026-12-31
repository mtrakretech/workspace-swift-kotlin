import SwiftUI
import WorkspaceCore

/// A message that is held: where it stood, and how it looked.
struct PressedMessage: Equatable {
    var message: ChatMessage
    var frame: CGRect
    var isFirst: Bool
    /// From the key at a photo: no menu under it.
    var isOnlyReactions = false
    /// From the small faces under it: at once the list of who has seen it.
    var isSeenList = false
}

/// The message lifted off the page, with reactions over it and what can be done under it.
struct ChatPressView: View {
    enum Act { case again, reply, copy, edit, pin, forward, delete, select, save }
    var pressed: PressedMessage
    var chat: Chat
    var me: Int
    var quoted: ChatMessage?
    var player: ChatPlayer
    var react: (String) -> Void
    var act: (Act) -> Void
    var close: () -> Void
    @State private var isOpen = false
    @State private var isBook = false
    @State private var isSeenList: Bool
    @State private var seen: [ChatSeen]
    /// The server has said when each of them saw it.
    @State private var isTold = false
    private var desk: ChatDesk
    @State private var menu = CGSize(width: 250, height: 330)
    private var isMine: Bool { pressed.message.from == me }
    private static let bar: CGFloat = 50
    /// So many stand in the menu itself, the others in a list of their own.
    private static let few = 3

    init(pressed: PressedMessage, chat: Chat, desk: ChatDesk, quoted: ChatMessage?, react: @escaping (String) -> Void, act: @escaping (Act) -> Void, close: @escaping () -> Void) {
        (self.pressed, self.chat, self.desk, me, self.quoted, player, self.react, self.act, self.close) = (pressed, chat, desk, desk.me, quoted, desk.player, react, act, close)
        _isSeenList = State(initialValue: pressed.isSeenList)
        _seen = State(initialValue: desk.seenHere(pressed.message.id, in: chat.id).filter { chat.person($0.person) != nil })
    }

    var body: some View {
        GeometryReader { room in
            let all = room.frame(in: .global)
            let over = isBook ? 310 : Self.bar, most = room.size.height - over - 24
            // The whole of it fits between the edges; a very tall message goes under its menu.
            let hasMenu = !isBook && !pressed.isOnlyReactions
            let high = pressed.frame.height, stack = over + 10 + high + 10 + (hasMenu ? menu.height : 0)
            let start = pressed.frame.minY - all.minY
            let lowest = room.size.height - (stack - over - 10) - 8
            let top = min(max(start, over + 10), max(over + 10, lowest))
            let y = isOpen ? top : start
            let menuTop = min(y + high + 10, room.size.height - menu.height - 8)
            ZStack(alignment: .topLeading) {
                Rectangle().fill(.ultraThinMaterial).overlay(Color.black.opacity(0.45)).ignoresSafeArea().opacity(isOpen ? 1 : 0).onTapGesture(perform: shut)
                    .accessibilityLabel("Close").accessibilityAddTraits(.isButton)
                ChatBubble(message: pressed.message, chat: chat, me: me, isFirst: pressed.isFirst, quoted: quoted, player: player)
                    .frame(width: pressed.frame.width, height: high, alignment: .topLeading).allowsHitTesting(false)
                    .scaleEffect(isOpen ? 1 : 0.97).offset(x: pressed.frame.minX - all.minX, y: y)
                if !isSeenList {
                    reactions(height: over).frame(maxWidth: .infinity, alignment: isMine ? .trailing : .leading).padding(.horizontal, 12)
                        .scaleEffect(isOpen ? 1 : 0.4, anchor: isMine ? .bottomTrailing : .bottomLeading).opacity(isOpen ? 1 : 0).offset(y: y - over - 10)
                }
                if hasMenu {
                    actions(most: most).onGeometryChange(for: CGSize.self) { $0.size } action: { menu = $0 }
                        .frame(maxWidth: .infinity, alignment: isMine ? .trailing : .leading).padding(.horizontal, 12)
                        .scaleEffect(isOpen ? 1 : 0.3, anchor: isMine ? .topTrailing : .topLeading).opacity(isOpen ? 1 : 0).offset(y: menuTop)
                }
            }
            .animation(.snappy(duration: 0.32, extraBounce: 0.06), value: isBook).animation(.snappy(duration: 0.28), value: isSeenList)
        }
        .task {
            guard pressed.message.state == .sent, !pressed.isOnlyReactions, let all = await desk.seen(pressed.message.id, in: chat.id) else { return isTold = true }
            withAnimation(.snappy(duration: 0.25)) { (seen, isTold) = (all.filter { chat.person($0.person) != nil }, true) }
        }
        .onAppear { withAnimation(.snappy(duration: 0.34, extraBounce: 0.12)) { isOpen = true } }
        .sensoryFeedback(.impact(weight: .medium), trigger: isOpen) { _, now in now }
        .accessibilityAddTraits(.isModal)
    }

    private func shut() {
        withAnimation(.smooth(duration: 0.22)) { isOpen = false } completion: { close() }
    }
    private func finish(_ what: @escaping () -> Void) {
        withAnimation(.smooth(duration: 0.2)) { isOpen = false } completion: { close(); what() }
    }

    @ViewBuilder private func reactions(height: CGFloat) -> some View {
        if chat.rules.reactions != .none, pressed.message.state == .sent {
            Group {
                if isBook {
                    EmojiPanel { one in finish { react(one) } }.frame(width: 330, height: height)
                } else {
                    HStack(spacing: 0) {
                        ForEach(Array(EmojiBook.quick.enumerated()), id: \.element) { place, one in
                            let isChosen = pressed.message.reactions.contains { $0.emoji == one && $0.people.contains(me) }
                            Button {
                                finish { react(one) }
                            } label: {
                                Text(one).font(.system(size: 29)).frame(width: 40, height: 42).background { if isChosen { Circle().fill(.white.opacity(0.2)) } }
                            }
                            .buttonStyle(.press).scaleEffect(isOpen ? 1 : 0.2).animation(.snappy(duration: 0.35, extraBounce: 0.3).delay(Double(place) * 0.025), value: isOpen)
                        }
                        if chat.rules.reactions == .all {
                            Button("More", systemImage: "chevron.down") { isBook = true }.labelStyle(.iconOnly).font(.system(size: 13, weight: .bold)).foregroundStyle(.white)
                                .frame(width: 30, height: 30).background(.white.opacity(0.16), in: .circle).padding(.leading, 5)
                        }
                    }
                    .padding(.leading, 7).padding(.trailing, 9).frame(height: height)
                }
            }
            .glassEffect(.regular, in: .rect(cornerRadius: 25))
        }
    }

    private func actions(most: CGFloat) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            if isSeenList { seenList } else { list }
        }
        .padding(.vertical, 8).frame(width: 250).glassEffect(.regular, in: .rect(cornerRadius: 26)).foregroundStyle(.white)
    }

    @ViewBuilder private var list: some View {
        let one = pressed.message
        if !seen.isEmpty {
            // Like the rest of the menu it is there at once: who has seen it, and when.
            ForEach(seen.prefix(Self.few)) { person($0, isSmall: true) }
            if seen.count > Self.few {
                Button { isSeenList = true } label: {
                    HStack(spacing: 11) {
                        TwoTicks().frame(width: 26)
                        Text("All \(seen.count) who have seen it").font(.viola(15, .medium)).foregroundStyle(Look.cream)
                        Spacer(minLength: 0)
                        Image(systemName: "chevron.right").font(.system(size: 12, weight: .semibold)).foregroundStyle(ChatLook.soft)
                    }
                    .padding(.horizontal, 16).frame(height: 38).contentShape(.rect)
                }.buttonStyle(MenuRowStyle())
            }
            Divider().padding(.horizontal, 18).padding(.vertical, 5)
        } else if isMine, one.state == .sent {
            HStack(spacing: 11) {
                Ticks(message: one).frame(width: 26)
                Text("Not seen yet").font(.viola(15))
                Spacer(minLength: 0)
            }
            .foregroundStyle(ChatLook.soft).padding(.horizontal, 16).frame(height: 38)
            Divider().padding(.horizontal, 18).padding(.vertical, 5)
        }
        let isSent = one.state == .sent
        if one.state == .failed { row("Send again", "arrow.clockwise", .again) }
        if isSent, chat.may(.send, me) { row("Reply", "arrowshape.turn.up.left", .reply) }
        if !one.text.isEmpty { row("Copy", "doc.on.doc", .copy) }
        if isSent, isMine, !one.text.isEmpty, one.forwardedFrom == nil { row("Edit", "square.and.pencil", .edit) }
        if isSent, chat.may(.pin, me) { row(one.isPinned ? "Unpin" : "Pin", one.isPinned ? "pin.slash" : "pin", .pin) }
        if one.media.contains(where: \.isSeen) { row(one.media.contains { $0.kind == .video } ? (one.media.contains { $0.kind == .photo } ? "Save All" : "Save Video") : "Save Image", "square.and.arrow.down", .save) }
        if isSent { row("Forward", "arrowshape.turn.up.right", .forward) }
        if isMine || chat.may(.manage, me) { row("Delete", "trash", .delete, color: Look.late) }
        Divider().padding(.horizontal, 18).padding(.vertical, 5)
        row("Select", "checkmark.circle", .select)
    }

    private func row(_ title: String, _ icon: String, _ what: Act, color: Color = .white) -> some View {
        Button {
            finish { act(what) }
        } label: {
            HStack(spacing: 16) {
                Image(systemName: icon).font(.system(size: 17)).frame(width: 24)
                Text(title).font(.text)
                Spacer(minLength: 0)
            }
            .foregroundStyle(color).padding(.horizontal, 18).frame(height: 40).contentShape(.rect)
        }
        .buttonStyle(MenuRowStyle())
    }

    private var seenList: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 11) {
                if pressed.isSeenList { TwoTicks().frame(width: 26) } else { Image(systemName: "arrow.left").font(.system(size: 15, weight: .medium)).frame(width: 26) }
                Text("\(seen.count) Seen").font(.viola(16, .semibold)).contentTransition(.numericText())
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 16).frame(height: 40).contentShape(.rect).onTapGesture { if !pressed.isSeenList { isSeenList = false } }.accessibilityAddTraits(pressed.isSeenList ? .isHeader : .isButton)
            Divider().padding(.horizontal, 18).padding(.bottom, 4)
            ScrollView { VStack(alignment: .leading, spacing: 0) { ForEach(seen) { person($0, isSmall: false) } } }
                .scrollIndicators(.never).frame(height: min(312, CGFloat(max(1, seen.count)) * 52))
        }
    }

    /// The face, the name, the time, and what this person answered with.
    private func person(_ one: ChatSeen, isSmall: Bool) -> some View {
        let who = chat.person(one.person)
        return HStack(spacing: 11) {
            Portrait(address: who?.photo, name: who?.name ?? "", size: isSmall ? 26 : 34, ring: .clear)
            VStack(alignment: .leading, spacing: isSmall ? 0 : 1) {
                Text((who?.name ?? "Somebody").sided).font(.viola(isSmall ? 15 : 17)).foregroundStyle(.white)
                Text(one.at.map { ChatWords.moment($0) } ?? (isTold ? "Seen" : " ")).font(.viola(isSmall ? 12 : 13)).foregroundStyle(ChatLook.soft).contentTransition(.opacity)
            }.lineLimit(1)
            Spacer(minLength: 0)
            ForEach(pressed.message.reactions(of: one.person), id: \.self) { Text($0).font(.system(size: isSmall ? 17 : 22)).fixedSize() }
        }
        .padding(.horizontal, 16).frame(height: isSmall ? 42 : 52).accessibilityElement(children: .combine)
    }
}

/// The two ticks of a message that was seen.
private struct TwoTicks: View {
    private static let seen = { var one = ChatMessage(from: 0, text: ""); one.seen = [0: .distantPast]; return one }()
    var body: some View { Ticks(message: Self.seen).foregroundStyle(Look.cream).accessibilityHidden(true) }
}

private struct MenuRowStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.background { if configuration.isPressed { Capsule().fill(.white.opacity(0.12)).padding(.horizontal, 7) } }
    }
}
