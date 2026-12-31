import Foundation
import Observation
import SwiftUI
import WorkspaceCore

/// Every chat this person is in, and what was written there. It opens with what the phone kept, shows a change before the
/// server has confirmed it, and takes the change back when the server says no.
@Observable
final class ChatDesk {
    /// Messages on their way to another chat. They wait there over the field until they are sent.
    struct Parcel: Equatable {
        var messages: [ChatMessage]
        var hidesNames = false
    }

    let me: Int
    private(set) var chats: [Chat] = []
    private(set) var talks: [String: ChatTalk] = [:]
    /// The people who can be put into a group.
    private(set) var people: [ChatPerson] = []
    /// By chat.
    var parcels: [String: Parcel] = [:]
    /// The chats are here, from the phone or the server.
    private(set) var isReady = false
    /// Why they are not.
    private(set) var problem: String?
    /// True while the chats are invented and nothing leaves this phone.
    private(set) var isSample = false
    /// How large a file may be.
    private(set) var limits = ChatLimits()
    /// The chat on the screen. New messages in it count as read.
    @ObservationIgnored private(set) var shown: String?

    @ObservationIgnored private weak var person: SignedIn?
    var app: AppModel? { person?.app }
    private let keeper = ChatKeeper.shared, sender = ChatSender.shared
    @ObservationIgnored private let workspace: Workspace
    @ObservationIgnored private var drafts: [String: String] = [:]
    /// Changes on their way. While there are any, the list of the server may still be the old one.
    @ObservationIgnored private var busy = 0
    @ObservationIgnored private var writes = 0
    @ObservationIgnored private var isAskedAfter = false
    /// How far chats were read here while the server does not know it yet, as without a connection.
    @ObservationIgnored private var lostReads: [String: String?] = [:]
    @ObservationIgnored private var lastAct: Task<Void, Never>?
    @ObservationIgnored private lazy var list = Fetch { [weak self] in await self?.ask() ?? true }
    @ObservationIgnored private var isListWaiting = false
    @ObservationIgnored private var syncing: [String: Fetch] = [:]
    /// Who is writing, recording or sending something right now.
    private(set) var doing: [ChatDoing] = []
    @ObservationIgnored private lazy var doings = Fetch(pauses: []) { [weak self] in await self?.askWhoIsDoing() ?? true }
    @ObservationIgnored private var forgetting: Task<Void, Never>?
    /// What this person does, as the others should see it, and what they were told last.
    @ObservationIgnored private var saying: (what: ChatDoing.What?, chat: String)?
    @ObservationIgnored private var said: (what: ChatDoing.What?, chat: String, at: ContinuousClock.Instant)?
    @ObservationIgnored private lazy var teller = Fetch(pauses: []) { [weak self] in await self?.tellWhatIDo() ?? true }
    @ObservationIgnored private var resting: Task<Void, Never>?
    /// The list of the chats is on the screen.
    @ObservationIgnored var isListed = false { didSet { if isListed { stirred = .now } } }
    /// Somebody looks at the chats, so what is new there should not wait.
    var isWatched: Bool { isListed || shown != nil }
    /// When something last happened in the chats, here or with somebody else.
    @ObservationIgnored private var stirred = ContinuousClock.now
    var quiet: Duration { stirred.duration(to: .now) }
    /// One for all chats: what is heard goes on when a chat is left.
    let player = ChatPlayer()
    @ObservationIgnored private var fetching: Set<String> = []
    /// One message after the other, so they arrive as they were written.
    @ObservationIgnored private var posts: [String: Task<Void, Never>] = [:]
    /// Written without a connection. They go out with the next answer of the server.
    @ObservationIgnored private var waiting: [(message: String, chat: String)] = []

    init(_ person: SignedIn) {
        (self.person, workspace, me) = (person, person.workspace, person.account.id)
        listen()
        #if DEBUG
        if Demo.isOn {
            pretend()
            return
        }
        #endif
        keeper.enter(me)
        sender.enter(me, workspace)
        sender.desk = self
        Task {
            await warm()
            goOn()
        }
    }

    #if DEBUG
    private func pretend() {
        guard let account = person?.account else { return }
        let sample = ChatSamples(me: account)
        (chats, people, isSample, isReady, problem) = (sample.chats, sample.people, true, true, nil)
        for (id, messages) in sample.talks {
            talks[id] = ChatTalk()
            talks[id]?.messages = messages
            settle(id)
        }
    }
    #endif

