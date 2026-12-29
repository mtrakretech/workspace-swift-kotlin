import Foundation
import Testing
@testable import WorkspaceCore

struct BriefTests {
    private struct Briefs: Decodable { var submissions: [SubmittedLogoBrief] }

    @Test func logoBriefsAreRead() throws {
        let all = try Fixtures.read("logo-briefs", as: Briefs.self).submissions
        #expect(all[0].brand == "Cedar Cafe" && all[0].state == .inProgress && all[0].state.words == "In Progress" && all[0].workspaceClientId == 1)
        #expect(all[0].data[pictures: "uploadedLogos"].map(\.name) == ["example.png"] && all[0].data[list: "languages"] == ["English", "Kurdish"])
        #expect(all[0].parts.last?.title == "More" && all[0].text.contains("Symbols to Include\nLeaf") && all[1].parts.last?.title != "More")
        #expect(all[1].state == .new && all[1].data[list: "logoStyle"].isEmpty)
    }

    @Test func theFormSaysWhatIsMissing() {
        var answers = BriefAnswers()
        #expect(LogoBrief.problem(answers, on: LogoBrief.pages[0])?.key == "brandNameEnglish")
        for (key, text) in ["brandNameEnglish": "Cedar", "industry": "Coffee", "aboutBusiness": "A cafe"] { answers[text: key] = text }
        #expect(LogoBrief.problem(answers, on: LogoBrief.pages[0])?.key == "languages")
        answers[list: "languages"] = ["English"]
        #expect(LogoBrief.problem(answers, on: LogoBrief.pages[0]) == nil && LogoBrief.problem(answers, on: LogoBrief.pages[1]) == nil)
        for (key, text) in ["fullName": "Dara", "phoneWhatsApp": "0750", "email": "dara@"] { answers[text: key] = text }
        #expect(LogoBrief.problem(answers, on: LogoBrief.pages[4])?.key == "email")
    }

    @Test func answersKeepTheirShapes() throws {
        var answers = BriefAnswers()
        answers[list: "direct_competitors"] = [" One ", "", "Two"]
        answers[accounts: "social_media_accounts"] = [SocialAccount("Instagram", "https://instagram.com/cedar "), SocialAccount("TikTok")]
        answers[numbers: "platform_rankings"] = ["TikTok": 2, "Instagram": 1]
        answers[pictures: "uploadedLogos"] = [BriefPicture(id: "a", name: "one.jpg", data: Data([1, 2]))]
        let tidy = answers.tidy
        #expect(tidy[list: "direct_competitors"] == ["One", "Two"] && tidy[accounts: "social_media_accounts"] == [SocialAccount("Instagram", "https://instagram.com/cedar")])
        #expect(tidy.words(Question("platform_rankings", "", .ranking(["Instagram", "TikTok"]))) == "1. Instagram\n2. TikTok")
        let again = try JSONDecoder().decode(BriefAnswers.self, from: JSONEncoder().encode(answers))
        #expect(again == answers && again[pictures: "uploadedLogos"].first?.data == Data([1, 2]))
    }

    @Test func formLinks() throws {
        struct Page: Decodable { var links: [FormLink] }
        let links = try Fixtures.read("form-links", as: Page.self).links
        let now = try #require(ErbilTime.moment("2026-12-28 12:00:00"))
        #expect(links.map { $0.state(now) } == ["Active", "Revoked"])
        #expect(
            links.map { $0.address(on: URL(string: "https://example.com")!).absoluteString } == [
                "https://example.com/logo-brief/form/cedar", "https://example.com/logo-brief/form/9f8e7d"
            ])
        #expect(try JSONDecoder().decode([Business].self, from: Data(#"[{"id":"4","name":"A"},{"id":5,"name":"B"}]"#.utf8)).map(\.id) == [4, 5])
    }

    private var form: SocialBriefForm {
        get throws {
            let file = URL(filePath: #filePath).deletingLastPathComponent().appending(path: "../../../Workspace/Briefs/social-brief.json").standardizedFileURL
            return try JSONDecoder().decode(SocialBriefForm.self, from: Data(contentsOf: file))
        }
    }

    @Test func theSocialFormSpeaksThreeLanguages() throws {
        let form = try form
        for code in SocialBriefForm.order {
            let pages = form.pages(in: code)
            #expect(pages.count == 14 && pages.flatMap(\.questions).count == 65)
            #expect(pages.allSatisfy { page in !page.title.isEmpty && page.questions.allSatisfy { $0.label != $0.key && !$0.label.isEmpty } })
        }
        #expect(form.languages["ku"]?.fromRight == true && form.pages(in: "en")[0].questions[5].kind == .links)
        var answers = BriefAnswers()
        let first = form.pages(in: "en")[0], last = form.pages(in: "en")[13]
        #expect(form.problem(answers, on: first, in: "en")?.key == "business_name")
        (answers[text: "business_name"], answers[text: "industry"]) = ("Cedar", "Coffee")
        #expect(form.problem(answers, on: first, in: "en")?.key == "phone")
        answers[text: "phone"] = "0750"
        #expect(form.problem(answers, on: first, in: "en") == nil && form.problem(answers, on: last, in: "en")?.key == "final_review_confirmed")
    }

    @Test func socialBriefsAreRead() throws {
        struct List: Decodable { var briefs: [SubmittedSocialBrief] }
        struct One: Decodable { var brief: SubmittedSocialBrief; var links: [BriefInvitation] }
        let all = try Fixtures.read("social-briefs", as: List.self).briefs, one = try Fixtures.read("social-brief", as: One.self)
        #expect(all.map(\.name) == ["Cedar Cafe", "Untitled brief"] && all[0].isSubmitted && !all[1].isSubmitted)
        let data = try #require(one.brief.data)
        #expect(data.words(Question("content_priorities", "", .ratings(["Educational", "Lifestyle Content"]))) == "Educational: 3 of 5\nLifestyle Content: 5 of 5")
        #expect(data.words(Question("top_priorities", "", .three)) == "1. More visitors\n2. A new menu" && one.links[0].lock == .pin)
        #expect(one.links[0].expires.map(ErbilTime.minute) == "2027-01-20T12:00")
    }
}
