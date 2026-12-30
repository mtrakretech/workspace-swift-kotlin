import SwiftUI
import WorkspaceCore

/// Chat, call or mail. A client asks about a topic, a manager answers, hands it on, or writes first.
struct SupportView: View {
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    @Environment(\.openURL) private var openURL
    @State private var isWriting = false

    var body: some View {
        Loaded(areas: ["support"], keeps: true) {
            try await person.workspace.supportDesk()
        } content: { desk, remote in
            VStack(spacing: 10) {
                Image(systemName: "headphones").font(.system(size: 30)).foregroundStyle(Look.cream).frame(width: 78, height: 78).background(Look.cream.opacity(0.1), in: .circle)
                    .overlay { Circle().strokeBorder(Look.cream.opacity(0.3)) }
                Text("Let’s talk.").font(.hero)
                Text("Questions, feedback, or a little guidance.\nYour Viola team is here to help.").font(.note).foregroundStyle(Look.quiet).multilineTextAlignment(.center)
            }
            .frame(maxWidth: .infinity).padding(.vertical, 18)
            if person.access.isClient || desk.manager {
                way(
                    "bubble.left.and.bubble.right", desk.manager ? "New conversation" : "Chat with Viola",
                    desk.manager ? "Write to people or whole teams" : "Start a conversation with our team", isMain: true
                ) { isWriting = true }
            }
            way("phone", "Call Viola", desk.call == nil ? "Phone support is not available yet" : "Speak with the team", isOff: desk.call == nil) {
                if let call = desk.call { openURL(call) }
            }
            way("envelope", "Email Viola", desk.mail == nil ? "Email support is not available yet" : "Send us an email", isOff: desk.mail == nil) {
                if let mail = desk.mail { openURL(mail) }
            }
            if !desk.threads.isEmpty {
                SectionTitle(text: "Conversations", count: desk.threads.count).padding(.top, 14)
            } else if !person.access.isClient, !desk.manager {
                Quiet(icon: "bubble.left", title: "No conversations for you yet")
            }
            ForEach(desk.threads) { one in
                Button {
                    navigator.open(.supportTalk(id: one.id))
                } label: {
                    Panel(padding: 16, radius: 18) {
                        HStack(spacing: 12) {
                            Image(systemName: "bubble.left").foregroundStyle(Look.cream)
                            Words(one.title).font(.strong).foregroundStyle(.white)
                            if !one.isApproved {
                                Text("Waits").font(.small).foregroundStyle(Look.cream).padding(.horizontal, 9).padding(.vertical, 3).background(
                                    Look.cream.opacity(0.12), in: .capsule)
                            }
                            Spacer()
                            if let at = one.updated { TimelineView(.everyMinute) { Text(Clock.distance(from: $0.date, to: at)).font(.small).foregroundStyle(Look.faint) } }
                        }
                    }
                }
                .buttonStyle(.press)
            }
        }
        .beside { _, remote in
            Color.clear.onChange(of: isWriting) { if !isWriting { remote.refreshSoon() } }
        }
        .navigationTitle("Support").navigationBarTitleDisplayMode(.inline)
        .appSheet(isPresented: $isWriting) { SupportForm(isManager: !person.access.isClient) { id in navigator.open(.supportTalk(id: id)) } }
    }

    private func way(_ icon: String, _ title: String, _ words: String, isMain: Bool = false, isOff: Bool = false, _ press: @escaping () -> Void) -> some View {
        Button(action: press) {
            HStack(spacing: 16) {
                Image(systemName: icon).font(.system(size: 21)).frame(width: 48, height: 48).background((isMain ? Look.onCream : .white).opacity(0.08), in: .rect(cornerRadius: 15))
                VStack(alignment: .leading, spacing: 3) {
                    Text(title).font(.title); Text(words).font(.note).opacity(0.7)
                }
                Spacer()
                if !isOff { Image(systemName: "chevron.right").font(.system(size: 14, weight: .semibold)).opacity(0.5) }
            }
            .foregroundStyle(isMain ? Look.onCream : .white).padding(16).background(isMain ? AnyShapeStyle(Look.cream) : AnyShapeStyle(Look.raised), in: .rect(cornerRadius: 22))
        }
        .buttonStyle(.press).disabled(isOff).opacity(isOff ? 0.5 : 1)
    }
}

