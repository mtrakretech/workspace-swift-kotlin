import SwiftUI
import WorkspaceCore

/// Every logo brief this person may read, the newest first, and the way to fill one in.
struct LogoBriefsView: View {
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    @State private var search = ""
    @State private var industry: String?
    @State private var doomed: SubmittedLogoBrief?

    var body: some View {
        let access = person.access, canFill = access.isAdmin || (access.isClient && person.account.businessIds.count == 1)
        Loaded(areas: ["logo", "updates"]) {
            try await person.workspace.logoBriefs()
        } content: { all, remote in
            let list = all.filter { one in
                (industry == nil || one.data[text: "industry"] == industry)
                    && (search.isEmpty || [one.brand, one.data[text: "fullName"], one.data[text: "companyName"]].contains { $0.localizedStandardContains(search) })
            }
            if canFill {
                FillCard(
                    title: "Logo Branding Brief", words: access.isClient ? "Tell us about your brand in five short steps." : "Fill the questionnaire in together with a client."
                ) { navigator.open(.logoForm) }
            }
            if !access.isClient {
                HStack(spacing: 10) {
                    Figure(name: "All briefs", value: "\(all.count)", tint: Look.cream); Figure(name: "With logo examples", value: "\(all.filter(\.hasPictures).count)")
                }
                let industries = Array(Set(all.map { $0.data[text: "industry"] }.filter { !$0.isEmpty })).sorted()
                if industries.count > 1 { Choices(all: [(String?.none, "All")] + industries.map { ($0, $0) }, chosen: $industry) }
            }
            if all.isEmpty {
                Quiet(icon: "folder", title: "No briefs yet", words: access.isClient ? "Your finished briefs will be here." : "Client submissions will appear here.").padding(
                    .top, 30)
            } else if list.isEmpty {
                Quiet(icon: "magnifyingglass", title: "Nothing found")
            }
            ForEach(list) { one in
                Button {
                    navigator.open(.logoBrief(id: one.id))
                } label: {
                    row(one)
                }.buttonStyle(.press)
                    .contextMenu { if access.isAdmin { Button("Delete", systemImage: "trash", role: .destructive) { doomed = one } } }
            }
        }
        .beside { _, remote in
            Color.clear
                .confirmationDialog(
                    "Delete this brief for good? This cannot be undone.",
                    isPresented: Binding {
                        doomed != nil
                    } set: {
                        if !$0 { doomed = nil }
                    }, titleVisibility: .visible, presenting: doomed
                ) { one in
                    Button("Delete \(one.brand)", role: .destructive) {
                        Task {
                            do { try await person.workspace.deleteLogoBrief(one.id); person.tell("The brief is deleted.") } catch {
                                person.tell(error.localizedDescription, isProblem: true)
                            }
                            remote.refreshSoon()
                        }
                    }
                }
        }
        .searchable(text: $search, prompt: "Brand, person or company")
        .navigationTitle("Logo Branding Brief").navigationBarTitleDisplayMode(.inline)
        .toolbar { if access.isAdmin { ToolbarItem(placement: .topBarTrailing) { Button("Private links", systemImage: "link") { navigator.open(.logoLinks) } } } }
        .task { await person.seen(.logoBrief) }
    }

    private func row(_ one: SubmittedLogoBrief) -> some View {
        Panel(padding: 16, radius: 20) {
            HStack(alignment: .top, spacing: 12) {
                VStack(alignment: .leading, spacing: 6) {
                    HStack(spacing: 8) {
                        Tag(text: one.data[text: "industry"].ifEmpty("General")); if one.state != .new || person.access.isAdmin { Tag(text: one.state.words, tint: one.state.tint) }
                    }
                    Words(one.brand).font(.heading).foregroundStyle(.white).lineLimit(2)
                    Text(
                        [one.data[text: "fullName"], one.data[list: "languages"].joined(separator: " + "), one.submitted.map { Clock.distance(from: .now, to: $0) } ?? ""].filter {
                            !$0.isEmpty
                        }.joined(separator: " · ")
                    ).font(.note).foregroundStyle(Look.quiet).lineLimit(2)
                }
                Spacer(minLength: 0)
                Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Look.faint).padding(.top, 6)
            }
        }
    }
}

