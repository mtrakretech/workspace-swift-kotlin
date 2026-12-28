import SwiftUI
import WorkspaceCore

enum HomeDay: String, CaseIterable, Hashable {
    case yesterday = "Yesterday", today = "Today", tomorrow = "Tomorrow"

    func tasks(_ page: DashboardPage) -> [WorkspaceTask] {
        switch self {
        case .yesterday: page.yesterdayTasks
        case .today: page.todayTasks
        case .tomorrow: page.tomorrowTasks
        }
    }

    var emptyWords: String {
        switch self {
        case .yesterday: "Nothing was planned yesterday."
        case .today: "Nothing planned for today."
        case .tomorrow: "Nothing planned for tomorrow yet."
        }
    }
}

struct HomeView: View {
    @Environment(SignedIn.self) private var person
    @Environment(\.horizontalSizeClass) private var width
    @State private var day = HomeDay.today
    @State private var task: WorkspaceTask?
    @State private var reminder: Reminder?

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 14) {
                TimelineView(.periodic(from: .now, by: 15)) { Hello(name: person.account.name, now: $0.date) }
                if let page = person.home.value {
                    if let problem = person.home.error { OldNews(problem: problem) }
                    if person.access.hasAttendance { AttendanceCard(attendance: person.attendance.value) }
                    if let weather = person.weather.value { WeatherCard(weather: weather) }
                    HStack(spacing: 12) {
                        Stat(name: "Designs", done: page.stats.designsDone, all: page.stats.designsToday, color: Look.design)
                        Stat(name: "Reels", done: page.stats.reelsDone, all: page.stats.reelsToday, color: Look.reel)
                    }
                    reminders(page)
                    if width == .regular { threeDays(page) } else { oneDay(page) }
                } else if let problem = person.home.error {
                    Quiet(icon: "wifi.slash", title: "Home could not be loaded", words: problem, retry: person.home.refreshSoon)
                } else {
                    ProgressView().controlSize(.large).frame(maxWidth: .infinity, minHeight: 260)
                }
            }
            .padding(.horizontal, width == .regular ? 32 : 16).padding(.vertical, 8)
        }
        .refreshable { await person.refreshHome() }
        .toolbar { TopItems() }
        .toolbar { ToolbarItem(placement: .topBarLeading) { Image(.wordmark).resizable().scaledToFit().frame(height: 18).accessibilityLabel("Viola") }.sharedBackgroundVisibility(.hidden) }
        .sheet(item: $task) { TaskSheet(task: $0) }
        .sheet(item: $reminder) { ReminderSheet(reminder: $0) }
    }

    @ViewBuilder private func reminders(_ page: DashboardPage) -> some View {
        let list = page.calendarReminders.sorted { $0.at < $1.at }
        if !list.isEmpty {
            SectionTitle(text: "Reminders", count: list.count).padding(.top, 6)
            ForEach(list) { one in ReminderRow(reminder: one) { reminder = one } }
        }
    }

    private func oneDay(_ page: DashboardPage) -> some View {
        VStack(spacing: 12) {
            DayPicker(day: $day, page: page)
            tasks(page, day).id(day).transition(.opacity)
        }
        .animation(.smooth(duration: 0.25), value: day)
    }

    private func threeDays(_ page: DashboardPage) -> some View {
        HStack(alignment: .top, spacing: 16) {
            ForEach(HomeDay.allCases, id: \.self) { one in
                VStack(alignment: .leading, spacing: 10) {
                    SectionTitle(text: one.rawValue, count: one.tasks(page).count)
                    tasks(page, one)
                }
            }
        }
    }

    private func tasks(_ page: DashboardPage, _ day: HomeDay) -> some View {
        let list = day.tasks(page).inOrder(for: person.account)
        return VStack(spacing: 10) {
            if list.isEmpty { Panel { Text(day.emptyWords).font(.note).foregroundStyle(Look.quiet) } }
            ForEach(list) { one in TaskRow(task: one, showsPeople: person.access.seesTeamDetails) { task = one } }
        }
    }
}

private struct Hello: View {
    var name: String
    var now: Date

    var body: some View {
        let greeting = switch Clock.hour(now) {
        case 5 ... 11: "Good morning"
        case 12 ... 16: "Good afternoon"
        default: "Good evening"
        }
        VStack(alignment: .leading, spacing: 2) {
            Text("\(Clock.day(now)) · \(Clock.time(now))").font(.note).foregroundStyle(Look.quiet)
            Words("\(greeting), \(name.split(separator: " ").first.map(String.init) ?? name)").font(.hero).lineLimit(2)
        }
        .padding(.horizontal, 4).padding(.vertical, 6).accessibilityElement(children: .combine)
    }
}

/// Today's designs or reels as a ring: done out of all.
private struct Stat: View {
    var name: String
    var done: Int
    var all: Int
    var color: Color

    var body: some View {
        Panel(padding: 14) {
            HStack(spacing: 12) {
                Ring(part: all == 0 ? 0 : Double(done) / Double(all), color: color) { Text("\(all)").font(.title).contentTransition(.numericText()) }.frame(width: 56, height: 56)
                VStack(alignment: .leading, spacing: 2) {
                    Text(name).font(.title)
                    Text(all == 0 ? "None today" : "\(done) of \(all) done").font(.small).foregroundStyle(Look.quiet)
                }
                .lineLimit(1).minimumScaleFactor(0.8)
            }
        }
        .accessibilityElement(children: .ignore).accessibilityLabel(all == 0 ? "\(name): none today" : "\(name): \(done) of \(all) done")
    }
}

/// Yesterday, today or tomorrow. The cream field slides under the chosen one.
private struct DayPicker: View {
    @Binding var day: HomeDay
    var page: DashboardPage
    @Namespace private var place

    var body: some View {
        HStack(spacing: 0) {
            ForEach(HomeDay.allCases, id: \.self) { one in
                let isChosen = one == day
                Button { day = one } label: {
                    HStack(spacing: 6) {
                        Text(one.rawValue).font(.strong)
                        Text("\(one.tasks(page).count)").font(.small).opacity(0.7)
                    }
                    .lineLimit(1).minimumScaleFactor(0.75).foregroundStyle(isChosen ? Look.onCream : Look.quiet)
                    .frame(maxWidth: .infinity, minHeight: 44).contentShape(.capsule)
                    .background { if isChosen { Capsule().fill(Look.cream).matchedGeometryEffect(id: "chosen", in: place) } }
                }
                .buttonStyle(.plain).accessibilityAddTraits(isChosen ? .isSelected : [])
            }
        }
        .padding(5).background(Look.raised, in: .capsule)
        .animation(.snappy(duration: 0.3), value: day).sensoryFeedback(.selection, trigger: day)
    }
}
