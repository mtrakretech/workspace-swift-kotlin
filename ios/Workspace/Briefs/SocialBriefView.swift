import QuickLook
import SwiftUI
import WorkspaceCore

extension SocialBriefForm {
    /// The questions stand in a file of the app.
    static let shared: SocialBriefForm? = Bundle.main.url(forResource: "social-brief", withExtension: "json").flatMap { try? Data(contentsOf: $0) }.flatMap {
        try? JSONDecoder().decode(SocialBriefForm.self, from: $0)
    }

    func around(_ code: String) -> BriefWords {
        guard let text = languages[code] else { return BriefWords() }
        func word(_ key: String, _ other: String) -> String { text.words[key] ?? other }
        return BriefWords(
            step: word("step", "Step"), of: word("of", "of"), previous: word("previous", "Previous"), next: word("next", "Next"), submit: word("submit", "Submit brief"),
            add: word("addAnother", "Add another"), remove: word("remove", "Remove"),
            upload: word("uploadButton", "Choose files"), noFiles: word("noFiles", ""), uploadHelp: word("uploadHelp", ""), complete: word("complete", "complete"),
            options: text.options, fromRight: text.fromRight)
    }
}

struct SocialBriefsView: View {
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    @State private var search = ""
    @State private var kind = Kind.all
    @State private var doomed: SubmittedSocialBrief?
    @State private var isInviting = false

    private enum Kind: Hashable { case all, submitted, drafts }

    var body: some View {
        let access = person.access, canFill = access.isAdmin || (access.isClient && person.account.businessIds.count == 1)
        Loaded(areas: ["updates"]) {
            try await person.workspace.socialBriefs()
        } content: { answer, remote in
            if canFill {
                FillCard(title: "Social Media Brief", words: "Fourteen short parts, in English, Kurdish or Arabic. Your answers are saved as you go.") {
                    navigator.open(.socialForm)
                }
            }
            if let all = answer {
                let list = all.filter { one in
                    (kind == .all || one.isSubmitted == (kind == .submitted))
                        && (search.isEmpty || [one.name, one.industry, one.email, one.phone, one.website].compactMap(\.self).contains { $0.localizedStandardContains(search) })
                }
                if !access.isClient {
                    Choices(
                        all: [(.all, "All \(all.count)"), (.submitted, "Submitted \(all.count(where: \.isSubmitted))"), (.drafts, "Drafts \(all.count { !$0.isSubmitted })")],
                        chosen: $kind)
                }
                if all.isEmpty { Quiet(icon: "folder", title: "No briefs yet").padding(.top, 30) } else if list.isEmpty { Quiet(icon: "magnifyingglass", title: "Nothing found") }
                ForEach(list) { one in
                    Button {
                        navigator.open(.socialBrief(id: one.id))
                    } label: {
                        row(one)
                    }.buttonStyle(.press)
                        .contextMenu { if access.isAdmin { Button("Delete", systemImage: "trash", role: .destructive) { doomed = one } } }
                }
            } else {
                Quiet(
                    icon: "clock", title: "The list is not here yet",
                    words: "The workspace server still has to learn to send the finished briefs to the app. They will show here by themselves after its next update."
                ).padding(.top, 20)
            }
        }
        .beside { _, remote in
            Color.clear
                .appSheet(isPresented: $isInviting, onDismiss: remote.refreshSoon) { InvitationForm(brief: nil, link: nil) }
                .confirmationDialog(
                    "Delete this brief with its files for good?",
                    isPresented: Binding {
                        doomed != nil
                    } set: {
                        if !$0 { doomed = nil }
                    }, titleVisibility: .visible, presenting: doomed
                ) { one in
                    Button("Delete \(one.name)", role: .destructive) {
                        Task {
                            do { try await person.workspace.deleteSocialBrief(one.id); person.tell("The brief is deleted.") } catch {
                                person.tell(error.localizedDescription, isProblem: true)
                            }
                            remote.refreshSoon()
                        }
                    }
                }
        }
        .searchable(text: $search, prompt: "Business, email or phone")
        .navigationTitle("Social Media Brief").navigationBarTitleDisplayMode(.inline)
        .toolbar { if access.isAdmin { ToolbarItem(placement: .topBarTrailing) { Button("Invite a client", systemImage: "person.badge.plus") { isInviting = true } } } }
        .task { await person.seen(.socialBrief) }
    }

