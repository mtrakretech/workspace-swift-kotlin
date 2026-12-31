import AVFoundation
import SwiftUI
import WorkspaceCore

/// Stories over the whole screen. The people stand on the sides of a cube; a swipe turns it.
struct StoryViewer: View {
    var start: StoryStart
    @Environment(SignedIn.self) private var person
    @State private var player: StoryPlayer?

    var body: some View {
        ZStack {
            Color(hex: 0x0B0F12).ignoresSafeArea()
            // Measured here, outside of what moves with the finger. At the bottom this is also the keyboard.
            if let player { GeometryReader { room in StoryStage(player: player, edge: room.safeAreaInsets).ignoresSafeArea() } }
        }
        .task {
            guard player == nil else { return }
            ChatPlayer.rest()
            let made = StoryPlayer(start, owner: person)
            player = made
            made.start()
        }
        .onDisappear {
            player?.close()
            if !start.isArchive { person.home.refreshSoon() }
        }
        .statusBarHidden()
    }
}

private enum StorySheet: Identifiable {
    case activity, song(StoryExtras.Song), question(StoryExtras.Sticker)
    var id: String {
        switch self {
        case .activity: "activity"
        case .song(let song): "song\(song.id)"
        case .question(let sticker): "question\(sticker.id ?? "")"
        }
    }
}

private struct StoryStage: View {
    var player: StoryPlayer
    /// What the clock, the camera of the phone and the keyboard take. The story lies under them, the buttons keep clear.
    var edge: EdgeInsets
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    @Environment(\.scenePhase) private var phase
    @Environment(\.accessibilityReduceMotion) private var isCalm
    @State private var side: Int?
    @State private var isPulled = false
    /// The cube is between two people, below a finger or on its way.
    @State private var isTurning = false
    @State private var isSending = false
    @State private var sheet: StorySheet?
    @State private var isPicking = false
    @State private var text = ""
    @State private var cheer: Cheer?
    @FocusState private var isWriting: Bool

    var body: some View {
        ZStack(alignment: .bottom) {
            // The keyboard moves only the bar. The story behind it keeps its size: the whole screen.
            sides
            bar.frame(minHeight: 68).padding(.bottom, isWriting ? edge.bottom : foot)
                .opacity(isTurning ? 0 : 1).allowsHitTesting(!isTurning).animation(.smooth(duration: 0.18), value: isTurning)
        }
        .modifier(
            PullAway(
                isAllowed: !isWriting && !isPicking, isPulled: $isPulled,
                hold: { player.hold(.dragging, $0) }, up: openUp, away: { dismiss() }))
        .swipesBack(isOn: !isWriting && !isPicking, follows: false) { dismiss() }
        .onChange(of: player.who?.id, initial: true) { _, id in
            guard id != side else { return }
            if side == nil || isCalm { side = id } else { withAnimation(.snappy(duration: 0.45)) { side = id } }
        }
        .onChange(of: player.isFinished) { if player.isFinished { dismiss() } }
        // Unsent words hold the story too. Otherwise it runs on, and they stand below the story of somebody else.
        .onChange(of: isWriting || !text.isEmpty) { _, isOpen in player.hold(.typing, isOpen) }
        // The hearts of one story would rise once more over the next person's.
        .onChange(of: player.now?.id) { (text, cheer) = ("", nil) }
        .onChange(of: isPicking) { player.hold(.picking, isPicking) }
        .onChange(of: sheet?.id) { player.hold(.sheet, sheet != nil) }
        .onChange(of: phase) { player.hold(.away, phase != .active) }
        .appSheet(item: $sheet) { sheet in
            switch sheet {
            case .activity: StoryActivityView(player: player)
            case .song(let song): SongCard(song: song)
            case .question(let sticker): AnswerSheet(sticker: sticker) { words in Task { await player.answer(sticker.id ?? "", words) } }
            }
        }
        .sensoryFeedback(.impact(weight: .light), trigger: player.now?.id)
        .foregroundStyle(.white)
    }

    private var foot: CGFloat { min(edge.bottom, 40) }

