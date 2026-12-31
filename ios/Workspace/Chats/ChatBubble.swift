import SwiftUI
import WorkspaceCore

/// What a press inside a bubble does. The lifted copy over the menu has none of it.
struct BubbleActions {
    var react: (String) -> Void = { _ in }
    var vote: (Int) -> Void = { _ in }
    var openReply: (String) -> Void = { _ in }
    var openMedia: (ChatMedia) -> Void = { _ in }
    var openSpot: (ChatSpot) -> Void = { _ in }
}

struct ChatBubble: View {
    var message: ChatMessage
    var chat: Chat
    var me: Int
    var isFirst: Bool
    /// The one that a reply points to.
    var quoted: ChatMessage?
    var player: ChatPlayer
    var actions = BubbleActions()
    private static let wide: CGFloat = 276

    private var isMine: Bool { message.from == me }
    private var seen: [ChatMedia] { message.media.filter(\.isSeen) }
    private var others: [ChatMedia] { message.media.filter { !$0.isSeen } }
    /// Pictures alone fill the whole bubble, and the time stands on them.
    private var isBare: Bool { !seen.isEmpty && others.isEmpty && message.text.isEmpty && message.reactions.isEmpty }
    private var hasTimeInWords: Bool { !message.text.isEmpty && message.reactions.isEmpty }
    private var hasHead: Bool { (isFirst && !isMine) || message.forwardedFrom != nil || quoted != nil }

    var body: some View {
        if message.isLargeEmoji { emoji } else { bubble }
    }

    private var emoji: some View {
        VStack(alignment: isMine ? .trailing : .leading, spacing: 2) {
            Text(message.text).font(.system(size: message.text.count == 1 ? 84 : 58))
            HStack(spacing: 6) {
                if !message.reactions.isEmpty { pills }
                time.foregroundStyle(.white).padding(.horizontal, 8).padding(.vertical, 3).background(.black.opacity(0.45), in: .capsule)
            }
        }
    }

    private var bubble: some View {
        HugStack(spacing: 5) {
            if hasHead {
                HugStack(spacing: 3, isInside: true) {
                    if isFirst, !isMine, let from = message.from { head(from) }
                    if let name = message.forwardedFrom {
                        Text("Forwarded from \(Text(name.sided).font(.viola(14, .semibold)))").font(.note).foregroundStyle(tint)
                    }
                    if let quoted { quote(quoted) }
                }
                .padding(.horizontal, 16).padding(.top, 11)
            }
            if !seen.isEmpty { ChatMosaic(media: seen, wide: Self.wide, open: actions.openMedia) }
            if !others.isEmpty || message.poll != nil || message.spot != nil || message.card != nil { things }
            if !message.text.isEmpty { words }
            if !hasTimeInWords, !isBare { foot }
        }
        .padding(.bottom, isBare ? 0 : message.reactions.isEmpty ? 11 : 8).frame(width: seen.isEmpty ? nil : Self.wide)
        .overlay(alignment: timeIsLeft ? .bottomLeading : .bottomTrailing) {
            if isBare { time.foregroundStyle(.white).padding(.horizontal, 8).padding(.vertical, 3).background(.black.opacity(0.5), in: .capsule).padding(7) }
        }
        .background { ground }.clipShape(BubbleShape())
        .foregroundStyle(.white)
    }

    private var tint: Color { isMine ? Look.cream : message.from.map(ChatLook.name) ?? Look.cream }

    @ViewBuilder private var ground: some View { if isMine { OwnGround() } else { ChatLook.other } }

    private func head(_ from: Int) -> some View {
        let one = chat.person(from)
        return HStack(spacing: 8) {
            Portrait(address: one?.photo, name: message.writer(in: chat), size: 22, ring: .clear).accessibilityHidden(true)
            Text(message.writer(in: chat).sided).font(.viola(14, .semibold)).foregroundStyle(ChatLook.name(from)).lineLimit(1)
            Spacer(minLength: 0)
        }
    }

