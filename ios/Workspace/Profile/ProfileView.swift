import SwiftUI
import WorkspaceCore

struct ProfileView: View {
    @Environment(AppModel.self) private var app
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    @AppStorage(News.seenKey) private var seenNews = 0
    @State private var isAsking = false

    var body: some View {
        let access = person.access
        ScrollView {
            VStack(spacing: 10) {
                head
                GlassGroup("Account") {
                    GlassRow(icon: "person", title: "Personal Information") { navigator.open(.personal) }
                    GlassRow(icon: "lock", title: "Security") { navigator.open(.security) }
                    GlassRow(icon: "bell", title: "Notifications") { navigator.open(.alerts) }
                }
                GlassGroup("Activity") {
                    if access.canOpen(.storyArchive) || access.canOpen(.storySettings) { row(.storyArchive, "circle.dashed", "Stories") }
                    row(.screenTime, "hourglass", "Screen Time")
                    // One log: the page itself shows everybody to those who may see everybody.
                    row(.activityLog, "list.bullet.clipboard", "Activity log", count: access.isAdmin ? person.updates.value?.counts["activity-log"] ?? 0 : 0)
                }
                if access.isAdmin || access.canOpen(.announcements) {
                    GlassGroup("Workspace") {
                        if access.isAdmin {
                            row(.users, "person.2", "Users", count: person.waiting.value?.count ?? 0)
                            row(.roles, "shield", "Roles")
                        }
                        if access.canOpen(.announcements) { row(.announcements, "megaphone", "Announcements") }
                    }
                }
                GlassGroup("App") {
                    GlassRow(icon: "internaldrive", title: "Storage") { navigator.open(.storage) }
                    GlassRow(icon: "info.circle", title: "About Viola", count: seenNews < News.number ? 1 : 0) { navigator.open(.about) }
                }
                GlassGroup {
                    GlassRow(icon: "rectangle.portrait.and.arrow.right", title: "Log Out", tint: Color(hex: 0xFB7185)) { isAsking = true }
                        .confirmationDialog("Log out of Viola? Everything saved on this phone for your account is removed.", isPresented: $isAsking, titleVisibility: .visible) {
                            Button("Log Out", role: .destructive, action: app.signOut)
                        }
                }
                .padding(.top, 10)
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
                Portrait(address: account.avatarUrl, name: account.name, size: 104, ring: .clear).contentShape(.circle)
            }
            .buttonStyle(.press).accessibilityLabel("Change your photo")
            .padding(.top, 20)
            Words(account.name).font(.viola(24, .medium, .title1)).foregroundStyle(Look.cream).multilineTextAlignment(.center).padding(.top, 14)
            Words(account.jobTitle.flatMap { $0.isEmpty ? nil : $0 } ?? account.username.map { "@" + $0.trimmingCharacters(in: ["@"]) } ?? account.email).font(.note)
                .foregroundStyle(Look.quiet).padding(.top, 4)
        }
        .padding(.bottom, 10)
    }

    private func row(_ area: Area, _ icon: String, _ title: String, count: Int = 0) -> some View {
        GlassRow(icon: icon, title: title, count: count) { navigator.open(area) }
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