/// The way into a questionnaire.
struct FillCard: View {
    var title: String
    var words: String
    var press: () -> Void
    var body: some View {
        Panel(padding: 20, radius: 26, snow: 1) {
            VStack(alignment: .leading, spacing: 14) {
                Image(systemName: "square.and.pencil").font(.system(size: 26, weight: .light)).foregroundStyle(Look.cream)
                VStack(alignment: .leading, spacing: 5) {
                    Text(title).font(.heading); Text(words).font(.note).foregroundStyle(Look.quiet)
                }
                MainButton(title: "Fill in a brief", action: press)
            }
        }
    }
}

/// A line of a menu with a tick when it is the one.
struct CheckButton: View {
    var title: String
    var isOn: Bool
    var press: () -> Void
    var body: some View { Button(action: press) { if isOn { Label(title, systemImage: "checkmark") } else { Text(title) } } }
}

struct Tag: View {
    var text: String
    var tint: Color = Look.cream
    var body: some View { Text(text).font(.small).foregroundStyle(tint).lineLimit(1).padding(.horizontal, 10).padding(.vertical, 5).background(tint.opacity(0.13), in: .capsule) }
}

extension LogoBrief.Status {
    var tint: Color {
        switch self {
        case .new, .reviewing, .contacted: Look.cream
        case .inProgress, .awaitingClient: Look.design
        case .approved, .completed: Look.done
        case .archived: Look.quiet
        case .rejected: Look.late
        }
    }
}

/// One brief in full. An administrator also gives it a state, a business, notes and a protected link.
struct LogoBriefView: View {
    var id: String
    @Environment(SignedIn.self) private var person
    @State private var note = ""
    @State private var isSharing = false
    @State private var shown: Int?
    @State private var businesses: [Business] = []

    var body: some View {
        Loaded(areas: ["logo"]) {
            try await person.workspace.logoBrief(id)
        } content: { answer, remote in
            let brief = answer.brief, isAdmin = person.access.isAdmin
            VStack(alignment: .leading, spacing: 6) {
                Text("LOGO DESIGN BRIEF").font(.small).tracking(2).foregroundStyle(Look.cream)
                Words(brief.brand).font(.viola(30, .bold, .largeTitle))
                if let at = brief.submitted { Text("Sent \(Clock.day(at)), \(Clock.time(at))").font(.note).foregroundStyle(Look.quiet) }
            }
            .padding(.vertical, 6)
            if isAdmin {
                Panel(padding: 8, radius: 20) {
                    Menu {
                        ForEach(LogoBrief.Status.allCases) { status in
                            CheckButton(title: status.words, isOn: status == brief.state) { change(remote) { try await person.workspace.setLogoBrief(id, status) } }
                        }
                    } label: {
                        choice("State", brief.state.words, brief.state.tint)
                    }
                    Divider().padding(.horizontal, 10)
                    Menu {
                        CheckButton(title: "Not linked, hidden from clients", isOn: brief.workspaceClientId == nil) {
                            change(remote) { try await person.workspace.linkLogoBrief(id, to: nil) }
                        }
                        ForEach(businesses) { one in
                            CheckButton(title: one.name, isOn: one.id == brief.workspaceClientId) { change(remote) { try await person.workspace.linkLogoBrief(id, to: one.id) } }
                        }
                    } label: {
                        choice(
                            "Client",
                            brief.workspaceClientId.flatMap { known in businesses.first { $0.id == known }?.name } ?? (brief.workspaceClientId == nil ? "Not linked" : "Linked"),
                            .white)
                    }
                }
                .task { businesses = (try? await person.workspace.businesses()) ?? [] }
            }
            ForEach(brief.parts) { part in BriefPart(part: part, answers: brief.data) { shown = $0 } }
            if !person.access.isClient {
                Panel(padding: 18, radius: 22) {
                    VStack(alignment: .leading, spacing: 12) {
                        Text("Notes for the team").font(.title)
                        if answer.notes.isEmpty { Text("No notes yet.").font(.note).foregroundStyle(Look.faint) }
                        ForEach(answer.notes) { one in
                            Inset {
                                Paragraph(one.note).font(.text);
                                if let at = one.created { Text("\(Clock.shortDay(at)), \(Clock.time(at))").font(.small).foregroundStyle(Look.faint) }
                            }
                        }
                        if isAdmin {
                            WriteField(prompt: "Write a note", text: $note, isBusy: false) {
                                let words = note; note = ""; change(remote) { try await person.workspace.addNote(words, toLogoBrief: id) }
                            }
                        }
                    }
                }
            }
        }
        .beside { answer, _ in
            let brief = answer.brief, isAdmin = person.access.isAdmin
            Color.clear
                .toolbar {
                    ToolbarItem(placement: .topBarTrailing) {
                        Menu("Share", systemImage: "square.and.arrow.up") {
                            ShareLink("Share as text", item: brief.text)
                            Button("Print or save as PDF", systemImage: "printer") {
                                Paper.printOut(Paper.pdf(BriefPart.paper(title: brief.brand, parts: brief.parts, answers: brief.data)), named: "Logo brief \(brief.brand)")
                            }
                            if isAdmin { Button("Create a link for the client", systemImage: "lock") { isSharing = true } }
                        }
                    }
                }
                .sheet(isPresented: $isSharing) { ShareBriefSheet(id: id) }
                .fullScreenCover(
                    item: Binding {
                        shown.map(Place.init)
                    } set: {
                        shown = $0?.id
                    }
                ) { place in PictureViewer(pictures: brief.data[pictures: "uploadedLogos"].compactMap { UIImage(data: $0.data).map(PictureViewer.Picture.image) }, shown: place.id)
                }
        }
        .navigationTitle("Logo brief").navigationBarTitleDisplayMode(.inline)
    }