    /// What the phone kept, so the chats open full at once.
    private func warm() async {
        let workspace = workspace
        drafts = await Task.detached { workspace.http.kept("chat-drafts", as: [String: String].self) ?? [:] }.value
        guard let list = await Task.detached(operation: { workspace.keptChats() }).value else { return }
        if !isReady { take(list) }
        let ids = chats.map(\.id)
        let kept = await Task.detached { ids.compactMap { id in workspace.keptTalk(id).map { (id, $0) } } }.value
        for (id, talk) in kept where talks[id] == nil {
            var talk = talk
            for place in talk.messages.indices where talk.messages[place].seq == nil { talk.messages[place] = talk.messages[place].moved(to: ChatKeeper.folder(of: me)) }
            talks[id] = talk
            settle(id)
        }
    }

    /// Files that were on their way when the app was closed.
    private func goOn() {
        for job in sender.jobs {
            if messages(job.chat).contains(where: { $0.id == job.id }) {
                edit(job.id, in: job.chat) { one in
                    one.state = job.isStopped ? .failed : job.isShown ? .sent : .sending
                    if !job.isShown { one.media = job.message.media }
                }
            } else if !job.isShown {
                var one = job.message
                one.state = job.isStopped ? .failed : .sending
                talks[job.chat, default: ChatTalk()].messages.append(one)
                settle(job.chat)
            }
            if !job.isStopped { post(job.id, in: job.chat) }
        }
    }

    func chat(_ id: String) -> Chat? { chats.first { $0.id == id } }
    func messages(_ id: String) -> [ChatMessage] { talks[id]?.messages ?? [] }
    func message(_ id: String, in chat: String) -> ChatMessage? { talks[chat]?.message(id) }
    /// The others, each under the last message they have seen.
    func faces(_ id: String) -> [String: [Int]] { talks[id]?.faces(besides: me) ?? [:] }
    func name(of message: ChatMessage, in chat: Chat) -> String { message.from == me ? "You" : message.writer(in: chat) }
    func hasMore(_ id: String) -> Bool { talks[id]?.hasMore ?? false }
    func isKnown(_ id: String) -> Bool { isSample || talks[id].map { $0.revision > 0 || chat(id)?.revision == 0 } ?? false }
    private func isFresh(_ id: String) -> Bool { isSample || isKnown(id) && (talks[id]?.revision ?? 0) >= (chat(id)?.revision ?? 0) }

    // MARK: What is heard, seen and written when

    private func listen() {
        player.about = { [weak self] media in
            guard let self, let (chat, one) = place(of: media) else { return ChatPlayer.Track(media: media, title: media.name) }
            return track(media, of: one, in: chat)
        }
        // After a voice message the next one plays by itself.
        player.next = { [weak self] track in
            guard let self, track.media.kind == .voice, let chat = track.chat, let one = talks[chat]?.voice(after: track.media.id), let media = one.media.first(where: { $0.kind == .voice }) else { return nil }
            return self.track(media, of: one, in: chat)
        }
        keeper.chat = { [weak self] in self?.place(of: $0)?.chat }
        keeper.left = { [weak self] gone in
            guard let self else { return }
            for id in talks.keys { talks[id]?.letGo(gone) }
        }
        player.failed = { [weak self] in self?.person?.tell("This could not be played. Check your connection.", isProblem: true) }
    }
    private func track(_ media: ChatMedia, of one: ChatMessage, in id: String) -> ChatPlayer.Track {
        let name = chat(id).map { self.name(of: one, in: $0) } ?? ""
        return ChatPlayer.Track(media: media, title: media.kind == .voice ? name.ifEmpty("Voice message") : media.name.ifEmpty("Music"), chat: id, message: one.id)
    }
    private func place(of media: ChatMedia) -> (chat: String, message: ChatMessage)? {
        let first = shown.flatMap { id in talks[id].map { [(id, $0)] } } ?? []
        for (id, talk) in first + talks.map({ ($0.key, $0.value) }) { if let one = talk.messages.last(where: { $0.media.contains { $0.id == media.id } }) { return (id, one) } }
        return nil
    }
    /// Who sent a file, and when.
    func sender(of media: ChatMedia) -> (name: String, at: Date)? {
        guard let (id, one) = place(of: media), let chat = chat(id) else { return nil }
        return (name(of: one, in: chat), one.at)
    }

    /// What the phone knows of who has seen a message, before the server is asked.
    func seenHere(_ message: String, in id: String) -> [ChatSeen] { talks[id]?.seen(message, me: me) ?? [] }
    /// Everybody who has seen it. Nothing when the server did not say.
    func seen(_ message: String, in id: String) async -> [ChatSeen]? { isSample ? nil : try? await workspace.seen(message, in: id, me: me) }