    private func quote(_ one: ChatMessage) -> some View {
        Button {
            actions.openReply(one.id)
        } label: {
            HStack(spacing: 8) {
                RoundedRectangle(cornerRadius: 1.5).fill(isMine ? Look.cream : one.from.map(ChatLook.name) ?? Look.cream).frame(width: 3)
                if let picture = one.media.first(where: \.isSeen) { ChatPicture(address: picture.preview ?? picture.address, side: 120).frame(width: 34, height: 34).clipShape(.rect(cornerRadius: 5)) }
                VStack(alignment: .leading, spacing: 1) {
                    Text((one.from == me ? "You" : one.writer(in: chat)).sided).font(.viola(13, .semibold)).foregroundStyle(isMine ? Look.cream : one.from.map(ChatLook.name) ?? Look.cream)
                    Text(one.summary.sided).font(.note).foregroundStyle(.white.opacity(0.85))
                }
                .lineLimit(1).padding(.vertical, 4)
                Spacer(minLength: 0)
            }
            .fixedSize(horizontal: false, vertical: true).padding(.trailing, 8).background(.white.opacity(0.09)).clipShape(.rect(cornerRadius: 6))
        }
        .buttonStyle(.plain)
    }

    private var words: some View {
        let isFromRight = message.text.readsFromRight, font = UIFont.viola(17)
        return WordsAndTime(isFromRight: isFromRight, line: font.lineHeight) {
            ChatText.dressed(message.text, names: message.text.contains("@") ? chat.people.map(\.name) : []).font(Font(font)).lineSpacing(4).tint(isMine ? .white : Look.cream).multilineTextAlignment(.leading)
                .environment(\.layoutDirection, isFromRight ? .rightToLeft : .leftToRight).accessibilityLabel(message.text)
            Group { if hasTimeInWords { time.foregroundStyle(ChatLook.soft) } else { Color.clear.frame(width: 0, height: 0) } }
        }
        .padding(.horizontal, 16).padding(.top, hasHead || !message.media.isEmpty ? 0 : 12)
    }

    private var time: some View {
        HStack(spacing: 3) {
            if message.isPinned { Image(systemName: "pin.fill").font(.system(size: 9)).accessibilityLabel("Pinned") }
            Text((message.isEdited ? "edited " : "") + ChatWords.time(message.at)).font(.viola(12, .regular, .caption1)).monospacedDigit()
            if isMine { Ticks(message: message) }
        }
        .fixedSize()
    }

    /// The button for reactions hangs at the right corner of the pictures of others, until I reacted.
    private var timeIsLeft: Bool { !seen.isEmpty && !isMine && !message.reactions.contains { $0.people.contains(me) } }

    /// The same space on every side of the reactions, and the first picture stands under the first letter.
    private var foot: some View {
        let hasPills = !message.reactions.isEmpty
        return HStack(spacing: 10) {
            if !message.reactions.isEmpty { pills }
            if !timeIsLeft { Spacer(minLength: 0) }
            time.foregroundStyle(ChatLook.soft)
            if timeIsLeft { Spacer(minLength: 0) }
        }
        .padding(.leading, hasPills ? 8 : 16).padding(.trailing, 16).padding(.top, hasPills && message.text.isEmpty ? 3 : 0)
    }

