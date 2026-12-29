import SwiftUI
import WorkspaceCore

struct ProfileView: View {
    @Environment(AppModel.self) private var app
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    @Environment(\.isWinter) private var isWinter
    @AppStorage(Winter.key) private var hasSnow = true
    @State private var isAsking = false
    private var music: WinterMusic { .shared }

    var body: some View {
        let access = person.access
        ScrollView {
            VStack(spacing: 12) {
                head
                if Winter.isSeason() { winter }
                ProfileRow(icon: "person", title: "Personal Information", words: "Your name and contact details", place: 2) { navigator.open(.personal) }
                ProfileRow(icon: "alarm", title: "Reminders", words: "History, status and who set them", place: 0) { navigator.open(.myReminders) }
                if access.canOpen(.storyArchive) { row(.storyArchive, "clock.arrow.circlepath", "Stories archive", "Your old stories, only you can see them", 1) }

                title("Account preferences")
                ProfileRow(icon: "globe", title: "Language", words: "English", place: 2)
                ProfileRow(icon: "lock", title: "Security", words: "Account password", place: 1) { navigator.open(.security) }
                ProfileRow(icon: "bell", title: "Notifications", words: "Device alerts and permissions", place: 0) { navigator.open(.alerts) }

                title("Advanced Features")
                row(.activityLog, "clock", "Activity log", "Your workspace actions", 1)
                row(.screenTime, "hourglass", "Screen Time", access.isAdmin || access.canOpen(.teamAttendance) ? "Team workspace screen time" : "Your workspace screen time", 2)
                if access.canOpen(.announcements) { row(.announcements, "megaphone", "Announcements", "Manage workspace announcements", 0) }
                if access.canOpen(.calendarSettings) { row(.calendarSettings, "calendar.badge.checkmark", "Calendar settings", "Work types, colours and rules", 1) }

                if access.isAdmin {
                    title("Workspace administration")
                    row(.users, "person.2", "Users", "Manage workspace accounts", 2, count: person.waiting.value?.count ?? 0)
                    row(.roles, "shield", "Roles", "Manage roles and permissions", 1)
                    row(
                        .activityLog, "list.bullet.clipboard", "Activity log", "Review sign-ins and workspace activity", 0, count: person.updates.value?.counts["activity-log"] ?? 0
                    )
                    row(.storySettings, "circle.dashed", "Stories", "Who can watch, post and manage stories", 1)
                    row(.telegram, "paperplane", "Telegram", "Messages the workspace sends", 2)
                    row(.seo, "globe", "SEO Viola", "Browser tab and link previews", 0)
                }
                ProfileRow(icon: "internaldrive", title: "Storage", words: access.isAdmin ? "What fills this phone and the server" : "What this phone keeps", place: 1) {
                    navigator.open(.storage)
                }
                ProfileRow(icon: "rectangle.portrait.and.arrow.right", title: "Log Out", words: nil, place: 2, tint: Color(hex: 0xFB7185)) { isAsking = true }
                    .confirmationDialog("Log out of Viola? Everything saved on this phone for your account is removed.", isPresented: $isAsking, titleVisibility: .visible) {
                        Button("Log Out", role: .destructive, action: app.signOut)
                    }
                    .padding(.top, 8)
                Text("Viola \(Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "") (\(Bundle.main.infoDictionary?["CFBundleVersion"] as? String ?? ""))")
                    .font(.small).foregroundStyle(Look.faint).padding(.vertical, 8)
            }
            .padding(.horizontal, 20).padding(.vertical, 8).frame(maxWidth: 660).frame(maxWidth: .infinity)
        }
        .refreshable { await person.refreshAll() }
        .navigationTitle("Profile")
    }

