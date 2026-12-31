import AVFoundation
import MapKit
import Observation
import QuickLook
import SwiftUI
import WorkspaceCore

/// The one look of all chat screens, as on the page with the chats: black that ends in the app's cream, and cards in shades of it.
nonisolated enum ChatLook {
    static let accent = Look.cream
    /// Words beside the main ones, and those that matter least.
    static let soft = Color.white.opacity(0.72)
    static let faint = Color.white.opacity(0.5)
    /// The cards, from deep to light.
    static let cards = [0x3F3826, 0x564C34, 0x6D6144, 0x807251].map { Color(hex: UInt32($0)) }
    /// Down the steps and up again, so that neighbours always differ.
    static func card(_ place: Int) -> Color { let step = place % 6; return cards[step < 4 ? step : 6 - step] }
    /// Messages are cards too: one's own a clear step lighter.
    static let own = [Color(hex: 0x766A4A), Color(hex: 0x6D6144), Color(hex: 0x62583D)]
    static let other = cards[0]
    /// Under the first letters of a name.
    static let face = Color(hex: 0x29241A)
    static let dusk = Color(hex: 0x0E0E0D)
    static let sheet = Color(hex: 0x1C1912)
    /// A button that lies on glass: glass on glass turns grey.
    static let onGlass = Color.white.opacity(0.12)
    /// Glass with words or messages behind it stays readable.
    static let glass = Glass.regular.tint(Color(hex: 0x2A2416).opacity(0.55))
    /// All round buttons are this big, and all cards but the large ones this round.
    static let key: CGFloat = 44
    static let round: CGFloat = 28
    static let names = [0xE98A9F, 0x6FC7C0, 0xE6B455, 0x8FB4F5, 0xB99AF0, 0x8CCB7E, 0xF09A6B].map { Color(hex: UInt32($0)) }
    static func name(_ person: Int) -> Color { names[abs(person) % names.count] }
}

/// The page behind every chat screen.
struct ChatPage: View {
    /// Where messages or long cards reach far down, the cream begins only under the last of them.
    var isLow = false
    private static func stops(_ all: [(UInt32, Double)]) -> [Gradient.Stop] { all.map { Gradient.Stop(color: Color(hex: $0.0), location: $0.1) } }
    private static let high = stops([(0x000000, 0), (0x0E0E0D, 0.2), (0x1C1912, 0.52), (0x373021, 0.76), (0x7D7049, 0.93), (0xD2C28F, 1)])
    /// One long rise without a step: it stays dark behind the last message and ends in a quiet cream, never in a bright band.
    private static let low: [Gradient.Stop] = {
        let dark = Color(hex: 0x12110E), cream = Color(hex: 0x7A6E4B)
        return [Gradient.Stop(color: Color(hex: 0x0B0B0A), location: 0)] + (0 ... 24).map { step in
            let way = Double(step) / 24
            return Gradient.Stop(color: dark.mix(with: cream, by: pow(way, 4.6)), location: 0.6 + 0.4 * way)
        }
    }()
    var body: some View { LinearGradient(stops: isLow ? Self.low : Self.high, startPoint: .top, endPoint: .bottom).ignoresSafeArea() }
}

extension View {
    func chatCard() -> some View { background(ChatLook.cards[0], in: .rect(cornerRadius: ChatLook.round)) }
    func chatSheet() -> some View {
        environment(\.portraitGround, ChatLook.cards[1]).environment(\.rowGround, ChatLook.cards[0]).presentationBackground { LinearGradient(colors: [Color(hex: 0x14120E), Color(hex: 0x29241A)], startPoint: .top, endPoint: .bottom) }.presentationCornerRadius(38)
    }
}

/// The head of a conversation: one piece of glass from the upper edge. What is said passes behind it.
struct ChatHead<Content: View>: View {
    static var gap: CGFloat { 10 }
    @ViewBuilder var content: Content
    var body: some View {
        VStack(spacing: Self.gap) { content }
            .padding(.horizontal, 16).padding(.top, 2).padding(.bottom, 12)
            .background {
                Color.clear.glassEffect(ChatLook.glass, in: UnevenRoundedRectangle(bottomLeadingRadius: ChatLook.round, bottomTrailingRadius: ChatLook.round, style: .continuous)).ignoresSafeArea(edges: .top)
            }
    }
}