    private var pills: some View {
        HStack(spacing: 5) {
            ForEach(message.reactions) { one in
                let isChosen = one.people.contains(me)
                Button {
                    actions.react(one.emoji)
                } label: {
                    HStack(spacing: 5) {
                        Text(one.emoji).font(.system(size: 16))
                        if one.people.count <= 3 {
                            HStack(spacing: -7) { ForEach(one.people, id: \.self) { id in Portrait(address: chat.person(id)?.photo, name: chat.person(id)?.name ?? "", size: 21, ring: .clear) } }
                        } else {
                            Text("\(one.people.count)").font(.viola(13, .semibold)).contentTransition(.numericText())
                        }
                    }
                    .padding(.leading, 8).padding(.trailing, 5).frame(height: 30)
                    .background(isChosen ? AnyShapeStyle(Look.cream.opacity(0.34)) : AnyShapeStyle(.white.opacity(0.12)), in: .capsule)
                }
                .buttonStyle(.press).transition(.scale(scale: 0.3).combined(with: .opacity))
                .accessibilityLabel("\(one.emoji), \(one.people.count)").accessibilityAddTraits(isChosen ? .isSelected : [])
            }
        }
        .animation(.snappy(duration: 0.3, extraBounce: 0.2), value: message.reactions)
    }

    private var things: some View {
        HugStack(spacing: 8) {
            ForEach(others) { one in
                if one.kind == .voice { VoiceRow(media: one, player: player) } else { FileRow(media: one, player: player) { actions.openMedia(one) } }
            }
            if let poll = message.poll { PollView(poll: poll, chat: chat, me: me, vote: actions.vote).frame(width: Self.wide - 32) }
            if let spot = message.spot {
                Button {
                    actions.openSpot(spot)
                } label: {
                    VStack(alignment: .leading, spacing: 6) {
                        SpotPicture(spot: spot).frame(width: Self.wide - 32, height: 140).clipShape(.rect(cornerRadius: 12))
                        if !spot.name.isEmpty { Text(spot.name.sided).font(.strong).lineLimit(1) }
                    }
                }.buttonStyle(.plain)
            }
            if let card = message.card {
                HStack(spacing: 11) {
                    Portrait(address: card.photo, name: card.name, size: 46)
                    VStack(alignment: .leading, spacing: 2) { Text(card.name.sided).font(.strong); if let tag = card.tag { Text(tag).font(.note).foregroundStyle(ChatLook.soft) } }
                }.padding(.trailing, 14)
            }
        }
        .padding(.horizontal, 16).padding(.top, hasHead ? 2 : 14)
    }
}

/// Addresses in a message can be pressed. Each text is looked through once.
enum ChatText {
    private static let known = NSCache<NSString, Box>()
    private final class Box { let text: AttributedString; init(_ text: AttributedString) { self.text = text } }

    /// The names of the people here, so that somebody who is called stands out.
    static func dressed(_ words: String, names: [String] = []) -> Text { Text(attributed(words, names)) }

    private static func attributed(_ words: String, _ names: [String]) -> AttributedString {
        let key = (names.isEmpty ? words : ([words] + names).joined(separator: "\u{0}")) as NSString
        if let known = known.object(forKey: key) { return known.text }
        var text = AttributedString(words.sided)
        if !names.isEmpty {
            let plain = String(text.characters)
            for place in ChatCall.ranges(in: plain, names: names) {
                guard let range = Range(place, in: text) else { continue }
                text[range].foregroundColor = Look.cream
                text[range].font = .viola(17, .semibold)
            }
        }
        if words.contains("."), let finder = try? NSDataDetector(types: NSTextCheckingResult.CheckingType.link.rawValue) {
            let plain = String(text.characters)
            for found in finder.matches(in: plain, range: NSRange(plain.startIndex..., in: plain)) {
                guard let url = found.url, url.scheme == "https" || url.scheme == "http", let place = Range(found.range, in: plain), let range = Range(place, in: text) else { continue }
                text[range].link = url
                text[range].underlineStyle = .single
            }
        }
        known.setObject(Box(text), forKey: key)
        return text
    }
}

/// One to ten pictures as one block, without holes.
private struct ChatMosaic: View {
    var media: [ChatMedia]
    var wide: CGFloat
    var open: (ChatMedia) -> Void

