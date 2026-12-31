import Foundation
import Testing
@testable import WorkspaceCore

struct ChatKeepingTests {
    private let site = URL(string: "https://example.com")!
    private static let mega = 1 << 20, giga = 1 << 30
    private func list(_ more: String) throws -> ChatList { try JSONDecoder().decode(ChatList.Raw.self, from: Data(#"{"chats":[],"people":[]\#(more)}"#.utf8)).at(site) }
    private func media(_ kind: ChatMedia.Kind, _ mega: Double) -> ChatMedia { ChatMedia(kind: kind, address: "file:///x", bytes: Int(mega * Double(1 << 20))) }

    // MARK: What the server allows

    @Test func theServerSaysHowLargeAFileMayBe() throws {
        let new = try list(#","files":{"limits":{"photo":30,"video":1700,"voice":20,"music":1700,"file":1700},"phone":20}"#).limits
        #expect(new.isNew && new.phone == 20 && new.megabytes(.video) == 1700 && new.megabytes(.photo) == 30)
        #expect(new.problem(media(.video, 1700)) == nil && new.problem(media(.photo, 30.1)) == "The file is larger than 30 MB.")
    }
    @Test func anOlderServerHasTheLimitsOfToday() throws {
        let old = try list("").limits
        #expect(!old.isNew && old.phone == 50 && old == ChatLimits())
        #expect([ChatMedia.Kind.photo, .video, .voice, .music, .file].map(old.megabytes) == [30, 300, 20, 50, 100])
        // Something unreadable there must not take the chats away.
        #expect(try list(#","files":{"limits":"?"}"#).limits == ChatLimits())
    }
    @Test func aBigFileIsSeenAtOnceOnlyOnANewServer() {
        var limits = ChatLimits()
        #expect(!limits.waits(media(.video, 21)))
        limits.isNew = true
        #expect(limits.waits(media(.video, 21)) && !limits.waits(media(.video, 20)))
    }
    @Test func bigFilesOfAnAlbumGoByThemselves() {
        var limits = ChatLimits(), one = ChatMessage(id: "m", from: 1, text: "Words")
        limits.isNew = true
        (one.replyTo, one.media) = ("r", [media(.photo, 2), media(.video, 90), media(.photo, 3), media(.video, 40)])
        let all = one.apart(limits)
        #expect(all.map(\.media.count) == [2, 1, 1] && all.map(\.text) == ["Words", "", ""] && all.map(\.replyTo) == ["r", nil, nil])
        #expect(Set(all.map(\.id)).count == 3 && all[0].id == "m" && all.allSatisfy { $0.from == 1 })
        limits.isNew = false
        #expect(one.apart(limits) == [one])
        one.media = [media(.video, 90)]
        limits.isNew = true
        #expect(one.apart(limits) == [one])
        // Only big ones: the words stay with the first.
        one.media = [media(.video, 90), media(.video, 91)]
        #expect(one.apart(limits).map(\.text) == ["Words", ""] && one.apart(limits)[0].id == "m")
    }

    // MARK: Parts

    @Test func onlyMissingPartsAreSent() {
        let part = Workspace.chatPart
        #expect(ChatPieces.missing(size: part * 3 + 5, have: [0, 2]) == [1, 3])
        #expect(ChatPieces.missing(size: part * 2, have: []) == [0, 1])
        #expect(ChatPieces.missing(size: part * 2, have: [1, 0, 7]).isEmpty)
        #expect(ChatPieces.range(1, size: part + 5) == part ..< part + 5)
        #expect(ChatPieces.percent(0, of: 100) == 0 && ChatPieces.percent(999, of: 1000) == 99 && ChatPieces.percent(1200, of: 1000) == 100 && ChatPieces.percent(1, of: 0) == 0)
    }
    @Test func whatIsHereOfAFile() throws {
        var here = ChatRanges()
        here.insert(0 ..< 10); here.insert(20 ..< 30); here.insert(8 ..< 12); here.insert(5 ..< 5)
        #expect(here.bytes == 22 && here.end(from: 3) == 12 && here.end(from: 12) == 12 && here.end(from: 25) == 30)
        #expect(here.gap(from: 0, size: 40) == 12 ..< 20 && here.gap(from: 22, size: 40) == 30 ..< 40 && !here.isWhole(40))
        here.insert(12 ..< 20); here.insert(30 ..< 40)
        #expect(here.isWhole(40) && here.gap(from: 0, size: 40) == nil)
        #expect(try JSONDecoder().decode(ChatRanges.self, from: JSONEncoder().encode(here)) == here)
    }

    // MARK: What the phone keeps

    private func shelf(_ files: [(String, Double, Double)]) -> ChatShelf {
        var shelf = ChatShelf()
        for (id, giga, days) in files { shelf.add(ChatShelf.File(id: id, path: id + "/a", chat: id.hasPrefix("x") ? "x" : "y", kind: .video, bytes: Int(giga * Double(Self.giga)), opened: .now - days * 86400)) }
        return shelf
    }
    @Test func theOneOpenedLongestAgoGoesFirst() {
        let all = shelf([("a", 2, 1), ("b", 2, 9), ("c", 2, 5)]), much = 100 * Self.giga
        #expect(all.leaving(limit: 6 * Self.giga, free: much, busy: []).isEmpty)
        #expect(all.leaving(limit: 5 * Self.giga, free: much, busy: []) == ["b"])
        #expect(all.leaving(limit: 3 * Self.giga, free: much, busy: []) == ["b", "c"])
        // What is being sent or played stays.
        #expect(all.leaving(limit: 5 * Self.giga, free: much, busy: ["b"]) == ["c"])
    }
    @Test func fiveGigabytesOfThePhoneStayFree() {
        let all = shelf([("a", 2, 1), ("b", 2, 9)])
        #expect(all.leaving(limit: 50 * Self.giga, free: 4 * Self.giga, busy: []) == ["b"])
        #expect(all.leaving(limit: 50 * Self.giga, free: 0, busy: []) == ["b", "a"])
        #expect(all.leaving(limit: 50 * Self.giga, free: 5 * Self.giga, busy: []).isEmpty)
        // Room for one that is about to come.
        #expect(all.leaving(limit: 50 * Self.giga, free: 6 * Self.giga, room: 2 * Self.giga, busy: []) == ["b"])
        #expect(all.leaving(limit: 5 * Self.giga, free: 60 * Self.giga, room: 2 * Self.giga, busy: []) == ["b"])
        #expect(all.hasRoom(2 * Self.giga, free: 4 * Self.giga, busy: []) && !all.hasRoom(4 * Self.giga, free: 4 * Self.giga, busy: []) && !all.hasRoom(2 * Self.giga, free: 4 * Self.giga, busy: ["a"]))
    }
    @Test func filesNobodyOpenedForAWeekGo() {
        let all = shelf([("a", 1, 1), ("b", 1, 9), ("c", 1, 40)]), much = 100 * Self.giga
        #expect(all.leaving(limit: much, free: much, days: ChatShelf.Keep.week.days, busy: []) == ["c", "b"])
        #expect(all.leaving(limit: much, free: much, days: ChatShelf.Keep.month.days, busy: []) == ["c"])
        #expect(all.leaving(limit: much, free: much, days: ChatShelf.Keep.always.days, busy: []).isEmpty)
        #expect(all.leaving(limit: much, free: much, days: 7, busy: ["c"]) == ["b"])
    }
    @Test func aRemovedFileDoesNotComeBackByItself() {
        var all = shelf([("a", 1, 1), ("x1", 3, 1)])
        #expect(all.sizes == [.video: 4 * Self.giga] && all.chats.map(\.chat) == ["x", "y"] && all.bytes == 4 * Self.giga)
        all.remove(["a"])
        #expect(all.files["a"] == nil && all.isGone("a") && !all.isGone("x1"))
        all.add(ChatShelf.File(id: "a", path: "a/a", chat: "y", kind: .music, bytes: 5, opened: .now))
        #expect(!all.isGone("a") && all.sizes[.file] == 5)
    }
    @Test func aSentFileGetsTheNameOfTheServer() {
        var all = shelf([("mine", 1, 1)])
        all.rename("mine", to: "42")
        #expect(all.files["mine"] == nil && all.files["42"]?.path == "mine/a" && all.files["42"]?.id == "42")
    }
    @Test func theFolderOfTheAppMovesWithEveryUpdate() {
        let now = URL(filePath: "/new place/chat-files/7", directoryHint: .isDirectory)
        #expect(ChatShelf.moved("file:///old/chat-files/7/abc/my%20film.mp4", to: now) == now.appending(path: "abc/my film.mp4").absoluteString)
        #expect(ChatShelf.moved("https://example.com/chat-files/1", to: now) == "https://example.com/chat-files/1")
        #expect(ChatShelf.moved("file:///old/tmp/a.jpg", to: now) == "file:///old/tmp/a.jpg")
    }

    @Test func whatComesByItself() {
        func comes(_ kind: ChatMedia.Kind, _ mega: Double, _ net: ChatNet) -> Bool { net.brings(media(kind, mega)) }
        #expect(comes(.photo, 5, .wifi) && comes(.photo, 5, .mobile) && !comes(.photo, 5, .saving))
        #expect(comes(.voice, 5, .wifi) && comes(.voice, 5, .mobile) && comes(.voice, 5, .saving))
        #expect(comes(.video, 200, .wifi) && !comes(.video, 201, .wifi) && !comes(.video, 5, .mobile) && !comes(.video, 5, .saving))
        #expect(comes(.file, 200, .wifi) && comes(.music, 9, .wifi) && !comes(.file, 1, .mobile))
        var late = media(.photo, 5)
        late.waiting = 40
        #expect(!ChatNet.wifi.brings(late))
    }

    // MARK: Waiting messages

    private func message(_ waiting: String) throws -> ChatMessage {
        try JSONDecoder().decode(ChatMessage.Answer.self, from: Data(#"{"message":{"id":"m","seq":4,"from":1,"text":"","at":1,"media":[{"id":"f","kind":"video","address":"/f","preview":"/p","name":"a.mp4"\#(waiting)}],"reactions":[],"isEdited":false,"isPinned":false}}"#.utf8)).at(site)
    }
    @Test func aFileOnItsWaySaysHowFar() throws {
        #expect(try message("").media[0].waiting == nil && message(#","waiting":null"#).media[0].waiting == nil)
        #expect(try message(#","waiting":40"#).media[0].waiting == 40 && message(#","waiting":40"#).isWaiting)
        #expect(try message(#","waiting":-1"#).media[0].isBroken && !message("").isWaiting)
    }
    @Test func myOwnFileStaysMineWhileItIsOnItsWay() throws {
        var mine = ChatMessage(id: "m", from: 1), talk = ChatTalk()
        mine.media = [ChatMedia(id: "local", kind: .video, address: "file:///a.mp4", preview: "file:///a.jpg")]
        talk.messages = [mine]
        talk.confirm(try message(#","waiting":10"#))
        #expect(talk.messages[0].media[0].address == "file:///a.mp4" && talk.messages[0].media[0].waiting == 10)
        // Sent for good or not at all: only the phone knows.
        talk.messages[0].state = .failed
        talk.confirm(try message(#","waiting":20"#))
        #expect(talk.messages[0].state == .failed)
        talk.confirm(try message(""))
        #expect(talk.messages[0].state == .sent && talk.messages[0].media[0].waiting == nil)
        #expect(talk.kept.messages[0].media[0].address == "https://example.com/f")
    }
    @Test func whatIsSentOfAWaitingMessage() throws {
        var one = ChatMessage(id: "m", from: 1, text: "Look")
        one.media = [ChatMedia(kind: .video, address: "file:///a.mp4", name: "a.mp4", bytes: 90_000_000, width: 1920, height: 1080, seconds: 12.5)]
        #expect(one.body(waiting: "u1", poster: "u2")["media"] == .list([.object([
            "upload": .string("u1"), "kind": .string("video"), "name": .string("a.mp4"), "seconds": .number(12.5), "waiting": .bool(true), "size": .int(90_000_000), "poster": .string("u2"), "width": .int(1920), "height": .int(1080)
        ])]))
        one.media[0] = ChatMedia(kind: .file, address: "file:///a.zip", name: "a.zip", bytes: 5)
        #expect(one.body(waiting: "u1", poster: nil)["media"] == .list([.object(["upload": .string("u1"), "kind": .string("file"), "name": .string("a.zip"), "waiting": .bool(true), "size": .int(5)])]))
    }

    // MARK: What is asked

    private final class Server: Transport, @unchecked Sendable {
        var asked: [URLRequest] = [], answers: [String: Answer] = [:]
        func send(_ request: URLRequest) async throws -> Answer {
            asked.append(request)
            let path = request.url!.path()
            if path.hasSuffix("/csrf") { return Answer(status: 200, body: Data(#"{"token":"t"}"#.utf8)) }
            return answers.first { path.hasSuffix($0.key) }?.value ?? Answer(status: 200, body: Data("{}".utf8))
        }
    }
    private func workspace(_ answers: [String: String], status: Int = 200) -> (Workspace, Server) {
        let server = Server()
        server.answers = answers.mapValues { Answer(status: status, body: Data($0.utf8)) }
        return (Workspace(WorkspaceHTTP(site: site, transport: server, userAgent: "me")), server)
    }
    @Test func newAppsSaySoInEveryChatRequest() async throws {
        let (workspace, server) = workspace(["workspace/chats": #"{"chats":[],"people":[]}"#])
        _ = try await workspace.chats()
        try await workspace.leaveChats(["a"])
        #expect(server.asked.filter { $0.url!.path().contains("/workspace/chats") }.allSatisfy { $0.value(forHTTPHeaderField: "X-Viola-Files") == "2" })
        #expect(server.asked.first { $0.url!.path().hasSuffix("csrf") }?.value(forHTTPHeaderField: "X-Viola-Files") == nil)
    }
    @Test func aPartThatIOSSendsByItself() async throws {
        let (workspace, _) = workspace([:])
        let (request, body) = try await workspace.chatPartRequest("u1", piece: 1, size: Workspace.chatPart + 3, Data("abc".utf8))
        let words = String(decoding: body, as: UTF8.self)
        #expect(request.httpMethod == "POST" && request.url?.path() == "/clients-calendar/workspace/chats/upload" && request.httpBody == nil)
        #expect(request.value(forHTTPHeaderField: "X-CSRF-TOKEN") == "t" && request.value(forHTTPHeaderField: "X-Viola-Files") == "2" && request.value(forHTTPHeaderField: "User-Agent") == "me")
        #expect(words.contains("name=\"offset\"\r\n\r\n\(Workspace.chatPart)\r\n") && words.contains("name=\"size\"\r\n\r\n\(Workspace.chatPart + 3)\r\n") && words.contains("abc"))
        let type = try #require(request.value(forHTTPHeaderField: "Content-Type"))
        #expect(words.hasPrefix("--" + type.replacingOccurrences(of: "multipart/form-data; boundary=", with: "")))
    }
    @Test func theServerKnowsWhichPartsItHas() async throws {
        let (workspace, _) = workspace(["upload/u1": #"{"received":6291456,"parts":[0,2]}"#])
        #expect(try await workspace.chatParts("u1") == [0, 2])
    }
    @Test func aFileThatIsThere() async throws {
        let line = #""message":{"id":"m","seq":4,"from":1,"text":"","at":1,"media":[],"reactions":[],"isEdited":false,"isPinned":false}"#
        #expect(try await workspace(["m/ready": "{\(line)}"]).0.ready("m", in: "c").isWorking == false)
        #expect(try await workspace(["m/ready": #"{\#(line),"working":true}"#], status: 202).0.ready("m", in: "c").isWorking)
        await #expect(throws: WorkspaceError.invalid("No film.", fields: [:])) { try await workspace(["m/ready": #"{"message":"No film."}"#], status: 422).0.ready("m", in: "c") }
    }
    @Test func theLimitOfEachPhone() async throws {
        let (workspace, server) = workspace(["chats/storage": #"{"people":[{"id":5,"gb":50},{"id":6,"gb":20}]}"#])
        #expect(try await workspace.chatStorage() == [5: 50, 6: 20])
        try await workspace.setChatStorage(5, to: 100)
        #expect(server.asked.last?.httpMethod == "PUT" && server.asked.last?.url?.path().hasSuffix("workspace/chats/storage/5") == true && server.asked.last?.httpBody == Data(#"{"gb":100}"#.utf8))
        #expect(ChatLimits.gigabytes("120") == 120 && ChatLimits.gigabytes("0") == nil && ChatLimits.gigabytes("1001") == nil && ChatLimits.gigabytes("x") == nil)
    }
    @Test func aJobIsKeptForTheNextStart() throws {
        var one = ChatMessage(id: "m", from: 1)
        one.media = [media(.video, 90)]
        let job = ChatJob(chat: "c", message: one, isBig: true)
        #expect(job.uploads.count == 1 && job.uploads[one.media[0].id] != nil && !job.isShown)
        #expect(try JSONDecoder().decode(ChatJob.self, from: JSONEncoder().encode(job)) == job)
    }
    @Test func whatIsBeingSentStays() throws {
        var one = ChatMessage(id: "m", from: 1)
        one.media = [media(.video, 90)]
        var job = ChatJob(chat: "c", message: one, isBig: true)
        #expect(job.held == [one.media[0].id])
        job.hold(["there"])
        #expect(job.held == [one.media[0].id, "there"])
        #expect(try JSONDecoder().decode(ChatJob.self, from: JSONEncoder().encode(job)).held == job.held)
    }
    /// A file of this phone is shown for the one of the server, until it is taken away here.
    @Test func aFileThatLeftThePhoneIsTheServersAgain() throws {
        var mine = ChatMessage(id: "m", from: 1), talk = ChatTalk()
        mine.media = [ChatMedia(id: "local", kind: .video, address: "file:///chat-files/5/local/a.mp4", preview: "file:///chat-files/5/local/preview.jpg")]
        talk.messages = [mine]
        talk.confirm(try message(""))
        let shown = try #require(talk.messages[0].media.first)
        #expect(shown.address.hasPrefix("file:") && shown.key == "f" && shown.online == "https://example.com/f")
        let other = talk.letGo(["other"])
        #expect(!other && talk.messages[0].media[0].address.hasPrefix("file:"))
        let mine2 = talk.letGo(["f"])
        #expect(mine2)
        #expect(talk.messages[0].media[0].address == "https://example.com/f" && talk.messages[0].media[0].preview == "https://example.com/p")
    }
    @Test func aMessageFindsItsFilesAfterAnUpdateOfTheApp() {
        var one = ChatMessage(id: "m", from: 1)
        one.media = [ChatMedia(kind: .video, address: "file:///old/chat-files/5/a/a%20b.mp4", preview: "file:///old/chat-files/5/a/preview.jpg")]
        let moved = one.moved(to: URL(filePath: "/new/chat-files/5", directoryHint: .isDirectory))
        #expect(moved.media[0].address == "file:///new/chat-files/5/a/a%20b.mp4" && moved.media[0].preview == "file:///new/chat-files/5/a/preview.jpg")
    }
}