/// Where a conversation can be seen. The last message stays clear: the fade begins behind the writing bar.
struct ChatFade: View {
    /// Where the writing bar begins on the screen.
    var barTop: CGFloat
    var body: some View {
        GeometryReader { room in
            VStack(spacing: 0) {
                Color.black.frame(height: min(room.size.height, max(0, barTop + 10 - room.frame(in: .global).minY)))
                LinearGradient(colors: [.black, .black.opacity(0)], startPoint: .top, endPoint: .bottom).frame(height: 54)
            }
        }
    }
}

/// Where the writing bar begins on the screen. It moves with the keyboard, and only the fade follows it, not the messages.
@Observable
final class TalkEdge { var barTop: CGFloat = .infinity }

struct TalkFade: View {
    var edge: TalkEdge
    var isOn = true
    var body: some View { ChatFade(barTop: isOn ? edge.barTop : .infinity) }
}

/// One long sweep of colour behind the whole screen. Every message of your own is a window to it.
struct OwnGround: View {
    var body: some View {
        Color.clear.overlay(alignment: .top) {
            LinearGradient(colors: ChatLook.own, startPoint: .top, endPoint: .bottom).frame(height: 1000)
                .visualEffect { sweep, place in sweep.offset(y: -max(0, min(1000 - 40, place.frame(in: .global).minY))) }
        }
        // It is taller than the message, and cutting it to shape does not take the finger away from it.
        .allowsHitTesting(false)
    }
}

/// The head of a sheet: a big title, a line under it, and the way out on the right.
struct ChatSheetHead<Extra: View>: View {
    var title: String
    var words: String?
    var icon = "xmark"
    var close: () -> Void
    @ViewBuilder var extra: Extra

    var body: some View {
        HStack(alignment: .top, spacing: 8) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title.sided).font(.viola(34, .bold)).foregroundStyle(.white).lineLimit(1).minimumScaleFactor(0.6)
                if let words { Text(words).font(.viola(15)).foregroundStyle(ChatLook.soft).lineLimit(1).contentTransition(.numericText()) }
            }
            Spacer(minLength: 0)
            extra
            GlassCircle(title: icon == "xmark" ? "Close" : "Back", icon: icon, isClear: true, action: close)
        }.padding(.horizontal, 22).padding(.top, 24).padding(.bottom, 4)
    }
}
extension ChatSheetHead where Extra == EmptyView {
    init(title: String, words: String? = nil, icon: String = "xmark", close: @escaping () -> Void) { self.init(title: title, words: words, icon: icon, close: close) { EmptyView() } }
}

/// Titles that are the choice: the chosen one is lit.
struct ChatTitles<One: Hashable>: View {
    var all: [One]
    @Binding var chosen: One
    var name: (One) -> String

    var body: some View {
        ScrollViewReader { place in
            ScrollView(.horizontal) {
                HStack(spacing: 18) {
                    ForEach(all, id: \.self) { one in
                        Button { withAnimation(.smooth(duration: 0.22)) { chosen = one } } label: {
                            Text(name(one)).font(.viola(23, .bold)).foregroundStyle(.white).opacity(chosen == one ? 1 : 0.45).fixedSize().frame(height: 44).contentShape(.rect)
                        }.buttonStyle(.plain).accessibilityAddTraits(chosen == one ? .isSelected : []).id(one)
                    }
                }.padding(.horizontal, 22)
            }
            .scrollIndicators(.never).onChange(of: chosen) { withAnimation(.smooth(duration: 0.3)) { place.scrollTo(chosen, anchor: .center) } }
        }.sensoryFeedback(.selection, trigger: chosen)
    }
}

/// A key with a picture over its name. The chosen one is cream.
struct ChatKey: View {
    var title: String
    var icon: String
    var isChosen = false
    var action: () -> Void

    var body: some View {
        Button(action: action) {
            VStack(spacing: 7) {
                Image(systemName: icon).font(.system(size: 21, weight: .medium)).contentTransition(.symbolEffect(.replace)).frame(height: 26)
                Text(title).font(.viola(13, .medium)).lineLimit(1).minimumScaleFactor(0.8)
            }
            .foregroundStyle(isChosen ? Look.onCream : .white).frame(maxWidth: .infinity).frame(height: 76).background(isChosen ? Look.cream : ChatLook.cards[0], in: .rect(cornerRadius: 24)).contentShape(.rect)
        }
        .buttonStyle(.press).accessibilityAddTraits(isChosen ? .isSelected : [])
    }
}

