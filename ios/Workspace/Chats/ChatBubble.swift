import SwiftUI
import WorkspaceCore

/// What a press inside a bubble does. The lifted copy over the menu has none of it.
struct BubbleActions {
    var react: (String) -> Void = { _ in }
    var vote: (Int) -> Void = { _ in }
    var openReply: (String) -> Void = { _ in }
    var openMedia: (ChatMedia) -> Void = { _ in }
    var openSpot: (ChatSpot) -> Void = { _ in }
    /// Takes back a message whose file is still on its way.
    var cancel: () -> Void = {}
}

/// A file that others see before it is on the server.
struct ChatWay {
    var percent: Int
    var isBroken = false
    /// Only the sender can stop it.
    var cancel: (() -> Void)?
    /// All of it is there, and the server prepares it.
    var isDone: Bool { percent >= 100 }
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
    private var way: ChatWay? {
        let mine = isMine ? ChatSender.shared.percents[message.id] : nil, there = message.media.first { $0.waiting != nil }?.waiting
        guard let percent = mine ?? there else { return nil }
        return ChatWay(percent: percent, isBroken: percent < 0, cancel: isMine ? actions.cancel : nil)
    }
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
            if !seen.isEmpty { ChatMosaic(media: seen, wide: Self.wide, way: way, open: actions.openMedia) }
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
                if one.kind == .voice { VoiceRow(media: one, player: player) } else { FileRow(media: one, player: player, way: way) { actions.openMedia(one) } }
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
    var way: ChatWay?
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
                .overlay { if way != nil { Color.black.opacity(0.35) } else if one.kind == .video { Image(systemName: "play.fill").font(.system(size: 19)).frame(width: 48, height: 48).background(.black.opacity(0.45), in: .circle) } }
                .contentShape(.rect)
        }
        .buttonStyle(.plain).accessibilityLabel(one.kind == .video ? "Video" : "Photo")
        .overlay(alignment: .topLeading) {
            if one.kind == .video {
                VStack(alignment: .leading, spacing: 4) {
                    if let seconds = one.seconds { Text(ChatWords.length(seconds)).font(.viola(12, .medium)).padding(.horizontal, 7).padding(.vertical, 3).background(.black.opacity(0.5), in: .capsule).allowsHitTesting(false) }
                    if way == nil { BringKey(media: one) }
                }.padding(6)
            }
        }
        .overlay { if let way { WaySign(way: way) } }
    }
}

/// How far a photo or video is on its way to the server, over its preview.
private struct WaySign: View {
    var way: ChatWay
    var body: some View {
        VStack(spacing: 10) {
            ZStack {
                Circle().fill(.black.opacity(0.45))
                if way.isBroken { Image(systemName: "exclamationmark.triangle.fill").font(.system(size: 24)) } else {
                    ChatRing(percent: way.percent, size: 64, line: 4)
                    Text("\(way.percent)%").font(.viola(15, .semibold)).monospacedDigit().contentTransition(.numericText())
                }
            }.frame(width: 64, height: 64).allowsHitTesting(false).accessibilityElement(children: .ignore).accessibilityLabel(way.isBroken ? "Could not be prepared" : "On its way, \(way.percent) percent")
            if way.isBroken { label("Could not be prepared") } else if way.isDone { label("Getting ready") } else if let cancel = way.cancel { Button { cancel() } label: { label("Cancel") }.buttonStyle(.press) }
        }.foregroundStyle(.white)
    }
    private func label(_ words: String) -> some View { Text(words).font(.viola(13, .semibold)).padding(.horizontal, 14).frame(height: 30).background(.black.opacity(0.5), in: .capsule).contentShape(.capsule) }
}

/// A video that is not on this phone: how large it is, and while it comes how far it is. It plays without this too.
private struct BringKey: View {
    var media: ChatMedia
    @Environment(SignedIn.self) private var person: SignedIn?
    var body: some View {
        let keeper = ChatKeeper.shared, coming = keeper.coming[media.key]
        if !keeper.isHere(media), media.bytes > 0 {
            Button {
                do { try keeper.press(media) } catch { person?.tell(error.localizedDescription, isProblem: true) }
            } label: {
                HStack(spacing: 4) {
                    if coming == nil { Image(systemName: "arrow.down").font(.system(size: 10, weight: .bold)) }
                    Text(coming.map { "\($0.percent)%" } ?? ChatWords.size(media.bytes)).font(.viola(12, .medium)).monospacedDigit().contentTransition(.numericText())
                    if coming != nil { Image(systemName: "xmark").font(.system(size: 9, weight: .bold)) }
                }
                // The finger has more room than the eye sees.
                .foregroundStyle(.white).padding(.horizontal, 7).padding(.vertical, 3).background(.black.opacity(0.5), in: .capsule).padding(.trailing, 12).padding(.bottom, 12).contentShape(.rect)
            }.buttonStyle(.plain).accessibilityLabel(coming.map { "Stop the download, \($0.percent) percent" } ?? "Download, \(ChatWords.size(media.bytes))")
        }
    }
}