    private var sides: some View {
        ScrollView(.horizontal) {
            LazyHStack(spacing: 0) {
                ForEach(player.people) { one in
                    page(one).containerRelativeFrame(.horizontal)
                        .scrollTransition(.interactive, axis: .horizontal) { [isCalm] view, phase in
                            view.rotation3DEffect(.degrees(isCalm ? 0 : phase.value * 70), axis: (0, 1, 0), anchor: phase.value > 0 ? .leading : .trailing, perspective: 0.45)
                        }
                        .id(one.id)
                }
            }
            .scrollTargetLayout()
        }
        // The page that opened the stories keeps room free below its list, and hands that on. Here it was a dark strip.
        .contentMargins(.vertical, 0, for: .scrollContent)
        .scrollTargetBehavior(.paging).scrollIndicators(.hidden).scrollPosition(id: $side).scrollDisabled(isWriting || isPulled)
        // The next person is on only when the cube stands. Halfway, the nearest side changes with every tremble of the finger,
        // and each change began a story anew.
        .onScrollPhaseChange { _, phase in
            isTurning = phase != .idle
            if phase == .idle, let side { player.show(person: side) }
            player.hold(.turning, isTurning)
        }
    }

    private func openUp() {
        guard let who = player.who else { return }
        if who.isMine { if player.now?.canSeeViewers == true { sheet = .activity } } else if player.feed.can.reply { isWriting = true }
    }

    // MARK: One side

    private func page(_ one: StoryPerson) -> some View {
        let isShown = one.id == player.who?.id
        let story = isShown ? player.now : one.stories.indices.contains(one.firstNew) ? one.stories[one.firstNew] : nil
        // Read, so that a neighbour is drawn again when its picture arrived.
        _ = player.prepared
        return GeometryReader { space in
            // The picture fills the phone and loses a little at the sides, as on the website, and nothing blurred stands beside it.
            // Words, stickers and drawings keep their field of 9 to 16. Only a wide screen shows the story whole.
            let isWhole = story?.kind != .text && space.size.width / max(1, space.size.height) > 0.6
            let side = min(space.size.width, space.size.height * 9 / 16), size = isWhole ? CGSize(width: side, height: side * 16 / 9) : space.size
            let picture = isShown ? player.picture : StoryCache.known(story?.still)
            ZStack {
                if let story {
                    StoryBack(story: story, picture: picture, film: isShown && story.kind == .video && player.isLoaded ? player.film : nil)
                        .frame(width: size.width, height: size.height)
                    StoryTop(
                        story: story, isLive: isShown, vote: one.isMine || player.isArchive ? nil : { id, choice in Task { await player.vote(id, choice) } },
                        ask: one.isMine || player.isArchive ? nil : { sheet = .question($0) }, show: open
                    )
                    .aspectRatio(9 / 16, contentMode: .fit)
                    if story.words == nil, let caption = story.caption, !caption.isEmpty { StoryCaption(text: caption, isWhole: story.kind == .text, foot: 68 + foot) }
                    status(story, isShown: isShown)
                }
            }
            .frame(width: space.size.width, height: space.size.height)
            .contentShape(.rect)
            .onTapGesture(coordinateSpace: .local) { place in
                if isWriting { isWriting = false } else if isPicking { isPicking = false } else if place.x < space.size.width * 0.3 { player.back() } else { player.next() }
            }
            .onLongPressGesture(minimumDuration: 60, maximumDistance: 12) {
            } onPressingChanged: {
                player.hold(.finger, $0)
            }
            .overlay(alignment: .top) {
                top(one, story, isShown: isShown).opacity(player.isPaused && isShown && !isTurning && !isPulled && !isWriting && text.isEmpty && sheet == nil && !isPicking ? 0 : 1).animation(
                    .smooth(duration: 0.2).delay(player.isPaused ? 0.22 : 0), value: player.isPaused)
            }
            .overlay { if let cheer, isShown { CheerView(cheer: cheer).id(cheer.id) } }
        }
        .background(Color(hex: 0x18181B)).clipped()
        .accessibilityElement(children: .contain).accessibilityLabel("Story by \(one.name)")
    }

    private func open(_ sticker: StoryExtras.Sticker) {
        if sticker.type == "place", let lat = sticker.lat, let lng = sticker.lng,
            let map = URL(string: "https://maps.apple.com/?ll=\(lat),\(lng)&q=\(sticker.text.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? "")")
        {
            openURL(map)
        } else if let link = sticker.url.flatMap(URL.init(string:)), ["https", "http"].contains(link.scheme) {
            openURL(link)
        }
    }

