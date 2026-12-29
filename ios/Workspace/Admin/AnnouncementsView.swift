import SwiftUI
import WorkspaceCore

/// Announcements: a message to everyone, the messages that go out by themselves, and what became of them.
struct AnnouncementsView: View {
    @Environment(SignedIn.self) private var person
    @State private var title = ""
    @State private var message = ""
    @State private var audience = Audience.everyone
    @State private var request = UUID()
    @State private var sentWords = ""
    @State private var isAsking = false
    @State private var isSending = false
    @State private var older: [Announcement] = []
    @State private var next: Int?
    @State private var isLoadingMore = false
    @State private var opened: Announcement?
    @AppStorage("announcement-draft") private var draft = ""

    private var isReady: Bool { !title.trimmingCharacters(in: .whitespaces).isEmpty && !message.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }

    var body: some View {
        Loaded(areas: ["inbox"]) {
            try await person.workspace.announcements()
        } content: { page, remote in
            composer { remote.refreshSoon() }
            NavigationLinkRow(icon: "clock.arrow.2.circlepath", title: "Automatic messages", words: "Every day except Friday, at their own times", place: .dailyMessages)
            NavigationLinkRow(icon: "alarm", title: "Reminder text", words: "What a reminder says on the phone", place: .reminderText)
            SectionTitle(text: "Sent", count: nil).padding(.top, 8)
            let all = page.items + older.filter { one in !page.items.contains { $0.id == one.id } }
            if all.isEmpty { Quiet(icon: "megaphone", title: "Nothing sent yet") }
            ForEach(all) { one in
                Button {
                    opened = one
                } label: {
                    row(one)
                }.buttonStyle(.press)
            }
            if let more = older.isEmpty ? page.nextBefore : next {
                QuietButton(title: isLoadingMore ? "Loading" : "Older messages") {
                    guard !isLoadingMore else { return }
                    isLoadingMore = true
                    Task {
                        do { let page = try await person.workspace.announcements(before: more); older += page.items; next = page.nextBefore } catch {
                            person.tell(error.localizedDescription, isProblem: true)
                        }; isLoadingMore = false
                    }
                }
            }
        }
        .navigationTitle("Announcements").navigationBarTitleDisplayMode(.inline)
        .sheet(item: $opened) { AnnouncementSheet(announcement: $0) }
        .onAppear {
            let parts = draft.components(separatedBy: "\u{1F}"); if parts.count == 2, title.isEmpty, message.isEmpty { (title, message) = (parts[0], parts[1]) }
        }
        .onDisappear { draft = title.isEmpty && message.isEmpty ? "" : "\(title)\u{1F}\(message)" }
    }

    private func composer(_ sent: @escaping () -> Void) -> some View {
        Panel(padding: 18, radius: 24, snow: 0) {
            VStack(alignment: .leading, spacing: 16) {
                Text("New announcement").font(.title)
                Picker("Send to", selection: $audience) { ForEach(Audience.allCases) { Text($0.title).tag($0) } }.pickerStyle(.segmented)
                Field(label: "Title") { TextField("", text: $title.limited(to: 120)).multilineTextAlignment(title.readsFromRight ? .trailing : .leading) }
                Field(label: "Message") {
                    TextField("", text: $message.limited(to: 2000), axis: .vertical).lineLimit(3 ... 12).multilineTextAlignment(message.readsFromRight ? .trailing : .leading)
                        .padding(.vertical, 14)
                }
                MainButton(title: "Send", icon: "paperplane.fill", isBusy: isSending) { isAsking = true }.disabled(!isReady || isSending).opacity(isReady ? 1 : 0.5)
            }
        }
        .confirmationDialog(
            "Send this to \(audience == .everyone ? "everyone" : audience == .employees ? "the whole team" : "all clients")?", isPresented: $isAsking, titleVisibility: .visible
        ) {
            Button("Send now") { send(sent) }
        } message: {
            Text("It goes to their inbox and their phones, and can't be taken back.")
        }
    }

    private func send(_ sent: @escaping () -> Void) {
        // The same words keep one number, so a second try reaches nobody twice.
        let words = "\(audience.rawValue)\u{1F}\(title)\u{1F}\(message)"
        if words != sentWords { (sentWords, request) = (words, UUID()) }
        isSending = true
        Task {
            do {
                let count = try await person.workspace.announce(
                    title.trimmingCharacters(in: .whitespaces), message.trimmingCharacters(in: .whitespacesAndNewlines), to: audience, request: request)
                (title, message, sentWords, draft) = ("", "", "", "")
                person.tell(count == 1 ? "Sent to 1 person." : "Sent to \(count) people.")
                person.inbox.refreshSoon()
                sent()
            } catch { person.tell(error.localizedDescription, isProblem: true) }
            isSending = false
        }
    }

