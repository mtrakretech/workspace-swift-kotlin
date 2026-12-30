import Foundation
import Testing
@testable import WorkspaceCore

struct ReportsTests {
    @Test func theNumbersOfAMonthAreRead() throws {
        let report: ReportPage = try Fixtures.props("reports")
        #expect(report.byClient.map(\.brand) == ["#1F6F54", "#1D4ED8", nil])
        #expect(report.lateWork == 7)
        #expect((report.designs.planned, report.designs.completed, report.designs.pending) == (23, 17, 6))
        #expect((report.reels.planned, report.reels.extra, report.reels.completed, report.reels.edited, report.reels.pending) == (20, 2, 9, 3, 11))
        #expect(report.from == Day(2026, 12, 1) && report.through == Day(2026, 12, 31))
        #expect(report.clientPackages.map(\.name) == ["Blue Door Studio", "Cedar Cafe", "North Star Gym", "Quiet Corner Books"])
        #expect(report.clientPackages.map(\.isCovered) == [true, false, false, false])
        #expect(report.clientPackages[1].reels == .init(scheduled: 9, quota: 10))
        #expect(report.phases == (23, 14, 2))
        #expect(report.timeline.count == 31 && report.timeline[0].day == Day(2026, 12, 1))
        #expect(report.recordings[0].name == "Cedar Cafe")
    }

    @Test func aPersonsTasksStandBesideWhatTheyFinished() throws {
        let report: ReportPage = try Fixtures.props("reports")
        #expect(report.people[0] == .init(name: "Lana Test", avatar: nil, designs: 12, reels: 6, total: 18, done: 14))
        #expect(report.people[0].other == 0)
    }

    @Test(arguments: [("4", 4), ("\"4\"", 4), ("\"\"", nil), ("null", nil)] as [(String, Int?)])
    func theChosenClientCanBeANumberATextOrNothing(value: String, id: Int?) throws {
        let text = String(decoding: try Fixtures.data("reports"), as: UTF8.self)
        let page = try JSONDecoder().decode(Props.self, from: Data(text.replacingOccurrences(of: "\"client_id\": \"\"", with: "\"client_id\": \(value)").utf8))
        #expect(page.props.clientId == id)
    }

    private struct Props: Decodable { var props: ReportPage }

    @Test func lateWorkCanBeNarrowedToOnePersonAndOneClient() throws {
        let page: LateWorkPage = try Fixtures.props("late-work")
        #expect(page.shown(lateOnly: true, person: nil, client: nil).map(\.id) == [61, 62, 71, 72])
        #expect(page.shown(lateOnly: false, person: 9, client: nil).map(\.id) == [61, 62, 73])
        #expect(page.shown(lateOnly: false, person: 9, client: 1).map(\.id) == [61, 73])
        #expect(page.people.map(\.name) == ["Karo Test", "Lana Test", "Rona Test"])
        #expect(page.clients.map(\.name) == ["Blue Door Studio", "Cedar Cafe"])
        #expect(page.tasks.last?.due == nil && page.tasks[0].due == Day(2026, 11, 24))
    }
}