    /// The days with messages that are on this phone, and those of the whole chat.
    func daysHere(_ id: String) -> [ChatDay] { talks[id]?.days ?? [] }
    func days(_ id: String) async -> [ChatDay]? { isSample ? nil : try? await workspace.chatDays(id) }

    // MARK: Staying up to date

    func refreshSoon() { Task { await refresh() } }

    /// Asked while an answer is on its way, it asks once more: that answer may be older than the reason to ask.
    func refresh() async {
        guard !isSample else { return }
        await list.run()
    }

    /// True when there is nothing left to ask for.
    private func ask() async -> Bool {
        let before = writes
        do {
            let list = try await workspace.chats()
            // It may be older than what was changed here meanwhile. After the last change on its way it is asked for again.
            if busy > 0 { isAskedAfter = true; return true }
            if writes != before { return await ask() }
            if !lostReads.isEmpty { tell(lostReads.map { ($0.key, $0.value) }, asksAfter: true); return true }
            take(list)
            problem = nil
            sendWaiting()
            sender.wake()
            fetchAhead()
            return true
        } catch {
            #if DEBUG
            if case WorkspaceError.server(404, _) = error, chats.isEmpty { pretend(); return true }
            #endif
            if case WorkspaceError.signedOut = error { person?.app.expired(); return true }
            if error is CancellationError { return true }
            problem = error.localizedDescription
            return false
        }
    }

    private func take(_ list: ChatList) {
        (people, limits) = (list.people, list.limits)
        keeper.set(limit: list.limits.phone)
        chats = list.chats.map { one in
            var chat = one
            chat.draft = drafts[one.id] ?? ""
            if one.id == shown { (chat.unread, chat.isMarkedUnread) = (0, false) }
            return chat
        }
        isReady = true
        let here = Set(chats.map(\.id))
        for id in talks.keys { if here.contains(id) { settle(id) } else { talks[id] = nil } }
    }

    /// Somebody wrote, or has read something.
    func moved(isOnlySeen: Bool) {
        guard !isSample else { return }
        stirred = .now
        if let shown { Task { await sync(shown) } }
        guard !isOnlySeen, !isListWaiting else { return }
        // The host takes few connections at once. The chat on the screen comes first, and each phone asks for the list at a moment of its own.
        isListWaiting = true
        Task {
            try? await Task.sleep(for: .milliseconds(Int.random(in: shown == nil ? 0 ..< 120 : 400 ..< 1500)))
            isListWaiting = false
            await refresh()
        }
    }

    /// Brings what changed in a chat since the last time.
    func sync(_ id: String) async {
        guard !isSample else { return }
        let fetch = syncing[id] ?? Fetch { [weak self] in await self?.load(id) ?? true }
        syncing[id] = fetch
        await fetch.run()
    }

    /// False when it should be tried again. Only the chat on the screen is worth that, the others come with the list.
    private func load(_ id: String) async -> Bool {
        do {
            let page = try await workspace.talk(id, since: talks[id].flatMap { $0.revision > 0 ? $0.revision : nil })
            var talk = talks[id] ?? ChatTalk()
            let isNews = talk.revision > 0
            let lost = Set(page.gone), files = talk.messages.filter { lost.contains($0.id) }.flatMap(\.media).map(\.key)
            talk.take(page)
            for one in page.gone { sender.drop(one) }
            keeper.remove(files)
            if talks[id] != talk { withAnimation(talks[id] == nil ? nil : .snappy(duration: 0.3)) { talks[id] = talk; settle(id) }; save(id) }
            if id == shown, page.messages.contains(where: { $0.from != me && !$0.isNote }) { readShown() }
            // Who has just sent something is not writing any more.
            let done = Set(page.messages.compactMap(\.from))
            if doing.contains(where: { $0.chat == id && done.contains($0.person) }) { withAnimation(.snappy(duration: 0.3)) { doing.removeAll { $0.chat == id && done.contains($0.person) } } }
            if isNews || id == shown { keeper.wish(page.messages.suffix(30).reversed().flatMap(\.media)) }
            let pictures = page.messages.suffix(12).flatMap(\.media).compactMap { $0.preview ?? ($0.kind == .photo ? $0.address : nil) }
            if !pictures.isEmpty { Task(priority: .utility) { await Pictures.shared.fetch(pictures, until: .now + 60) } }
            return true
        } catch WorkspaceError.signedOut { person?.app.expired(); return true } catch { return error is CancellationError || id != shown }
    }

    // MARK: Who is writing

