import AVFoundation
import SwiftUI
import WorkspaceCore

/// Viola AI as one person uses it: the open talk, the words that still arrive, and the lists beside it.
@Observable final class AssistantModel {
    private let person: SignedIn
    let talks: Remote<[AssistantTalk]>
    let clients: Remote<[AssistantClient]>
    private(set) var talk: String?
    private(set) var title = ""
    private(set) var messages: [AssistantMessage] = []
    private(set) var before: String?
    private(set) var alternatives: [AssistantAlternative] = []
    private(set) var papers: [AssistantPaper] = []
    /// The answer that grows, many times a second. Whoever only needs to know that there is one looks at `isAnswering`.
    private(set) var reply: AssistantReply? { didSet { if isAnswering != (reply != nil) { isAnswering = reply != nil } } }
    private(set) var isAnswering = false
    private(set) var isLoading = false
    private(set) var isAttaching = false
    var problem: String?
    var draft = ""
    var files: [AssistantFile] = []
    var making: AssistantQuestion.Making?
    private(set) var isWork = false
    var client: AssistantClient?
    /// What was open in the other of Chat and Work.
    private var other: (talk: String?, draft: String, client: AssistantClient?, files: [AssistantFile])?
    private var running: Task<Void, Never>?
    private let replyKey = "reply"

    init(_ person: SignedIn) {
        self.person = person
        let workspace = person.workspace
        talks = Remote(person.app, keeps: true) { try await workspace.assistantTalks() }
        clients = Remote(person.app, keeps: true) { try await workspace.assistantClients() }
    }

    var isEmpty: Bool { messages.isEmpty && !isAnswering }
    var canSend: Bool {
        let hasWords = !draft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        return !isAnswering && !isLoading && !isAttaching && (hasWords || (making == nil && !files.isEmpty)) && files.allSatisfy(\.isReady) && (!isWork || client != nil)
    }
    /// The answer never came, for example because the phone was locked. The question can be asked again.
    var isUnanswered: Bool { !isAnswering && !isLoading && messages.last?.role == .user && messages.last?.number != nil }

    // MARK: Talks

    func new() {
        guard !isAnswering else { return }
        (talk, title, messages, before, alternatives, papers, files, making, problem, isLoading) = (nil, "", [], nil, [], [], [], nil, nil, false)
        if !isWork { client = nil }
    }

    func setWork(_ isOn: Bool) {
        guard isOn != isWork, !isAnswering else { return }
        let kept = other
        other = (talk, draft, client, files)
        isWork = isOn
        new()
        (draft, client, files) = (kept?.draft ?? "", kept?.client, kept?.files ?? [])
        if let talk = kept?.talk { Task { await open(talk) } }
    }

    func open(_ id: String) async {
        guard !isAnswering else { return }
        (isLoading, problem) = (true, nil)
        defer { isLoading = false }
        do {
            let history = try await person.workspace.assistantHistory(id)
            show(history)
            (files, making) = ([], nil)
            async let others = try? person.workspace.alternatives(of: id)
            async let made = try? person.workspace.assistantPapers(id)
            (alternatives, papers) = (await others ?? [], await made ?? [])
        } catch is CancellationError {} catch { problem = error.localizedDescription }
    }
    private func show(_ history: AssistantHistory) {
        (talk, title, messages, before) = (history.talk.id, history.talk.title, history.messages, history.before)
        if let id = history.talk.workspaceClientId, !person.access.isClient {
            isWork = true; client = clients.value?.first { $0.id == id } ?? AssistantClient(id: id, name: "Client")
        } else {
            isWork = false; client = nil
        }
    }
    func older() async {
        guard let talk, let before, !isLoading, !isAnswering else { return }
        isLoading = true
        defer { isLoading = false }
        do { let page = try await person.workspace.assistantHistory(talk, before: before); messages = page.messages + messages; self.before = page.before } catch {
            problem = error.localizedDescription
        }
    }
    /// Another phone or the website wrote here too.
    func follow() async {
        await talks.refresh()
        guard let talk, !isAnswering, !isLoading, let page = try? await person.workspace.assistantHistory(talk), self.talk == talk, !isAnswering,
            page.messages.last?.number != messages.last?.number
        else { return }
        show(page)
    }

    func rename(_ id: String, _ name: String) async {
        if await person.change(nil, { try await person.workspace.renameTalk(id, name) }) { if id == talk { title = name } }; await talks.refresh()
    }
    func delete(_ id: String) async {
        if await person.change("The talk is deleted.", { try await person.workspace.deleteTalk(id) }) { if id == talk { new() } }; await talks.refresh()
    }
    func use(_ alternative: String) async {
        guard let talk else { return }
        if await person.change(nil, { try await person.workspace.useAlternative(alternative, in: talk) }) { await open(talk) }
    }
    func fork(at message: AssistantMessage) async {
        guard let talk, let number = message.number else { return }
        do { let new = try await person.workspace.forkTalk(talk, at: number); await open(new); person.tell("This is a new talk, up to that message."); await talks.refresh() } catch
        { person.tell(error.localizedDescription, isProblem: true) }
    }

    // MARK: Files

