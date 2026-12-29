import SwiftUI
import WorkspaceCore

struct ProfileView: View {
    @Environment(AppModel.self) private var app
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    @State private var isAsking = false

    var body: some View {
        let access = person.access
        ScrollView {
            VStack(spacing: 12) {
                head
                ProfileRow(icon: "person", title: "Personal Information", words: "Your name and contact details") { navigator.open(.personal) }
                ProfileRow(icon: "alarm", title: "Reminders", words: "History, status and who set them") { navigator.open(.myReminders) }
                if access.canOpen(.storyArchive) { row(.storyArchive, "clock.arrow.circlepath", "Stories archive", "Your old stories, only you can see them") }

                title("Account preferences")
                ProfileRow(icon: "globe", title: "Language", words: "English")
                ProfileRow(icon: "lock", title: "Security", words: "Account password") { navigator.open(.security) }
                ProfileRow(icon: "bell", title: "Notifications", words: "Device alerts and permissions") { navigator.open(.alerts) }

                title("Advanced Features")
                row(.activityLog, "clock", "Activity log", "Your workspace actions")
                row(.screenTime, "hourglass", "Screen Time", access.isAdmin || access.canOpen(.teamAttendance) ? "Team workspace screen time" : "Your workspace screen time")
                if access.canOpen(.announcements) { row(.announcements, "megaphone", "Announcements", "Manage workspace announcements") }
                if access.canOpen(.calendarSettings) { row(.calendarSettings, "calendar.badge.checkmark", "Calendar settings", "Work types, colours and rules") }

                if access.isAdmin {
                    title("Workspace administration")
                    row(.users, "person.2", "Users", "Manage workspace accounts", count: person.waiting.value?.count ?? 0)
                    row(.roles, "shield", "Roles", "Manage roles and permissions")
                    row(
                        .activityLog, "list.bullet.clipboard", "Activity log", "Review sign-ins and workspace activity", count: person.updates.value?.counts["activity-log"] ?? 0
                    )
                    row(.storySettings, "circle.dashed", "Stories", "Who can watch, post and manage stories")
                    row(.telegram, "paperplane", "Telegram", "Messages the workspace sends")
                    row(.seo, "globe", "SEO Viola", "Browser tab and link previews")
                }
                ProfileRow(icon: "internaldrive", title: "Storage", words: access.isAdmin ? "What fills this phone and the server" : "What this phone keeps") {
                    navigator.open(.storage)
                }
                ProfileRow(icon: "rectangle.portrait.and.arrow.right", title: "Log Out", words: nil, tint: Color(hex: 0xFB7185)) { isAsking = true }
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
            .padding(.top, 40)
            Words(account.name).font(.viola(24, .medium, .title1)).foregroundStyle(Look.cream).multilineTextAlignment(.center).padding(.top, 20)
            Words(account.jobTitle.flatMap { $0.isEmpty ? nil : $0 } ?? account.username.map { "@" + $0.trimmingCharacters(in: ["@"]) } ?? account.email).font(.note)
                .foregroundStyle(Look.quiet).padding(.top, 8)
        }
        .padding(.bottom, 18)
    }

    private func title(_ text: String) -> some View {
        Text(text).font(.strong).foregroundStyle(Look.quiet).frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 6).padding(.top, 18).accessibilityAddTraits(
            .isHeader)
    }

    private func row(_ area: Area, _ icon: String, _ title: String, _ words: String, count: Int = 0) -> some View {
        ProfileRow(icon: icon, title: title, words: words, count: count) { navigator.open(area) }
    }
}

/// One card of the profile: a round icon, a title with a line under it, and a switch where there is something to switch.
struct ProfileRow: View {
    var icon: String
    var title: String
    var words: String?
    var count = 0
    var tint: Color = .white
    var isOn: Binding<Bool>?
    var open: (() -> Void)?

    var body: some View {
        if let isOn {
            Toggle(isOn: isOn) { label }.tint(Color(hex: 0xC92E45)).padding(.trailing, 20).modifier(Card()).sensoryFeedback(.selection, trigger: isOn.wrappedValue)
        } else if let open {
            Button(action: open) { label.modifier(Card()) }.buttonStyle(.press)
        } else {
            label.modifier(Card()).accessibilityElement(children: .combine)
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
        func body(content: Content) -> some View { Panel(padding: 0) { content.padding(.trailing, 12) } }
    }
}