struct VoiceRow: View {
    var media: ChatMedia
    var player: ChatPlayer

    var body: some View {
        let isOn = player.playing == media.id
        HStack(spacing: 11) {
            Button { player.press(media) } label: { SoundKey(player: player, isOn: isOn) }.buttonStyle(.press).accessibilityLabel(isOn && !player.isPaused ? "Pause" : "Play the voice message")
            VStack(alignment: .leading, spacing: 4) {
                SoundWave(media: media, player: player)
                HStack(spacing: 8) {
                    Text(ChatWords.length(isOn ? (media.seconds ?? player.length) * player.part : media.seconds ?? 0)).font(.viola(12, .regular, .caption1)).monospacedDigit().foregroundStyle(ChatLook.soft)
                    if isOn { SpeedKey(player: player).transition(.scale(scale: 0.6).combined(with: .opacity)) }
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
    var way: ChatWay?
    var open: () -> Void

    var body: some View {
        let song = media.kind == .music && way == nil ? player : nil, isOn = song?.playing == media.id
        // A song comes only for whoever pressed it. Its key plays, also while the phone brings it by itself.
        let keeper = ChatKeeper.shared, coming = song == nil || isOn && song?.isLoading == true ? keeper.coming[media.key] : nil
        HStack(spacing: 11) {
            Button {
                if coming != nil { keeper.cancel(media) } else if let song { song.press(media) } else { open() }
            } label: {
                if let way {
                    ZStack {
                        if way.isBroken { Image(systemName: "exclamationmark.triangle.fill").font(.system(size: 20)) } else {
                            ChatRing(percent: way.percent, size: 46, line: 3.5, track: 0.22)
                            Text("\(way.percent)").font(.viola(12, .semibold)).monospacedDigit().contentTransition(.numericText())
                        }
                    }.foregroundStyle(.white).frame(width: 46, height: 46)
                } else if let coming {
                    ZStack { ChatRing(percent: coming.percent, size: 46, line: 3.5, track: 0.22); Image(systemName: "xmark").font(.system(size: 15, weight: .bold)).foregroundStyle(.white) }.contentShape(.circle)
                } else if let song { SoundKey(player: song, isOn: isOn) } else {
                    Image(systemName: keeper.isHere(media) ? "doc.fill" : "arrow.down").font(.system(size: 18, weight: .semibold)).foregroundStyle(Look.onCream).frame(width: 46, height: 46).background(Look.cream, in: .circle)
                }
            }
            .buttonStyle(.press).accessibilityHidden(song == nil && coming == nil).accessibilityLabel(coming != nil ? "Stop the download" : isOn && song?.isPaused == false ? "Pause" : "Play")
            VStack(alignment: .leading, spacing: isOn ? 0 : 2) {
                Text(media.name.sided).font(.strong).foregroundStyle(Look.cream).lineLimit(1).truncationMode(.middle).frame(maxWidth: 190, alignment: .leading)
                if let way {
                    HStack(spacing: 10) {
                        Text(way.isBroken ? "Could not be prepared" : way.isDone ? "Getting ready" : "On its way • \(ChatWords.size(media.bytes))").font(.note).foregroundStyle(ChatLook.soft)
                        if !way.isBroken, !way.isDone, let cancel = way.cancel { Button { cancel() } label: { Text("Cancel").font(.viola(13, .semibold)).foregroundStyle(Look.cream).padding(.vertical, 6).contentShape(.rect) }.buttonStyle(.press) }
                    }
                } else if let coming {
                    Text("\(coming.percent)% of \(ChatWords.size(media.bytes))").font(.note).monospacedDigit().foregroundStyle(ChatLook.soft)
                } else if let song, isOn {
                    SoundTrack(media: media, player: song)
                    Text("\(ChatWords.length(song.length * song.part)) of \(ChatWords.length(song.length))").font(.viola(12, .regular, .caption1)).monospacedDigit().foregroundStyle(ChatLook.soft)
                } else {
                    Text(ChatWords.size(media.bytes)).font(.note).foregroundStyle(ChatLook.soft)
                }
            }
            .contentShape(.rect).onTapGesture { if isOn { return }; if coming != nil { keeper.cancel(media) } else if let song { song.press(media) } else { open() } }.accessibilityAddTraits(song == nil ? .isButton : [])
        }
        .animation(.snappy(duration: 0.25), value: isOn)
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