    private func row(_ one: Announcement) -> some View {
        Panel(padding: 15, radius: 18) {
            VStack(alignment: .leading, spacing: 6) {
                HStack(alignment: .firstTextBaseline) {
                    Words(one.title).font(.strong).lineLimit(1); Spacer(); if let date = one.date { Text(Clock.shortDay(date)).font(.small).foregroundStyle(Look.faint) }
                }
                Paragraph(one.body).font(.note).foregroundStyle(Look.quiet).lineLimit(2)
                Text("\(one.audience), \(one.people) \(one.people == 1 ? "person" : "people")").font(.small).foregroundStyle(Look.faint)
            }
        }
    }
}

/// A row that opens another screen, in the look of Profile.
struct NavigationLinkRow: View {
    var icon: String
    var title: String
    var words: String
    var place: Place
    @Environment(Navigator.self) private var navigator
    var body: some View { ProfileRow(icon: icon, title: title, words: words, place: 1) { navigator.open(place) } }
}

private struct AnnouncementSheet: View {
    var announcement: Announcement
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var reach: AnnouncementReach?
    @State private var problem: String?

    var body: some View {
        NavigationStack {
            List {
                Section {
                    Paragraph(announcement.body).font(.text)
                } footer: {
                    if let date = announcement.date { Text("\(announcement.audience), \(Clock.day(date)), \(Clock.time(date))") }
                }
                if let reach {
                    let read = reach.recipients.filter { $0.readAt != nil }.count
                    Section("Read by \(read) of \(reach.recipients.count)") {
                        ForEach(reach.recipients.sorted { ($0.readAt != nil ? 0 : 1, $0.name) < ($1.readAt != nil ? 0 : 1, $1.name) }) { one in
                            HStack {
                                Words(one.name); Spacer(); Text(one.readAt == nil ? "Not yet" : "Read").font(.note).foregroundStyle(one.readAt == nil ? Look.faint : Look.done)
                            }
                        }
                    }
                    if !reach.deliveries.isEmpty {
                        Section {
                            ForEach(reach.deliveries, id: \.self) { one in
                                LabeledContent(
                                    one.platform == "apple" ? "iPhones" : one.platform == "android" ? "Android phones" : "Browsers",
                                    value: "\(one.total) \(one.status == "accepted" ? "handed over" : "failed")")
                            }
                        } header: {
                            Text("Phone alerts")
                        } footer: {
                            Text("Handed over means that Apple or Google took the alert. It does not say that it was seen.")
                        }
                    }
                } else if let problem {
                    Text(problem).foregroundStyle(Look.late)
                } else {
                    ProgressView().frame(maxWidth: .infinity)
                }
            }
            .font(.text).navigationTitle(announcement.title).navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark", role: .close) { dismiss() } } }
        }
        .task { do { reach = try await person.workspace.reach(of: announcement.id) } catch { problem = error.localizedDescription } }
        .presentationDetents([.medium, .large])
    }
}

/// The six messages that go out by themselves.
struct DailyMessagesView: View {
    @Environment(SignedIn.self) private var person
    @State private var messages: [DailyMessage]?
    @State private var saved: [DailyMessage] = []
    @State private var isOff = false
    @State private var health: DeliveryHealth?
    @State private var problem: String?
    @State private var isBusy = false

