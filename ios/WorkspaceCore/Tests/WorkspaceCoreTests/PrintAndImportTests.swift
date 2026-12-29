import Foundation
import Testing
@testable import WorkspaceCore

struct PrintAndImportTests {
    private func page(_ entries: String) throws -> CalendarPage {
        try JSONDecoder().decode(
            CalendarPage.self,
            from: Data(
                #"{"year":2026,"month":12,"calendarOccurrencesByDate":\#(entries),"dayTasksByDate":{},"clients":[{"id":1,"name":"Cedar Cafe"},{"id":2,"name":"Blue Door Studio"},{"id":3,"name":"Quiet Shop"}],"employees":[{"id":7,"name":"Rona Test"},{"id":8,"name":"Karo Test"}],"workTypes":[{"id":1,"name":"Design","slug":"post"},{"id":2,"name":"Reel","slug":"reel"}]}"#
                    .utf8))
    }
    private func entry(_ id: Int, _ client: Int, _ kind: String, _ day: String, _ phase: String = "post") -> String {
        ##"{"occurrence_key":"e\##(id)","task_id":\##(id),"calendar_date":"\##(day)","calendar_phase":"\##(phase)","phase_status":"pending","client":{"id":\##(client),"name":"x","print_primary_color":"#112233"},"work_type":{"id":1,"name":"\##(kind)","slug":"\##(kind)"}}"##
    }

    @Test func eachClientWithWorkGetsASheet() throws {
        let page = try page(
            #"{"2026-12-03":[\#(entry(1, 2, "reel", "2026-12-03")),\#(entry(2, 1, "post", "2026-12-03")),\#(entry(3, 1, "reel", "2026-12-03"))],"2026-12-05":[\#(entry(4, 1, "reel", "2026-12-05", "production"))],"2027-01-02":[\#(entry(5, 1, "post", "2027-01-02"))]}"#
        )
        let sheets = page.printed()
        #expect(
            sheets.map(\.client.name) == ["Cedar Cafe", "Blue Door Studio"] && sheets[0].designs == 1 && sheets[0].reels == 1 && sheets[0].client.primaryColor == "#112233"
                && sheets[0].heading == "December 2026")
        // December 1 is a Tuesday, so the first week starts on Sunday, November 29.
        #expect(sheets[0].weeks.count == 5 && sheets[0].weeks[0][0] == Day(2026, 11, 29))
        let day = try #require(sheets[0].days[Day(2026, 12, 3)])
        #expect(day.labels == ["POST", "REEL"] && day.mark == .reel && sheets[0].days[Day(2026, 12, 5)]?.mark == .production)
        #expect(page.printed(page.clients[2]).count == 1)
    }

    private func line(_ y: Double, _ words: (Double, String)...) -> [PlacedWord] {
        words.flatMap { x, text in
            var at = x
            return text.split(separator: " ").map { word in
                defer { at += Double(word.count) * 5 + 3 }; return PlacedWord(String(word), x: at, y: y, height: 10, width: Double(word.count) * 5)
            }
        }
    }
    private var head: [PlacedWord] { line(40, (61, "DATE"), (120, "DAY"), (194, "RONA TASKS"), (373, "KARO TASKS")) }

    @Test func twoColumnsBecomeDays() throws {
        let schedule = try Schedule(reading: [
            head + line(60, (61, "Dec 2"), (120, "Wed"), (194, "Cedar, blue door"), (373, "-")) + line(74, (194, "Sample bakery,"))
                + line(82, (61, "Dec 1"), (120, "Tue"), (194, "Cedar"), (373, "Quiet shop"))
        ])
        #expect(schedule.firstName == "RONA" && schedule.secondName == "KARO" && schedule.days.map(\.day) == [1, 2])
        #expect(
            schedule.days[0].first == ["Sample bakery", "Cedar"] && schedule.days[0].second == ["Quiet shop"] && schedule.days[1].first == ["Cedar", "blue door"]
                && schedule.days[1].second.isEmpty)
        let long = "Cedar, Blue door, Quiet shop, Sample bakery", day = try Schedule(reading: [head + line(60, (61, "Dec 4"), (120, "Fri"), (194, long), (430, "Corner"))]).days[0]
        #expect(day.first.count == 4 && day.second == ["Corner"])
        #expect(throws: UnreadableSchedule.self) { try Schedule(reading: [head]) }
        #expect(throws: UnreadableSchedule.self) { try Schedule(reading: [head + line(60, (61, "Dec 1"), (194, "Cedar")) + line(80, (61, "Dec 1"), (194, "Cedar"))]) }
    }

    @Test func shortNamesFindTheirClient() throws {
        let page = try page("{}")
        #expect(["CEDAR", "blue-door", "Studio", "nobody", " "].map { Schedule.client($0, in: page.clients)?.id } == [1, 2, 2, nil, nil])
        #expect(Schedule.person("RNA", in: page.employees)?.id == 7 && Schedule.person("karo", in: page.employees)?.id == 8 && Schedule.person("x", in: page.employees) == nil)
    }

    @Test func thePlanIsCheckedAndSent() throws {
        let page = try page("{}")
        var plan = ScheduleImport(
            try Schedule(reading: [head + line(60, (61, "Dec 31"), (120, "Thu"), (194, "Cedar, mystery"), (373, "Quiet"))]), fileName: "december.pdf", month: Month(2026, 12),
            lists: page)
        #expect(plan.count == 3 && plan.unmatched == 1 && plan.problem == "One name still needs its client.")
        plan.chosen["mystery"] = 2
        #expect(plan.problem == nil)
        let body = plan.body
        #expect(
            body["target_month"] == "2026-12" && body["tasks"].items.count == 3 && Optional(body["tasks"].items[1]).fields["client_id"] == .int(2)
                && Optional(body["tasks"].items[2]).fields["user_id"] == .int(8))
        plan.move(to: Month(2026, 11))
        #expect(plan.problem == "One of the days does not exist in this month. Give it a date.")
    }
}