    private func row(_ one: SubmittedSocialBrief) -> some View {
        Panel(padding: 16, radius: 20) {
            HStack(alignment: .top, spacing: 12) {
                VStack(alignment: .leading, spacing: 6) {
                    HStack(spacing: 8) {
                        Tag(text: one.isSubmitted ? "Submitted" : "Draft", tint: one.isSubmitted ? Look.done : Look.quiet);
                        if let industry = one.industry, !industry.isEmpty { Tag(text: industry) }
                    }
                    Words(one.name).font(.heading).foregroundStyle(.white).lineLimit(2)
                    Text(
                        [one.date.map { Clock.shortDay($0) }, one.email, one.fileCount > 0 ? "\(one.fileCount) \(one.fileCount == 1 ? "file" : "files")" : nil].compactMap(\.self)
                            .joined(separator: " · ")
                    ).font(
                        .note
                    ).foregroundStyle(Look.quiet).lineLimit(1)
                }
                Spacer(minLength: 0)
                Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Look.faint).padding(.top, 6)
            }
        }
    }
}

struct SocialBriefView: View {
    var id: Int
    @Environment(SignedIn.self) private var person
    @State private var businesses: [Business] = []
    @State private var editing: Shown?
    @State private var renewing: BriefInvitation?

    private struct Shown: Identifiable { var link: BriefInvitation?; var id: Int { link?.id ?? 0 } }