    /// Asked for only while somebody looks at the chats.
    func lookWhoIsDoing() {
        guard isWatched, !isSample else { return }
        stirred = .now
        Task { await doings.run() }
    }
    private func askWhoIsDoing() async -> Bool {
        // A lost answer leaves nobody writing for ever.
        let now = (try? await workspace.chatDoings()) ?? []
        if now != doing { withAnimation(.snappy(duration: 0.3)) { doing = now } }
        forgetting?.cancel()
        forgetting = now.isEmpty ? nil : Task { [weak self] in
            try? await Task.sleep(for: .seconds(9))
            guard !Task.isCancelled, let self else { return }
            if isWatched { lookWhoIsDoing() } else { doing = [] }
        }
        return true
    }
    func doing(in chat: Chat) -> [ChatDoing.Group] { doing.isEmpty ? [] : ChatDoing.groups(doing, in: chat) }

    /// Somebody changed the words. After a few quiet seconds they are not writing any more.
    func writes(_ isWriting: Bool, in id: String) {
        resting?.cancel()
        guard isWriting else { return say(nil, in: id) }
        say(.typing, in: id)
        resting = Task { [weak self] in
            try? await Task.sleep(for: .seconds(5))
            if !Task.isCancelled { self?.say(nil, in: id) }
        }
    }
    /// What this person does in a chat, for the others to see. Nothing ends it.
    func say(_ what: ChatDoing.What?, in id: String) {
        guard !isSample else { return }
        if let said, said.chat == id, said.what == what, what == nil || said.at.duration(to: .now) < ChatDoing.renewal { return }
        if said == nil, what == nil { return }
        (said, stirred) = ((what, id, .now), .now)
        saying = (what, id)
        Task { await teller.run() }
    }
    private func tellWhatIDo() async -> Bool {
        guard let saying else { return true }
        // Worth nothing a moment later, so a lost one is not sent again.
        try? await workspace.say(saying.what, in: saying.chat)
        return true
    }
    /// Runs while files are on their way.
    private func saying<Value>(_ what: ChatDoing.What?, in id: String, _ work: () async throws -> Value) async rethrows -> Value {
        guard let what else { return try await work() }
        resting?.cancel()
        let telling = Task { while !Task.isCancelled { say(what, in: id); try? await Task.sleep(for: ChatDoing.renewal) } }
        defer { telling.cancel() }
        return try await work()
    }

    /// The page before the first message here. False when there is none, or no connection.
    @discardableResult
    func older(_ id: String, to message: String? = nil) async -> Bool {
        guard hasMore(id), let before = talks[id]?.oldest, fetching.insert(id).inserted else { return false }
        defer { fetching.remove(id) }
        guard let page = try? await workspace.talk(id, before: before, to: message) else { return false }
        talks[id]?.take(page, isOlder: true)
        // A far way back is only passed through.
        if message == nil, id == shown { keeper.wish(page.messages.suffix(30).reversed().flatMap(\.media)) }
        return !page.messages.isEmpty
    }

    /// Goes back page by page until this message is here. For a search and the lists of files: everything there is, up to a limit.
    func reach(_ message: String?, in id: String) async {
        // An alert may be faster than its message.
        if let message, !messages(id).contains(where: { $0.id == message }) { await sync(id) }
        for _ in 0 ..< 30 {
            if let message, messages(id).contains(where: { $0.id == message }) { return }
            guard !Task.isCancelled, await older(id, to: message) else { return }
        }
    }

    /// Messages with these words in all chats, the newest first.
    func find(_ words: String) async throws -> [ChatFound] {
        guard isSample else { return try await workspace.findInChats(words) }
        return talks.flatMap { chat, talk in talk.messages.filter { !$0.isNote && $0.text.localizedStandardContains(words) }.map { ChatFound(chat: chat, message: $0) } }.sorted { $0.message.at > $1.message.at }
    }

    /// Chats with something new are read into the phone before they are opened, two at a time.
    private func fetchAhead() {
        let stale = chats.filter { !isFresh($0.id) && ($0.last != nil || $0.revision > 0) }.sorted { ($0.last?.at ?? .distantPast) > ($1.last?.at ?? .distantPast) }.prefix(40).map(\.id)
        guard !stale.isEmpty else { return }
        Task(priority: .utility) {
            try? await Task.sleep(for: .milliseconds(Int.random(in: 0 ..< 1500)))
            await withTaskGroup(of: Void.self) { group in
                for (place, id) in stale.enumerated() {
                    if place >= 2 { await group.next() }
                    group.addTask { if await !self.isFresh(id) { await self.sync(id) } }
                }
            }
        }
    }

    private func save(_ id: String) {
        guard !isSample, let talk = talks[id] else { return }
        let workspace = workspace
        Task.detached(priority: .utility) { workspace.keep(talk, of: id) }
    }