/// Opens what was sent, from a message and from the page of the group alike.
@Observable
final class ChatOpener {
    struct Viewed: Identifiable { let id = UUID(); var pictures: [PictureViewer.Picture]; var place: Int; var about: [PictureViewer.About?] }
    var viewed: Viewed?
    var previewed: URL?
    /// The server could not give it now, and what tries it again.
    struct Refusal { var words: String; var again: () -> Void }
    var refusal: Refusal?

    func open(_ media: ChatMedia, among all: [ChatMedia], person: SignedIn, player: ChatPlayer) {
        let keeper = ChatKeeper.shared, mine = keeper.place(media)
        if media.waiting != nil, mine == nil { return person.tell(media.isBroken ? "This file could not be prepared." : "This file is still on its way.") }
        func refused(_ error: any Error) {
            if error is CancellationError { return }
            if error.localizedDescription != ChatLoad.unavailable { return person.tell(error.localizedDescription, isProblem: true) }
            refusal = Refusal(words: error.localizedDescription) { [weak self] in self?.open(media, among: all, person: person, player: player) }
        }
        Task {
            switch media.kind {
            case .photo:
                // The page opens at once, and each picture comes into its own place. Those of this phone are read side by side.
                // A very large one is only shown from the phone.
                if mine == nil, media.bytes > 14 << 20 { do { _ = try await keeper.bring(media) } catch { return refused(error) } }
                let photos = all.filter { $0.kind == .photo }, addresses = photos.map { keeper.place($0)?.absoluteString ?? $0.online }
                let loads = addresses.map { one in ChatPicture.isHere(one) ? Task { await ChatPicture.load(one, side: 2200) } : nil }
                keeper.opened(media)
                keeper.wish(photos)
                var pictures: [PictureViewer.Picture] = [], about: [PictureViewer.About?] = [], place = 0
                for ((one, address), load) in zip(zip(photos, addresses), loads) {
                    var shown = PictureViewer.Picture.address(address)
                    if let load { guard let picture = await load.value else { continue }; shown = .image(picture) }
                    if one.id == media.id { place = pictures.count }
                    pictures.append(shown)
                    about.append(person.chats.sender(of: one).map { PictureViewer.About(name: $0.name, words: ChatWords.moment($0.at)) })
                }
                if pictures.isEmpty { person.tell("This picture could not be opened.", isProblem: true) } else { viewed = Viewed(pictures: pictures, place: place, about: about) }
            case .video:
                guard let url = mine ?? person.workspace.http.resolve(media.online) else { return }
                let about = person.chats.sender(of: media), isHere = url.isFileURL, coming = isHere ? nil : keeper.film(media)
                // On a full phone it only passes through.
                FilmRoom.show(isHere ? AVURLAsset(url: url) : coming?.film ?? StoryPlayer.asset(url), title: about?.name ?? "", words: about.map { ChatWords.moment($0.at) } ?? "", hold: coming?.hold) {
                    if isHere { person.tell("This video could not be played.", isProblem: true) } else { refused(Trouble(ChatLoad.unavailable)) }
                }
                keeper.watched = media.key
                keeper.opened(media)
            case .voice, .music: player.press(media)
            case .file:
                guard !media.address.hasPrefix("sample:") else { return person.tell("This is only a sample file.") }
                do { previewed = try await keeper.bring(media) } catch { refused(error) }
            }
        }
    }
}

struct ChatOpening: ViewModifier {
    @Bindable var opener: ChatOpener
    func body(content: Content) -> some View {
        content
            .appCover(item: $opener.viewed) { PictureViewer(pictures: $0.pictures, shown: $0.place, about: $0.about) }
            .quickLookPreview($opener.previewed)
            .alert(opener.refusal?.words ?? "", isPresented: Binding { opener.refusal != nil } set: { if !$0 { opener.refusal = nil } }, presenting: opener.refusal) { one in
                Button("Try again") { one.again() }
                Button("Close", role: .cancel) {}
            }
    }
}

/// How much of a file is there: a ring that fills from the top.
struct ChatRing: View {
    var percent: Int
    var size: CGFloat
    var line: CGFloat
    var track = 0.25
    var body: some View {
        Circle().stroke(.white.opacity(track), lineWidth: line)
            .overlay { Circle().trim(from: 0, to: Double(min(100, max(0, percent))) / 100).stroke(Look.cream, style: StrokeStyle(lineWidth: line, lineCap: .round)).rotationEffect(.degrees(-90)).opacity(percent > 0 ? 1 : 0) }
            .padding(line / 2).frame(width: size, height: size).animation(.smooth(duration: 0.4), value: percent)
    }
}

/// The picture of a chat. A client's logo stands whole inside its circle and is never cut.
struct ChatFace: View {
    var chat: Chat
    var size: CGFloat