    var body: some View {
        Loaded {
            try await person.workspace.socialBrief(id)
        } content: { answer, remote in
            let brief = answer.brief, answers = brief.data ?? BriefAnswers(), form = SocialBriefForm.shared, pages = form?.pages(in: "en") ?? []
            let files = brief.files.map { file in (question: file.question, name: file.name, open: { open(file, brief) }) }
            VStack(alignment: .leading, spacing: 6) {
                Text("CLIENT CREATIVE BRIEF").font(.small).tracking(2).foregroundStyle(Look.cream)
                Words(brief.name).font(.viola(30, .bold, .largeTitle))
                Text([brief.isSubmitted ? "Submitted" : "Draft", brief.date.map { "\(Clock.day($0)), \(Clock.time($0))" }].compactMap(\.self).joined(separator: " · ")).font(.note)
                    .foregroundStyle(Look.quiet)
            }
            .padding(.vertical, 6)
            if person.access.isAdmin {
                Panel(padding: 8, radius: 20) {
                    Menu {
                        CheckButton(title: "Not linked, hidden from clients", isOn: brief.clientId == nil) {
                            change(remote) { try await person.workspace.linkSocialBrief(id, to: nil) }
                        }
                        ForEach(businesses) { one in
                            CheckButton(title: one.name, isOn: one.id == brief.clientId) { change(remote) { try await person.workspace.linkSocialBrief(id, to: one.id) } }
                        }
                    } label: {
                        HStack(spacing: 10) {
                            Text("Client").foregroundStyle(Look.quiet); Spacer();
                            Text(brief.clientId.flatMap { known in businesses.first { $0.id == known }?.name } ?? (brief.clientId == nil ? "Not linked" : "Linked"))
                                .foregroundStyle(.white).lineLimit(1);
                            Image(systemName: "chevron.up.chevron.down").font(.system(size: 12)).foregroundStyle(Look.faint)
                        }.font(.text).padding(.horizontal, 12).frame(minHeight: 48).contentShape(.rect)
                    }
                }
                .task { businesses = (try? await person.workspace.businesses()) ?? [] }
            }
            ForEach(pages) { page in BriefPart(part: QuestionPart(page.title, "", page.questions), answers: answers, files: files) }
            if person.access.isAdmin { links(answer.links, remote) }
        }
        .beside { answer, _ in
            let brief = answer.brief, answers = brief.data ?? BriefAnswers(), pages = SocialBriefForm.shared?.pages(in: "en") ?? []
            Color.clear.toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("Print or save as PDF", systemImage: "printer") {
                        Paper.printOut(
                            Paper.pdf(BriefPart.paper(title: brief.name, parts: pages.map { QuestionPart($0.title, "", $0.questions) }, answers: answers)),
                            named: "Social media brief \(brief.name)")
                    }
                }
            }
        }
        .navigationTitle("Social media brief").navigationBarTitleDisplayMode(.inline)
        .quickLookPreview($previewed)
    }
    @State private var previewed: URL?

    private func links(_ links: [BriefInvitation], _ remote: Remote<(brief: SubmittedSocialBrief, links: [BriefInvitation])>) -> some View {
        Panel(padding: 18, radius: 22) {
            VStack(alignment: .leading, spacing: 14) {
                HStack {
                    Text("Links for the client").font(.title); Spacer();
                    Button("New link", systemImage: "plus") { editing = Shown() }.labelStyle(.iconOnly).buttonStyle(.glass).buttonBorderShape(.circle)
                }
                if links.isEmpty { Text("No links yet.").font(.note).foregroundStyle(Look.faint) }
                ForEach(links) { link in
                    let isOver = link.isRevoked || link.expires.map { $0 < .now } == true
                    Inset {
                        HStack {
                            Words(link.label).font(.strong); Spacer();
                            Tag(
                                text: link.isRevoked ? "Revoked" : isOver ? "Expired" : link.lock == .none ? "Open" : link.lock == .pin ? "PIN" : "Password",
                                tint: isOver ? Look.late : Look.done)
                        }
                        if let ends = link.expires { Text("Until \(Clock.day(ends)), \(Clock.time(ends))").font(.small).foregroundStyle(Look.quiet) }
                        HStack(spacing: 8) {
                            if !isOver, let address = URL(string: link.url) { ShareLink(item: address).labelStyle(.iconOnly) }
                            Button("Edit", systemImage: "pencil") { editing = Shown(link: link) }
                            Button("New address", systemImage: "arrow.triangle.2.circlepath") { renewing = link }
                        }
                        .labelStyle(.iconOnly).buttonStyle(.glass).buttonBorderShape(.capsule).padding(.top, 6)
                    }
                }
            }
        }
        .appSheet(item: $editing, onDismiss: remote.refreshSoon) { InvitationForm(brief: id, link: $0.link) }
        .confirmationDialog(
            "The old address stops working and a new one takes its place.",
            isPresented: Binding {
                renewing != nil
            } set: {
                if !$0 { renewing = nil }
            }, titleVisibility: .visible, presenting: renewing
        ) { link in Button("Make a new address") { change(remote) { try await person.workspace.renewInvitation(link.id, of: id) } } }
    }

    private func open(_ file: SubmittedSocialBrief.File, _ brief: SubmittedSocialBrief) {
        guard let address = URL(string: person.workspace.socialBriefFile(file, of: brief), relativeTo: AppModel.site)?.absoluteURL else { return }
        Task { do { previewed = try await Downloads.file(address, named: file.name) } catch { person.tell("This file could not be opened.", isProblem: true) } }
    }

    private func change<Value>(_ remote: Remote<Value>, _ work: @escaping () async throws -> Void) {
        Task {
            do { try await work(); person.tell("Saved.") } catch { person.tell(error.localizedDescription, isProblem: true) }
            await remote.refresh()
        }
    }
}

private struct InvitationForm: View {
    var brief: Int?
    var link: BriefInvitation?
    @Environment(SignedIn.self) private var person
    @State private var label: String
    @State private var slug: String
    @State private var lock: BriefInvitation.Lock
    @State private var code = ""
    @State private var expires: Date?
    @State private var showsCountdown: Bool
    @State private var staysOpen: Bool
    @State private var isRevoked: Bool