    private var rows: [[ChatMedia]] {
        guard media.count > 2 else { return [media] }
        var rest = media, rows: [[ChatMedia]] = []
        if media.count.isMultiple(of: 2) == false { rows.append([rest.removeFirst()]) }
        while !rest.isEmpty { rows.append(Array(rest.prefix(2))); rest.removeFirst(min(2, rest.count)) }
        return rows
    }

    var body: some View {
        VStack(spacing: 2) {
            ForEach(Array(rows.enumerated()), id: \.offset) { _, row in
                HStack(spacing: 2) { ForEach(row) { one in tile(one, alone: row.count == 1) } }.frame(height: height(row))
            }
        }
        .frame(width: wide)
    }

    private func height(_ row: [ChatMedia]) -> CGFloat {
        if media.count == 1 { return min(350, wide / media[0].shape) }
        return row.count == 1 ? 168 : 130
    }

    private func tile(_ one: ChatMedia, alone: Bool) -> some View {
        Button {
            open(one)
        } label: {
            ChatPicture(address: one.preview ?? one.address)
                .overlay { if one.kind == .video { Image(systemName: "play.fill").font(.system(size: 19)).frame(width: 48, height: 48).background(.black.opacity(0.45), in: .circle) } }
                .overlay(alignment: .topLeading) {
                    if one.kind == .video, let seconds = one.seconds {
                        Text(ChatWords.length(seconds)).font(.viola(12, .medium)).padding(.horizontal, 7).padding(.vertical, 3).background(.black.opacity(0.5), in: .capsule).padding(6)
                    }
                }
                .contentShape(.rect)
        }
        .buttonStyle(.plain).accessibilityLabel(one.kind == .video ? "Video" : "Photo")
    }
}

struct VoiceRow: View {
    var media: ChatMedia
    var player: ChatPlayer

    var body: some View {
        let isOn = player.playing == media.id, part = isOn ? player.part : 0
        HStack(spacing: 11) {
            Button {
                player.press(media)
            } label: {
                Image(systemName: isOn && !player.isPaused ? "pause.fill" : "play.fill").font(.system(size: 18)).foregroundStyle(Look.onCream).contentTransition(.symbolEffect(.replace))
                    .frame(width: 46, height: 46).background(Look.cream, in: .circle)
            }
            .buttonStyle(.press).accessibilityLabel(isOn && !player.isPaused ? "Pause" : "Play the voice message")
            VStack(alignment: .leading, spacing: 4) {
                HStack(alignment: .bottom, spacing: 2) {
                    ForEach(Array(media.wave.enumerated()), id: \.offset) { place, level in
                        Capsule().fill(.white.opacity(Double(place) / Double(max(1, media.wave.count)) < part ? 1 : 0.38)).frame(width: 2.4, height: 3 + CGFloat(level) * 0.19)
                    }
                }
                .frame(height: 23, alignment: .bottom).contentShape(.rect)
                .gesture(SpatialTapGesture().onEnded { tap in if isOn { player.seek(tap.location.x / (CGFloat(media.wave.count) * 4.4)) } })
                HStack(spacing: 8) {
                    Text(ChatWords.length(isOn ? (media.seconds ?? 0) * part : media.seconds ?? 0)).font(.viola(12, .regular, .caption1)).monospacedDigit().foregroundStyle(ChatLook.soft)
                    if isOn {
                        let rate = player.rate.formatted(.number.locale(Locale(identifier: "en")))
                        Button { player.nextRate() } label: {
                            Text(rate + "×").font(.viola(12, .semibold, .caption1)).monospacedDigit().foregroundStyle(Look.cream).padding(.horizontal, 9).frame(height: 20).background(Look.cream.opacity(0.18), in: .capsule)
                                .padding(.vertical, 10).padding(.horizontal, 6).contentShape(.rect)
                        }
                        .buttonStyle(.plain).padding(.vertical, -10).padding(.horizontal, -6).accessibilityLabel("Speed \(rate)").transition(.scale(scale: 0.6).combined(with: .opacity))
                    }
                }
                .animation(.snappy(duration: 0.2), value: isOn)
            }
        }
        .padding(.trailing, 4)
    }
}

