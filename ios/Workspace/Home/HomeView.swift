import SwiftUI
import WorkspaceCore

struct HomeView: View {
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    @Environment(\.horizontalSizeClass) private var width
    @State private var task: WorkspaceTask?
    @State private var reminder: Reminder?
    @State private var watching: StoryStart?
    @Namespace private var circles

    var body: some View {
        ScrollViewReader { reader in
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 12) {
                    if let page = person.home.value {
                        cards(page)
                    } else if let problem = person.home.error {
                        Quiet(icon: "wifi.slash", title: "Home could not be loaded", words: problem, retry: person.home.refreshSoon).padding(.top, 60)
                    } else {
                        ProgressView().controlSize(.large).frame(maxWidth: .infinity, minHeight: 320)
                    }
                }
                .padding(.horizontal, width == .regular ? 32 : 16)
            }
            .refreshable { await person.refreshHome() }
            .onChange(of: navigator.reminderCalls) { withAnimation(.smooth(duration: 0.5)) { reader.scrollTo("reminders", anchor: .top) } }
            #if DEBUG
            .onChange(of: Demo.cards.homePart) { if let part = Demo.cards.homePart { reader.scrollTo(part, anchor: part == "numbers" ? .top : .bottom) } }
            #endif
            .overlay(alignment: .top) { NewStoriesPill(feed: person.home.value?.stories) { withAnimation(.smooth(duration: 0.5)) { reader.scrollTo("stories", anchor: .bottom) } } }
        }
        .appSheet(item: $task) { TaskSheet(task: $0) }
        .appSheet(item: $reminder) { ReminderSheet(reminder: $0) }
        .appCover(item: $watching) { start in
            // The finger that pulls a story down is the story's own. The system's would move the page a second time.
            StoryViewer(start: start).navigationTransition(.zoom(sourceID: start.person, in: circles)).interactiveDismissDisabled()
        }
    }

    @ViewBuilder private func cards(_ page: DashboardPage) -> some View {
        if let feed = page.stories, !feed.isEmpty { StoriesRow(feed: feed, circles: circles) { watching = $0 }.id("stories") }
        if let problem = person.home.error { OldNews(problem: problem) }
        if person.access.hasAttendance { AttendanceCard(attendance: person.attendance.value) }
        if let weather = person.weather.value { WeatherCards(weather: weather, isCovered: watching != nil || task != nil || reminder != nil) }
        NumberTiles(stats: page.stats).id("numbers")
        if width == .regular { HStack(alignment: .top, spacing: 12) { days(page) } } else { days(page) }
        reminders(page).id("reminders")
    }

    @ViewBuilder private func days(_ page: DashboardPage) -> some View {
        day("Yesterday", page.yesterdayTasks, "Nothing was planned yesterday.")
        day("Today", page.todayTasks, "Nothing planned for today.", isToday: true)
        day("Tomorrow", page.tomorrowTasks, "Nothing planned for tomorrow yet.")
    }

    private func day(_ title: String, _ tasks: [WorkspaceTask], _ emptyWords: String, isToday: Bool = false) -> some View {
        DayCard(title: title, tasks: tasks.inOrder(for: person.account), emptyWords: emptyWords, isToday: isToday, showsPeople: person.access.seesTeamDetails) {
            task = $0
        }
    }

    private func reminders(_ page: DashboardPage) -> some View {
        let list = page.calendarReminders.sorted { $0.at < $1.at }
        return Panel(padding: 14) {
            HStack {
                Text("Reminders").font(.viola(20, .semibold, .title3)).accessibilityAddTraits(.isHeader)
                Spacer()
                GoldCount(count: list.count)
            }
            VStack(spacing: 8) {
                if list.isEmpty { Text("No reminders.").font(.note).foregroundStyle(Look.quiet).frame(maxWidth: .infinity, minHeight: 44, alignment: .leading) }
                ForEach(list) { one in ReminderRow(reminder: one) { reminder = one } }
            }
            .padding(.top, 12)
        }
    }
}