    var body: some View {
        let ground = Circle()
        ZStack {
            switch chat.kind {
            case _ where chat.hasOwnPhoto:
                ChatPicture(address: chat.photo ?? "", side: size * 3).clipShape(ground)
            case .team:
                ground.fill(Look.cream)
                ViolaLogo().fill(Look.onCream).frame(width: size * 0.5, height: size * 0.42)
            case .client:
                ground.fill(.white.opacity(0.15))
                Logo(address: chat.photo, name: chat.name, size: size * 0.62)
            case .group:
                let color = ChatLook.name(chat.id.utf8.reduce(0) { $0 + Int($1) })
                ground.fill(LinearGradient(colors: [color, color.mix(with: .black, by: 0.4)], startPoint: .top, endPoint: .bottom))
                Text(chat.name.initials).font(.viola(size * 0.36, .semibold)).foregroundStyle(.white)
            }
        }
        .frame(width: size, height: size).accessibilityHidden(true)
    }
}

/// The light tap when a chat opens and when something goes out. It also comes when the page closes in the same moment.
@MainActor enum ChatTap {
    static func play() { UIImpactFeedbackGenerator(style: .light).impactOccurred() }
}

/// A picture of a chat, from the server or from this phone while it is on its way. It fills its place.
struct ChatPicture: View {
    var address: String
    var side: CGFloat = 900
    @State private var picture: UIImage?

    var body: some View {
        ChatLook.cards[0].overlay { if let picture = picture ?? Self.known(address, side: side) { Image(uiImage: picture).resizable().scaledToFill() } }.clipped()
            .task(id: address) { picture = await Self.load(address, side: side) }
    }

    /// On this phone, and not on the server.
    static func isHere(_ address: String) -> Bool { address.hasPrefix("sample:") || address.hasPrefix("file:") }
    /// In the memory already: a message that comes back while scrolling has its picture with the first drawing.
    private static func known(_ address: String, side: CGFloat) -> UIImage? {
        Pictures.shared.known(URL(string: address).flatMap { $0.isFileURL ? $0.path() : nil } ?? address, side: side)
    }

    static func load(_ address: String, side: CGFloat) async -> UIImage? {
        #if DEBUG
        if let drawn = ChatSamples.picture(address) { return drawn }
        #endif
        if let file = URL(string: address), file.isFileURL { return await Pictures.shared.picture(file: file, side: side) }
        return await Pictures.shared.picture(address, side: side)
    }
}

/// One tick when it was sent, two when somebody has seen it.
struct Ticks: View {
    var message: ChatMessage

    var body: some View {
        switch message.state {
        case .sending: Image(systemName: "clock").font(.system(size: 9, weight: .semibold)).accessibilityLabel("Sending")
        case .failed: Image(systemName: "exclamationmark.circle.fill").font(.system(size: 12)).foregroundStyle(Look.late).accessibilityLabel("Not sent")
        case .sent:
            let isSeen = !message.seen.isEmpty
            TickShape(isDouble: isSeen).stroke(style: StrokeStyle(lineWidth: 1.3, lineCap: .round, lineJoin: .round)).frame(width: isSeen ? 15 : 10, height: 8)
                .accessibilityLabel(isSeen ? "Seen" : "Sent")
        }
    }
}

nonisolated private struct TickShape: Shape {
    var isDouble: Bool
    func path(in rect: CGRect) -> Path {
        var path = Path()
        let high = rect.height
        path.addLines([CGPoint(x: 0.5, y: high * 0.55), CGPoint(x: 3.4, y: high - 0.5), CGPoint(x: 9.4, y: 0.5)])
        if isDouble { path.addLines([CGPoint(x: 7.2, y: high - 1.6), CGPoint(x: 8.2, y: high - 0.5), CGPoint(x: 14.4, y: 0.5)]) }
        return path
    }
}

/// A bubble with its small tail, and tighter corners where it meets another one of the same person.
nonisolated struct BubbleShape: Shape {
    func path(in rect: CGRect) -> Path { Path(roundedRect: rect, cornerRadius: min(22, rect.height / 2), style: .continuous) }
}

/// The chat's picture with some of its people floating around it.
struct FaceCloud: View {
    var chat: Chat
    var size: CGFloat
    var isAlone = false
    /// Across, down and size, all as parts of the big picture.
    private static let places: [(CGFloat, CGFloat, CGFloat)] = [(-0.9, 0.2, 0.48), (0.9, -0.32, 0.42), (-0.92, -0.37, 0.38), (0.94, 0.26, 0.36), (-1.32, -0.14, 0.26), (1.34, 0.04, 0.24)]