    private struct Place: Identifiable { var id: Int }

    private func choice(_ name: String, _ value: String, _ tint: Color) -> some View {
        HStack(spacing: 10) {
            Text(name).foregroundStyle(Look.quiet); Spacer(); Text(value).foregroundStyle(tint).lineLimit(1);
            Image(systemName: "chevron.up.chevron.down").font(.system(size: 12)).foregroundStyle(Look.faint)
        }.font(.text).padding(.horizontal, 12).frame(minHeight: 48).contentShape(.rect)
    }

    private func change<Value>(_ remote: Remote<Value>, _ work: @escaping () async throws -> Void) {
        Task {
            do { try await work(); person.tell("Saved.") } catch { person.tell(error.localizedDescription, isProblem: true) }
            await remote.refresh()
        }
    }
}

/// One part of a brief with the questions that have an answer.
struct BriefPart: View {
    var part: QuestionPart
    var answers: BriefAnswers
    var words = BriefWords()
    var files: [(question: String, name: String, open: () -> Void)] = []
    var open: (Int) -> Void = { _ in }

    var body: some View {
        let shown = part.questions.filter { question in answers.isAnswered(question) || files.contains { $0.question == question.key } }
        if !shown.isEmpty {
            Panel(padding: 18, radius: 22) {
                VStack(alignment: .leading, spacing: 16) {
                    Text(part.title).font(.title).foregroundStyle(Look.cream)
                    ForEach(shown) { question in
                        VStack(alignment: .leading, spacing: 7) {
                            Text(question.label).font(.small).foregroundStyle(Look.quiet)
                            switch question.kind {
                            case .many, .one: FlowRow(spacing: 6) { ForEach(answers[list: question.key], id: \.self) { Tag(text: words.option($0)) } }
                            case .ratings(let options):
                                ForEach(options.filter { answers[numbers: question.key][$0] != nil }, id: \.self) { option in
                                    HStack {
                                        Text(option).font(.text); Spacer(); Stars(rating: answers[numbers: question.key][option] ?? 0, size: 12)
                                    }
                                }
                            case .links:
                                ForEach(Array(answers[accounts: question.key].enumerated()), id: \.offset) { _, account in address(account.address, named: account.platform) }
                            case .url: address(answers[text: question.key], named: nil)
                            case .list: ForEach(Array(answers[list: question.key].enumerated()), id: \.offset) { _, line in address(line, named: nil) }
                            case .pictures:
                                LazyVGrid(columns: [GridItem(.adaptive(minimum: 84), spacing: 8)], spacing: 8) {
                                    ForEach(Array(answers[pictures: question.key].enumerated()), id: \.offset) { index, one in
                                        Button {
                                            open(index)
                                        } label: {
                                            Color.white.opacity(0.06).overlay {
                                                if let image = UIImage(data: one.data) { Image(uiImage: image).resizable().scaledToFit().padding(5) }
                                            }.aspectRatio(1, contentMode: .fit).clipShape(.rect(cornerRadius: 14))
                                        }.buttonStyle(.press).accessibilityLabel(one.name)
                                    }
                                }
                            case .files:
                                ForEach(Array(files.enumerated().filter { $0.element.question == question.key }), id: \.offset) { _, file in
                                    Button(action: file.open) {
                                        Label {
                                            Words(file.name).lineLimit(1)
                                        } icon: {
                                            Image(systemName: "doc")
                                        }.labelStyle(TightLabel()).font(.note).foregroundStyle(Look.cream)
                                    }.buttonStyle(.press)
                                }
                            default: Paragraph(answers.words(question)).font(.text).textSelection(.enabled)
                            }
                        }
                    }
                }
            }
        }
    }

