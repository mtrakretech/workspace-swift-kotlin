import SwiftUI
import WorkspaceCore

/// Which circle was pressed, and with which stories the player starts.
struct StoryStart: Identifiable {
    var feed: StoryFeed
    var person: Int
    var story: Int?
    /// Your own expired stories. Nothing is counted there and nobody can answer.
    var isArchive = false
    var id: String { "\(person)-\(story ?? 0)" }
}

/// The circles at the top of Home: your own story first, then the people with something new.
struct StoriesRow: View {
    var feed: StoryFeed
    /// A story grows out of its circle here, and goes back into it.
    var circles: Namespace.ID
    var open: (StoryStart) -> Void
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator

    var body: some View {
        ScrollView(.horizontal) {
            HStack(alignment: .top, spacing: 4) {
                if feed.can.post || feed.mine != nil { own }
                ForEach(feed.others) { one in
                    circle(one.name, one.avatar, one, caption: one.name.split(separator: " ").first.map(String.init) ?? one.name) { open(StoryStart(feed: feed, person: one.id)) }
                        .accessibilityLabel("\(one.name), \(one.stories.count) \(one.stories.count == 1 ? "story" : "stories")\(one.hasNew ? ", new" : ", seen")")
                }
            }
            .padding(.horizontal, 2).padding(.vertical, 4)
        }
        .scrollIndicators(.hidden).scrollClipDisabled()
        .onScrollVisibilityChange(threshold: 0.25) { navigator.areStoriesSeen = $0 }
        .task(id: feed.others.first?.id) {
            for one in feed.others.prefix(4) where one.hasNew && one.stories.indices.contains(one.firstNew) {
                if Task.isCancelled { return }
                if let path = one.stories[one.firstNew].still { _ = await StoryCache.picture(path) }
            }
        }
        // While a new video is being prepared, the row asks for it itself.
        .task(id: feed.hasPreparing) {
            while feed.hasPreparing, !Task.isCancelled {
                try? await Task.sleep(for: .seconds(6))
                guard !Task.isCancelled, let fresh = try? await person.workspace.stories() else { continue }
                person.home.change { $0.stories = fresh }
            }
        }
    }

    private var own: some View {
        let mine = feed.mine
        let isPreparing = mine?.stories.contains { $0.status == .preparing } ?? false
        return circle(feed.me.name, feed.me.avatar, mine, caption: person.poster.progress != nil ? "Posting…" : isPreparing ? "Preparing…" : "Your story") {
            if let mine { open(StoryStart(feed: feed, person: mine.id)) } else { person.poster.open(feed) }
        }
        .overlay(alignment: .top) {
            if let progress = person.poster.progress {
                ZStack {
                    Circle().stroke(Look.night, lineWidth: 6); Circle().stroke(Color(hex: 0x3F3F46), lineWidth: 3);
                    Circle().trim(from: 0, to: max(0.03, progress)).stroke(
                        Color(server: feed.settings.ringNew.first ?? "") ?? Look.cream, style: StrokeStyle(lineWidth: 3, lineCap: .round)
                    ).rotationEffect(.degrees(-90))
                }
                .frame(width: 73, height: 73).padding(.top, 1.5).animation(.smooth, value: progress).allowsHitTesting(false)
            }
        }
        .overlay(alignment: .topTrailing) { Unread(count: mine?.unread ?? 0) }
        .overlay(alignment: .top) {
            if feed.can.post, person.poster.progress == nil {
                Button {
                    person.poster.open(feed)
                } label: {
                    Image(systemName: "plus").font(.system(size: 11, weight: .heavy)).foregroundStyle(.black).frame(width: 22, height: 22).background(.white, in: .circle)
                        .overlay { Circle().stroke(Look.night, lineWidth: 2) }.frame(width: 40, height: 40).contentShape(.circle)
                }
                .buttonStyle(.plain).offset(x: 26, y: 45).accessibilityLabel("Add a story")
            }
        }
    }

    private func circle(_ name: String, _ avatar: String?, _ one: StoryPerson?, caption: String, press: @escaping () -> Void) -> some View {
        Button(action: press) {
            VStack(spacing: 6) {
                ZStack {
                    if let one { StoryRing(colors: feed.ring(one), isWatched: one.hasReady, hasFailed: one.hasFailed) }
                    Portrait(address: avatar, name: name, size: 66, ring: .clear)
                }
                .frame(width: 76, height: 76)
                .matchedTransitionSource(id: one?.id ?? 0, in: circles) { $0.clipShape(.rect(cornerRadius: 38)) }
                Words(caption).font(.small).foregroundStyle(.white).lineLimit(1)
            }
            .frame(width: 84).contentShape(.rect)
        }
        .buttonStyle(.press)
    }
}

/// Coloured while something is new, one quiet line once everything is watched.
struct StoryRing: View {
    var colors: [String]?
    var isWatched: Bool
    var hasFailed = false

    var body: some View {
        if hasFailed {
            Circle().strokeBorder(Color(hex: 0xEF4444), lineWidth: 2.5)
        } else if let colors {
            Circle().strokeBorder(LinearGradient(colors: colors.compactMap(Color.init(server:)), startPoint: .bottomLeading, endPoint: .topTrailing), lineWidth: 2.5)
        } else if isWatched {
            Circle().strokeBorder(Color(hex: 0x6F6F79), lineWidth: 1.5)
        }
    }
}

/// Further down the page: who has something new. It leads back up to the circles.
struct NewStoriesPill: View {
    var feed: StoryFeed?
    var goUp: () -> Void
    @Environment(Navigator.self) private var navigator

    var body: some View {
        let people = feed?.others.filter(\.hasNew) ?? []
        ZStack {
            if !navigator.areStoriesSeen, !people.isEmpty {
                Button(action: goUp) {
                    HStack(spacing: 7) {
                        Image(systemName: "arrow.up").font(.system(size: 13, weight: .bold))
                        Faces(people: people.map { ($0.name, $0.avatar) }, size: 26, most: 3)
                    }
                    .foregroundStyle(.white).padding(.leading, 12).padding(.trailing, 6).frame(height: 38)
                }
                .buttonStyle(.plain).glassEffect(.regular.interactive(), in: .capsule).padding(.top, 8)
                .transition(.move(edge: .top).combined(with: .opacity))
                .accessibilityLabel("New stories from \(people.map(\.name).joined(separator: ", ")). Go up")
            }
        }
        .animation(.snappy(duration: 0.3), value: navigator.areStoriesSeen)
    }
}