    private func top(_ one: StoryPerson, _ story: Story?, isShown: Bool) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 4) {
                ForEach(Array(one.stories.enumerated()), id: \.element.id) { index, _ in
                    let place = isShown ? player.story : one.firstNew
                    StoryLine(player: isShown && index == place ? player : nil, isDone: index < place)
                }
            }
            HStack(spacing: 10) {
                if let song = story?.extras.song {
                    Button {
                        sheet = .song(song)
                    } label: {
                        HStack(spacing: 7) {
                            SongCover(song: song, size: 22)
                            Words(song.title).font(.small).lineLimit(1)
                        }
                        .padding(.leading, 6).padding(.trailing, 12).frame(height: 34).contentShape(.capsule)
                    }.buttonStyle(.plain).glassEffect(.regular.interactive(), in: .capsule)
                }
                Spacer(minLength: 0)
                Button("Close", systemImage: "xmark") { dismiss() }.labelStyle(.iconOnly).font(.system(size: 17, weight: .semibold)).frame(width: 40, height: 40).contentShape(
                    .circle
                ).buttonStyle(.plain).glassEffect(.regular.interactive(), in: .circle)
            }
            if let notice = player.notice, isShown {
                Text(notice).font(.note).padding(.horizontal, 14).padding(.vertical, 8).background(Color(hex: 0x27272A), in: .capsule).frame(maxWidth: .infinity).transition(
                    .opacity)
            }
        }
        .padding(12).padding(.top, edge.top).background(LinearGradient(colors: [.black.opacity(0.55), .clear], startPoint: .top, endPoint: .bottom).padding(.bottom, -24).allowsHitTesting(false))
        .animation(.smooth(duration: 0.2), value: player.notice)
    }

    @ViewBuilder private func status(_ story: Story, isShown: Bool) -> some View {
        let words: String? =
            switch story.status {
            case .preparing: "Preparing your video. It appears for others when it is ready."
            case .failed: "This video could not be converted. Delete it and try another file."
            case .ready: isShown && player.isBroken ? "This story could not be loaded." : nil
            }
        if let words {
            Text(words).font(.note).multilineTextAlignment(.center).padding(.horizontal, 18).padding(.vertical, 12).background(Color(hex: 0x27272A), in: .rect(cornerRadius: 14))
                .padding(40)
        } else if isShown, !player.isLoaded, player.picture == nil {
            ProgressView().controlSize(.large)
        }
        if story.mentionsMe, isShown, !player.isPaused {
            Button {
                Task { await player.share() }
            } label: {
                Label("Add to your story", systemImage: "plus").labelStyle(TightLabel()).font(.strong).foregroundStyle(.black).padding(.horizontal, 18).frame(height: 44)
                    .background(.white, in: .capsule)
            }
            .buttonStyle(.press).frame(maxHeight: .infinity, alignment: .bottom).padding(.bottom, 82 + foot)
        }
    }

    // MARK: Below it

    private var bar: some View {
        let canAnswer = player.who?.isMine == false && player.now?.status == .ready && !player.isArchive
        let isOpen = canAnswer && (isWriting || !text.isEmpty)
        return ZStack {
            if let who = player.who, let now = player.now {
                HStack(spacing: 8) {
                    title(who, now)
                    Spacer(minLength: 0)
                    if who.isMine { mine(now) } else if canAnswer { respond(now) }
                }
                .opacity(isOpen ? 0 : 1).allowsHitTesting(!isOpen).accessibilityHidden(isOpen)
                // One field that is always there, only unseen. Two of them would take the keyboard from each other for ever.
                if canAnswer, player.feed.can.reply { writing(isOpen).opacity(isOpen ? 1 : 0.001).allowsHitTesting(isOpen).accessibilityHidden(!isOpen) }
            }
        }
        .padding(.horizontal, 12).padding(.vertical, 9)
        .overlay(alignment: .top) {
            if isPicking || isWriting, player.feed.can.react, player.who?.isMine == false {
                emojis.offset(y: -66).transition(.scale(scale: 0.6, anchor: .bottomTrailing).combined(with: .opacity))
            }
        }
        .animation(.snappy(duration: 0.25), value: isPicking).animation(.snappy(duration: 0.25), value: isOpen)
    }

    private func title(_ who: StoryPerson, _ now: Story) -> some View {
        HStack(spacing: 8) {
            Portrait(address: who.avatar, name: who.name, size: 36, ring: .clear)
            VStack(alignment: .leading, spacing: 0) {
                Words(who.name).font(.strong).lineLimit(1)
                Text(notes(now)).font(.small).foregroundStyle(Color(hex: 0xD4D4D8)).lineLimit(1)
            }
        }
        .padding(.leading, 7).padding(.trailing, 16).frame(height: 50).glassEffect(.regular, in: .capsule)
        .accessibilityElement(children: .combine)
    }

    private func notes(_ now: Story) -> String {
        let when = now.created.map { player.isArchive ? "\(Clock.shortDay($0)), \(Clock.time($0))" : Self.ago($0) }
        return [when, now.extras.from.map { "from \($0.name)" }, now.isForClients ? "Clients" : nil, now.isHidden ? "Hidden" : nil].compactMap(\.self).joined(separator: " · ")
    }

    static func ago(_ date: Date) -> String {
        let minutes = max(0, Int(Date.now.timeIntervalSince(date) / 60))
        return minutes < 1 ? "now" : minutes < 60 ? "\(minutes)m" : minutes < 1440 ? "\(minutes / 60)h" : "\(minutes / 1440)d"
    }

    private func mine(_ now: Story) -> some View {
        HStack(spacing: 4) {
            Button {
                sheet = .activity
            } label: {
                HStack(spacing: 6) {
                    Image(systemName: "eye").font(.system(size: 19))
                    if now.views > 0 { Text("\(now.views)").font(.strong) }
                    if now.unread > 0 { Unread(count: now.unread) }
                }
                .padding(.horizontal, 16).frame(height: 50).contentShape(.capsule)
            }
            .buttonStyle(.plain).glassEffect(.regular.interactive(), in: .capsule).accessibilityLabel("Activity, \(now.views) views")
            if player.isArchive, player.feed.can.post {
                Button("Share again") { Task { await player.repost() } }.font(.strong).padding(.horizontal, 16).frame(height: 50).buttonStyle(.plain).glassEffect(
                    .regular.interactive(), in: .capsule)
            }
        }
    }

    private func respond(_ now: Story) -> some View {
        HStack(spacing: 4) {
            if player.feed.can.react {
                Group {
                    if let emoji = now.emoji, !emoji.hasPrefix("❤") {
                        Text(emoji).font(.system(size: 25))
                    } else {
                        Image(systemName: now.emoji == nil ? "heart" : "heart.fill").font(.system(size: 22)).foregroundStyle(now.emoji == nil ? .white : Color(hex: 0xFF3040))
                    }
                }
                .frame(width: 50, height: 50).contentShape(.circle)
                .onTapGesture { react(player.feed.settings.emojis.first ?? "❤️") }
                .onLongPressGesture(minimumDuration: 0.3) { isPicking = true }
                .accessibilityElement().accessibilityLabel("Like").accessibilityAddTraits(now.emoji == nil ? .isButton : [.isButton, .isSelected])
                .accessibilityAction { react(player.feed.settings.emojis.first ?? "❤️") }.accessibilityAction(named: "More reactions") { isPicking = true }
            }
            if player.feed.can.reply {
                Button {
                    isWriting = true
                } label: {
                    Text("Reply").font(.strong).padding(.trailing, 18).padding(.leading, player.feed.can.react ? 2 : 18).frame(height: 50).contentShape(.rect)
                }.buttonStyle(.plain)
            }
        }
        .glassEffect(.regular.interactive(), in: .capsule)
    }

    private func writing(_ isOpen: Bool) -> some View {
        HStack(spacing: 0) {
            TextField("Comment on story…", text: $text, axis: .vertical).sided(like: text).lineLimit(1 ... 4).font(.text).focused($isWriting).submitLabel(.send).padding(.leading, 18).padding(
                .vertical, 12
            )
            .onChange(of: text) { before, now in
                // The send key of the keyboard makes a new line in a field that grows.
                if StoryReply.isSendKey(before, now) { text = before; return send() }
                if now.count > StoryReply.most { text = String(now.prefix(StoryReply.most)) }
            }
            .onSubmit(send)
            Button("Send", systemImage: "arrow.up.circle.fill", action: send)
            .labelStyle(.iconOnly).font(.system(size: 30)).foregroundStyle(Look.cream).padding(.horizontal, 8).disabled(
                isSending || !StoryReply.isWorthSending(text))
        }
        .glassEffect(isOpen ? .regular : .identity, in: .rect(cornerRadius: 25))
    }

    private func send() {
        let words = text, story = player.now?.id
        guard !isSending, StoryReply.isWorthSending(words) else { return }
        isSending = true
        Task {
            if await player.reply(words), player.now?.id == story { (text, isWriting) = ("", false) }
            isSending = false
        }
    }

    private var emojis: some View {
        HStack(spacing: 6) {
            ForEach(player.feed.settings.emojis, id: \.self) { emoji in
                Button {
                    react(emoji)
                } label: {
                    Text(emoji).font(.system(size: 34)).frame(width: 50, height: 56).background(alignment: .bottom) {
                        if player.now?.emoji == emoji { Circle().fill(.white).frame(width: 6, height: 6) }
                    }
                }
                .buttonStyle(.press).accessibilityLabel("React \(emoji)")
            }
        }
        .frame(maxWidth: .infinity)
    }

    private func react(_ emoji: String) {
        if player.now?.emoji != emoji { cheer = Cheer(emoji: emoji) }
        (isPicking, isWriting) = (false, false)
        Task { await player.react(emoji) }
    }
}