struct SupportTalkView: View {
    var id: String
    @Environment(SignedIn.self) private var person
    @State private var talk: SupportTalk?
    @State private var problem: String?
    @State private var text = ""
    @State private var isBusy = false
    @State private var isChoosing = false

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 10) {
                if let talk {
                    ForEach(talk.messages) { one in
                        let isMine = one.name == person.account.name
                        VStack(alignment: .leading, spacing: 3) {
                            if !isMine { Words(one.name).font(.small).foregroundStyle(Look.cream) }
                            Words(one.body).font(.text).textSelection(.enabled)
                            if let at = one.created { Text("\(Clock.shortDay(at)), \(Clock.time(at))").font(.viola(10, .regular, .caption2)).opacity(0.6) }
                        }
                        .foregroundStyle(isMine ? Look.onCream : .white).padding(.horizontal, 14).padding(.vertical, 10).background(
                            isMine ? Look.cream : Look.raised, in: .rect(cornerRadius: 20)
                        )
                        .frame(maxWidth: .infinity, alignment: isMine ? .trailing : .leading).padding(isMine ? .leading : .trailing, 44)
                    }
                    if !talk.thread.isApproved {
                        Label("Waits for a manager", systemImage: "hourglass").labelStyle(TightLabel()).font(.note).foregroundStyle(Look.cream).frame(maxWidth: .infinity).padding(
                            .top, 10)
                    }
                } else if let problem {
                    Quiet(icon: "wifi.slash", title: "The conversation could not be loaded", words: problem) { Task { await load() } }
                } else {
                    ProgressView().controlSize(.large).frame(maxWidth: .infinity, minHeight: 300)
                }
            }
            .padding(14).frame(maxWidth: 760).frame(maxWidth: .infinity)
        }
        .defaultScrollAnchor(.bottom).scrollDismissesKeyboard(.interactively)
        .safeAreaInset(edge: .bottom) {
            if let talk {
                if talk.thread.isApproved {
                    WriteField(prompt: "Reply…", text: $text, isBusy: isBusy) {
                        Task {
                            await work {
                                try await person.workspace.answerSupport(id, text.trimmingCharacters(in: .whitespacesAndNewlines)); text = ""
                            }
                        }
                    }.padding(.horizontal, 14).padding(.vertical, 8)
                } else if canAccept {
                    HStack(spacing: 10) {
                        QuietButton(title: "Choose people") { isChoosing = true }
                        MainButton(title: "Accept", icon: "checkmark", isBusy: isBusy) { Task { await work { try await person.workspace.acceptSupport(id) } } }
                    }
                    .padding(.horizontal, 14).padding(.vertical, 8)
                }
            }
        }
        .navigationTitle(talk?.thread.title ?? "Conversation").navigationBarTitleDisplayMode(.inline)
        .task(id: person.moves(of: ["support"])) {
            while !Task.isCancelled {
                await load()
                try? await Task.sleep(for: .seconds(8))
            }
        }
        .appSheet(isPresented: $isChoosing) {
            PeopleSheet(title: "Who looks after it", button: "Accept", withClients: false) { roles, users in
                try await person.workspace.acceptSupport(id, roles: roles, users: users); await load()
            }
        }
    }

    private var canAccept: Bool { person.access.isAdmin || person.access.canOpen(.teamAttendance) }

    private func load() async {
        do { (talk, problem) = (try await person.workspace.supportTalk(id), nil) } catch is CancellationError {} catch {
            if !Task.isCancelled { problem = error.localizedDescription }
        }
    }

    private func work(_ act: () async throws -> Void) async {
        isBusy = true
        defer { isBusy = false }
        do { try await act() } catch { person.tell(error.localizedDescription, isProblem: true) }
        await load()
    }
}

private struct SupportForm: View {
    var isManager: Bool
    var started: (String) -> Void
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var language = SupportLanguage.kurdish
    @State private var topic = SupportTopic.post
    @State private var text = ""
    @State private var roles: Set<String> = []
    @State private var users: Set<Int> = []
    @State private var isChoosing = false
    @State private var isBusy = false
    @State private var problem: String?

