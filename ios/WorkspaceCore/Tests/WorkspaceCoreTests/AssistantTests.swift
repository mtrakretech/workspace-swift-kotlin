import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif
import Testing
@testable import WorkspaceCore

private actor Post: Transport {
    var answers: [Answer], requests: [URLRequest] = []
    init(_ answers: [Answer]) { self.answers = answers }
    func send(_ request: URLRequest) async throws -> Answer { requests.append(request); return answers.removeFirst() }
}
private func answer(_ status: Int, _ text: String) -> Answer { Answer(status: status, body: Data(text.utf8)) }

struct AssistantTests {
    @Test func aReplyGrows() {
        var reply = AssistantReply(making: .picture)
        #expect(reply.activity == .picture)
        for line in [
            #"{"type":"init","conversationId":"c1","userMessageId":"m1"}"#, #"{"type":"status","kind":"other"}"#, #"{"type":"tool_start","name":"memory_read"}"#,
            #"{"type":"tool_end","name":"memory_read"}"#,
            #"{"type":"content","delta":"Good "}"#, #"{"type":"content","delta":"morning"}"#,
            #"{"type":"image","attachment":{"id":"f1","originalName":"a.png","mimeType":"image/png"}}"#, "not json", #"{"type":"done","durationMs":2400,"messageId":"m2"}"#
        ] { reply.take(Data(line.utf8)) }
        #expect(
            reply.text == "Good morning" && reply.talk == "c1" && reply.question == "m1" && reply.number == "m2" && reply.seconds == 2 && reply.isDone && reply.activity == nil
                && reply.files.map(\.isPicture) == [true] && reply.problem == nil)
    }

    @Test func aQuestion() {
        var question = AssistantQuestion("Make me a short PDF of this", talk: "c1")
        #expect(question.body["generateFile"] == "pdf" && question.body["conversationId"] == "c1" && question.body["workspaceContext"] == nil)
        question.making = .picture
        #expect(question.body["generateImage"] == true && question.body["generateFile"] == nil)
        #expect(!AssistantQuestion.wantsPDF("What is a pdf?") && AssistantQuestion.wantsPDF("ئەمە بکە بە PDF"))
    }

    @Test func itsOwnSignInIsRenewedOnce() async throws {
        let post = Post([
            answer(401, "{}"), answer(200, #"{"csrfToken":"t+1"}"#), answer(200, #"{"url":"https://example.com/"}"#),
            answer(200, #"{"conversations":[{"id":"c1","title":"Menu","updatedAt":"2026-12-28T10:00:00.000Z"}]}"#)
        ])
        let workspace = Workspace(WorkspaceHTTP(site: URL(string: "https://example.com")!, transport: post, userAgent: "test"))
        #expect(try await workspace.assistantTalks().map(\.title) == ["Menu"])
        let requests = await post.requests
        #expect(requests.map { $0.url!.path() } == ["/api/conversations", "/api/auth/csrf", "/api/auth/callback/workspace", "/api/conversations"])
        #expect(
            String(decoding: requests[2].httpBody ?? Data(), as: UTF8.self).contains("csrfToken=t%2B1") && requests[2].value(forHTTPHeaderField: "Origin") == "https://example.com")
    }

    @Test func piecesArriveAsLines() async throws {
        let post = Post([answer(200, "data: {\"type\":\"content\",\"delta\":\"A\"}\n\n: wait\ndata: {\"type\":\"done\"}\n\n")])
        let workspace = Workspace(WorkspaceHTTP(site: URL(string: "https://example.com")!, transport: post, userAgent: "test"))
        var reply = AssistantReply()
        for try await line in try await workspace.ask(AssistantQuestion("Hello")) { reply.take(line) }
        #expect(reply.text == "A" && reply.isDone)
        let refused = Workspace(
            WorkspaceHTTP(site: URL(string: "https://example.com")!, transport: Post([answer(503, #"{"error":"No AI model is switched on."}"#)]), userAgent: "test"))
        await #expect(throws: WorkspaceError.server(503, "No AI model is switched on.")) { _ = try await refused.ask(AssistantQuestion("Hello")) }
    }

    @Test func notes() {
        #expect(
            AssistantNote.path("Brand voice", client: "12") == "/clients/12/Brand-voice.md" && AssistantNote.path("../x", client: nil) == nil
                && AssistantNote.path("a/b", client: nil) == nil && AssistantNote.path("", client: nil) == nil)
        let parts = AssistantNote.split("---\nname: a\n---\n\nWarm words")
        #expect(parts.text == "Warm words" && parts.head.hasPrefix("---") && AssistantNote.split("Plain").text == "Plain")
    }

    @Test func markdown() {
        let text =
            "## Plan\nFirst line\nsecond line\n\n- One\n  - Two **bold**\n1. Three\n   goes on\n\n| Day | Work |\n|---|:--:|\n| Mon | Reel \\| cut |\n| Tue |\n\n> Quiet\n> words\n\n---\n```swift\nlet a = 1\n\n```\nEnd"
        #expect(
            MarkdownBlock.read(text) == [
                .heading(2, "Plan"), .text("First line\nsecond line"), .item(depth: 0, mark: "•", text: "One"), .item(depth: 1, mark: "•", text: "Two **bold**"),
                .item(depth: 0, mark: "1.", text: "Three\ngoes on"),
                .table(head: ["Day", "Work"], rows: [["Mon", "Reel | cut"], ["Tue", ""]]), .quote("Quiet\nwords"), .rule, .code(language: "swift", text: "let a = 1\n"),
                .text("End")
            ])
        #expect(MarkdownBlock.read("```\nstill growing") == [.code(language: "", text: "still growing")])
        let link = "/api/conversations/c1/artifacts?download=1&name=my%20plan.pdf"
        #expect(
            MarkdownBlock.paper(in: link)?.name == "my plan.pdf" && MarkdownBlock.papers(in: "Here: [plan](\(link)) and [again](\(link))") == ["my plan.pdf"]
                && MarkdownBlock.paper(in: "https://example.com") == nil)
    }
}

struct AssistantAdminTests {
    @Test func whichModelAnswersWhom() throws {
        let raw = try JSONDecoder().decode(
            [String: JSON].self,
            from: Data(
                #"{"ninerouterBaseUrl":"https://example.com/v1","maskedKey":"ab...yz","maxUploadMb":40,"modelDefaults":{"global":"a/one","roles":{"designer":"b/two"},"users":[],"work":{"roles":{},"users":{"u1":"c/three"}},"backup":"a/four"}}"#
                    .utf8))
        var choices = AssistantProvider(raw).choices
        #expect(choices.used == ["a/one", "b/two", "c/three", "a/four"] && choices.chat.people.isEmpty && choices.work.everyone.isEmpty)
        choices.chat.roles["designer"] = ""
        choices.backup = ""
        let saved = Optional(choices.json).fields
        #expect(saved["roles"] == .object([:]) && saved["backup"] == nil && saved["work"].fields["global"] == nil && saved["work"].fields["users"].fields["u1"] == "c/three")
    }

    @Test func theUse() throws {
        let use = try JSONDecoder().decode(
            AssistantUse.self,
            from: Data(
                #"{"summary":{"totalRequests":3,"totalTokens":1500,"totalCost":0.25},"byUser":[{"userId":"u1","user":{"displayName":"Rona Test","email":"rona@example.com"},"totalTokens":1500,"costEstimate":0.25,"requestCount":3}],"byModel":[{"modelId":"a/one","totalTokens":1000,"costEstimate":0,"requestCount":2},{"modelId":"b/two","totalTokens":500,"costEstimate":0.25,"requestCount":1}],"recentEvents":[{"id":"e1","modelId":"a/one","promptTokens":10,"completionTokens":5,"costEstimate":null,"createdAt":"2026-12-28T10:00:00.000Z","user":{"displayName":"Rona Test"}}]}"#
                    .utf8))
        #expect(
            use.questions == 3 && use.people[0].title == "Rona Test" && use.models.map(\.id) == ["a/one", "b/two"] && use.recent[0].tokens == 15 && use.recent[0].cost == 0
                && use.recent[0].date != nil)
    }

    @Test func thePluginKeepsItsKeys() throws {
        var plugin = AssistantPlugin(
            try JSONDecoder().decode([String: JSON].self, from: Data(#"{"enabled":true,"roles":["manager"],"keys":[{"id":"main","configured":true}]}"#.utf8)))
        #expect(plugin.problem == nil && Optional(plugin.body["keys"].items[0]).fields["token"] == nil)
        plugin.keys.append(.init(id: "main", token: "x"))
        #expect(plugin.problem != nil)
    }
}

/// The invented answers have the shape that the app reads.
struct AssistantFixtureTests {
    @Test func everyAnswerIsRead() throws {
        let all = try Fixtures.read("assistant", as: [String: JSON].self)
        func read<Value: Decodable>(_ name: String, _ part: String?, as type: Value.Type) throws -> Value {
            let answer = try #require(all[name])
            return try JSONDecoder().decode(type, from: JSONEncoder().encode(part.map { try #require(Optional(answer).fields[$0]) } ?? answer))
        }
        #expect(try read("conversations", "conversations", as: [AssistantTalk].self).count == 3)
        let talk = try read("conversations/t1", "conversation", as: [String: JSON].self)
        let answer = try JSONDecoder().decode([AssistantMessage].self, from: JSONEncoder().encode(try #require(talk["messages"])))[1]
        #expect(answer.seconds == 14 && MarkdownBlock.papers(in: answer.content) == ["plan.pdf"])
        #expect(try read("admin/users", "users", as: [AssistantAccount].self).filter { $0.status == .pending }.count == 1)
        #expect(try read("admin/models", "models", as: [AssistantBrain].self)[0].maker == "north")
        #expect(try read("admin/usage", nil, as: AssistantUse.self).people.count == 2)
        #expect(try read("directory", nil, as: AssistantDirectory.self).ranked.map(\.slug) == ["super-admin", "manager", "designer", "client"])
        #expect(try read("api-keys", "keys", as: [AssistantKey].self)[0].isOff == false && read("clients", "clients", as: [AssistantFolder].self)[0].isShared)
        #expect(
            try read("admin/memory", "files", as: [AssistantOwnedNote].self)[0].note.name == "profile" && read("work-clients", "clients", as: [AssistantClient].self).count == 1)
    }
}
