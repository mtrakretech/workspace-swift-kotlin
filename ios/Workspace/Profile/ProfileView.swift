import SwiftUI
import WorkspaceCore

struct ProfileView: View {
    @Environment(AppModel.self) private var app
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    @State private var isAsking = false

    private static let own: [(area: Area, title: String, icon: String)] = [
        (.activityLog, "Activity log", "waveform.path.ecg"), (.screenTime, "Screen time", "iphone"), (.storyArchive, "Stories archive", "archivebox"),
    ]
    private static let running: [(area: Area, title: String, icon: String)] = [
        (.users, "Users", "person.2"), (.roles, "Roles", "shield"), (.announcements, "Announcements", "megaphone"), (.storySettings, "Stories settings", "sparkles"),
        (.calendarSettings, "Calendar settings", "calendar"), (.telegram, "Telegram", "paperplane"), (.seo, "SEO", "globe"), (.storage, "Storage", "internaldrive"),
    ]

    var body: some View {
        let account = person.account
        List {
            Section {
                VStack(spacing: 14) {
                    Portrait(address: account.avatarUrl, name: account.name, size: 108, ring: Look.cream)
                    VStack(spacing: 4) {
                        Words(account.name).font(.heading).multilineTextAlignment(.center)
                        Words(account.jobTitle.flatMap { $0.isEmpty ? nil : $0 } ?? account.email).font(.note).foregroundStyle(Look.quiet)
                    }
                    if !account.roles.isEmpty {
                        Text(account.roles.map { $0.replacingOccurrences(of: "-", with: " ").capitalized }.joined(separator: " · ")).font(.small).foregroundStyle(Look.cream)
                            .multilineTextAlignment(.center).padding(.horizontal, 14).padding(.vertical, 7).background(Look.cream.opacity(0.1), in: .capsule)
                    }
                }
                .frame(maxWidth: .infinity).listRowBackground(Color.clear)
            }
            rows(nil, Self.own)
            rows("Running the workspace", Self.running)
            Section {
                Button("Sign out", systemImage: "rectangle.portrait.and.arrow.right", role: .destructive) { isAsking = true }.font(.text).foregroundStyle(Look.late)
                    .confirmationDialog("Sign out? Everything saved on this phone for your account is removed.", isPresented: $isAsking, titleVisibility: .visible) {
                        Button("Sign out", role: .destructive, action: app.signOut)
                    }
            } footer: {
                Text("Viola \(Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "") (\(Bundle.main.infoDictionary?["CFBundleVersion"] as? String ?? ""))").font(.small).foregroundStyle(Look.faint)
            }
            .listRowBackground(Look.raised)
        }
        .scrollContentBackground(.hidden).listSectionSpacing(18)
    }

    @ViewBuilder private func rows(_ title: String?, _ all: [(area: Area, title: String, icon: String)]) -> some View {
        let shown = all.filter { person.access.canOpen($0.area) }
        if !shown.isEmpty {
            Section {
                ForEach(shown, id: \.area) { one in
                    Button { navigator.open(one.area, person.access) } label: {
                        HStack(spacing: 14) {
                            Image(systemName: one.icon).foregroundStyle(Look.cream).frame(width: 26)
                            Text(one.title).font(.text).foregroundStyle(.white)
                            Spacer()
                            Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Look.faint)
                        }
                        .frame(minHeight: 36).contentShape(.rect)
                    }
                }
            } header: {
                if let title { Text(title).font(.note) }
            }
            .listRowBackground(Look.raised)
        }
    }
}