    private var head: some View {
        let account = person.account
        return VStack(spacing: 0) {
            Button {
                navigator.open(.personal)
            } label: {
                Portrait(address: account.avatarUrl, name: account.name, size: 128, ring: .clear)
                    .overlay(alignment: .bottom) {
                        Image(systemName: "pencil").font(.system(size: 15, weight: .medium)).foregroundStyle(.white).frame(maxWidth: .infinity).frame(height: 32).background(
                            .black.opacity(0.45))
                    }
                    .clipShape(.circle)
            }
            .buttonStyle(.press).accessibilityLabel("Change your photo")
            .overlay(alignment: .top) {
                if isWinter { SitePicture(path: "/seasonal/santa-hat.webp", side: 140).frame(width: 140, height: 80).rotationEffect(.degrees(-8)).offset(x: -4, y: -44) }
            }
            .padding(.top, 40)
            Words(account.name).font(.viola(24, .medium, .title1)).foregroundStyle(Look.cream).multilineTextAlignment(.center).padding(.top, 20)
            Words(account.jobTitle.flatMap { $0.isEmpty ? nil : $0 } ?? account.username.map { "@" + $0.trimmingCharacters(in: ["@"]) } ?? account.email).font(.note)
                .foregroundStyle(Look.quiet).padding(.top, 8)
        }
        .padding(.bottom, 18)
    }

    @ViewBuilder private var winter: some View {
        ProfileRow(
            icon: "snowflake", title: "Snow Mode", words: "Winter appearance on this device", place: nil,
            isOn: Binding {
                hasSnow
            } set: { isOn in
                withAnimation(.smooth(duration: 0.4)) { hasSnow = isOn }
                if !isOn { Task { await music.turn(false) } }
            })
        ProfileRow(
            icon: "music.note", title: "Winter Music", words: musicWords, place: nil,
            isOn: Binding {
                music.state == .playing || music.state == .starting
            } set: { isOn in
                Task { await music.turn(isOn) }
            }
        )
        .disabled(!hasSnow).opacity(hasSnow ? 1 : 0.55)
    }

    private var musicWords: String {
        if !hasSnow { return "Turn on Snow Mode to play" }
        return switch music.state {
        case .off: "Soft winter bells · tap to play"
        case .starting: "Starting music…"
        case .playing: "Playing softly · tap to turn off"
        case .failed: "Music could not start · tap to retry"
        }
    }

    private func title(_ text: String) -> some View {
        Text(text).font(.strong).foregroundStyle(Look.quiet).frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 6).padding(.top, 18).accessibilityAddTraits(
            .isHeader)
    }

    private func row(_ area: Area, _ icon: String, _ title: String, _ words: String, _ place: Int, count: Int = 0) -> some View {
        ProfileRow(icon: icon, title: title, words: words, place: place, count: count) { navigator.open(area) }
    }
}

/// One card of the profile: a round icon, a title with a line under it, and a switch where there is something to switch.
struct ProfileRow: View {
    var icon: String
    var title: String
    var words: String?
    /// Which share of snow it carries, see ``SnowCaps``.
    var place: Int?
    var count = 0
    var tint: Color = .white
    var isOn: Binding<Bool>?
    var open: (() -> Void)?

    var body: some View {
        if let isOn {
            Toggle(isOn: isOn) { label }.tint(Color(hex: 0xC92E45)).padding(.trailing, 20).modifier(Card(place: place)).sensoryFeedback(.selection, trigger: isOn.wrappedValue)
        } else if let open {
            Button(action: open) { label.modifier(Card(place: place)) }.buttonStyle(.press)
        } else {
            label.modifier(Card(place: place)).accessibilityElement(children: .combine)
        }
    }

    private var label: some View {
        HStack(spacing: 16) {
            Image(systemName: icon).font(.system(size: 18)).foregroundStyle(tint).frame(width: 44, height: 44).background(.white.opacity(0.05), in: .circle).overlay {
                Circle().strokeBorder(.white.opacity(0.18))
            }
            VStack(alignment: .leading, spacing: 4) {
                Text(title).font(.viola(16, .medium, .headline)).foregroundStyle(tint)
                if let words { Text(words).font(.viola(12, .regular, .caption1)).foregroundStyle(Look.quiet).multilineTextAlignment(.leading) }
            }
            Spacer(minLength: 0)
            Unread(count: count)
        }
        .padding(.leading, 20).padding(.vertical, 22)
    }

    private struct Card: ViewModifier {
        var place: Int?
        func body(content: Content) -> some View { Panel(padding: 0, snow: place) { content.padding(.trailing, 12) } }
    }
}