    var body: some View {
        FittedSheet {
            Text(isManager ? "New conversation" : "Chat with Viola").font(.heading)
            if let problem { Message(text: problem, isProblem: true) }
            if isManager {
                QuietButton(title: roles.isEmpty && users.isEmpty ? "Choose people" : "\(roles.count) teams, \(users.count) people", icon: "person.2") { isChoosing = true }
            } else {
                Choices(all: SupportLanguage.allCases.map { ($0, $0.name) }, chosen: $language)
                VStack(alignment: .leading, spacing: 10) {
                    Paragraph(language.question).font(.small).foregroundStyle(Look.quiet)
                    FlowRow(spacing: 8) {
                        ForEach(SupportTopic.allCases, id: \.self) { one in
                            Button {
                                topic = one
                            } label: {
                                Text(one.title(language)).font(.strong).foregroundStyle(topic == one ? Look.onCream : .white).padding(.horizontal, 15).frame(minHeight: 40)
                                    .background(topic == one ? Look.cream : Look.inset, in: .capsule)
                            }.buttonStyle(.press).accessibilityAddTraits(topic == one ? .isSelected : [])
                        }
                    }
                }
                .environment(\.layoutDirection, language == .english ? .leftToRight : .rightToLeft)
            }
            Field(label: isManager ? "Message" : language.message) { TextField("", text: $text, axis: .vertical).sided(like: text).lineLimit(3 ... 8).padding(.vertical, 14) }
            MainButton(title: isManager ? "Send" : language.send, icon: "paperplane", isBusy: isBusy) { Task { await send() } }.disabled(
                text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || (isManager && roles.isEmpty && users.isEmpty))
        }
        .appSheet(isPresented: $isChoosing) { PeopleSheet(title: "Write to", button: "Done", withClients: true, roles: roles, users: users) { (roles, users) = ($0, $1) } }
    }

    private func send() async {
        (isBusy, problem) = (true, nil)
        defer { isBusy = false }
        do {
            let id = try await person.workspace.startSupport(
                String(text.trimmingCharacters(in: .whitespacesAndNewlines).prefix(4000)), topic: isManager ? nil : topic, language: isManager ? .english : language, roles: roles,
                users: users)
            dismiss()
            started(id)
        } catch { problem = error.localizedDescription }
    }
}

/// Whole teams and single people, to tick.
struct PeopleSheet: View {
    var title: String
    var button: String
    var withClients: Bool
    @State var roles: Set<String> = []
    @State var users: Set<Int> = []
    var done: (Set<String>, Set<Int>) async throws -> Void
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var directory: Directory?
    @State private var problem: String?
    @State private var search = ""

    var body: some View {
        NavigationStack {
            List {
                if let problem { Text(problem).foregroundStyle(Look.late).listRowBackground(Look.raised) }
                if let directory {
                    let teams = directory.roles.filter { (withClients || $0.slug != "client") && fits($0.name) }, people = directory.users.filter { fits($0.name) }
                    if !teams.isEmpty {
                        Section("Teams") { ForEach(teams) { one in tick(one.name, roles.contains(one.slug)) { roles.formSymmetricDifference([one.slug]) } } }.listRowBackground(
                            Look.raised)
                    }
                    if !people.isEmpty {
                        Section("People") { ForEach(people) { one in tick(one.name, users.contains(one.id)) { users.formSymmetricDifference([one.id]) } } }.listRowBackground(
                            Look.raised)
                    }
                } else if problem == nil {
                    ProgressView().frame(maxWidth: .infinity).listRowBackground(Color.clear)
                }
            }
            .scrollContentBackground(.hidden).background(Look.night).searchable(text: $search, placement: .navigationBarDrawer(displayMode: .always), prompt: "Name")
            .navigationTitle(title).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark", role: .cancel) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button(button) { Task { do { try await done(roles, users); dismiss() } catch { problem = error.localizedDescription } } }.disabled(
                        roles.isEmpty && users.isEmpty)
                }
            }
        }
        .task { do { directory = try await person.workspace.directory() } catch { problem = error.localizedDescription } }
    }

    private func fits(_ name: String) -> Bool { search.isEmpty || name.localizedStandardContains(search) }
    private func tick(_ name: String, _ isOn: Bool, _ press: @escaping () -> Void) -> some View {
        Button(action: press) {
            HStack {
                Words(name).foregroundStyle(.white); Spacer(); Image(systemName: isOn ? "checkmark.circle.fill" : "circle").foregroundStyle(isOn ? Look.cream : Look.faint)
            }.font(.text)
        }.accessibilityAddTraits(isOn ? .isSelected : [])
    }
}