    /// A web address opens in the browser, everything else stays text.
    @ViewBuilder private func address(_ text: String, named name: String?) -> some View {
        let full = text.lowercased().hasPrefix("www.") ? "https://" + text : text
        if let url = URL(string: full), ["http", "https"].contains(url.scheme?.lowercased()), url.host() != nil {
            Link(destination: url) {
                HStack(spacing: 6) {
                    Text(name ?? text).lineLimit(1); Image(systemName: "arrow.up.right").font(.system(size: 11, weight: .semibold))
                }.font(.text).foregroundStyle(Look.cream)
            }
        } else if !text.isEmpty {
            Words((name.map { $0 + ": " } ?? "") + text).font(.text).textSelection(.enabled)
        }
    }

    static func paper(title: String, parts: [QuestionPart], answers: BriefAnswers) -> [Paper.Line] {
        [Paper.Line(.title, title)]
            + parts.flatMap { part -> [Paper.Line] in
                let shown = part.questions.filter(answers.isAnswered)
                return shown.isEmpty ? [] : [Paper.Line(.heading, part.title)] + shown.flatMap { [Paper.Line(.label, $0.label), Paper.Line(.text, answers.words($0))] }
            }
    }
}

private struct ShareBriefSheet: View {
    var id: String
    @Environment(SignedIn.self) private var person
    @State private var password = ""
    @State private var link: URL?
    @State private var isBusy = false
    @State private var problem: String?

    var body: some View {
        FittedSheet {
            Text("A link for the client").font(.heading)
            Text("Whoever has the link and this password can read the brief without an account. Send the password separately.").font(.note).foregroundStyle(Look.quiet)
            if let problem { Message(text: problem, isProblem: true) }
            if let link {
                Inset { Text(link.absoluteString).font(.note).lineLimit(2).textSelection(.enabled) }
                ShareLink(item: link) { Text("Share the link").font(.title).foregroundStyle(Look.onCream).frame(maxWidth: .infinity, minHeight: 34) }.buttonStyle(.glassProminent)
                    .buttonBorderShape(.capsule).controlSize(.large).tint(Look.cream)
            } else {
                Field(label: "Password, 8 letters or more") { SecretInput(text: $password) }
                MainButton(title: "Create link", isBusy: isBusy) {
                    guard password.count >= 8 else { problem = "The password needs 8 letters or more."; return }
                    (isBusy, problem) = (true, nil)
                    Task {
                        do { link = try await person.workspace.shareLogoBrief(id, password: password) } catch { problem = error.localizedDescription }
                        isBusy = false
                    }
                }
            }
        }
    }
}

/// The questionnaire. The answers wait on the phone until the brief is sent.
struct LogoFormView: View {
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var answers = BriefAnswers()
    @State private var page = 0
    @State private var isOpen = false
    @State private var isAsking = false
    @State private var isClearing = false
    @State private var isDone = false

