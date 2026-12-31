import SwiftUI
import WorkspaceCore

/// Home, Calendar, Tools and Profile in the dock, and the chats in a circle of its own beside it.
struct ShellView: View {
    @Environment(AppModel.self) private var app
    @Environment(SignedIn.self) private var person
    @Environment(\.scenePhase) private var phase
    @State private var navigator = Navigator()
    @State private var isWriting = false

    var body: some View {
        TabView(selection: $navigator.tab) {
            ForEach(AppTab.allCases, id: \.self) { tab in
                Tab(value: tab) {
                    stack(tab).toolbarVisibility(.hidden, for: .tabBar)
                }
            }
        }
        .overlay {
            if navigator.isMenuOpen { Color.black.opacity(0.001).ignoresSafeArea().onTapGesture { navigator.isMenuOpen = false }.accessibilityLabel("Close the menu") }
        }
        .overlay {
            if navigator.isSearching {
                Color.black.opacity(0.45).ignoresSafeArea().onTapGesture(perform: navigator.closeSearch).transition(.opacity).accessibilityHidden(true)
            }
        }
        .overlay(alignment: .top) { if hasTopBar || navigator.isSearching { TopBar().transition(.move(edge: .top).combined(with: .opacity)) } }
        .overlay(alignment: .bottom) { if hasDock { Dock().transition(.move(edge: .bottom).combined(with: .opacity)) } }
        .animation(.smooth(duration: 0.28), value: hasTopBar)
        .animation(.smooth(duration: 0.28), value: hasDock)
        .animation(.smooth(duration: 0.28), value: navigator.isSearching)
        .environment(navigator)
        .overlay(alignment: .top) { NoticeCard() }
        .overlay { AlertsInvite() }
        .appCover(item: Bindable(person.poster).start) { StoryMaker(start: $0) }
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillShowNotification)) { _ in isWriting = true }
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillHideNotification)) { _ in isWriting = false }
        .task(id: phase == .active) { if phase == .active { await person.follow() } }
        .onChange(of: app.waitingLink, initial: true) { followLink() }
        .onChange(of: navigator.tab) { navigator.grow() }
        #if DEBUG
        .onAppear { Demo.time("screens are there, Home has data: \(person.home.value != nil)") }
        .task { await Demo.tour(navigator, app) }
        .overlay(alignment: .center) { if Demo.cards.isShown { DemoCards() } }
        .background { Color.clear.appCover(item: Bindable(Demo.cards).story) { StoryViewer(start: $0) } }
        .background {
            Color.clear.appSheet(isPresented: Bindable(Demo.cards).isFiltering) { if let page = person.calendar.page(.now)?.value { FilterSheet(page: page, what: .clients) } }
        }
        #endif
    }

    private var top: Place? { navigator.stacks[navigator.tab]?.last }
    private var hasTopBar: Bool { top == nil && navigator.tab != .chats }
    private var hasDock: Bool {
        switch top {
        case .space, .talk, .violaAI, .chat, .chatInfo: return false  // A board needs the whole screen, and a conversation its lower edge for writing.
        case nil where navigator.isChoosingChats: return false
        default: return !isWriting && !navigator.isSearching
        }
    }

    @ViewBuilder private func root(_ tab: AppTab) -> some View {
        switch tab {
        case .home: HomeView()
        case .calendar: CalendarView()
        case .tools: ToolsView()
        case .profile: ProfileView()
        case .chats: ChatsView()
        }
    }

    private func stack(_ tab: AppTab) -> some View {
        NavigationStack(path: navigator.stack(tab)) {
            Group { if tab == .chats { root(tab) } else { root(tab).page(hasTopBar: true) } }
                .navigationDestination(for: Place.self) { place in
                    Group {
                        switch place {
                        case .inbox: InboxView()
                        case .production: ProductionView()
                        case .clients: ClientsView()
                        case .client(let id): ClientView(id: id)
                        case .clientFiles(let id, let section): ClientFilesView(id: id, section: section)
                        case .clientProduction(let id, let month): ClientProductionView(id: id, month: month)
                        case .reports: ReportsView()
                        case .lateWork: LateWorkView()
                        case .personal: PersonalView()
                        case .security: SecurityView()
                        case .myReminders: MyRemindersView()
                        case .alerts: AlertsView()
                        case .alertSounds: AlertSoundsView()
                        case .storyArchive: StoriesView()
                        case .screenTime: ScreenTimeView()
                        case .activityLog: ActivityLogView()
                        case .workTime: WorkTimeView()
                        case .clock: ClockView()
                        case .workTotals: WorkTotalsView()
                        case .talk: TalkView()
                        case .passwords: PasswordsView()
                        case .support: SupportView()
                        case .supportTalk(let id): SupportTalkView(id: id)
                        case .feedback: FeedbackView()
                        case .services: ServicesView()
                        case .packages: PackagesView()
                        case .notes: NotesView()
                        case .note(let id): NoteView(id: id)
                        case .inspiration: InspirationView()
                        case .ideas(let category): IdeasView(category: category)
                        case .logoBriefs: LogoBriefsView()
                        case .logoBrief(let id): LogoBriefView(id: id)
                        case .logoForm: LogoFormView()
                        case .logoLinks: FormLinksView()
                        case .socialBriefs: SocialBriefsView()
                        case .socialBrief(let id): SocialBriefView(id: id)
                        case .socialForm: SocialFormView()
                        case .sponsor: SponsorView()
                        case .campaign(let id, let days): CampaignView(id: id, days: days)
                        case .sponsorSettings: SponsorSettingsView()
                        case .monthlyReport: MonthlyReportView()
                        case .reportClient(let id): ReportClientView(id: id)
                        case .members: MembersView()
                        case .mailSettings: MailSettingsView()
                        case .roles: RolesView()
                        case .announcements: AnnouncementsView()
                        case .dailyMessages: DailyMessagesView()
                        case .reminderText: ReminderTextView()
                        case .storySettings: StoriesView(part: .settings)
                        case .siteWords: SiteWordsView()
                        case .storage: StorageView()
                        case .about: AboutView()
                        case .violaAI: AssistantView()
                        case .chat(let id): ChatRoomView(id: id).id(id)
                        case .chatInfo(let id): ChatInfoView(id: id)
                        case .spaces: SpacesView()
                        case .space(let id, let name): BoardView(id: id, name: name).id(id)
                        case .assistantNotes: AssistantNotesView()
                        case .assistantRules: AssistantRulesView()
                        case .assistantKeys: AssistantKeysView()
                        case .assistantAdmin: AssistantAdminView()
                        case .assistantPart(let part): AssistantPartView(part: part)
                        case .telegram: TelegramView()
                        case .calendarSettings: CalendarSettingsView()
                        case .fontStudio: FontStudioView()
                        case .branding: BrandingView()
                        case .presentation(let id): PresentationView(id: id)
                        case .bioPages: BioPagesView()
                        case .bioPage(let slug): BioEditorView(slug: slug)
                        }
                    }
                    .modifier(PlacePage(place: place))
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

/// A conversation draws its own bars and reaches from edge to edge. Every other screen is a page.
private struct PlacePage: ViewModifier {
    var place: Place
    func body(content: Content) -> some View {
        switch place {
        case .chat, .chatInfo, .violaAI: content
        case .talk: content.page(hasDock: false)
        default: content.page()
        }
    }
}
