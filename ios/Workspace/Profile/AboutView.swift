import SwiftUI
import WorkspaceCore

/// What the newest version brought. After an update it stands in Notifications until it was opened once, and in About always.
///
/// For every release that people should hear of: raise `number` to its build number and write its lines anew. Android has the same in `News.kt`.
enum News {
    static let number = 207
    static let seenKey = "seen-news"
    static let lines: [(icon: String, title: String, words: String)] = [
        ("bubble.left.and.bubble.right", "Chats", "The team in one chat, and a group for every client."),
        ("plus", "More than words", "Send photos, videos, files, voice messages, places and checklists."),
        ("at", "Call somebody by name", "Write @ and choose a name. It rings for them, also in a muted chat."),
        ("magnifyingglass", "Search in messages", "The search in Chats finds words in all your chats."),
        ("sparkles", "Viola AI is in Chats", "Find it at the top of your chats, with a cleaner look."),
        ("bolt", "Faster", "Pages open sooner and scroll more smoothly.")
    ]
}

/// The version on this phone, what is new in it, and where to get help.
struct AboutView: View {
    @Environment(AppModel.self) private var app
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    @Environment(\.openURL) private var openURL
    @AppStorage(News.seenKey) private var seen = 0
    @State private var isAsking = false

    var body: some View {
        ScrollView {
            VStack(spacing: 10) {
                VStack(spacing: 6) {
                    ViolaLogo().fill(Look.cream).frame(width: 52, height: 52).frame(width: 104, height: 104).glassEffect(.regular, in: .circle).padding(.bottom, 10).accessibilityHidden(true)
                    Text("Viola Workspace").font(.viola(22, .medium, .title2)).foregroundStyle(Look.cream)
                    Text("Version \(Self.version)").font(.note).foregroundStyle(Look.quiet)
                }
                .padding(.top, 20).padding(.bottom, 14)

                GlassGroup {
                    GlassRow(icon: "arrow.triangle.2.circlepath", title: "Check for updates", isBusy: isAsking) { ask() }
                }

                GlassGroup("What’s new") {
                    ForEach(News.lines, id: \.title) { line in
                        HStack(alignment: .top, spacing: 14) {
                            Image(systemName: line.icon).font(.system(size: 17)).foregroundStyle(Look.cream).frame(width: 28).accessibilityHidden(true)
                            VStack(alignment: .leading, spacing: 3) {
                                Text(line.title).font(.viola(16, .medium, .headline))
                                Text(line.words).font(.note).foregroundStyle(Look.quiet)
                            }
                            Spacer(minLength: 0)
                        }
                        .padding(.horizontal, 18).padding(.vertical, 12).accessibilityElement(children: .combine)
                    }
                }

                GlassGroup("Help") {
                    if person.access.canOpen(.support) { GlassRow(icon: "bubble.left.and.bubble.right", title: "Support") { navigator.open(Place.support) } }
                    if person.access.canOpen(.feedback) { GlassRow(icon: "star", title: "Give feedback") { navigator.open(Place.feedback) } }
                    GlassRow(icon: "globe", title: "Open the website", leaves: true) { openURL(AppModel.site) }
                }
            }
            .padding(.horizontal, 20).padding(.vertical, 8).frame(maxWidth: 660).frame(maxWidth: .infinity)
        }
        .navigationTitle("About").navigationBarTitleDisplayMode(.inline)
        .onAppear { seen = News.number }
    }

    static var version: String {
        let info = Bundle.main.infoDictionary
        return "\(info?["CFBundleShortVersionString"] as? String ?? "") (\(info?["CFBundleVersion"] as? String ?? ""))"
    }

    private func ask() {
        guard !isAsking else { return }
        Task {
            isAsking = true
            // An old app gets the update card by itself.
            switch await app.askForUpdate() {
            case true?: break
            case false?: person.tell("Viola is up to date.")
            case nil: person.tell("Viola could not check for updates. Try again when you are online.", isProblem: true)
            }
            isAsking = false
        }
    }
}

/// Rows that belong together, on one sheet of glass with a thin line between them.
struct GlassGroup<Content: View>: View {
    private var title: String?
    private var content: Content

    init(_ title: String? = nil, @ViewBuilder content: () -> Content) {
        self.title = title
        self.content = content()
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            if let title { Text(title).font(.note).foregroundStyle(Look.quiet).padding(.horizontal, 18).padding(.top, 10).accessibilityAddTraits(.isHeader) }
            VStack(spacing: 0) {
                Group(subviews: content) { rows in
                    ForEach(rows) { row in
                        if row.id != rows.first?.id { Rectangle().fill(.white.opacity(0.08)).frame(height: 0.5).padding(.leading, 60) }
                        row
                    }
                }
            }
            .padding(.vertical, 4).frame(maxWidth: .infinity).clipShape(.rect(cornerRadius: 26)).glassEffect(.regular, in: .rect(cornerRadius: 26))
        }
    }
}

struct GlassRow: View {
    var icon: String
    var title: String
    var count = 0
    var tint: Color?
    /// It opens something outside the app.
    var leaves = false
    var isBusy = false
    var open: () -> Void

    var body: some View {
        Button(action: open) {
            HStack(spacing: 14) {
                Image(systemName: icon).font(.system(size: 17)).foregroundStyle(tint ?? Look.cream).frame(width: 28).accessibilityHidden(true)
                Text(title).font(.viola(16, .medium, .headline)).foregroundStyle(tint ?? .white).multilineTextAlignment(.leading)
                Spacer(minLength: 0)
                Unread(count: count)
                if isBusy {
                    ProgressView()
                } else if tint == nil {
                    Image(systemName: leaves ? "arrow.up.right" : "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Look.faint).accessibilityHidden(true)
                }
            }
            .padding(.horizontal, 18).frame(minHeight: 54).contentShape(.rect)
        }
        .buttonStyle(GlassRowStyle())
    }
}

private struct GlassRowStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.background(.white.opacity(configuration.isPressed ? 0.08 : 0)).animation(.smooth(duration: 0.15), value: configuration.isPressed)
            .sensoryFeedback(.impact(weight: .light), trigger: configuration.isPressed) { _, pressed in pressed }
    }
}
