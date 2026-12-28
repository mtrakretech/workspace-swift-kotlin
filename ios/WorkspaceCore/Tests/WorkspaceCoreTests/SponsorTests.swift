import Foundation
import Testing
@testable import WorkspaceCore

struct SponsorTests {
    private var page: CampaignPage { get throws { try Fixtures.read("campaigns", as: CampaignPage.self) } }
    private let now = ErbilTime.moment("2026-12-28 14:20:00")!

    @Test func campaignsAreReadAndSorted() throws {
        let page = try page
        #expect(page.fetched == ErbilTime.moment("2026-12-28 14:05:00") && page.clients.map(\.name) == ["Blue Hill Homes", "Cedar Cafe"])
        #expect(page.campaigns.map(\.state) == [.running, .running, .error, .finished] && page.campaigns[2].problem == "Payment needed. The ad account has an unpaid balance.")
        #expect(CampaignOrder.newest.sort(page.campaigns, now: now).map(\.id) == ["103", "102", "101", "104"])
        #expect(CampaignOrder.ending.sort(page.campaigns, now: now).map(\.id) == ["102", "101", "103", "104"])
        #expect(CampaignOrder.cheap.sort(page.campaigns, now: now).map(\.id) == ["102", "101", "104", "103"])
        #expect(CampaignOrder.costly.sort(page.campaigns, now: now).last?.id == "103")
        #expect(try #require(page.campaigns[1].part(now)) > 0.8 && page.campaigns[2].part(now) == nil)
    }

    @Test func sumsKeepKindsOfResultsApart() throws {
        let sums = CampaignSums(try page.campaigns)
        #expect(sums.kinds.map(\.type) == ["messages", "link_clicks"] && sums.kinds[0].count == 392)
        #expect(abs(sums.spend - 529.9) < 0.001 && ResultWords.one("link_clicks") == "link click" && ResultWords.many(nil) == "results")
    }

    @Test func spansAreErbilDays() {
        let today = Day(2026, 12, 28)
        #expect(SponsorSpan.thisWeek.days(today).from == today && SponsorSpan.thisWeek.days(Day(2026, 12, 27)).from == Day(2026, 12, 21))
        #expect(SponsorSpan.thisMonth.days(today).from == Day(2026, 12, 1) && SponsorSpan.last7.days(today).from == Day(2026, 12, 22))
    }

    @Test func aReport() throws {
        let report = try Fixtures.read("campaign", as: CampaignReport.self)
        #expect(report.daily.count == 10 && report.daily[0].day == Day(2026, 12, 18) && report.campaign.engagement == 2210)
    }
}
