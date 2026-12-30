import SwiftUI
import WorkspaceCore

/// Your own stories after they ended. Nobody else sees them, and they can be shown again.
struct StoryArchiveView: View {
    @Environment(SignedIn.self) private var person
    @State private var page: StoryArchive?
    @State private var stories: [Story] = []
    @State private var problem: String?
    @State private var isLoading = false
    @State private var start: StoryStart?
    @Namespace private var tiles

    var body: some View {
        ScrollView {
            if let problem, stories.isEmpty {
                Quiet(icon: "wifi.slash", title: "Your archive could not be loaded", words: problem) { Task { await load(fresh: true) } }
            } else if page == nil {
                ProgressView().controlSize(.large).frame(maxWidth: .infinity, minHeight: 260)
            } else if stories.isEmpty {
                Quiet(icon: "clock.arrow.circlepath", title: "Nothing here yet", words: "Your stories come here when they end. Only you can see them.").padding(.top, 60)
            }
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 104), spacing: 4)], spacing: 4) {
                ForEach(stories) { story in
                    Button {
                        open(story)
                    } label: {
                        tile(story)
                    }.buttonStyle(.press)
                        .onAppear { if story.id == stories.last?.id, page?.more == true { Task { await load() } } }
                }
            }
            .padding(.horizontal, 12).padding(.vertical, 8).frame(maxWidth: 900).frame(maxWidth: .infinity)
        }
        .refreshable { await load(fresh: true) }
        .task { if page == nil { await load(fresh: true) } }
        .navigationTitle("Stories").navigationBarTitleDisplayMode(.inline)
        .appCover(item: $start, onDismiss: { Task { await load(fresh: true) } }) { start in
            StoryViewer(start: start).navigationTransition(.zoom(sourceID: start.story ?? 0, in: tiles)).interactiveDismissDisabled()
        }
    }

    private func tile(_ story: Story) -> some View {
        StoryBack(story: story).aspectRatio(9 / 16, contentMode: .fit)
            .overlay { if story.kind == .text { Words(story.caption ?? "").font(.small).multilineTextAlignment(.center).lineLimit(6).padding(8) } }
            .overlay(alignment: .bottomLeading) {
                VStack(alignment: .leading, spacing: 2) {
                    if let at = story.created { Text(Clock.shortDay(at)).font(.small) }
                    Label("\(story.views)", systemImage: "eye").labelStyle(TightLabel()).font(.small)
                }
                .shadow(radius: 4).padding(8)
            }
            .overlay(alignment: .topTrailing) { if story.kind == .video { Image(systemName: "play.fill").font(.system(size: 12)).padding(8) } }
            .foregroundStyle(.white).background(Color(hex: 0x18181B)).clipShape(.rect(cornerRadius: 12))
            .matchedTransitionSource(id: story.id, in: tiles) { $0.clipShape(.rect(cornerRadius: 12)) }
            .accessibilityElement(children: .combine)
    }

    private func open(_ story: Story) {
        guard let page, let feed = StoryFeed.archive(page, stories: stories.reversed()), let mine = feed.people.first else { return }
        start = StoryStart(feed: feed, person: mine.id, story: story.id, isArchive: true)
    }

    private func load(fresh: Bool = false) async {
        guard !isLoading else { return }
        isLoading = true
        defer { isLoading = false }
        do {
            let next = try await person.workspace.storyArchive(before: fresh ? nil : stories.last?.id)
            let known = fresh ? [] : Set(stories.map(\.id))
            (page, stories, problem) = (next, (fresh ? [] : stories) + next.stories.filter { !known.contains($0.id) }, nil)
        } catch { problem = error.localizedDescription }
    }
}

/// Everything about stories in one place: the person's own old ones, and the rules for those who set them.
struct StoriesView: View {
    enum Part: String, CaseIterable { case archive = "Archive", settings = "Settings" }
    @State var part = Part.archive
    @Environment(SignedIn.self) private var person

    var body: some View {
        let access = person.access, parts = Part.allCases.filter { access.canOpen($0 == .archive ? .storyArchive : .storySettings) }
        Group {
            if (parts.contains(part) ? part : parts.first) == .settings { StorySettingsView() } else { StoryArchiveView() }
        }
        .safeAreaInset(edge: .top, spacing: 0) {
            if parts.count > 1 { Choices(all: parts.map { ($0, $0.rawValue) }, chosen: $part).padding(.horizontal, 16).padding(.vertical, 8) }
        }
    }
}