/// Pulling a story down closes it, pushing it up opens what belongs to it. While a finger moves only this is drawn again.
private struct PullAway: ViewModifier {
    var isAllowed: Bool
    @Binding var isPulled: Bool
    var hold: (Bool) -> Void
    var up: () -> Void
    var away: () -> Void
    @State private var pull: CGFloat = 0
    @State private var isLeaving = false
    @GestureState private var isMoving = false

    func body(content: Content) -> some View {
        content.clipShape(.rect(cornerRadius: min(40, pull), style: .continuous)).offset(y: pull).scaleEffect(1 - min(0.12, pull / 2400)).opacity(1 - min(0.4, pull / 900))
            .simultaneousGesture(
                DragGesture(minimumDistance: 24).updating($isMoving) { _, now, _ in
                    now = true
                }.onChanged { drag in
                    guard isAllowed, pull > 0 || drag.translation.height > abs(drag.translation.width) * 1.4 else { return }
                    if !isPulled { isPulled = true; hold(true) }
                    pull = max(0, drag.translation.height)
                }.onEnded { drag in
                    guard isAllowed else { return }
                    if pull > 110 || (pull > 30 && drag.predictedEndTranslation.height > 420) {
                        isLeaving = true
                        // It goes back into its circle from where the finger let it go.
                        withAnimation(.smooth(duration: 0.3)) { pull = 0 }
                        return away()
                    }
                    if !isPulled, drag.translation.height < -70, abs(drag.translation.height) > abs(drag.translation.width) * 1.4 { up() }
                }
            )
            // Also when the system takes the finger away in the middle.
            .onChange(of: isMoving) { _, moves in
                guard !moves, isPulled, !isLeaving else { return }
                isPulled = false
                hold(false)
                withAnimation(.snappy) { pull = 0 }
            }
    }
}

