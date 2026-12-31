import Foundation
import Testing
@testable import WorkspaceCore

/// The chats against a real server on this computer, with invented people: `VIOLA_LOCAL=http://localhost:8123 swift test --filter ChatServerTests`.
/// Without that address it does not run. It never takes another host than this computer.
private let local = ProcessInfo.processInfo.environment["VIOLA_LOCAL"].flatMap(URL.init(string:)).flatMap { ["localhost", "127.0.0.1"].contains($0.host()) ? $0 : nil }

private final class Phone: NSObject, Transport, URLSessionTaskDelegate {
    private let session = URLSession(configuration: .ephemeral)
    func send(_ request: URLRequest) async throws -> Answer {
        let (data, response) = try await session.data(for: request, delegate: self), answer = response as? HTTPURLResponse
        return Answer(status: answer?.statusCode ?? 0, body: data, location: answer?.value(forHTTPHeaderField: "Location"))
    }
    func urlSession(_: URLSession, task _: URLSessionTask, willPerformHTTPRedirection _: HTTPURLResponse, newRequest _: URLRequest, completionHandler: @escaping @Sendable (URLRequest?) -> Void) { completionHandler(nil) }

    static func of(_ name: String, _ phone: Phone = Phone()) async throws -> Workspace {
        let workspace = Workspace(WorkspaceHTTP(site: local!, transport: phone, userAgent: "test"))
        _ = try await workspace.http.signIn(email: "\(name)@example.test", password: "local-only-1234")
        return workspace
    }
}