    // MARK: Changes

    /// Sends a change that is shown already. One goes after the other, so that two quick taps do not pass each other.
    private func act(in chat: String? = nil, asksAfter: Bool = true, isQuiet: Bool = false, undo: (() -> Void)? = nil, _ work: @escaping (Workspace) async throws -> Void) {
        guard !isSample else { return }
        busy += 1
        writes += 1
        let before = lastAct, workspace = workspace
        lastAct = Task {
            await before?.value
            do { try await work(workspace) } catch {
                withAnimation(.snappy) { undo?() }
                if case WorkspaceError.signedOut = error { report(error) } else if !isQuiet { report(error) }
            }
            busy -= 1
            writes += 1
            if let chat { Task { await sync(chat) } }
            if busy == 0, asksAfter || isAskedAfter { isAskedAfter = false; refreshSoon() } else if asksAfter { isAskedAfter = true }
        }
    }

    private func report(_ error: any Error) {
        if case WorkspaceError.signedOut = error { person?.app.expired() } else if !(error is CancellationError) { person?.tell(error.localizedDescription, isProblem: true) }
    }

    private func change(_ id: String, _ edit: (inout Chat) -> Void) {
        guard let place = chats.firstIndex(where: { $0.id == id }) else { return }
        edit(&chats[place])
    }

    /// The first message that was not read yet. The chat counts as read from here on.
    func open(_ id: String) async -> String? {
        (shown, stirred) = (id, .now)
        if !isFresh(id) {
            let work = Task { await sync(id) }
            // What is here already is shown at once. Only for new messages it is worth a short wait, as the reading begins at them.
            if !isKnown(id) { await work.value } else if (chat(id)?.unread ?? 0) > 0 {
                for _ in 0 ..< 12 where !isFresh(id) { try? await Task.sleep(for: .milliseconds(100)) }
            }
        } else {
            // The list does not tell how far the others have read.
            Task { await sync(id) }
        }
        keeper.wish(messages(id).suffix(30).reversed().flatMap(\.media))
        guard let chat = chat(id) else { return nil }
        let unread = chat.unread > 0 ? messages(id).filter { $0.from != me && !$0.isNote }.suffix(chat.unread).first?.id : nil
        if chat.unread > 0 || chat.isMarkedUnread { read([id], asksAfter: false) }
        return unread
    }
    func close(_ id: String) {
        writes(false, in: id)
        if shown == id { shown = nil }
    }

    /// New messages in the chat on the screen, or the app came back to it.
    func readShown() {
        guard let shown, !isSample, UIApplication.shared.applicationState == .active else { return }
        read([shown], asksAfter: false)
    }

    func read(_ ids: Set<String>, asksAfter: Bool = true) {
        guard !ids.isEmpty else { return }
        for id in ids { change(id) { ($0.unread, $0.isMarkedUnread) = (0, false) } }
        let all = ids.map { id in (id: id, upTo: talks[id]?.messages.last { $0.seq != nil }?.id) }
        tell(all, asksAfter: asksAfter)
    }
    private func tell(_ marks: [(id: String, upTo: String?)], asksAfter: Bool) {
        for mark in marks { lostReads[mark.id] = .some(mark.upTo) }
        act(asksAfter: asksAfter, isQuiet: true) { [weak self] in
            // Only a missing connection is worth another try. Anything else would come back for ever.
            do { try await $0.readChats(marks) } catch WorkspaceError.offline { throw WorkspaceError.offline } catch WorkspaceError.signedOut { throw WorkspaceError.signedOut } catch {}
            for mark in marks where self?.lostReads[mark.id] == .some(mark.upTo) { self?.lostReads[mark.id] = nil }
        }
    }
    func markUnread(_ id: String) {
        change(id) { $0.isMarkedUnread = true }
        act { try await $0.change(id, ["markedUnread": .bool(true)]) }
    }
    func mute(_ id: String) {
        change(id) { $0.isMuted.toggle() }
        guard let isMuted = chat(id)?.isMuted else { return }
        act { try await $0.change(id, ["muted": .bool(isMuted)]) }
    }
    /// What is written and not sent stays on this phone.
    func draft(_ text: String, in id: String) {
        guard drafts[id] ?? "" != text else { return }
        drafts[id] = text.isEmpty ? nil : text
        change(id) { $0.draft = text }
        guard !isSample else { return }
        let workspace = workspace, drafts = drafts
        Task.detached(priority: .utility) { workspace.http.keep(drafts, as: "chat-drafts") }
    }

