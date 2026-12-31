import Foundation
import Testing
@testable import WorkspaceCore

@Suite struct ChatCallTests {
    private let people = [ChatPerson(id: 1, name: "Sara"), ChatPerson(id: 2, name: "Sara Ali"), ChatPerson(id: 3, name: "Karo Omer"), ChatPerson(id: 4, name: "سارا عەلی")]
    private func names(_ text: String, me: Int = 9) -> [Int] { ChatCall.offers(for: text, among: people, me: me).map(\.id) }

    @Test func offersPeopleWhileANameIsWritten() {
        #expect(names("Hello @") == [1, 2, 3, 4])
        #expect(names("Hello @sar") == [1, 2])
        #expect(names("@ome") == [3])
        #expect(names("@سارا") == [4])
        #expect(names("@", me: 1) == [2, 3, 4])
        #expect(names("Line\n@ka") == [3])
    }

    @Test func offersNothingOutsideAName() {
        for text in ["", "Hello", "mail me@", "sara@example", "@nobody", "@Karo Omer come", "@Karo\nnext", "@Karo Omer "] { #expect(names(text).isEmpty, "\(text)") }
    }

    @Test func putsTheWholeNameIn() {
        #expect(ChatCall.filled("Hello @sar", with: people[1]) == "Hello @Sara Ali ")
        #expect(ChatCall.filled("@Sara Ali and @", with: people[2]) == "@Sara Ali and @Karo Omer ")
    }

    private func called(_ text: String) -> [String] { ChatCall.ranges(in: text, names: people.map(\.name)).map { String(text[$0]) } }

    @Test func findsTheNamesInAMessage() {
        #expect(called("Hi @Sara Ali, and @sara!") == ["@Sara Ali", "@sara"])
        #expect(called("@سارا عەلی وەرە") == ["@سارا عەلی"])
        #expect(called("@Sarah x@Sara Sara @ Sara") == [])
        #expect(ChatCall.ranges(in: "@Sara", names: []).isEmpty && ChatCall.ranges(in: "@Sara", names: [""]).isEmpty)
    }

    @Test func showsTheWordsThatWereFound() {
        func shown(_ text: String, _ words: String) -> String { ChatFound(chat: "c", message: ChatMessage(from: 1, text: text)).excerpt(words) }
        #expect(shown("The Budget is ready", "budget") == "The Budget is ready")
        let long = String(repeating: "one two ", count: 20) + "the budget is ready"
        #expect(shown(long, "BUDGET") == "…two one two the budget is ready")
        #expect(shown(long, "nowhere") == long.trimmingCharacters(in: .whitespaces))
    }

    @Test func readsWhatASearchFound() throws {
        let json = #"{"found":[{"chat":"c1","message":{"id":"m1","seq":5,"from":1,"author":"Sara","text":"Budget","at":1000,"media":[],"reactions":[],"isEdited":false,"isPinned":false}}]}"#
        let found = try JSONDecoder().decode(ChatFound.Answer.self, from: Data(json.utf8)).at(URL(string: "https://example.test")!)
        #expect(found.count == 1 && found[0].chat == "c1" && found[0].message.text == "Budget" && found[0].id == "m1")
    }
}
