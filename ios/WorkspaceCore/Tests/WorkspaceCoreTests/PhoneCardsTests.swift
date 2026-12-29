import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif
import Testing
@testable import WorkspaceCore

@Suite("Reminder cards and alert sounds") struct PhoneCardsTests {
    @Test func theServerSaysWhichCardsBelongHere() throws {
        let answer = try JSONDecoder().decode(ReminderCards.self, from: Fixtures.data("reminder-cards"))
        #expect(answer.keep == ["39", "40"])
        let card = try #require(answer.start.first)
        #expect(card.attributes.reminder == "r12" && card.attributes.colors?.split(separator: ",").count == 4)
        #expect(card.state.name == "Cedar Cafe" && card.state.others == 2 && card.state.more == 3 && !card.state.late)
    }

    @Test func aCardProvesItselfWithoutACookie() throws {
        let request = Workspace.ticket("41.a1b2", token: "ab12", site: try #require(URL(string: "https://example.com/")))
        #expect(request.url?.absoluteString == "https://example.com/clients-calendar/workspace/live-activities/ticket")
        #expect(request.httpMethod == "POST" && !request.httpShouldHandleCookies)
        #expect(try JSONDecoder().decode([String: String].self, from: #require(request.httpBody)) == ["ticket": "41.a1b2", "token": "ab12"])
    }

    @Test func soundsAreRead() throws {
        struct Answer: Decodable { var sounds: [AlertSound] }
        let sounds = try JSONDecoder().decode(Answer.self, from: Fixtures.data("alert-sounds")).sounds
        #expect(sounds.map(\.active) == [true, false] && sounds[0].durationMs == 2400)
        let none = try JSONDecoder().decode(AlertSound.self, from: Data(#"{"id":null,"file":"m4.wav","version":0}"#.utf8))
        #expect(none.id == nil && none.file == "m4.wav")
    }
}