    func archive(_ ids: Set<String>, _ isAway: Bool) {
        for id in ids { change(id) { ($0.isArchived, $0.isPinned) = (isAway, false) } }
        act { try await $0.archiveChats(Array(ids), isAway) }
    }
    func leave(_ ids: Set<String>) {
        chats.removeAll { ids.contains($0.id) }
        for id in ids { (talks[id], parcels[id]) = (nil, nil) }
        act { try await $0.leaveChats(Array(ids)) }
    }
    func pin(_ id: String) {
        change(id) { $0.isPinned.toggle() }
        // The one that was pinned last stands under the others.
        if let place = chats.firstIndex(where: { $0.id == id }), chats[place].isPinned { chats.append(chats.remove(at: place)) }
        sendPins()
    }
    func movePinned(_ ids: [String], from: IndexSet, to: Int) {
        var order = ids
        order.move(fromOffsets: from, toOffset: to)
        let moved = order.compactMap(chat).filter(\.isPinned)
        chats = moved + chats.filter { one in !moved.contains { $0.id == one.id } }
        sendPins()
    }
    private func sendPins() {
        let ids = chats.filter(\.isPinned).map(\.id)
        act { try await $0.pinChats(ids) }
    }

    func make(name: String, with chosen: Set<Int>, account: Account) -> String {
        let mine = ChatPerson(id: me, name: account.name, photo: account.avatarUrl, standing: .owner, isOnline: true)
        let chat = Chat(id: ChatMessage.newId(), kind: .group, name: name, people: [mine] + people.filter { chosen.contains($0.id) })
        chats.append(chat)
        talks[chat.id] = ChatTalk()
        note("\(account.name) made the group", in: chat.id)
        act(in: chat.id, undo: { self.chats.removeAll { $0.id == chat.id } }) { try await $0.makeChat(chat.id, name: name, with: Array(chosen)) }
        // The first message waits until the group is there.
        posts[chat.id] = lastAct
        return chat.id
    }

    func add(_ chosen: Set<Int>, to id: String) {
        let new = people.filter { chosen.contains($0.id) }
        change(id) { chat in chat.people += new.filter { chat.person($0.id) == nil } }
        note("You added \(new.map(\.name).formatted(.list(type: .and).locale(Locale(identifier: "en_US"))))", in: id)
        act(in: id) { try await $0.add(Array(chosen), to: id) }
    }
    func remove(_ person: ChatPerson, from id: String) {
        change(id) { $0.people.removeAll { $0.id == person.id } }
        note("You removed \(person.name)", in: id)
        act(in: id) { try await $0.remove(person.id, from: id) }
    }
    func set(_ person: Int, as standing: ChatPerson.Standing, in id: String) {
        guard let now = chat(id)?.person(person)?.standing, now != .owner, now != standing else { return }
        change(id) { chat in if let place = chat.people.firstIndex(where: { $0.id == person }) { chat.people[place].standing = standing } }
        act(in: id) { try await $0.set(person, as: standing, in: id) }
    }

    /// The name, the picture and the rules. Only what is different is sent.
    func change(_ id: String, name: String, about: String, photo: String?, rules: ChatRules) {
        guard let before = chat(id) else { return }
        change(id) { ($0.name, $0.about, $0.photo, $0.rules) = (name, about, photo, rules) }
        var new: [String: JSON] = [:]
        if name != before.name { new["name"] = .string(name) }
        if about != before.about { new["about"] = .string(about) }
        if rules != before.rules { new["rules"] = rules.body }
        let picture = photo.flatMap { $0 != before.photo && $0.hasPrefix("file:") ? ChatMedia(kind: .photo, address: $0) : nil }
        guard !new.isEmpty || picture != nil else { return }
        act(in: id) { [self] workspace in
            if let picture { new["photo"] = .string(try await upload(picture)) }
            try await workspace.change(id, new)
        }
    }

    // MARK: Messages

    private func edit(_ id: String, in chat: String, _ change: (inout ChatMessage) -> Void) {
        guard let place = talks[chat]?.messages.lastIndex(where: { $0.id == id }) else { return }
        change(&talks[chat]!.messages[place])
        settle(chat)
    }
    /// Changes a message that the server has, and puts it back as it was when that did not work.
    private func edit(_ id: String, in chat: String, _ change: (inout ChatMessage) -> Void, _ work: @escaping (Workspace) async throws -> Void) {
        guard let before = messages(chat).last(where: { $0.id == id }), isSample || before.seq != nil else { return }
        edit(id, in: chat, change)
        act(in: chat, undo: { self.edit(id, in: chat) { $0 = before } }, work)
    }