@Suite(.serialized, .enabled(if: local != nil)) struct ChatServerTests {
    @Test func aWholeConversation() async throws {
        let hisPhone = Phone(), herPhone = Phone()
        async let one = Phone.of("sara"), two = Phone.of("karo", hisPhone), three = Phone.of("admin"), four = Phone.of("guest", herPhone)
        let (sara, karo, admin, guest) = try await (one, two, three, four)
        let list = try await sara.chats(), team = try #require(list.chats.first { $0.kind == .team })
        let me = try #require(team.people.first { $0.name.hasPrefix("Sara") }).id, him = try #require(team.people.first { $0.name.hasPrefix("Karo") }).id
        #expect(!list.people.isEmpty && !list.people.contains(where: \.isClient))

        let group = ChatMessage.newId()
        try await sara.makeChat(group, name: "گرووپی نوێ", with: [him])
        var mine = ChatTalk(), his = ChatTalk()
        his.take(try await karo.talk(group))
        #expect(his.messages.count == 1 && his.messages[0].isNote)

        // A message, sent twice by a bad connection, stands there once.
        var hello = ChatMessage(from: me, text: "سڵاو Karo 👋")
        hello.state = .sending
        mine.messages = [hello]
        mine.confirm(try await sara.send(hello, uploads: [:], in: group))
        _ = try await sara.send(hello, uploads: [:], in: group)
        #expect(mine.messages.count == 1 && mine.messages[0].seq != nil && mine.messages[0].state == .sent)
        his.take(try await karo.talk(group, since: his.revision))
        #expect(his.messages.last?.text == "سڵاو Karo 👋" && his.messages.count == 2)
        #expect(try await karo.chats().chats.first { $0.id == group }?.unread == 1)

        // An answer, a reaction, an edit, a pin, and who has seen it.
        var answer = ChatMessage(from: him, text: "Yes")
        answer.replyTo = hello.id
        _ = try await karo.send(answer, uploads: [:], in: group)
        try await karo.react("👍", to: hello.id, in: group)
        try await karo.readChats([(group, answer.id)])
        try await sara.edit(hello.id, "Hello Karo", in: group)
        try await sara.pin(hello.id, true, in: group)
        #expect(try await sara.seen(hello.id, in: group).map(\.person) == [him])
        mine.take(try await sara.talk(group, since: 0))
        let now = try #require(mine.message(hello.id))
        // The search finds it for both, also in capitals, and not for somebody outside the group.
        #expect(try await karo.findInChats("HELLO karo").contains { $0.chat == group && $0.message.id == hello.id })
        #expect(try await sara.findInChats("100% nowhere_").isEmpty)
        #expect(try await !admin.findInChats("Hello Karo").contains { $0.message.id == hello.id })
        #expect(now.text == "Hello Karo" && now.isEdited && now.isPinned && now.reactions == [ChatReaction(emoji: "👍", people: [him])] && now.seen[him] != nil)
        #expect(mine.message(answer.id)?.replyTo == hello.id)
        #expect(try await sara.chats().chats.first { $0.id == group }?.pinned.map(\.id) == [hello.id])

        // A file in two parts, seen by the group and by nobody else.
        let bytes = Data((0 ..< 9_000_000).map { UInt8(truncatingIfNeeded: $0 &* 31) }), upload = ChatMessage.newId()
        try await sara.sendChatPart(upload, offset: 0, size: bytes.count, bytes.prefix(Workspace.chatPart))
        try await sara.sendChatPart(upload, offset: Workspace.chatPart, size: bytes.count, bytes.suffix(from: Workspace.chatPart))
        var post = ChatMessage(from: me)
        post.media = [ChatMedia(id: "x", kind: .file, address: "file:///x.bin", name: "Plan.bin", bytes: bytes.count)]
        let sent = try await sara.send(post, uploads: ["x": upload], in: group), file = try #require(sent.media.first)
        #expect(file.name == "Plan.bin" && file.bytes == bytes.count && file.source == file.id)
        let address = URLRequest(url: try #require(URL(string: file.address)))
        #expect(try await hisPhone.send(address).body == bytes)
        #expect(try await herPhone.send(address).status >= 300)

        // Sent on to the team without a new upload.
        var copy = ChatMessage(from: me)
        (copy.media, copy.forwardedFrom) = (sent.media.map(\.again), "Sara Example")
        #expect(try await sara.send(copy, uploads: [:], in: team.id).media.first?.bytes == bytes.count)

        // A poll and a place.
        var poll = ChatMessage(from: me)
        poll.poll = ChatPoll(question: "When?", options: ["Today", "Tomorrow"])
        _ = try await sara.send(poll, uploads: [:], in: group)
        try await karo.vote(1, on: poll.id, in: group)
        var place = ChatMessage(from: me)
        place.spot = ChatSpot(latitude: 36.19, longitude: 44.01, name: "Citadel")
        _ = try await sara.send(place, uploads: [:], in: group)
        mine.take(try await sara.talk(group, since: mine.revision))
        #expect(mine.message(poll.id)?.poll?.options[1].voters == [him] && mine.message(place.id)?.spot?.name == "Citadel")

        // Rules, roles and going away.
        var rules = ChatRules()
        rules.canSend = false
        try await sara.change(group, ["rules": rules.body, "name": .string("Shoot"), "about": .string("Sunday")])
        await #expect(throws: WorkspaceError.self) { _ = try await karo.send(ChatMessage(from: him, text: "No"), uploads: [:], in: group) }
        try await sara.set(him, as: .admin, in: group)
        _ = try await karo.send(ChatMessage(from: him, text: "Now"), uploads: [:], in: group)
        try await sara.change(group, ["muted": .bool(true)])
        try await sara.pinChats([group])
        try await sara.delete([answer.id], in: group)
        let changed = try #require(try await sara.chats().chats.first)
        #expect(changed.id == group && changed.isPinned && changed.isMuted && changed.name == "Shoot" && changed.about == "Sunday" && changed.rules == rules && changed.person(him)?.standing == .admin)
        his.take(try await karo.talk(group, since: his.revision))
        #expect(his.message(answer.id) == nil)
        try await sara.archiveChats([group], true)
        #expect(try await sara.chats().chats.first { $0.id == group }?.isArchived == true)
        try await sara.remove(him, from: group)
        await #expect(throws: WorkspaceError.self) { _ = try await karo.talk(group) }
        try await sara.leaveChats([group])
        #expect(try await sara.chats().chats.contains { $0.id == group } == false)
        await #expect(throws: WorkspaceError.self) { try await sara.leaveChats([team.id]) }

        // A client is in no chat until somebody of the agency brings them into their own.
        #expect(try await guest.chats().chats.isEmpty)
        await #expect(throws: WorkspaceError.self) { _ = try await guest.talk(team.id) }
        let rose = try #require(try await admin.chats().chats.first { $0.kind == .client }), visitor = try #require(try await admin.chats().people.first(where: \.isClient))
        #expect(visitor.clientId == rose.clientId && visitor.clientId != nil)
        if rose.canTake(visitor) { try await admin.add([visitor.id], to: rose.id) }
        #expect(try await guest.chats().chats.map(\.id) == [rose.id])
        try await admin.remove(visitor.id, from: rose.id)
    }

    @Test func olderPages() async throws {
        let sara = try await Phone.of("admin"), group = ChatMessage.newId()
        try await sara.makeChat(group, name: "Long", with: [])
        for number in 1 ... 90 { _ = try await sara.send(ChatMessage(from: 1, text: "\(number)"), uploads: [:], in: group) }
        var talk = ChatTalk()
        talk.take(try await sara.talk(group))
        #expect(talk.messages.last?.text == "90" && talk.hasMore && talk.messages.count < 91)
        let revision = talk.revision
        talk.take(try await sara.talk(group, before: talk.oldest), isOlder: true)
        #expect(!talk.hasMore && talk.revision == revision && talk.messages.filter { !$0.isNote }.map(\.text) == (1 ... 90).map(String.init))
        // Far above: one answer reaches the message, the calendar knows it, and nobody has seen it yet.
        let days = try await sara.chatDays(group)
        #expect(days.count == 1 && days[0].message == talk.messages.first { !$0.isNote }?.id)
        var far = ChatTalk()
        far.take(try await sara.talk(group))
        far.take(try await sara.talk(group, before: far.oldest, to: days[0].message), isOlder: true)
        #expect(far.message(days[0].message) != nil)
        #expect(try await sara.seen(days[0].message, in: group).isEmpty)
        try await sara.leaveChats([group])
    }

    @Test func aBigFileIsSeenBeforeItIsThere() async throws {
        let hisPhone = Phone()
        async let one = Phone.of("sara"), two = Phone.of("karo", hisPhone)
        let (sara, karo) = try await (one, two)
        let team = try #require(try await sara.chats().chats.first { $0.kind == .team })
        let me = try #require(team.people.first { $0.name.hasPrefix("Sara") }).id, him = try #require(team.people.first { $0.name.hasPrefix("Karo") }).id
        let group = ChatMessage.newId()
        try await sara.makeChat(group, name: "Big files", with: [him])
        var random = SystemRandomNumberGenerator()
        let bytes = (0 ..< 5_625_000).reduce(into: Data(capacity: 45_000_000)) { all, _ in withUnsafeBytes(of: random.next()) { all.append(contentsOf: $0) } }
        var post = ChatMessage(from: me, text: "Plan")
        post.media = [ChatMedia(id: "x", kind: .file, address: "file:///x.bin", name: "گەورە.bin", bytes: bytes.count)]
        let upload = ChatMessage.newId()
        #expect(try await sara.announce(post, upload: upload, poster: nil, in: group).media.first?.waiting == 0)
        func seen() async throws -> ChatMessage {
            var talk = ChatTalk()
            talk.take(try await karo.talk(group))
            return try #require(talk.message(post.id))
        }
        #expect(try await seen().media.first?.waiting != nil)
        #expect(try await seen().text == "Plan")
        // The last part first, as after a closed app: the server knows which ones it has.
        let pieces = ChatPieces.missing(size: bytes.count, have: []), last = try #require(pieces.last)
        func send(_ piece: Int) async throws {
            let range = ChatPieces.range(piece, size: bytes.count)
            try await sara.sendChatPart(upload, offset: range.lowerBound, size: bytes.count, bytes.subdata(in: range))
        }
        try await send(last)
        #expect(try await sara.chatParts(upload) == [last])
        for piece in ChatPieces.missing(size: bytes.count, have: [last]) { try await send(piece) }
        try await sara.ready(post.id, in: group)
        var there = try await seen()
        for _ in 0 ..< 120 where there.media.first?.waiting != nil { try await Task.sleep(for: .milliseconds(500)); there = try await seen() }
        let file = try #require(there.media.first)
        #expect(file.waiting == nil && file.name == "گەورە.bin" && file.bytes == bytes.count)
        var address = URLRequest(url: try #require(URL(string: file.address)))
        #expect(try await hisPhone.send(address).body == bytes)
        address.setValue("bytes=30000000-30999999", forHTTPHeaderField: "Range")
        let middle = try await hisPhone.send(address)
        #expect(middle.status == 206 && middle.body == bytes.subdata(in: 30_000_000 ..< 31_000_000))
        try await sara.leaveChats([group])
    }
}
