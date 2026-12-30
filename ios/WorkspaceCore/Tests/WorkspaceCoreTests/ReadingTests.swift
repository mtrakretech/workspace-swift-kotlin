import Foundation
import Testing
@testable import WorkspaceCore

private let today = Day(2026, 12, 28)
private func moment(_ text: String) -> Date { ErbilTime.moment(text)! }

@Test func aDayIsTheSameDayWhicheverWayTheServerWritesIt() {
    for text in ["2026-12-28", "2026-12-27T21:00:00.000000Z", "2026-12-28T00:00:00+03:00", "2026-12-28 15:00:00"] { #expect(Day(text) == today, "\(text)") }
    #expect(Day(nil) == nil)
    #expect(Day("soon") == nil)
    #expect(today.description == "2026-12-28" && today.weekday == 2 && today.adding(days: 4) == Day(2027, 1, 1))
}

@Test func timesWithoutAZoneAreErbilTimes() {
    #expect(moment("2026-12-28 15:00:00") == moment("2026-12-28T12:00:00Z"))
    #expect(moment("2026-12-28T15:00:00") == moment("2026-12-28T12:00:00.000000Z"))
}

@Test func homeReadsItsTasksPeopleAndReminders() throws {
    let page: DashboardPage = try Fixtures.props("dashboard")
    #expect(page.today == today && page.stats.reelsToday == 2)
    let tasks = page.todayTasks
    #expect(tasks[0].scheduledDay == today)
    #expect(tasks[0].people.map(\.name) == ["Karo Test", "Lana Test"])
    #expect(tasks[0].workType?.kind == .reel)
    #expect(tasks[1].people.map(\.name) == ["Rona Test"])
    #expect(tasks[1].openSteps == [.post])
    #expect(tasks[2].clientName == "Sample Bakery" && tasks[2].workType?.isExtra == true)
    let reminder = try #require(page.calendarReminders.first)
    #expect(!reminder.canFinish(at: moment("2026-12-28T11:59:59Z")) && reminder.canFinish(at: moment("2026-12-28T12:00:00Z")))
}

@Test func ownWorkComesFirstThenTheKindOfWorkOfTheRole() throws {
    let tasks = try Fixtures.props("dashboard", as: DashboardPage.self).todayTasks
    #expect(tasks.inOrder(for: Account(id: 7, accountType: .employee, roles: ["designer"])).map(\.id) == [102, 101, 103])
    #expect(tasks.inOrder(for: Account(id: 99, accountType: .production, roles: ["production-team"])).map(\.id) == [101, 103, 102])
}

@Test func theMonthsFiguresCountPostedWorkOfThisMonthOnce() throws {
    let page: CalendarPage = try Fixtures.props("calendar")
    #expect(page.summary == CalendarSummary(clients: 2, total: 3, designs: 2, reels: 1, stories: 0, extraDesigns: 1, extraReels: 0, completed: 1, pending: 2))
    #expect(page.entries(on: Day(2026, 12, 1)).count == 2)
    let task = try #require(page.tasks(on: Day(2026, 12, 1)).post.first)
    #expect(task.isPublished && task.canEdit && task.references.first?.name == "Moodboard")
}

@Test func everyFigureOfTheMonthShowsAsMuchWorkAsItCounts() throws {
    let page: CalendarPage = try Fixtures.props("ios-calendar"), sum = page.summary
    for focus in CalendarFocus.allCases { #expect(page.posts(focus).values.joined().count == sum.count(focus), "\(focus)") }
    #expect(page.posts().values.joined().count == sum.total && sum.stories > 0 && sum.extraReels > 0)
    #expect(page.postColor == "#7CFF6B")
}

@Test func finishedWorkIsYellowAndPublishedWorkGreen() throws {
    let page: CalendarPage = try Fixtures.props("ios-calendar")
    let posts = page.tasks(on: Day(2026, 12, 29)).post
    #expect(Set(posts.map { $0.state(.post) }) == Set(WorkState.allCases))
    #expect(posts.filter(\.canPublish).allSatisfy { $0.workType?.slug == "post" } && posts.contains(where: \.canPublish))
    let kept: CalendarPage = try Fixtures.props("calendar")
    let task = try #require(kept.tasks(on: Day(2026, 12, 1)).post.first)
    #expect(task.state(.post) == .published && task.state(.prepare) == .open && task.state() == .published)
}

@Test func aMonthWithoutWorkArrivesAsEmptyLists() throws {
    let page: CalendarPage = try Fixtures.props("calendar-empty")
    #expect(page.entries.isEmpty && page.tasks(on: today).isEmpty && page.summary.total == 0)
}

@Test func attendanceSpeaksSoraniAndKeepsTheClocksOwnTime() throws {
    var day: Attendance = try Fixtures.read("attendance")
    #expect(AttendanceWords.headline(day) == "کەمێک دواکەوتیت، بەهێز دەست پێ بکە!")
    #expect(AttendanceWords.time(day.arrival) == "10:07 بەیانی")
    #expect(AttendanceWords.time(day.departure) == "تۆمار نەکراوە")
    #expect(AttendanceWords.day(today) == "دووشەممە 28/12")
    #expect(AttendanceWords.time("2026-12-28T13:43:09") == "1:43 ئێوارە")
    #expect(AttendanceWords.time("2026-12-28T00:05:00") == "12:05 بەیانی")
    day.arrival = "2026-12-28T10:00:59"
    #expect(AttendanceWords.headline(day) == "لە کاتی خۆیدا هاتیت، دەست خۆش!")
    day.arrival = "2026-12-28T10:11:00"
    #expect(AttendanceWords.headline(day) == "دواکەوتیت، سبەی زووتر وەرە!")
}

@Test func weatherReadsDaysInErbilTime() throws {
    let weather: Weather = try Fixtures.read("weather")
    #expect(weather.days.map(\.day) == [Day(2026, 12, 26), today])
    #expect(Sky("HeavyRain") == .rain && Sky("PartlyCloudy") == .partlyCloudy && Sky("IsolatedThunderstorms") == .thunder && Sky("BlowingSnow") == .snow && Sky("Clear") == .clear)
    #expect(Sky("Hail") == .thunder && Sky("Hurricane") == .thunder && Sky("Sleet") == .rain && Sky("Hot") == .clear && Sky("New") == .unknown)
    #expect(Sky.words("HeavyRain") == "Heavy rain")
}

@Test func badgesAndTheInbox() throws {
    let updates: SectionUpdates = try Fixtures.read("section-updates")
    #expect(updates.production == 7 && updates.unread(.clientAssets) == 38 && updates.unread(.notes) == 0 && updates.clients.isEmpty)
    #expect(try Fixtures.read("inbox", as: Inbox.self).items.map(\.isUnread) == [true, false])
    #expect(try JSONDecoder().decode(Inbox.self, from: Data(#"{"unchanged":true}"#.utf8)).unchanged)
}

@Test func liveMarksWakeOnlyWhatChanged() throws {
    func marks(_ json: String) throws -> LiveMarks { try JSONDecoder().decode(LiveMarks.self, from: Data(json.utf8)) }
    let first = try marks(#"{"areas":{"tasks":1,"inbox":5}}"#)
    #expect(first.changed(since: nil).isEmpty && first.changed(since: first).isEmpty)
    #expect(try marks(#"{"areas":{"tasks":2.5,"inbox":5,"stories":1}}"#).changed(since: first) == ["tasks", "stories"])
    #expect(try marks(#"{"areas":[]}"#).areas.isEmpty)
}