    var body: some View {
        ZStack {
            if !isAlone {
                ForEach(Array(zip(chat.people.prefix(6), Self.places)), id: \.0.id) { one, place in
                    Portrait(address: one.photo, name: one.name, size: size * place.2, ring: .clear).offset(x: size * place.0, y: size * place.1).transition(.scale.combined(with: .opacity))
                }
            }
            ChatFace(chat: chat, size: size)
        }.accessibilityHidden(true)
    }
}

/// Rows of a bubble. It is as wide as its widest row and no wider, and every row gets that width.
nonisolated struct HugStack: Layout {
    var spacing: CGFloat = 4
    /// One inside another takes the whole width that the outer one found.
    var isInside = false

    private func width(_ proposal: ProposedViewSize, _ rows: Subviews) -> CGFloat {
        let most = proposal.width ?? .infinity
        return rows.map { min($0.sizeThatFits(.unspecified).width, $0.sizeThatFits(ProposedViewSize(width: most, height: nil)).width) }.max().map { min($0, most) } ?? 0
    }
    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = width(proposal, subviews)
        let high = subviews.map { $0.sizeThatFits(ProposedViewSize(width: width, height: nil)).height }.reduce(0, +)
        return CGSize(width: width, height: high + spacing * CGFloat(max(0, subviews.count - 1)))
    }
    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var y = bounds.minY
        let width = isInside ? max(bounds.width, proposal.width.flatMap { $0.isFinite ? $0 : nil } ?? 0) : bounds.width
        for row in subviews {
            let size = ProposedViewSize(width: width, height: nil)
            row.place(at: CGPoint(x: bounds.minX, y: y), anchor: .topLeading, proposal: size)
            y += row.sizeThatFits(size).height + spacing
        }
    }
}

/// The words, and the time in the lower corner. English words leave room for it at the end of their last line. Kurdish ones
/// end on the left, so the time stands beside a single line and under a longer text.
nonisolated struct WordsAndTime: Layout {
    var isFromRight: Bool
    var line: CGFloat

    /// The time with its gap, or nothing when it stands elsewhere.
    private func beside(_ time: CGSize) -> CGFloat { time.width > 0 ? time.width + 8 : 0 }
    private func plan(_ width: CGFloat?, _ parts: Subviews) -> (size: CGSize, words: CGSize, time: CGSize) {
        let time = parts[1].sizeThatFits(.unspecified), words = parts[0].sizeThatFits(ProposedViewSize(width: width, height: nil))
        // Half a point more: a bubble given exactly its own width back may come out a hair too narrow.
        if words.height < line * 1.7, words.width + beside(time) <= (width ?? .infinity) + 0.5 { return (CGSize(width: words.width + beside(time), height: words.height), words, time) }
        return (CGSize(width: max(words.width, time.width), height: words.height + (time.height > 0 ? time.height + 5 : 0)), words, time)
    }
    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize { plan(proposal.width, subviews).size }
    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let plan = plan(proposal.width, subviews), isWide = proposal.width.map { $0.isFinite } ?? false
        let right = bounds.minX + max(bounds.width, isWide ? proposal.width ?? 0 : 0), isBeside = isFromRight && plan.size.height == plan.words.height
        let x = !isFromRight ? bounds.minX : isBeside ? right - beside(plan.time) - plan.words.width : right - plan.words.width
        subviews[0].place(at: CGPoint(x: x, y: bounds.minY), anchor: .topLeading, proposal: ProposedViewSize(plan.words))
        subviews[1].place(at: CGPoint(x: right, y: bounds.maxY), anchor: .bottomTrailing, proposal: .unspecified)
    }
}

/// The page can be pulled away to the right although its bar is our own.
struct SwipeBack: UIViewControllerRepresentable {
    final class Helper: UIViewController, UIGestureRecognizerDelegate {
        private var before: [(UIGestureRecognizer, (any UIGestureRecognizerDelegate)?)] = []
        override func viewDidAppear(_ animated: Bool) {
            super.viewDidAppear(animated)
            guard before.isEmpty, let bars = navigationController else { return }
            for one in [bars.interactivePopGestureRecognizer, bars.interactiveContentPopGestureRecognizer].compactMap(\.self) {
                before.append((one, one.delegate))
                (one.delegate, one.isEnabled) = (self, true)
            }
        }
        override func viewWillDisappear(_ animated: Bool) {
            super.viewWillDisappear(animated)
            for (one, delegate) in before { one.delegate = delegate }
            before = []
        }
        func gestureRecognizerShouldBegin(_ gesture: UIGestureRecognizer) -> Bool { (navigationController?.viewControllers.count ?? 0) > 1 }
    }
    func makeUIViewController(context: Context) -> Helper { Helper() }
    func updateUIViewController(_ helper: Helper, context: Context) {}
}