    func attach(_ uploads: [Upload]) {
        guard files.count + uploads.count <= 5 else { return person.tell("Five files at most.", isProblem: true) }
        guard !isWork || client != nil else { return person.tell("Choose a client first.", isProblem: true) }
        isAttaching = true
        Task {
            defer { isAttaching = false }
            do {
                if talk == nil { let new = try await person.workspace.startTalk("Files", client: isWork ? client?.id : nil); (talk, title) = (new.id, new.title) }
                guard let talk else { return }
                for file in uploads { let sent = try await person.workspace.attach(file, to: talk); files.append(sent); if sent.processing == true { wait(for: sent.id) } }
            } catch { person.tell(error.localizedDescription, isProblem: true) }
        }
    }
    /// The server reads a file before it can be asked about.
    private func wait(for id: String) {
        Task {
            for _ in 0 ..< 120 {
                try? await Task.sleep(for: .seconds(1.5))
                guard let place = files.firstIndex(where: { $0.id == id }) else { return }
                if let now = try? await person.workspace.attachment(id), now.processing != true {
                    files[place].processing = false; files[place].processingError = now.processingError; return
                }
            }
        }
    }
    func remove(_ file: AssistantFile) { files.removeAll { $0.id == file.id }; Task { try? await person.workspace.detach(file.id) } }

    // MARK: Asking

    func send() {
        guard canSend else { return }
        let words = draft.trimmingCharacters(in: .whitespacesAndNewlines)
        ask(words.isEmpty ? "Please analyze the attached file(s)." : words, edited: nil)
        draft = ""
    }
    /// Asks a question again, or with other words. What came after it stays in the alternatives.
    func ask(again message: AssistantMessage, _ words: String) { guard message.number != nil, !isAnswering else { return }; ask(words, edited: message) }

    private func ask(_ words: String, edited: AssistantMessage?) {
        var question = AssistantQuestion(words, talk: talk)
        (question.client, question.isWork, question.edited) = (isWork ? client : nil, isWork, edited?.number)
        if edited == nil { (question.making, question.files) = (making, files.map(\.id)) }
        if let edited, let place = messages.firstIndex(where: { $0.id == edited.id }) {
            messages = Array(messages[...place]); messages[place].content = words
        } else {
            messages.append(AssistantMessage(.user, words, files: files))
        }
        (problem, files) = (nil, [])
        let asked = messages[messages.count - 1].id, wanted = question.making ?? (AssistantQuestion.wantsPDF(words) ? .pdf : nil)
        reply = AssistantReply(making: wanted)
        let still = RestTime("Viola AI answers") { [weak self] in self?.running?.cancel() }
        running = Task { [question] in
            var now = AssistantReply(making: wanted), shown = ContinuousClock.now, error: String?, isStopped = false
            do {
                for try await line in try await person.workspace.ask(question) {
                    now.take(line)
                    // The words arrive faster than an eye reads them. Fifteen pictures a second are smooth, and leave the phone cool.
                    if now.isDone || now.problem != nil || shown.duration(to: .now) > .milliseconds(65) { reply = now; shown = .now }
                    if let new = now.talk, talk != new { talk = new }
                }
                error = now.problem ?? (now.isDone ? nil : "The answer stopped before its end.")
            } catch is CancellationError { isStopped = true } catch let wrong { error = wrong.localizedDescription }
            if let number = now.question, let place = messages.firstIndex(where: { $0.id == asked }) { messages[place].number = number }
            if !now.text.isEmpty || !now.files.isEmpty {
                var answer = AssistantMessage(.assistant, now.text, files: now.files, number: now.number)
                answer.seconds = now.seconds
                messages.append(answer)
            } else if now.question == nil, edited == nil, !messages.isEmpty {
                messages.removeAll { $0.id == asked }; if draft.isEmpty { draft = words }
            }
            (reply, running, making) = (nil, nil, error == nil ? nil : making)
            problem = isStopped || Task.isCancelled ? nil : error
            still.end()
            await talks.refresh()
            if let talk {
                if title.isEmpty { title = talks.value?.first { $0.id == talk }?.title ?? "" }
                alternatives = (try? await person.workspace.alternatives(of: talk)) ?? alternatives
                papers = (try? await person.workspace.assistantPapers(talk)) ?? papers
            }
        }
    }
    func stop() { running?.cancel() }

    // MARK: Reading aloud

    private(set) var spoken: String?
    @ObservationIgnored private let voice = AVSpeechSynthesizer()
    @ObservationIgnored private lazy var ear = Ear { [weak self] in self?.spoken = nil; self?.rest() }
    /// Music of another app comes back to its full sound.
    private func rest() {
        Task {
            try? await Task.sleep(for: .milliseconds(300))
            if spoken == nil { try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation) }
        }
    }
    func speak(_ message: AssistantMessage) {
        if spoken == message.id { voice.stopSpeaking(at: .immediate); spoken = nil; return rest() }
        voice.stopSpeaking(at: .immediate)
        voice.delegate = ear
        let words = MarkdownBlock.read(message.content).map(\.plain).joined(separator: "\n"), said = AVSpeechUtterance(string: words)
        if let language = NSLinguisticTagger.dominantLanguage(for: words) { said.voice = AVSpeechSynthesisVoice(language: language) }
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .spokenAudio, options: .duckOthers)
        spoken = message.id
        voice.speak(said)
    }
    private final class Ear: NSObject, AVSpeechSynthesizerDelegate {
        let end: @MainActor @Sendable () -> Void
        init(_ end: @escaping @MainActor @Sendable () -> Void) { self.end = end }
        nonisolated func speechSynthesizer(_: AVSpeechSynthesizer, didFinish _: AVSpeechUtterance) { Task { @MainActor in end() } }
    }
}

extension MarkdownBlock {
    /// The words alone, for reading aloud.
    var plain: String {
        func bare(_ text: String) -> String { String(text.boardText.characters) }
        return switch self {
        case .heading(_, let text), .text(let text), .item(_, _, let text), .quote(let text): bare(text)
        case .table(let head, let rows): ([head] + rows).map { $0.map(bare).joined(separator: ", ") }.joined(separator: "\n")
        case .code, .rule: ""
        }
    }
}
