import SwiftUI
import WorkspaceCore

/// Home, Calendar, Tools and Profile in the dock, and Viola AI in a circle of its own beside it.
struct ShellView: View {
    @Environment(AppModel.self) private var app
    @Environment(SignedIn.self) private var person
    @Environment(\.scenePhase) private var phase
    @State private var navigator = Navigator()

    var body: some View {
        TabView(selection: $navigator.tab) {
            Tab("Home", systemImage: "house", value: AppTab.home) { stack(.home) { HomeView() } }
            Tab("Calendar", systemImage: "calendar", value: AppTab.calendar) { stack(.calendar) { CalendarView() } }
                .badge(person.access.canOpen(.production) ? person.updates.value?.production ?? 0 : 0)
            Tab("Tools", systemImage: "square.grid.2x2", value: AppTab.tools) { stack(.tools) { ToolsView() } }
            Tab("Profile", systemImage: "person.crop.circle", value: AppTab.profile) { stack(.profile) { ProfileView() } }
            // The search role gives a tab the separate circle at the end of the dock.
            Tab(value: AppTab.assistant, role: .search) { stack(.assistant) { LaterView(title: "Viola AI") } } label: {
                Label { Text("Viola AI") } icon: { Image(.violaFace) }
            }
        }
        .tabBarMinimizeBehavior(.onScrollDown)
        .environment(navigator)
        .overlay(alignment: .top) { NoticeCard() }
        .sensoryFeedback(.selection, trigger: navigator.tab)
        .task(id: phase == .active) { if phase == .active { await person.follow() } }
        .onChange(of: app.waitingLink, initial: true) { followLink() }
    }

    private func stack(_ tab: AppTab, @ViewBuilder root: () -> some View) -> some View {
        NavigationStack(path: navigator.stack(tab)) {
            root()
                .background(Look.night)
                .navigationDestination(for: Place.self) { place in
                    Group {
                        switch place {
                        case .inbox: InboxView()
                        case .search: SearchView()
                        case .production: ProductionView()
                        case .clients: ClientsView()
                        case .client(let id): ClientView(id: id)
                        case .clientFiles(let id, let section): ClientFilesView(id: id, section: section)
                        case .clientProduction(let id, let month): ClientProductionView(id: id, month: month)
                        case .reports: ReportsView()
                        case .lateWork: LateWorkView()
                        case .later(let title): LaterView(title: title)
                        }
                    }
                    .background(Look.night)
                }
        }
    }

    private func followLink() {
        guard let destination = app.waitingLink else { return }
        app.waitingLink = nil
        let opened = navigator.follow(destination, person.access) { day in if let day { person.calendar.open(day) } }
        if !opened { person.tell("Your account cannot open this.", isProblem: true) }
    }
}

/// The search field and the bell at the top of Home and Tools.
struct TopItems: ToolbarContent {
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator

    var body: some ToolbarContent {
        ToolbarItem(placement: .topBarTrailing) {
            Button("Search", systemImage: "magnifyingglass") { navigator.open(.search) }
        }
        ToolbarSpacer(.fixed, placement: .topBarTrailing)
        ToolbarItem(placement: .topBarTrailing) {
            Button("Notifications", systemImage: "bell") { navigator.open(.inbox) }
                .badge(person.inbox.value?.unreadCount ?? 0)
        }
    }
}

/// One short line on what just happened.
struct NoticeCard: View {
    @Environment(SignedIn.self) private var person

    var body: some View {
        ZStack {
            if let notice = person.notice {
                HStack(spacing: 10) {
                    Image(systemName: notice.isProblem ? "exclamationmark.triangle.fill" : "checkmark.circle.fill").foregroundStyle(notice.isProblem ? Look.late : Look.done)
                    Words(notice.text).font(.strong)
                }
                .padding(.horizontal, 18).padding(.vertical, 14).glassEffect(.regular, in: .capsule).padding(.horizontal, 20)
                .transition(.move(edge: .top).combined(with: .opacity))
                .onTapGesture { person.dismiss(notice) }
                .task(id: notice.id) {
                    AccessibilityNotification.Announcement(notice.text).post()
                    try? await Task.sleep(for: .seconds(notice.isProblem ? 6 : 3))
                    if !Task.isCancelled { person.dismiss(notice) }
                }
            }
        }
        .animation(.smooth(duration: 0.3), value: person.notice)
        .sensoryFeedback(trigger: person.notice) { _, now in now.map { $0.isProblem ? .error : .success } }
    }
}

/// Stands in for a screen that is still being built.
struct LaterView: View {
    var title: String

    var body: some View {
        Quiet(icon: "hammer", title: "This part is being built", words: "It comes to the app in one of the next test versions.")
            .navigationTitle(title).navigationBarTitleDisplayMode(.inline)
    }
}