struct FileRow: View {
    var media: ChatMedia
    var player: ChatPlayer?
    var open: () -> Void

    var body: some View {
        let isOn = player?.playing == media.id && player?.isPaused == false
        Button {
            if media.kind == .music, let player { player.press(media) } else { open() }
        } label: {
            HStack(spacing: 11) {
                Image(systemName: media.kind == .music ? (isOn ? "pause.fill" : "play.fill") : "arrow.down").font(.system(size: 18, weight: .semibold)).foregroundStyle(Look.onCream)
                    .frame(width: 46, height: 46).background(Look.cream, in: .circle)
                VStack(alignment: .leading, spacing: 2) {
                    Text(media.name.sided).font(.strong).foregroundStyle(Look.cream).lineLimit(1).truncationMode(.middle).frame(maxWidth: 190, alignment: .leading)
                    Text(ChatWords.size(media.bytes)).font(.note).foregroundStyle(ChatLook.soft)
                }
            }
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
    }
}

private struct PollView: View {
    var poll: ChatPoll
    var chat: Chat
    var me: Int
    var vote: (Int) -> Void

    var body: some View {
        let hasVoted = poll.voters.contains(me)
        VStack(alignment: .leading, spacing: 10) {
            VStack(alignment: .leading, spacing: 2) {
                Paragraph(poll.question).font(.title)
                Text(poll.isChecklist ? "Checklist" : poll.showsVoters ? "Poll" : "Anonymous poll").font(.note).foregroundStyle(ChatLook.soft)
            }
            ForEach(poll.options) { one in
                let isMine = one.voters.contains(me), isDone = poll.isChecklist && !one.voters.isEmpty
                Button {
                    vote(one.id)
                } label: {
                    HStack(alignment: .top, spacing: 10) {
                        if hasVoted, !poll.isChecklist {
                            Text("\(Int((poll.share(one) * 100).rounded()))%").font(.viola(13, .semibold)).monospacedDigit().frame(width: 38, alignment: .trailing).contentTransition(.numericText())
                        } else {
                            Image(systemName: isDone ? "checkmark.circle.fill" : "circle").font(.system(size: 21, weight: .light)).foregroundStyle(isDone ? Look.cream : ChatLook.soft).frame(width: 24)
                        }
                        VStack(alignment: .leading, spacing: 5) {
                            HStack(spacing: 6) {
                                Text(one.text.sided).font(.text).strikethrough(isDone)
                                Spacer(minLength: 0)
                                if poll.showsVoters || poll.isChecklist, hasVoted || poll.isChecklist {
                                    HStack(spacing: -6) { ForEach(one.voters.prefix(3), id: \.self) { id in Portrait(address: chat.person(id)?.photo, name: chat.person(id)?.name ?? "", size: 18, ring: .clear) } }
                                }
                            }
                            if !poll.isChecklist {
                                GeometryReader { room in
                                    Capsule().fill(isMine ? Look.cream : .white.opacity(0.45)).frame(width: max(4, room.size.width * (hasVoted ? poll.share(one) : 0)))
                                        .opacity(hasVoted ? 1 : 0)
                                }.frame(height: 4)
                            }
                        }
                    }
                    .contentShape(.rect)
                }
                .buttonStyle(.plain).accessibilityAddTraits(isMine ? .isSelected : [])
            }
            Text(poll.isChecklist ? "\(poll.options.count { !$0.voters.isEmpty }) of \(poll.options.count) done" : poll.voters.isEmpty ? "No votes yet" : "\(poll.voters.count) \(poll.voters.count == 1 ? "vote" : "votes")")
                .font(.note).foregroundStyle(ChatLook.soft).frame(maxWidth: .infinity)
        }
        .animation(.smooth(duration: 0.35), value: poll).sensoryFeedback(.selection, trigger: poll)
    }
}