/// Only this line redraws while a story runs.
private struct StoryLine: View {
    var player: StoryPlayer?
    var isDone: Bool

    var body: some View {
        let part = player?.progress ?? (isDone ? 1 : 0)
        ZStack {
            Color.white.opacity(0.3)
            // Only drawn wider, nothing is laid out again.
            Color.white.scaleEffect(x: max(0.0001, part), anchor: .leading).animation(player == nil ? nil : .linear(duration: 0.05), value: part)
        }
        .frame(height: 3).clipShape(.capsule).accessibilityHidden(true)
    }
}

/// The photo, the video or the colours behind the words. Tall pictures fill the frame, wide ones are shown whole.
struct StoryBack: View {
    var story: Story
    var picture: UIImage?
    var film: AVPlayer?

    var body: some View {
        ZStack {
            if story.kind == .text {
                LinearGradient(colors: story.back.compactMap(Color.init(server:)), startPoint: .topLeading, endPoint: .bottomTrailing)
            } else {
                if let picture {
                    Image(uiImage: picture).resizable().aspectRatio(contentMode: picture.size.width / max(1, picture.size.height) < 0.8 ? .fill : .fit)
                } else if let poster = story.poster {
                    SitePicture(path: StoryPlayer.address(poster).absoluteString, side: 300, fillsWhenTall: true)
                }
                if let film { FilmView(player: film) }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity).clipped()
    }
}

struct FilmView: UIViewRepresentable {
    var player: AVPlayer

    final class Screen: UIView {
        override class var layerClass: AnyClass { AVPlayerLayer.self }
        var film: AVPlayerLayer? { layer as? AVPlayerLayer }
        private var watch: NSKeyValueObservation?

        func show(_ player: AVPlayer) {
            guard film?.player !== player else { return }
            film?.player = player
            fit()
        }

        override func layoutSubviews() {
            super.layoutSubviews()
            fit()
        }

        private func fit() {
            guard let size = film?.player?.currentItem?.presentationSize, size.height > 0 else { film?.videoGravity = .resizeAspectFill; return }
            film?.videoGravity = size.width / size.height < 0.8 ? .resizeAspectFill : .resizeAspect
        }
    }

