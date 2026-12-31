import Foundation
import Testing
@testable import WorkspaceCore

struct ChatTalkTests {
    private let site = URL(string: "https://example.com")!
    private func page(_ json: String) throws -> ChatTalk.Page { try JSONDecoder().decode(ChatTalk.Page.Raw.self, from: Data(json.utf8)).at(site) }
    /// A message as the server writes it. `more` replaces some of its fields.
    private func line(_ id: String, _ seq: Int, from: Int? = 2, _ more: String = "") -> String {
        var fields = try! JSONSerialization.jsonObject(with: Data(#"{"author":"Sara","media":[],"poll":null,"spot":null,"replyTo":null,"forwardedFrom":null,"reactions":[],"isEdited":false,"isPinned":false}"#.utf8)) as! [String: Any]
        fields.merge(["id": id, "seq": seq, "from": from as Any? ?? NSNull(), "text": id, "at": 1_798_000_000 + seq]) { $1 }
        fields.merge(try! JSONSerialization.jsonObject(with: Data("{\(more)}".utf8)) as! [String: Any]) { $1 }
        return String(decoding: try! JSONSerialization.data(withJSONObject: fields), as: UTF8.self)
    }
    private func answer(_ lines: [String], revision: Int = 1, more: Bool = false, isWhole: Bool = true, gone: String = "", seen: String = "", quotes: [String] = [], places: String = "") -> String {
        #"{"messages":[\#(lines.joined(separator: ","))],"quotes":[\#(quotes.joined(separator: ","))],"gone":[\#(gone)],"more":\#(more),"isWhole":\#(isWhole),"revision":\#(revision),"seen":{\#(seen)},"places":[\#(places)]}"#
    }

    @Test func eachPersonStandsUnderTheLastMessageTheyHaveSeen() throws {
        var talk = ChatTalk()
        talk.take(try page(answer([line("a", 1, from: 1), line("b", 2, from: 2), line("c", 3, from: 1)], places: #"{"person":3,"message":"c"},{"person":2,"message":"c"},{"person":4,"message":"a"}"#)))
        #expect(talk.faces(besides: 1) == ["c": [2, 3], "a": [4]])
        #expect(talk.faces(besides: 2) == ["c": [3], "a": [4]])
        // Whoever writes has seen everything before it: no face under their own words, nor under older ones.
        talk.take(try page(answer([line("d", 4, from: 2)], isWhole: false, places: #"{"person":2,"message":"c"},{"person":3,"message":"d"},{"person":4,"message":"a"}"#)))
        #expect(talk.faces(besides: 1) == ["d": [3], "a": [4]])
        // It is kept, and what an older app kept can still be read.
        #expect(try JSONDecoder().decode(ChatTalk.self, from: JSONEncoder().encode(talk)).faces(besides: 1) == ["d": [3], "a": [4]])
        #expect(try JSONDecoder().decode(ChatTalk.self, from: Data(#"{"messages":[],"quotes":{},"revision":1,"hasMore":false}"#.utf8)).faces(besides: 1).isEmpty)
    }

    @Test func whoHasReadAMessageIsKnownBeforeTheServerSaysWhen() throws {
        var talk = ChatTalk()
        talk.take(try page(answer([line("a", 1, from: 1), line("b", 2, from: 2), line("c", 3, from: 1)], seen: #""a":{"3":1798000100}"#, places: #"{"person":3,"message":"c"},{"person":4,"message":"a"},{"person":2,"message":"b"}"#)))
        // Newest first where the time is known, then the others. Neither the reader nor the writer is in it.
        #expect(talk.seen("a", me: 1) == [ChatSeen(person: 3, at: Date(timeIntervalSince1970: 1_798_000_100)), ChatSeen(person: 2), ChatSeen(person: 4)])
        #expect(talk.seen("b", me: 1) == [ChatSeen(person: 3)])
        #expect(talk.seen("c", me: 3).isEmpty && talk.seen("gone", me: 1).isEmpty)
        // The answer about one message is put in the same order, and who asks is left out.
        let told = try JSONDecoder().decode(ChatSeen.Answer.self, from: Data(#"{"seen":[{"person":3,"at":1798000100},{"person":1,"at":1798000200},{"person":4,"at":1798000300}]}"#.utf8))
        #expect(told.all(besides: 1) == [ChatSeen(person: 4, at: Date(timeIntervalSince1970: 1_798_000_300)), ChatSeen(person: 3, at: Date(timeIntervalSince1970: 1_798_000_100))])
    }

    @Test func theCalendarKnowsItsDays() throws {
        let days = try JSONDecoder().decode(ChatDay.Answer.self, from: Data(#"{"days":[{"day":"2026-12-02","message":"b","at":1764676800},{"day":"2026-12-01","message":"a","at":1764590400}]}"#.utf8)).all
        #expect(days.map(\.message) == ["a", "b"])
        #expect(days[0].day == ErbilTime.calendar.startOfDay(for: Date(timeIntervalSince1970: 1_764_590_400)))
        // Without the server, the days that are on the phone.
        var talk = ChatTalk()
        talk.take(try page(answer([line("n", 1, from: nil), line("x", 2), line("y", 3), line("z", 90_000)])))
        #expect(talk.days.map(\.message) == ["x", "z"])
    }

    @Test func voiceMessagesPlayOneAfterTheOther() throws {
        var talk = ChatTalk()
        func voice(_ id: String, _ kind: ChatMedia.Kind = .voice) -> ChatMessage { var one = ChatMessage(id: "m" + id, from: 2, text: ""); one.media = [ChatMedia(id: id, kind: kind, address: "/x")]; return one }
        talk.messages = [voice("a"), ChatMessage(id: "words", from: 2, text: "Hello"), voice("b"), voice("song", .music), voice("c")]
        #expect(talk.voice(after: "a")?.media.first?.id == "b" && talk.voice(after: "b")?.media.first?.id == "c")
        #expect(talk.voice(after: "c") == nil && talk.voice(after: "song") == nil && talk.voice(after: "gone") == nil)
    }

    @Test func aMessageOfTheServer() throws {
        let one = try #require(try page(answer([line("a", 7, #""reactions":[{"emoji":"👍","people":[1]}],"poll":{"question":"Q","options":[{"id":0,"text":"A","voters":[-5]}],"showsVoters":false,"allowsMany":false,"isChecklist":true},"spot":{"latitude":36.2,"longitude":44,"name":""},"media":[{"id":"f1","kind":"photo","address":"/x/files/f1","preview":"/x/files/f1/preview","name":"a.jpg","bytes":5,"width":10,"height":20,"seconds":null,"wave":[]}]"#)])).messages.first)
        #expect(one.seq == 7 && one.author == "Sara" && one.at == Date(timeIntervalSince1970: 1_798_000_007) && one.state == .sent)
        #expect(one.media.first?.address == "https://example.com/x/files/f1" && one.media.first?.preview == "https://example.com/x/files/f1/preview" && one.media.first?.source == "f1")
        #expect(one.poll?.isChecklist == true && one.poll?.options.first?.voters == [-5] && one.spot?.longitude == 44 && one.reactions.first?.people == [1])
    }

    @Test func changesComeIntoTheConversation() throws {
        var talk = ChatTalk()
        talk.take(try page(answer([line("b", 2), line("c", 3)], revision: 5, more: true)))
        talk.take(try page(answer([line("a", 1)], revision: 5, isWhole: false)), isOlder: true)
        #expect(talk.messages.map(\.id) == ["a", "b", "c"] && !talk.hasMore && talk.revision == 5)
        talk.take(try page(answer([line("b", 2, #""isEdited":true"#), line("d", 4)], revision: 8, isWhole: false, gone: #""a""#)))
        #expect(talk.messages.map(\.id) == ["b", "c", "d"] && talk.messages[0].isEdited && talk.revision == 8)
        // An older page must not set the revision back or forward: changes between the two would be missed.
        talk.take(try page(answer([], revision: 99, isWhole: false)), isOlder: true)
        #expect(talk.revision == 8)
    }

    @Test func whatIsNotSentYetStaysAtTheEnd() throws {
        var talk = ChatTalk(), mine = ChatMessage(id: "mine", from: 1, text: "Hi")
        mine.state = .sending
        mine.media = [ChatMedia(id: "local", kind: .photo, address: "file:///here.jpg")]
        talk.messages = [mine]
        talk.take(try page(answer([line("a", 1)])))
        #expect(talk.messages.map(\.id) == ["a", "mine"])
        // Back from the server it keeps the picture of the phone, so nothing blinks, and knows its file there.
        let file = #""media":[{"id":"f9","kind":"photo","address":"/x/f9","preview":null,"name":"","bytes":1,"width":null,"height":null,"seconds":null,"wave":[]}]"#
        talk.take(try page(answer([line("b", 2), line("mine", 3, from: 1, file)], revision: 2, isWhole: false)))
        #expect(talk.messages.map(\.id) == ["a", "b", "mine"])
        let sent = try #require(talk.messages.last)
        #expect(sent.state == .sent && sent.media[0].address == "file:///here.jpg" && sent.media[0].source == "f9" && sent.media[0].again.source == "f9")
    }

    @Test func aConfirmedMessageTakesItsPlace() throws {
        var talk = ChatTalk(), first = ChatMessage(id: "one", from: 1, text: "1"), second = ChatMessage(id: "two", from: 1, text: "2")
        (first.state, second.state) = (.failed, .sending)
        talk.take(try page(answer([line("a", 1)], revision: 4)))
        talk.messages += [first, second]
        let answer = try JSONDecoder().decode(ChatMessage.Answer.self, from: Data(#"{"message":\#(line("two", 2, from: 1))}"#.utf8)).at(site)
        talk.confirm(answer)
        // The one that failed goes on waiting at the end, and other changes are still asked for.
        #expect(talk.messages.map(\.id) == ["a", "two", "one"] && talk.messages[1].state == .sent && talk.messages[2].state == .failed && talk.revision == 4)
    }

    @Test func whatThePhoneKeepsPointsToTheServer() throws {
        var talk = ChatTalk(), mine = ChatMessage(id: "mine", from: 1, text: "")
        mine.media = [ChatMedia(id: "local", kind: .video, address: "file:///here.mp4", preview: "file:///still.jpg")]
        mine.state = .sending
        talk.messages = [mine]
        #expect(talk.kept.messages[0].state == .failed && talk.kept.messages[0].media[0].address == "file:///here.mp4")
        let file = #""media":[{"id":"f9","kind":"video","address":"/x/f9","preview":"/x/f9/preview","name":"","bytes":1,"width":null,"height":null,"seconds":3,"wave":[]}]"#
        talk.take(try page(answer([line("mine", 3, from: 1, file)])))
        #expect(talk.messages[0].media[0].address == "file:///here.mp4")
        let back = try JSONDecoder().decode(ChatTalk.self, from: JSONEncoder().encode(talk.kept))
        #expect(back.messages[0].media[0].address == "https://example.com/x/f9" && back.messages[0].media[0].preview == "https://example.com/x/f9/preview" && back.revision == 1)
        // The temporary file may be gone by then, so the copy names the one of the server.
        #expect(talk.messages[0].media[0].again.source == "f9" && talk.messages[0].media[0].again.id != "f9")
    }

    @Test func aLongTalkIsKeptShort() throws {
        var talk = ChatTalk()
        talk.take(try page(answer((1 ... 120).map { line("m\($0)", $0) })))
        #expect(talk.kept.messages.count == 80 && talk.kept.hasMore && talk.kept.messages.last?.id == "m120" && talk.kept.oldest == 41)
    }

    @Test func namesAreWrittenAsTheServerWritesThem() {
        let id = ChatMessage(from: 1).id, media = ChatMedia(kind: .photo, address: "").id
        #expect(id == id.lowercased() && media == media.lowercased())
    }

    @Test func whoHasSeenIt() throws {
        var talk = ChatTalk()
        talk.take(try page(answer([line("a", 1, from: 1), line("b", 2, from: 1)], seen: #""a":{"2":1798000100}"#)))
        #expect(talk.messages[0].seen == [2: Date(timeIntervalSince1970: 1_798_000_100)] && talk.messages[1].seen.isEmpty)
        talk.take(try page(answer([], revision: 1, isWhole: false, seen: #""a":{"2":1798000100},"b":{"3":1798000200}"#)))
        #expect(talk.messages[1].seen.keys.first == 3)
    }

    @Test func anOlderMessageThatIsAnsweredIsKnown() throws {
        var talk = ChatTalk()
        talk.take(try page(answer([line("z", 90, #""replyTo":"a""#)], quotes: [line("a", 1)])))
        #expect(talk.message("a")?.text == "a" && talk.messages.count == 1)
    }

    @Test func theListOfChats() throws {
        let json = #"{"chats":[{"id":"t","kind":"team","name":"Viola Team","about":"","photo":null,"clientId":null,"people":[{"standing":"admin","id":1,"name":"Sara","photo":"/p.jpg","tag":"Designer","isClient":false,"clientId":null,"isOnline":true,"lastSeen":1798000000}],"rules":{"canSend":true,"canSendMedia":true,"canAdd":false,"canPin":false,"canChangeInfo":false,"seesHistory":true,"reactions":"some","pause":30},"last":\#(line("a", 1)),"unread":3,"revision":9,"isMarkedUnread":false,"isPinned":true,"isMuted":true,"isArchived":false,"pinned":[]},{"id":"x","kind":"future"}],"people":[{"id":4,"name":"Karo","photo":null,"tag":null,"isClient":true,"clientId":8,"isOnline":false,"lastSeen":null}]}"#
        let list = try JSONDecoder().decode(ChatList.Raw.self, from: Data(json.utf8)).at(site)
        let team = try #require(list.chats.first)
        #expect(list.chats.count == 1, "A kind that this app does not know yet is left out, and the others stay")
        #expect(team.people[0].photo == "https://example.com/p.jpg" && team.people[0].standing == .admin && team.rules.pause == 30 && team.rules.reactions == .some && team.last?.id == "a" && team.revision == 9 && team.isPinned && team.isMuted)
        #expect(list.people[0].clientId == 8 && list.people[0].standing == .member)
    }

    @Test func whoCanJoin() {
        var rose = Chat(id: "r", kind: .client, name: "Rose", people: [ChatPerson(id: 1, name: "Me", standing: .admin)])
        rose.clientId = 8
        var guest = ChatPerson(id: 2, name: "Guest", isClient: true)
        guest.clientId = 8
        var stranger = guest
        (stranger.id, stranger.clientId) = (3, 9)
        #expect(rose.canTake(guest) && !rose.canTake(stranger) && rose.canTake(ChatPerson(id: 4, name: "Karo")) && !rose.canTake(rose.people[0]))
        let group = Chat(id: "g", kind: .group, name: "G", people: rose.people), team = Chat(id: "t", kind: .team, name: "T", people: rose.people)
        #expect(!group.canTake(guest) && !team.canTake(ChatPerson(id: 4, name: "Karo")) && !team.may(.add, 1) && team.may(.manage, 1))
    }

    @Test func whatIsSent() {
        var one = ChatMessage(id: "m", from: 1, text: "Look")
        one.media = [ChatMedia(id: "new", kind: .voice, address: "file:///v.m4a", name: "voice.m4a", seconds: 2.5, wave: [1, 2]), ChatMedia(id: "old", kind: .photo, address: "https://example.com/f")]
        one.media[1].source = "f1"
        (one.replyTo, one.forwardedFrom) = ("a", "Sara")
        let body = one.body(uploads: ["new": "u1"])
        #expect(body["id"] == .string("m") && body["replyTo"] == .string("a") && body["forwardedFrom"] == .string("Sara"))
        #expect(body["media"] == .list([.object(["upload": .string("u1"), "kind": .string("voice"), "name": .string("voice.m4a"), "seconds": .number(2.5), "wave": .list([.int(1), .int(2)])]), .object(["file": .string("f1")])]))
        #expect(body["poll"] == nil && body["spot"] == nil)
        one.poll = ChatPoll(question: "Q", options: ["A", "B"])
        guard case .object(let poll)? = one.body(uploads: [:])["poll"] else { Issue.record("no poll"); return }
        #expect(poll["options"] == .list([.string("A"), .string("B")]) && poll["showsVoters"] == .bool(true))
    }

    @Test func anAlertLeadsToItsChat() {
        #expect(Destination("/?chat=a1&message=m7") == .chat("a1", message: "m7"))
        #expect(Destination("/?chat=9F1C2B7E-3D44-4A55-8B66-0C77D88E99FA") == .chat("9F1C2B7E-3D44-4A55-8B66-0C77D88E99FA"))
        #expect(Destination("/?chat=") == .unknown && Destination("https://evil.example/?chat=1") == .unknown)
    }
}