    func react(_ emoji: String, to id: String, in chat: String) {
        let had = messages(chat).last { $0.id == id }?.reactions.contains { $0.emoji == emoji && $0.people.contains(me) } ?? false
        edit(id, in: chat) { $0.react(emoji, by: me) } _: { try await $0.react(had ? nil : emoji, to: id, in: chat) }
    }
    func vote(_ option: Int, on id: String, in chat: String) {
        edit(id, in: chat) { $0.poll?.choose(option, by: me) } _: { try await $0.vote(option, on: id, in: chat) }
    }
    func rewrite(_ id: String, _ words: String, in chat: String) {
        edit(id, in: chat) { ($0.text, $0.isEdited) = (words, true) } _: { try await $0.edit(id, words, in: chat) }
    }
    func pin(_ message: ChatMessage, in chat: String) {
        let isPinned = !message.isPinned
        edit(message.id, in: chat) { $0.isPinned = isPinned } _: { try await $0.pin(message.id, isPinned, in: chat) }
        if isPinned { note("You pinned “\u{2068}\(message.summary.prefix(28))\(message.summary.count > 28 ? "…" : "")\u{2069}”", in: chat) }
    }

    func delete(_ ids: Set<String>, in chat: String) {
        let gone = messages(chat).filter { ids.contains($0.id) }, there = gone.filter { $0.seq != nil }
        talks[chat]?.messages.removeAll { ids.contains($0.id) }
        settle(chat)
        save(chat)
        let unsent = gone.flatMap { sender.job($0.id).map { Array($0.held) } ?? ($0.seq == nil ? $0.media.filter { $0.source == nil }.map(\.id) : []) }, files = there.flatMap(\.media).map(\.key)
        for one in gone { sender.drop(one.id) }
        keeper.remove(unsent)
        guard !there.isEmpty else { return }
        act(in: chat, undo: { for one in there { self.talks[chat]?.confirm(one) }; self.settle(chat) }) {
            try await $0.delete(there.map(\.id), in: chat)
            ChatKeeper.shared.remove(files)
        }
    }

    func send(_ message: ChatMessage, in chat: String) {
        // The message itself ends the writing for the others.
        resting?.cancel()
        said = nil
        var message = message
        message.state = .sending
        guard isSample else {
            // Too large ones are left out, and the others still go.
            let problems = message.media.filter { $0.source == nil }.compactMap(limits.problem)
            if let first = problems.first {
                person?.tell(first, isProblem: true)
                message.media.removeAll { $0.source == nil && limits.problem($0) != nil }
                if message.media.isEmpty, message.text.isEmpty { return }
            }
            for one in message.apart(limits) { sendOne(one, in: chat) }
            return
        }
        talks[chat, default: ChatTalk()].messages.append(message)
        settle(chat)
        Task {
            try? await Task.sleep(for: .milliseconds(450))
            edit(message.id, in: chat) { $0.state = .sent }
            try? await Task.sleep(for: .seconds(1.6))
            guard let other = self.chat(chat)?.people.first(where: { $0.id != me && $0.isOnline }) else { return }
            edit(message.id, in: chat) { $0.seen[other.id] = .now }
        }
    }

    private func sendOne(_ message: ChatMessage, in chat: String) {
        var message = message
        message.state = .sending
        message.media = message.media.map { keeper.take($0, of: chat) }
        talks[chat, default: ChatTalk()].messages.append(message)
        settle(chat)
        if note(message, in: chat) { save(chat) }
        post(message.id, in: chat)
    }
    /// Writes down what has files to send, so that it goes on after the app was closed. Older servers cannot say which parts are missing.
    private func note(_ message: ChatMessage, in chat: String) -> Bool {
        guard limits.isNew, sender.job(message.id) == nil, message.media.contains(where: { $0.source == nil }) else { return false }
        sender.add(ChatJob(chat: chat, message: message, isBig: message.media.contains(where: limits.waits)))
        return true
    }

    func send(_ parcel: Parcel, from names: (ChatMessage) -> String, in chat: String) {
        for one in parcel.messages {
            var copy = ChatMessage(from: me, text: one.text)
            (copy.media, copy.poll, copy.spot) = (one.media.map(\.again), one.poll, one.spot)
            for place in copy.poll?.options.indices ?? 0 ..< 0 { copy.poll?.options[place].voters = [] }
            if !parcel.hidesNames { copy.forwardedFrom = one.forwardedFrom ?? names(one) }
            send(copy, in: chat)
        }
        parcels[chat] = nil
    }

    func sendAgain(_ id: String, in chat: String) {
        edit(id, in: chat) { $0.state = .sending }
        if let one = message(id, in: chat), one.seq == nil { _ = note(one, in: chat) }
        post(id, in: chat)
    }