    var body: some View {
        Form {
            if isOff { Label("The server is set not to send these by itself now.", systemImage: "exclamationmark.triangle").font(.note).foregroundStyle(Look.design) }
            if let problem { Text(problem).foregroundStyle(Look.late) }
            if let messages {
                Text("{name} becomes the name of the person who reads it.").font(.small).foregroundStyle(Look.quiet).listRowBackground(Color.clear)
                ForEach(messages.indices, id: \.self) { one in
                    let bind = Binding {
                        self.messages?[one] ?? messages[one]
                    } set: {
                        self.messages?[one] = $0
                    }
                    Section {
                        Toggle(isOn: bind.enabled) { Words(messages[one].title).font(.strong) }.tint(Look.gold)
                        if messages[one].enabled {
                            DatePicker(
                                "Goes out at",
                                selection: Binding {
                                    time(messages[one].time)
                                } set: {
                                    bind.wrappedValue.time = words($0)
                                }, displayedComponents: .hourAndMinute
                            ).environment(\.timeZone, ErbilTime.zone).environment(\.calendar, ErbilTime.calendar)
                            Picker("To", selection: bind.role) { ForEach(DailyMessage.groups, id: \.id) { Text($0.title).tag($0.id) } }
                            TextField("Title", text: bind.title).multilineTextAlignment(messages[one].title.readsFromRight ? .trailing : .leading).named("Title")
                            TextField("Message", text: bind.description, axis: .vertical).multilineTextAlignment(messages[one].description.readsFromRight ? .trailing : .leading)
                                .lineLimit(2 ... 8).named("Message")
                        }
                    }
                }
                if let health {
                    Section {
                        LabeledContent("iPhones", value: "\(health.iphones)"); LabeledContent("Android phones", value: "\(health.androids)");
                        LabeledContent("Browsers", value: "\(health.browsers)"); LabeledContent("Waiting", value: "\(health.queued)");
                        LabeledContent("Failed", value: "\(health.failed)")
                    } header: {
                        Text("Phones that get alerts")
                    }
                }
            } else if problem == nil {
                ProgressView().frame(maxWidth: .infinity)
            }
        }
        .font(.text).scrollContentBackground(.hidden).scrollDismissesKeyboard(.interactively)
        .navigationTitle("Automatic messages").navigationBarTitleDisplayMode(.inline)
        .toolbar { ToolbarItem(placement: .confirmationAction) { if isBusy { ProgressView() } else { Button("Save") { save() }.disabled(messages == nil || messages == saved) } } }
        .task {
            guard messages == nil else { return }
            do { let answer = try await person.workspace.dailyMessages(); (messages, saved, isOff) = (answer.templates, answer.templates, answer.automationEnabled == false) } catch
            { problem = error.localizedDescription }
            health = try? await person.workspace.deliveryHealth()
        }
    }

    private func time(_ text: String) -> Date {
        ErbilTime.calendar.date(bySettingHour: Int(text.prefix(2)) ?? 0, minute: Int(text.suffix(2)) ?? 0, second: 0, of: Day(at: .now).start) ?? .now
    }
    private func words(_ date: Date) -> String {
        let parts = ErbilTime.calendar.dateComponents([.hour, .minute], from: date); return String(format: "%02d:%02d", parts.hour ?? 0, parts.minute ?? 0)
    }
    private func save() {
        guard let messages else { return }
        isBusy = true
        Task {
            if await person.change("The messages are saved.", { try await person.workspace.saveDailyMessages(messages) }) { saved = messages }; isBusy = false
        }
    }
}

/// What a reminder says when it arrives.
struct ReminderTextView: View {
    @Environment(SignedIn.self) private var person
    @State private var message: ReminderMessage?
    @State private var problem: String?
    @State private var isBusy = false

    var body: some View {
        Form {
            if let problem { Text(problem).foregroundStyle(Look.late) }
            if let now = message {
                let bind = Binding {
                    message ?? now
                } set: {
                    message = $0
                }
                Section {
                    TextField("Title", text: bind.title.limited(to: 120)).multilineTextAlignment(now.title.readsFromRight ? .trailing : .leading).named("Title")
                    TextField("Message", text: bind.message.limited(to: 1000), axis: .vertical).lineLimit(2 ... 8).named("Message")
                } footer: {
                    Text("These become the real words: {client}, {note}, {employee}, {name}, {date}, {time}.")
                }
                Section { Toggle("Also alert the person's phone", isOn: bind.push).tint(Look.gold) }
                Section("It looks like this") {
                    VStack(alignment: .leading, spacing: 4) {
                        Paragraph(filled(now.title)).font(.strong); Paragraph(filled(now.message)).font(.note).foregroundStyle(Look.quiet)
                    }
                }
            } else if problem == nil {
                ProgressView().frame(maxWidth: .infinity)
            }
        }
        .font(.text).scrollContentBackground(.hidden).scrollDismissesKeyboard(.interactively)
        .navigationTitle("Reminder text").navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .confirmationAction) {
                if isBusy { ProgressView() } else { Button("Save") { save() }.disabled(message?.title.isEmpty != false || message?.message.isEmpty != false) }
            }
        }
        .task { if message == nil { do { message = try await person.workspace.reminderMessage() } catch { problem = error.localizedDescription } } }
    }

    private func filled(_ text: String) -> String {
        [
            ("{client}", "Cedar Cafe"), ("{note}", "Send the new menu"), ("{employee}", person.account.name), ("{name}", person.account.name), ("{date}", Clock.shortDay(.now)),
            ("{time}", Clock.time(.now))
        ].reduce(text) { $0.replacingOccurrences(of: $1.0, with: $1.1) }
    }
    private func save() {
        guard let message else { return }
        isBusy = true
        Task {
            await person.change("The reminder text is saved.") { try await person.workspace.saveReminderMessage(message) }; isBusy = false
        }
    }
}