    var body: some View {
        Group {
            if isDone {
                BriefSent(title: "Brief submitted", words: "Thank you. Viola has received your logo brief.") { dismiss() }
            } else {
                QuestionnaireView(pages: LogoBrief.pages, answers: $answers, page: $page, problem: { LogoBrief.problem(answers, on: $0) }) { isAsking = true }
            }
        }
        .navigationTitle("Logo Branding Brief").navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if !isDone, !answers.raw.isEmpty { ToolbarItem(placement: .topBarTrailing) { Button("Start over", systemImage: "arrow.counterclockwise") { isClearing = true } } }
        }
        .task {
            guard !isOpen else { return }
            answers = person.workspace.draft(of: "logo") ?? BriefAnswers()
            isOpen = true
        }
        .task(id: answers) {
            guard isOpen, !isDone else { return }
            try? await Task.sleep(for: .milliseconds(600))
            if !Task.isCancelled { person.workspace.keepDraft(answers, of: "logo") }
        }
        .confirmationDialog("Submit this brief to Viola?", isPresented: $isAsking, titleVisibility: .visible) { Button("Submit brief") { Task { await send() } } }
        .confirmationDialog("Discard these answers and start over?", isPresented: $isClearing, titleVisibility: .visible) {
            Button("Start over", role: .destructive) { (answers, page) = (BriefAnswers(), 0) }
        }
    }

    private func send() async {
        do {
            try await person.workspace.submitLogoBrief(answers)
            person.workspace.keepDraft(BriefAnswers(), of: "logo")
            withAnimation(.smooth) { isDone = true }
        } catch { person.tell(error.localizedDescription, isProblem: true) }
    }
}

struct BriefSent: View {
    var title: String
    var words: String
    var close: () -> Void
    var body: some View {
        VStack(spacing: 18) {
            Image(systemName: "checkmark").font(.system(size: 40, weight: .semibold)).foregroundStyle(Look.onCream).frame(width: 96, height: 96).background(Look.cream, in: .circle)
            Text(title).font(.hero).multilineTextAlignment(.center)
            Text(words).font(.text).foregroundStyle(Look.quiet).multilineTextAlignment(.center)
            MainButton(title: "Done", action: close).frame(maxWidth: 220).padding(.top, 10)
        }
        .padding(30).frame(maxWidth: .infinity, maxHeight: .infinity).sensoryFeedback(.success, trigger: true).transition(.scale(scale: 0.9).combined(with: .opacity))
    }
}

/// Addresses of the questionnaire for people without an account.
struct FormLinksView: View {
    @Environment(SignedIn.self) private var person
    @State private var editing: Shown?
    @State private var ending: FormLink?
    @State private var doomed: FormLink?

    private struct Shown: Identifiable { var link: FormLink?; var id: String { link?.token ?? "" } }

    var body: some View {
        Loaded(areas: ["logo"]) {
            try await person.workspace.formLinks()
        } content: { links, remote in
            Text("Give a client the address and the PIN separately. They fill the questionnaire in without an account.").font(.note).foregroundStyle(Look.quiet).padding(
                .horizontal, 4
            )
            .sheet(item: $editing, onDismiss: remote.refreshSoon) { FormLinkForm(link: $0.link) }
            .confirmationDialog(
                "“\(ending?.label ?? "")” stops opening at once. Its saved draft stays until you delete the link.",
                isPresented: Binding {
                    ending != nil
                } set: {
                    if !$0 { ending = nil }
                }, titleVisibility: .visible, presenting: ending
            ) { link in Button("Revoke link", role: .destructive) { end(link, forGood: false, remote) } }
            .confirmationDialog(
                "“\(doomed?.label ?? "")” and its saved draft are removed. Submitted briefs stay.",
                isPresented: Binding {
                    doomed != nil
                } set: {
                    if !$0 { doomed = nil }
                }, titleVisibility: .visible, presenting: doomed
            ) { link in Button("Delete link", role: .destructive) { end(link, forGood: true, remote) } }
            if links.isEmpty { Quiet(icon: "link", title: "No links yet", words: "Create one to share the questionnaire.").padding(.top, 40) }
            ForEach(links) { link in
                let state = link.state(), address = link.address(on: AppModel.site)
                Panel(padding: 16, radius: 20) {
                    VStack(alignment: .leading, spacing: 12) {
                        HStack {
                            Words(link.label).font(.title); Spacer(); Tag(text: state, tint: state == "Active" ? Look.done : Look.late)
                        }
                        Text(address.absoluteString.replacing("https://", with: "")).font(.note).foregroundStyle(Look.quiet).lineLimit(1).truncationMode(.middle)
                        if !link.isRevoked, link.pinEnds != nil || link.linkEnds != nil {
                            Text(
                                [link.pinEnds.map { "PIN \(Clock.distance(from: .now, to: $0))" }, link.linkEnds.map { "Link ends \(Clock.distance(from: .now, to: $0))" }]
                                    .compactMap(\.self).joined(separator: " · ")
                            ).font(.small).foregroundStyle(Look.faint)
                        }
                        HStack(spacing: 8) {
                            if !link.isRevoked {
                                ShareLink(item: address) { Label("Share", systemImage: "square.and.arrow.up").labelStyle(TightLabel()) };
                                Button("Edit", systemImage: "pencil") { editing = Shown(link: link) }; Button("Revoke", systemImage: "nosign") { ending = link }
                            }
                            Button("Delete", systemImage: "trash") { doomed = link }.tint(Look.late)
                        }
                        .labelStyle(.iconOnly).font(.note).buttonStyle(.glass).buttonBorderShape(.capsule)
                    }
                }
            }
        }
        .navigationTitle("Private links").navigationBarTitleDisplayMode(.inline)
        .toolbar { ToolbarItem(placement: .topBarTrailing) { Button("New link", systemImage: "plus") { editing = Shown() } } }
    }