    init(brief: Int?, link: BriefInvitation?) {
        (self.brief, self.link) = (brief, link)
        (_label, _slug, _lock) = (
            State(initialValue: link?.label ?? (brief == nil ? "" : "Client link")), State(initialValue: link?.slug ?? ""), State(initialValue: link?.lock ?? .pin)
        )
        (_expires, _showsCountdown, _staysOpen, _isRevoked) = (
            State(initialValue: link == nil ? .now.addingTimeInterval(30 * 86400) : link?.expires), State(initialValue: link?.showsCountdown ?? false),
            State(initialValue: link?.staysOpen ?? true), State(initialValue: link?.isRevoked ?? false)
        )
    }

    var body: some View {
        FormSheet(
            title: brief == nil ? "Invite a client" : link == nil ? "New link" : "Edit link", action: "Save", problem: problem,
            send: {
                try await person.workspace.saveInvitation(
                    link?.id, of: brief, label: label, slug: slug, lock: lock, code: code, expires: expires, showsCountdown: showsCountdown, staysOpen: staysOpen,
                    isRevoked: isRevoked)
                person.tell("Saved. Share the address and the code separately.")
            }
        ) {
            Section {
                TextField("Name, like the client's", text: $label);
                TextField("Address ending, if you want your own", text: $slug).textInputAutocapitalization(.never).autocorrectionDisabled().onChange(of: slug) {
                    slug = String(slug.lowercased().map { $0.isASCII && ($0.isLetter || $0.isNumber) ? $0 : "-" }.prefix(80))
                }
            }
            Section {
                Picker("Opens with", selection: $lock) {
                    Text("Nothing").tag(BriefInvitation.Lock.none); Text("A PIN").tag(BriefInvitation.Lock.pin); Text("A password").tag(BriefInvitation.Lock.password)
                }
                if lock == .pin {
                    TextField(link?.lock == .pin ? "New PIN, if it should change" : "6 digits", text: $code).keyboardType(.numberPad)
                } else if lock == .password {
                    SecretInput(text: $code)
                }
            }
            Section {
                MomentRow(title: "Expires", moment: $expires); if expires != nil { Toggle("Show the time left", isOn: $showsCountdown).tint(Look.cream) };
                Toggle("Can be changed after sending", isOn: $staysOpen).tint(Look.cream); if link != nil { Toggle("Revoked", isOn: $isRevoked).tint(Look.late) }
            } footer: {
                Text("Times are Erbil time.")
            }
        }
        .font(.text)
    }

    private func problem() -> String? {
        if label.trimmingCharacters(in: .whitespaces).isEmpty { return "Give the link a name." }
        if !slug.isEmpty, slug.count < 3 { return "The address ending needs 3 letters or more." }
        let isNeeded = link?.lock != lock
        if lock == .pin, isNeeded || !code.isEmpty, code.wholeMatch(of: #/\d{6}/#) == nil { return "The PIN needs exactly 6 digits." }
        if lock == .password, isNeeded || !code.isEmpty, code.count < 8 { return "The password needs 8 letters or more." }
        return expires.map { $0 < .now } == true && !isRevoked ? "Choose a time that is still to come." : nil
    }
}

/// The questionnaire. The server keeps the draft while it is filled in, and the phone a copy for when there is no internet.
struct SocialFormView: View {
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @AppStorage("brief-language") private var language = "en"
    @State private var draft = SocialDraft()
    @State private var isOpen = false
    @State private var isUploading = false
    @State private var isDone = false
    @State private var isClearing = false
    @State private var saved = Saving.none

    private enum Saving { case none, saving, saved, phone }