    private func post(_ id: String, in chat: String) {
        let before = posts[chat], rest = RestTime("Send a message")
        posts[chat] = Task {
            await before?.value
            await deliver(id, in: chat)
            rest.end()
        }
    }

    private func deliver(_ id: String, in chat: String) async {
        if let job = sender.job(id) {
            // Others see the large ones already, with the percent on them.
            return await saying(job.isBig ? nil : job.message.media.first { $0.source == nil }?.kind.doing, in: chat) { await sender.begin(id) }
        }
        func isWanted() -> ChatMessage? { messages(chat).last { $0.id == id && $0.state == .sending } }
        guard let message = isWanted() else { return }
        do {
            var uploads: [String: String] = [:]
            let new = message.media.filter { $0.source == nil }
            try await saying(new.first?.kind.doing, in: chat) { for one in new { uploads[one.id] = try await upload(one) } }
            // It may have been deleted while its files were on their way.
            guard isWanted() != nil else { return }
            let sent = try await patiently { try await self.workspace.send(message, uploads: uploads, in: chat) }
            keeper.rename(message.media, to: sent.media)
            arrived(sent, in: chat)
        } catch WorkspaceError.offline {
            waiting.append((id, chat))
        } catch { failed(id, in: chat, error) }
    }
    /// The server has it, with its file or before it.
    func arrived(_ sent: ChatMessage, in chat: String) {
        // The server ended it with the message.
        if said?.chat == chat, said?.what != nil { said = nil }
        talks[chat]?.confirm(sent)
        settle(chat)
        save(chat)
    }
    func failed(_ id: String, in chat: String, _ error: any Error) {
        edit(id, in: chat) { $0.state = .failed }
        say(nil, in: chat)
        save(chat)
        report(error)
    }
    /// Its file came to the server, and nothing could be made of it.
    func broken(_ words: String, in chat: String) {
        person?.tell(words, isProblem: true)
        Task { await sync(chat) }
    }

    private func sendWaiting() {
        let all = waiting
        waiting = []
        for one in all { post(one.message, in: one.chat) }
    }

    /// The same message or part may be sent again, so one lost connection loses nothing.
    private func patiently<Value>(_ work: () async throws -> Value) async throws -> Value {
        for attempt in 1 ... 3 {
            do { return try await work() } catch WorkspaceError.offline {} catch WorkspaceError.server(let status, let words) { if status < 500 { throw WorkspaceError.server(status, words) } }
            try await Task.sleep(for: .seconds(Double(attempt)))
        }
        return try await work()
    }

    /// The name under which the server has the whole file.
    private func upload(_ media: ChatMedia) async throws -> String {
        guard let file = URL(string: media.address), file.isFileURL, let size = try? file.resourceValues(forKeys: [.fileSizeKey]).fileSize, size > 0 else { throw Trouble("This file is not on this phone any more.") }
        guard size <= limits.megabytes(media.kind) << 20 else { throw Trouble("The file is larger than \(limits.megabytes(media.kind)) MB.") }
        let name = ChatMessage.newId()
        var offset = 0
        while offset < size {
            let part = try await ChatFiles.part(of: file, at: offset, Workspace.chatPart)
            guard !part.isEmpty else { throw WorkspaceError.unreadable }
            try await patiently { try await self.workspace.sendChatPart(name, offset: offset, size: size, part) }
            offset += part.count
        }
        return name
    }

    /// Only until the server's own line comes.
    private func note(_ text: String, in chat: String) {
        guard isSample else { return }
        talks[chat, default: ChatTalk()].messages.append(ChatMessage(from: nil, text: text))
        settle(chat)
    }

    /// The row in the list and the bar with the pinned messages follow the conversation.
    private func settle(_ id: String) {
        guard let talk = talks[id], isKnown(id) || !talk.messages.isEmpty else { return }
        let here = Set(talk.messages.map(\.id)), isFresh = isFresh(id)
        change(id) { chat in
            // An older conversation knows less than the list, except for what was just written here.
            if let last = talk.messages.last, isFresh || last.seq == nil || (last.seq ?? 0) > (chat.last?.seq ?? 0), chat.last != last { chat.last = last } else if talk.messages.isEmpty, isFresh { chat.last = nil }
            let pinned = (chat.pinned.filter { !here.contains($0.id) } + talk.messages.filter(\.isPinned)).sorted { ($0.seq ?? .max, $0.at) < ($1.seq ?? .max, $1.at) }
            if chat.pinned != pinned { chat.pinned = pinned }
        }
    }
}