/// Pulls to the side without standing in the way of scrolling.
struct SidePull: UIGestureRecognizerRepresentable {
    /// Which way it may begin: to the left, or both ways.
    var isLeftOnly = true
    var isOn = true
    var moved: (CGFloat) -> Void
    var ended: (CGFloat) -> Void

    final class Helper: NSObject, UIGestureRecognizerDelegate {
        var isLeftOnly = true
        func gestureRecognizerShouldBegin(_ gesture: UIGestureRecognizer) -> Bool {
            guard let pan = gesture as? UIPanGestureRecognizer else { return false }
            let speed = pan.velocity(in: pan.view)
            // From the edge it is the way back, on every page.
            if speed.x > 0, pan.location(in: nil).x - pan.translation(in: nil).x < 32 { return false }
            return abs(speed.x) > abs(speed.y) * 1.6 && (!isLeftOnly || speed.x < 0)
        }
        /// A finger on a wave moves the sound.
        func gestureRecognizer(_ gesture: UIGestureRecognizer, shouldRequireFailureOf other: UIGestureRecognizer) -> Bool { other.name == SeekPull.name }
    }
    func makeCoordinator(converter: CoordinateSpaceConverter) -> Helper { Helper() }
    func makeUIGestureRecognizer(context: Context) -> UIPanGestureRecognizer {
        let pan = UIPanGestureRecognizer()
        context.coordinator.isLeftOnly = isLeftOnly
        pan.delegate = context.coordinator
        return pan
    }
    func updateUIGestureRecognizer(_ pan: UIPanGestureRecognizer, context: Context) { (pan.isEnabled, context.coordinator.isLeftOnly) = (isOn, isLeftOnly) }
    func handleUIGestureRecognizerAction(_ pan: UIPanGestureRecognizer, context: Context) {
        let way = pan.translation(in: pan.view).x
        switch pan.state {
        case .changed: moved(way)
        case .ended, .cancelled, .failed: ended(pan.state == .ended ? way : 0)
        default: break
        }
    }
}

/// Two quick taps, also over a photo or another button, which would otherwise keep them for itself.
struct Twice: UIGestureRecognizerRepresentable {
    var isOn = true
    /// The second finger is down. What the first tap began need not go on.
    var second: () -> Void
    var tapped: () -> Void
    final class Watch: Hold.Beside {
        var second: () -> Void = {}
        func gestureRecognizer(_ gesture: UIGestureRecognizer, shouldReceive touch: UITouch) -> Bool {
            if touch.tapCount == 2 { second() }
            return true
        }
    }
    func makeCoordinator(converter: CoordinateSpaceConverter) -> Watch { Watch() }
    func makeUIGestureRecognizer(context: Context) -> UITapGestureRecognizer {
        let taps = UITapGestureRecognizer()
        taps.numberOfTapsRequired = 2
        taps.delegate = context.coordinator
        // What is under the finger is pressed as always.
        (taps.cancelsTouchesInView, taps.delaysTouchesEnded) = (false, false)
        return taps
    }
    func updateUIGestureRecognizer(_ taps: UITapGestureRecognizer, context: Context) { (taps.isEnabled, context.coordinator.second) = (isOn, second) }
    func handleUIGestureRecognizerAction(_ taps: UITapGestureRecognizer, context: Context) { if taps.state == .ended { tapped() } }
}