    func makeUIView(context: Context) -> Screen {
        let screen = Screen()
        screen.isUserInteractionEnabled = false
        screen.show(player)
        return screen
    }

    func updateUIView(_ screen: Screen, context: Context) {
        screen.show(player)
        screen.setNeedsLayout()
    }
}

struct StoryCaption: View {
    var text: String
    var isWhole: Bool
    /// The room that the buttons over the story take.
    var foot: CGFloat = 0

    var body: some View {
        if isWhole {
            Words(text).font(.viola(26, .bold)).multilineTextAlignment(.center).padding(.horizontal, 28).padding(.vertical, 90)
        } else {
            Words(text).font(.text).multilineTextAlignment(.center).lineLimit(8).padding(.horizontal, 20).padding(.top, 40).padding(.bottom, 24 + foot).frame(maxWidth: .infinity)
                .background(LinearGradient(colors: [.clear, .black.opacity(0.7)], startPoint: .top, endPoint: .center)).frame(maxHeight: .infinity, alignment: .bottom)
                .allowsHitTesting(false)
        }
    }
}

struct Cheer: Identifiable, Equatable {
    var emoji: String
    let id = UUID()
}

/// One big emoji lands, bounces and rises, with small ones after it.
private struct CheerView: View {
    var cheer: Cheer
    @State private var step = 0
    @Environment(\.accessibilityReduceMotion) private var isCalm

    var body: some View {
        ZStack {
            if !isCalm {
                ForEach(0 ..< 8, id: \.self) { index in
                    let side = CGFloat((index * 53) % 210 - 105)
                    Text(cheer.emoji).font(.system(size: CGFloat(20 + index * 2))).offset(x: step > 0 ? side : 0, y: step > 0 ? -140 - CGFloat(index * 23 % 170) : 0).opacity(
                        step == 1 ? 1 : 0
                    )
                    .animation(.easeOut(duration: 0.8).delay(0.15 + Double(index) * 0.04), value: step)
                }
            }
            Text(cheer.emoji).font(.system(size: 104)).scaleEffect(step == 0 ? 0.2 : step == 1 ? 1 : 0.7).offset(y: step == 2 && !isCalm ? -260 : 0).opacity(step == 1 ? 1 : 0)
                .animation(.spring(duration: 0.45, bounce: 0.45), value: step)
        }
        .allowsHitTesting(false).accessibilityHidden(true)
        .task {
            step = 1
            try? await Task.sleep(for: .milliseconds(900))
            step = 2
        }
    }
}

private struct SongCard: View {
    var song: StoryExtras.Song
    @Environment(SignedIn.self) private var person
    @State private var isSaved = false

    var body: some View {
        FittedSheet {
            Text("Song").font(.heading)
            // The songs are free to use as long as the artist and the licence are named.
            Inset {
                HStack(spacing: 12) {
                    SongCover(song: song, size: 56)
                    VStack(alignment: .leading, spacing: 2) {
                        Words(song.title).font(.title)
                        Words(song.artist).font(.note).foregroundStyle(Look.quiet)
                        if let license = song.license { Text(license).font(.small).foregroundStyle(Look.faint) }
                    }
                    Spacer(minLength: 0)
                }
            }
            .accessibilityElement(children: .combine)
            QuietButton(title: isSaved ? "Saved for your stories" : "Save for your stories", icon: isSaved ? "bookmark.fill" : "bookmark") {
                isSaved.toggle()
                Task { [isSaved] in if !(await person.change(nil, { try await person.workspace.saveSong(song.id, isSaved) })) { self.isSaved = !isSaved } }
            }
        }
        .task { isSaved = (try? await person.workspace.songs(nil))?.songs.contains { $0.id == song.id } ?? false }
    }
}

private struct AnswerSheet: View {
    var sticker: StoryExtras.Sticker
    var send: (String) -> Void
    @State private var words = ""
    @FocusState private var isWriting: Bool
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        FittedSheet {
            Words(sticker.text).font(.heading)
            Field(label: "Your answer") {
                TextField("Type something…", text: $words, axis: .vertical).sided(like: words).lineLimit(1 ... 4).focused($isWriting).padding(.vertical, 14).onChange(of: words) {
                    if words.count > 300 { words = String(words.prefix(300)) }
                }
            }
            MainButton(title: "Send", icon: "paperplane") {
                send(words)
                dismiss()
            }
            .disabled(words.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
        }
        .onAppear { isWriting = true }
    }
}