    private func end(_ link: FormLink, forGood: Bool, _ remote: Remote<[FormLink]>) {
        Task {
            do { try await person.workspace.endFormLink(link, forGood: forGood) } catch { person.tell(error.localizedDescription, isProblem: true) }
            remote.refreshSoon()
        }
    }
}

private struct FormLinkForm: View {
    var link: FormLink?
    @Environment(SignedIn.self) private var person
    @State private var label: String
    @State private var slug: String
    @State private var pin = ""
    @State private var pinEnds: Date?
    @State private var linkEnds: Date?

    init(link: FormLink?) {
        self.link = link
        (_label, _slug, _pinEnds, _linkEnds) = (
            State(initialValue: link?.label ?? ""), State(initialValue: link?.slug ?? ""), State(initialValue: link?.pinEnds), State(initialValue: link?.linkEnds)
        )
    }

    var body: some View {
        FormSheet(
            title: link == nil ? "New link" : "Edit link", action: "Save",
            problem: {
                if link == nil || !pin.isEmpty, pin.wholeMatch(of: #/\d{6}/#) == nil { return "The PIN needs exactly 6 digits." }
                return [pinEnds, linkEnds].compactMap(\.self).contains { $0 < .now } && link == nil ? "Choose a time that is still to come." : nil
            }, send: { try await person.workspace.saveFormLink(link?.token, label: label, slug: slug, pin: pin, pinEnds: pinEnds, linkEnds: linkEnds) }
        ) {
            Section {
                TextField("Client, like Acme Studio", text: $label);
                TextField("Address ending, like acme-studio", text: $slug).textInputAutocapitalization(.never).autocorrectionDisabled().onChange(of: slug) {
                    slug = String(slug.lowercased().map { $0.isASCII && ($0.isLetter || $0.isNumber) ? $0 : "-" }.prefix(50))
                }
            }
            Section {
                TextField(link == nil ? "6-digit PIN" : "New PIN, if it should change", text: $pin).keyboardType(.numberPad).onChange(of: pin) {
                    pin = String(pin.filter(\.isASCII).filter(\.isNumber).prefix(6))
                }
            }
            Section {
                MomentRow(title: "PIN expires", moment: $pinEnds); MomentRow(title: "Link stops working", moment: $linkEnds)
            } footer: {
                Text("Times are Erbil time. An expired PIN ends the access; the saved draft stays.")
            }
        }
        .font(.text)
    }
}

/// A moment that may be missing.
struct MomentRow: View {
    var title: String
    @Binding var moment: Date?
    var body: some View {
        Toggle(
            title,
            isOn: Binding {
                moment != nil
            } set: {
                moment = $0 ? ErbilTime.calendar.date(byAdding: .day, value: 30, to: .now) : nil
            }
        ).tint(Look.cream)
        if let now = moment {
            DatePicker(
                "Until",
                selection: Binding {
                    now
                } set: {
                    moment = $0
                }
            ).environment(\.timeZone, ErbilTime.zone).environment(\.calendar, ErbilTime.calendar)
        }
    }
}