/// A long press that knows where on the screen its view stands.
struct Hold: UIGestureRecognizerRepresentable {
    var isOn = true
    var held: (CGPoint) -> Void
    /// The buttons inside would otherwise keep the finger for themselves.
    class Beside: NSObject, UIGestureRecognizerDelegate {
        func gestureRecognizer(_ gesture: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool { !(other is UIPanGestureRecognizer) }
    }
    func makeCoordinator(converter: CoordinateSpaceConverter) -> Beside { Beside() }
    func makeUIGestureRecognizer(context: Context) -> UILongPressGestureRecognizer {
        let press = UILongPressGestureRecognizer()
        press.delegate = context.coordinator
        press.minimumPressDuration = 0.28
        return press
    }
    func updateUIGestureRecognizer(_ press: UILongPressGestureRecognizer, context: Context) { press.isEnabled = isOn }
    func handleUIGestureRecognizerAction(_ press: UILongPressGestureRecognizer, context: Context) {
        guard press.state == .began else { return }
        let inside = context.converter.localLocation, whole = context.converter.location(in: .global)
        held(CGPoint(x: whole.x - inside.x, y: whole.y - inside.y))
    }
}

/// A place as a small still map.
struct SpotPicture: View {
    var spot: ChatSpot
    @State private var picture: UIImage?
    /// A map is drawn once.
    private static let kept = { let all = NSCache<NSString, UIImage>(); all.countLimit = 40; return all }()
    private var name: NSString { "\(spot.latitude),\(spot.longitude)" as NSString }

    var body: some View {
        ChatLook.cards[0].overlay { if let picture = picture ?? Self.kept.object(forKey: name) { Image(uiImage: picture).resizable().scaledToFill() } }
            .overlay { Image(systemName: "mappin.circle.fill").font(.system(size: 34)).symbolRenderingMode(.palette).foregroundStyle(Look.onCream, Look.cream).shadow(radius: 4) }
            .clipped()
            .task(id: spot) {
                if let known = Self.kept.object(forKey: name) { return picture = known }
                let options = MKMapSnapshotter.Options()
                options.region = MKCoordinateRegion(center: CLLocationCoordinate2D(latitude: spot.latitude, longitude: spot.longitude), latitudinalMeters: 700, longitudinalMeters: 700)
                options.size = CGSize(width: 262, height: 150)
                options.traitCollection = UITraitCollection(userInterfaceStyle: .dark)
                picture = try? await MKMapSnapshotter(options: options).start().image
                if let picture { Self.kept.setObject(picture, forKey: name) }
            }
    }
}

struct GlassCircle: View {
    var title: String
    var icon: String
    var size = ChatLook.key
    var isMain = false
    /// With only the page behind it, the glass needs no tint.
    var isClear = false
    /// It lies on a glass surface and has none of its own.
    var isOnGlass = false
    var action: () -> Void
    @Environment(\.isEnabled) private var isEnabled

    var body: some View {
        let button = Button(action: action) {
            Image(systemName: icon).font(.system(size: size * 0.4, weight: .medium)).foregroundStyle(isMain ? Look.onCream : .white).opacity(isEnabled ? 1 : 0.4).frame(width: size, height: size)
                .background(isOnGlass ? ChatLook.onGlass : .clear, in: .circle).contentShape(.circle)
        }
        Group {
            if isOnGlass { button.buttonStyle(.press) } else {
                button.buttonStyle(.plain).glassEffect(isMain ? .regular.tint(ChatLook.accent).interactive() : isClear ? .regular.interactive() : ChatLook.glass.interactive(), in: .circle)
            }
        }
        .accessibilityLabel(title)
    }
}

/// What somebody does right now, as a small moving sign: dots that roll for words, a voice that swings, an arrow that rises.
struct DoingMark: View {
    var what: ChatDoing.What
    var size: CGFloat = 15
    @Environment(\.accessibilityReduceMotion) private var isCalm

    var body: some View {
        TimelineView(.animation(minimumInterval: 1 / 60, paused: isCalm)) { time in
            let now = isCalm ? 0.4 : time.date.timeIntervalSinceReferenceDate
            Canvas { canvas, room in
                switch what {
                case .typing: dots(canvas, room, now)
                case .recording, .voice: voice(canvas, room, now)
                case .photo, .video, .file: arrow(canvas, room, now)
                }
            }
        }
        .frame(width: size * 1.5, height: size).foregroundStyle(Look.cream).accessibilityHidden(true)
    }