    var body: some View {
        Group {
            if let form = SocialBriefForm.shared {
                let words = form.languages[language]?.words ?? [:]
                if isDone {
                    BriefSent(title: words["submittedTitle"] ?? "Brief submitted", words: words["submittedText"] ?? "") { dismiss() }
                } else {
                    QuestionnaireView(
                        pages: form.pages(in: language), words: form.around(language), answers: $draft.answers, page: $draft.page, files: files,
                        problem: { form.problem(draft.answers, on: $0, in: language) }, submit: send
                    )
                    .navigationTitle(stateWords(words)).navigationBarTitleDisplayMode(.inline)
                }
            } else {
                Quiet(icon: "exclamationmark.triangle", title: "The questions could not be opened")
            }
        }
        .toolbar {
            if !isDone {
                ToolbarItem(placement: .topBarTrailing) {
                    Menu("Language", systemImage: "globe") {
                        ForEach(SocialBriefForm.order, id: \.self) { code in
                            CheckButton(title: SocialBriefForm.shared?.languages[code]?.name ?? code, isOn: code == language) { withAnimation { language = code } }
                        }
                        Divider()
                        Button("Start over", systemImage: "arrow.counterclockwise", role: .destructive) { isClearing = true }
                    }
                }
            }
        }
        .task {
            guard !isOpen else { return }
            draft = person.workspace.keptSocialDraft ?? SocialDraft()
            isOpen = true
        }
        .task(id: draft) { await keep() }
        .confirmationDialog("Discard these answers and start a new brief?", isPresented: $isClearing, titleVisibility: .visible) {
            Button("Start over", role: .destructive) { draft = SocialDraft() }
        }
    }

    private func stateWords(_ words: [String: String]) -> String {
        switch saved {
        case .none: words["title"] ?? "Social Media Brief"
        case .saving: words["saving"] ?? "Saving…"
        case .saved: words["saved"] ?? "Saved"
        case .phone: words["offlineSaved"] ?? "Saved on this phone"
        }
    }

    private func keep() async {
        guard isOpen, !isDone, draft != SocialDraft() else { return }
        person.workspace.keep(draft)
        guard !draft.answers.raw.isEmpty else { return }
        try? await Task.sleep(for: .milliseconds(900))
        guard !Task.isCancelled else { return }
        saved = .saving
        do {
            try await onServer { try await person.workspace.saveSocialBrief($0, draft.answers, page: draft.page) }
            saved = .saved
        } catch is CancellationError {} catch { saved = .phone }
    }

    /// Runs with the draft's secret. A draft that the server closed or no longer knows is started again.
    private func onServer(_ work: (String) async throws -> Void) async throws {
        let isClient = person.access.isClient
        if draft.token == nil { draft.token = try await person.workspace.startSocialBrief(isClient: isClient) }
        do { try await work(draft.token ?? "") } catch WorkspaceError.server(let status, _) where [404, 409, 410, 423].contains(status) {
            let token = try await person.workspace.startSocialBrief(isClient: isClient)
            (draft.token, draft.files) = (token, [])
            try await work(token)
        }
    }

    private var files: BriefFiles {
        BriefFiles(of: { key in draft.files.filter { $0.question == key }.map { BriefFiles.File(id: $0.id, name: $0.name) } }, isBusy: isUploading) { key, file in
            guard file.data.count <= 10 * 1024 * 1024 else { return person.tell("Each file can be 10 MB at most.", isProblem: true) }
            Task {
                isUploading = true
                do { try await onServer { draft.files.append(try await person.workspace.addSocialBriefFile($0, file, to: key)) } } catch {
                    person.tell(error.localizedDescription, isProblem: true)
                }
                isUploading = false
            }
        } remove: { id in
            Task {
                do { try await onServer { try await person.workspace.deleteSocialBriefFile($0, id) }; draft.files.removeAll { $0.id == id } } catch {
                    person.tell(error.localizedDescription, isProblem: true)
                }
            }
        }
    }

    private func send() async {
        do {
            try await onServer { try await person.workspace.submitSocialBrief($0, draft.answers) }
            withAnimation(.smooth) { isDone = true }
            person.workspace.keep(SocialDraft())
        } catch { person.tell(error.localizedDescription, isProblem: true) }
    }
}
