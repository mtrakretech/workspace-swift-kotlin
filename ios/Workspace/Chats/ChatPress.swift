import SwiftUI
import WorkspaceCore

/// A message that is held: where it stood, and how it looked.
struct PressedMessage: Equatable {
    var message: ChatMessage
    var frame: CGRect
    var isFirst: Bool
    /// From the key at a photo: no menu under it.
    var isOnlyReactions = false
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
    @State private var isSeenList = false
    @State private var menu = CGSize(width: 250, height: 330)
    private var isMine: Bool { pressed.message.from == me }
    private static let bar: CGFloat = 50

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
        if isMine, !one.seen.isEmpty {
            Button {
                isSeenList = true
            } label: {
                HStack(spacing: 16) {
                    Ticks(message: one).frame(width: 24)
                    Text("\(one.seen.count) Seen").font(.text)
                    Spacer(minLength: 0)
                    HStack(spacing: -8) { ForEach(one.seen.keys.sorted().prefix(3), id: \.self) { id in Portrait(address: chat.person(id)?.photo, name: chat.person(id)?.name ?? "", size: 24, ring: .clear) } }
                }
                .padding(.horizontal, 18).frame(height: 44).contentShape(.rect)
            }.buttonStyle(.plain)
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
            Button {
                isSeenList = false
            } label: {
                Label("Back", systemImage: "arrow.left").labelStyle(TightLabel()).font(.text).frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 18).frame(height: 40).contentShape(.rect)
            }.buttonStyle(.plain)
            Divider().padding(.horizontal, 18)
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    ForEach(pressed.message.seen.sorted { $0.value > $1.value }, id: \.key) { id, at in
                        HStack(spacing: 11) {
                            Portrait(address: chat.person(id)?.photo, name: chat.person(id)?.name ?? "", size: 32, ring: .clear)
                            VStack(alignment: .leading, spacing: 1) {
                                Text((chat.person(id)?.name ?? "Somebody").sided).font(.text).lineLimit(1)
                                Text("\(ChatWords.day(at).lowercased()) at \(ChatWords.time(at))").font(.viola(13)).foregroundStyle(ChatLook.soft)
                            }
                            Spacer(minLength: 0)
                            ForEach(pressed.message.reactions(of: id), id: \.self) { Text($0).font(.system(size: 22)).fixedSize() }
                        }.padding(.horizontal, 18).frame(height: 50).accessibilityElement(children: .combine)
                    }
                }
            }
            .scrollIndicators(.never).frame(height: min(300, CGFloat(pressed.message.seen.count) * 50))
        }
    }
}

private struct MenuRowStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.background { if configuration.isPressed { Capsule().fill(.white.opacity(0.12)).padding(.horizontal, 7) } }
    }
}