    /// One after the other they hop and rest until the next round.
    private func dots(_ canvas: GraphicsContext, _ room: CGSize, _ now: Double) {
        let wide = size * 0.32, step = (room.width - wide) / 2
        for dot in 0 ..< 3 {
            let part = (now / 1.15 - Double(dot) * 0.13).truncatingRemainder(dividingBy: 1), hop = part < 0.45 ? sin(part / 0.45 * .pi) : 0
            let place = CGRect(x: CGFloat(dot) * step, y: (room.height - wide) / 2 + size * 0.12 - hop * size * 0.3, width: wide, height: wide)
            canvas.fill(Path(ellipseIn: place), with: .color(Look.cream.opacity(0.45 + 0.55 * hop)))
        }
    }
    private func voice(_ canvas: GraphicsContext, _ room: CGSize, _ now: Double) {
        let wide = size * 0.15, step = (room.width - wide) / 4
        for bar in 0 ..< 5 {
            let swing = abs(sin(now * (3.1 + Double(bar % 3) * 0.9) + Double(bar) * 1.7)), high = room.height * (0.24 + 0.72 * swing)
            canvas.fill(Path(roundedRect: CGRect(x: CGFloat(bar) * step, y: (room.height - high) / 2, width: wide, height: high), cornerRadius: wide / 2), with: .color(Look.cream.opacity(0.6 + 0.4 * swing)))
        }
    }
    /// In a ring that goes round, an arrow comes up from below and leaves at the top.
    private func arrow(_ canvas: GraphicsContext, _ room: CGSize, _ now: Double) {
        let line = max(1.4, size * 0.1), middle = CGPoint(x: room.width / 2, y: room.height / 2), round = min(room.width, room.height) / 2 - line / 2
        var ring = Path()
        ring.addArc(center: middle, radius: round, startAngle: .radians(now * 4), endAngle: .radians(now * 4 + 4.2), clockwise: false)
        canvas.stroke(ring, with: .color(Look.cream), style: StrokeStyle(lineWidth: line, lineCap: .round))
        let part = (now / 1.2).truncatingRemainder(dividingBy: 1), high = round * 0.5
        let y = middle.y + (isCalm ? 0 : (0.5 - part) * round * 1.1)
        var sign = Path()
        sign.move(to: CGPoint(x: middle.x, y: y + high)); sign.addLine(to: CGPoint(x: middle.x, y: y - high))
        sign.move(to: CGPoint(x: middle.x - high * 0.8, y: y - high * 0.2)); sign.addLine(to: CGPoint(x: middle.x, y: y - high)); sign.addLine(to: CGPoint(x: middle.x + high * 0.8, y: y - high * 0.2))
        canvas.stroke(sign, with: .color(Look.cream.opacity(isCalm ? 1 : sin(part * .pi))), style: StrokeStyle(lineWidth: line, lineCap: .round, lineJoin: .round))
    }
}

/// "Sara is typing" behind its sign, in place of what stands there otherwise.
struct DoingLine: View {
    var group: ChatDoing.Group
    var size: CGFloat = 15

    var body: some View {
        HStack(spacing: 7) {
            DoingMark(what: group.what, size: size * 0.95)
            Text(group.words.sided).font(.viola(size, .medium)).lineLimit(1).foregroundStyle(Look.cream)
        }.id(group.what).transition(.blurReplace)
    }
}

/// On a card in the list: the faces, the sign and the words in one small light field.
struct DoingPill: View {
    var group: ChatDoing.Group

    var body: some View {
        HStack(spacing: 8) {
            DoingFaces(people: group.people, size: 22)
            DoingLine(group: group)
        }
        .padding(.leading, 4).padding(.trailing, 13).frame(height: 30).background(Look.cream.opacity(0.13), in: .capsule)
        .accessibilityElement(children: .ignore).accessibilityLabel(group.words)
    }
}

/// At the end of the talk, where the message will come: a bubble with the sign in it.
struct DoingBubble: View {
    var group: ChatDoing.Group
    private var words: String? {
        switch group.what {
        case .typing: nil
        case .recording: "Recording"
        case .photo: "Photo"
        case .video: "Video"
        case .file: "File"
        case .voice: "Voice message"
        }
    }

    var body: some View {
        HStack(spacing: 11) {
            DoingFaces(people: group.people, size: 26)
            DoingMark(what: group.what, size: 20)
            if let words { Text(words).font(.viola(15, .medium)).foregroundStyle(ChatLook.soft) }
        }
        .padding(.leading, 9).padding(.trailing, 17).frame(height: 44).background(ChatLook.other).clipShape(BubbleShape())
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .ignore).accessibilityLabel(group.words)
    }
}

private struct DoingFaces: View {
    var people: [ChatPerson]
    var size: CGFloat
    var body: some View { HStack(spacing: -size * 0.32) { ForEach(people.prefix(3)) { Portrait(address: $0.photo, name: $0.name, size: size, ring: .clear) } } }
}

extension View {
    /// A tap beside the field takes the keyboard away. What lies under the finger still gets its tap.
    func tapHidesKeyboard(_ also: @escaping () -> Void = {}) -> some View {
        contentShape(.rect).simultaneousGesture(TapGesture().onEnded {
            UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
            also()
        })
    }
}
