import SwiftUI
import WorkspaceCore

/// Telegram: which changes in Production are sent, to which groups, in which words.
struct TelegramView: View {
    enum Part: String, Hashable { case rules, places, layouts, names, log }
    @Environment(SignedIn.self) private var person
    @AppStorage("telegram-part") private var kept = Part.rules.rawValue

    var body: some View {
        Loaded(spacing: 14) {
            try await person.workspace.telegram()
        } content: { page, remote in
            TelegramHead(page: page)
            Choices(
                all: [(.rules, "Rules"), (.places, "Groups"), (.layouts, "Layouts"), (.names, "Names"), (.log, "Log")],
                chosen: Binding {
                    Part(rawValue: kept) ?? .rules
                } set: {
                    kept = $0.rawValue
                })
            let again = { (words: String?) in Self.follow(remote, person, words) }
            switch Part(rawValue: kept) ?? .rules {
            case .rules: TelegramRules(page: page, again: again)
            case .places: TelegramPlaces(page: page, again: again)
            case .layouts: TelegramLayouts(page: page, again: again)
            case .names: TelegramNames(page: page, again: again)
            case .log: TelegramLog(page: page, again: again)
            }
        }
        .navigationTitle("Telegram").navigationBarTitleDisplayMode(.inline)
    }

    /// The server answers a step on the page that comes next, so its words are shown from there.
    private static func follow(_ remote: Remote<TelegramPage>, _ person: SignedIn, _ words: String?) {
        Task {
            await remote.refresh()
            if let wrong = remote.value?.wrong { person.tell(wrong, isProblem: true) } else if let words { person.tell(words) }
        }
    }
}

private struct TelegramHead: View {
    var page: TelegramPage
    var body: some View {
        let isAlive = page.settings.isAlive(at: .now)
        Panel(padding: 18, radius: 24) {
            VStack(alignment: .leading, spacing: 14) {
                HStack(spacing: 12) {
                    Image(systemName: page.settings.isOn ? "paperplane.fill" : "pause.fill").foregroundStyle(page.settings.isOn ? Look.done : Look.design).frame(
                        width: 42, height: 42
                    ).background((page.settings.isOn ? Look.done : Look.design).opacity(0.14), in: .circle)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(page.settings.isOn ? "Messages are on" : "Messages are paused").font(.title)
                        Text(
                            [page.settings.bot.map { "@\($0)" } ?? "No bot checked yet", isAlive ? "the server is sending" : "the server's sender is quiet"].joined(separator: ", ")
                        ).font(.note).foregroundStyle(isAlive ? Look.quiet : Look.design)
                    }
                }
                HStack(spacing: 8) {
                    Figure(name: "Waiting", value: "\(page.counts["pending"] ?? 0)", tint: .white); Figure(name: "Sent", value: "\(page.counts["sent"] ?? 0)", tint: Look.done);
                    Figure(name: "Failed", value: "\(page.counts["failed"] ?? 0)", tint: Look.late)
                }
            }
        }
    }
}

// MARK: The bot and its rules

private struct TelegramRules: View {
    var page: TelegramPage
    var again: (String?) -> Void
    @Environment(SignedIn.self) private var person
    @State private var isOpen = false
    @State private var isBusy = false

    var body: some View {
        let now = page.settings
        Panel(padding: 18, radius: 22) {
            VStack(alignment: .leading, spacing: 12) {
                line("Sends to", now.isTeam ? "Production Team groups" : "Every group that is on")
                ForEach(TelegramSettings.changes, id: \.key) { one in line(one.title, now.rules[one.key]?.title ?? "") }
                line("Recording date", TelegramSettings.dates.first { $0.key == now.date }?.title ?? now.date)
                line("Sent after", TelegramSettings.wait(now.wait))
                if now.combines { line("Changes", "Joined in one message") }
                QuietButton(title: "Change the rules", icon: "slider.horizontal.3") { isOpen = true }.padding(.top, 6)
                if now.hasToken { QuietButton(title: isBusy ? "Asking Telegram" : "Check the bot", icon: "checkmark.shield") { check() } }
            }
        }
        .appSheet(isPresented: $isOpen) { TelegramRulesSheet(settings: page.settings, places: page.places) { again("The rules are saved.") } }
    }
    private func line(_ title: String, _ value: String) -> some View {
        HStack(alignment: .firstTextBaseline) {
            Text(title).font(.note).foregroundStyle(Look.quiet); Spacer(); Text(value).font(.strong).multilineTextAlignment(.trailing)
        }
    }
    private func check() {
        guard !isBusy else { return }
        isBusy = true
        Task {
            do { try await person.workspace.checkTelegramBot(); again("The bot answers.") } catch { person.tell(error.localizedDescription, isProblem: true) }; isBusy = false
        }
    }
}

private struct TelegramRulesSheet: View {
    @State var settings: TelegramSettings
    var places: [TelegramPlace]
    var saved: () -> Void
    @Environment(SignedIn.self) private var person
    @State private var isOwn = false

    private var problem: String? {
        if !settings.token.isEmpty, !TelegramSettings.isToken(settings.token) { return "That does not look like a bot token from BotFather." }
        guard settings.isOn, !settings.forgetsToken else { return nil }
        if !settings.hasToken, settings.token.isEmpty { return "Save the bot's token first, then switch messages on." }
        return places.contains { $0.isOn && (!settings.isTeam || settings.teams.contains($0.id)) } ? nil : "Choose at least one group that is on."
    }

    var body: some View {
        FormSheet(
            title: "Telegram rules", action: "Save", problem: { problem },
            send: {
                try await person.workspace.saveTelegram(settings); saved()
            }
        ) {
            Section { Toggle("Send messages", isOn: $settings.isOn).tint(Look.gold).disabled(settings.forgetsToken) }
            Section {
                Picker("Send to", selection: $settings.isTeam) {
                    Text("Every group that is on").tag(false); Text("Production Team groups").tag(true)
                }
                if settings.isTeam {
                    ForEach(places.filter(\.isOn)) { place in
                        Toggle(
                            place.name,
                            isOn: Binding {
                                settings.teams.contains(place.id)
                            } set: {
                                if $0 { settings.teams.insert(place.id) } else { settings.teams.remove(place.id) }
                            }
                        ).tint(Look.gold)
                    }
                }
            }
            Section("When this changes") {
                ForEach(TelegramSettings.changes, id: \.key) { one in
                    Picker(
                        one.title,
                        selection: Binding {
                            settings.rules[one.key] ?? .off
                        } set: {
                            settings.rules[one.key] = $0
                        }
                    ) { ForEach(TelegramSettings.Rule.allCases) { Text($0.title).tag($0) } }
                }
                Toggle("The recording date", isOn: $settings.onDate).tint(Look.gold)
                Toggle("The XAM text", isOn: $settings.onXam).tint(Look.gold)
            }
            Section {
                Picker("Recording date", selection: $settings.date) { ForEach(TelegramSettings.dates, id: \.key) { Text($0.title).tag($0.key) } }
                Picker(
                    "Send after",
                    selection: Binding {
                        isOwn ? -1 : settings.wait
                    } set: {
                        isOwn = $0 < 0; if $0 >= 0 { settings.wait = $0 }
                    }
                ) {
                    ForEach(TelegramSettings.waits, id: \.self) { Text(TelegramSettings.wait($0)).tag($0) }; Text("Another time").tag(-1)
                }
                if isOwn {
                    Stepper(
                        "\(settings.wait / 60) minutes",
                        value: Binding {
                            settings.wait / 60
                        } set: {
                            settings.wait = min(86400, $0 * 60 + settings.wait % 60)
                        }, in: 0 ... 1440)
                    Stepper(
                        "\(settings.wait % 60) seconds",
                        value: Binding {
                            settings.wait % 60
                        } set: {
                            settings.wait = min(86400, settings.wait / 60 * 60 + $0)
                        }, in: 0 ... 59, step: 5)
                }
                Toggle("Join changes in one message", isOn: $settings.combines).tint(Look.gold)
                Stepper("Try \(settings.attempts) times", value: $settings.attempts, in: 1 ... 10)
            } footer: {
                Text("Joined changes start the wait again each time the same row changes, so one message goes out with the last state.")
            }
            Section {
                Toggle("Without a sound", isOn: $settings.isSilent).tint(Look.gold); Toggle("Without link previews", isOn: $settings.hidesLinks).tint(Look.gold)
            }
            Section {
                SecretInput(text: $settings.token).disabled(settings.forgetsToken)
                if settings.hasToken { Toggle("Remove the saved token", isOn: $settings.forgetsToken).tint(Look.late) }
            } header: {
                Text(settings.hasToken ? "New bot token" : "Bot token")
            } footer: {
                Text(
                    settings.forgetsToken
                        ? "Messages stop until there is a new token."
                        : settings.hasToken ? "Leave it empty to keep the saved one. It is never shown." : "BotFather in Telegram gives it to you.")
            }
        }
        .onAppear { isOwn = !TelegramSettings.waits.contains(settings.wait) }
    }
}

// MARK: Groups, channels and people

private struct TelegramPlaces: View {
    var page: TelegramPage
    var again: (String?) -> Void
    @Environment(SignedIn.self) private var person
    @State private var opened: Opened?
    @State private var isLooking = false
    private struct Opened: Identifiable { let id = UUID(); var place: TelegramPlace }

    var body: some View {
        HStack(spacing: 10) {
            QuietButton(title: "Add", icon: "plus") { opened = Opened(place: TelegramPlace()) }
            QuietButton(title: isLooking ? "Looking" : "Find chats", icon: "magnifyingglass") { look() }
        }
        .appSheet(item: $opened) { TelegramPlaceSheet(place: $0.place, layouts: page.layouts, saved: again) }
        ForEach(page.found.filter { one in !page.places.contains { $0.chat == one.chat } }) { one in
            Panel(padding: 14, radius: 18, line: Look.cream.opacity(0.4)) {
                HStack {
                    VStack(alignment: .leading, spacing: 3) {
                        Words(one.name).font(.strong); Text("Found now").font(.small).foregroundStyle(Look.quiet)
                    }; Spacer(); Button("Use") { opened = Opened(place: TelegramPlace(found: one)) }.font(.strong).foregroundStyle(Look.cream)
                }
            }
        }
        if page.places.isEmpty {
            Quiet(icon: "paperplane", title: "No groups yet", words: "Add the bot to your group, write /start@\(page.settings.bot ?? "your_bot") there, then press Find chats.")
        }
        ForEach(page.places) { place in
            Button {
                opened = Opened(place: place)
            } label: {
                Panel(padding: 15, radius: 18) {
                    HStack(spacing: 13) {
                        Image(systemName: place.kind == .channel ? "megaphone" : place.kind == .person ? "person" : "person.3").font(.system(size: 15)).foregroundStyle(Look.cream)
                            .frame(width: 40, height: 40).background(Look.cream.opacity(0.12), in: .circle)
                        VStack(alignment: .leading, spacing: 3) {
                            Words(place.name).font(.strong);
                            Text(
                                [place.kind.title, place.topic.map { "topic \($0)" }, page.layouts.first { $0.id == place.layout }?.name].compactMap(\.self).joined(separator: ", ")
                            ).font(.small).foregroundStyle(Look.quiet)
                        }
                        Spacer()
                        if !place.isOn { Tag(text: "Off", tint: Look.faint) }
                        Image(systemName: "chevron.right").font(.system(size: 12, weight: .semibold)).foregroundStyle(Look.faint)
                    }
                }
            }
            .buttonStyle(.press)
        }
    }

    private func look() {
        guard !isLooking else { return }
        isLooking = true
        Task {
            do { try await person.workspace.findTelegramChats(); again(nil) } catch { person.tell(error.localizedDescription, isProblem: true) }; isLooking = false
        }
    }
}

private struct TelegramPlaceSheet: View {
    @State var place: TelegramPlace
    var layouts: [TelegramLayout]
    var saved: (String?) -> Void
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var isRemoving = false
    @State private var isTesting = false

    var body: some View {
        FormSheet(
            title: place.id == 0 ? "Add a group" : "Group", action: "Save", problem: { place.problem },
            send: {
                try await person.workspace.saveTelegramPlace(place); saved("\(place.name) is saved.")
            }
        ) {
            Section {
                TextField("Name", text: $place.name.limited(to: 100)).named("Name")
                Picker("Kind", selection: $place.kind) { ForEach(TelegramPlace.Kind.allCases) { Text($0.title).tag($0) } }
                TextField("-100", text: $place.chat).keyboardType(.numbersAndPunctuation).textInputAutocapitalization(.never).autocorrectionDisabled().named(
                    "Chat number or @channel")
                LabeledContent("Topic number") {
                    TextField(
                        "None",
                        text: Binding {
                            place.topic.map(String.init) ?? ""
                        } set: {
                            place.topic = Int($0).flatMap { $0 > 0 ? $0 : nil }
                        }
                    ).keyboardType(.numberPad).multilineTextAlignment(.trailing)
                }
            } footer: {
                Text("A group's number starts with a minus sign. Press Find chats to get it without typing.")
            }
            Section {
                Picker("Layout", selection: $place.layout) {
                    Text("The usual one").tag(Int?.none); ForEach(layouts) { Text($0.name).tag(Int?.some($0.id)) }
                }
                Toggle("Gets messages", isOn: $place.isOn).tint(Look.gold)
            }
            if place.id > 0 {
                Section {
                    Button(isTesting ? "Sending" : "Send a test message") {
                        isTesting = true;
                        Task {
                            await person.change("The test message is on its way.") { try await person.workspace.testTelegramPlace(place.id) }; isTesting = false
                        }
                    }.disabled(isTesting || !place.isOn)
                    Button("Remove this group", role: .destructive) { isRemoving = true }
                }
            }
        }
        .confirmationDialog("Remove \(place.name)?", isPresented: $isRemoving, titleVisibility: .visible) {
            Button("Remove", role: .destructive) {
                Task {
                    if await person.change("\(place.name) is removed.", { try await person.workspace.removeTelegramPlace(place.id) }) { dismiss() }; saved(nil)
                }
            }
        } message: {
            Text("Messages that wait for it are canceled. The log stays.")
        }
    }
}

// MARK: Layouts

private struct TelegramLayouts: View {
    var page: TelegramPage
    var again: (String?) -> Void
    @State private var opened: Opened?
    private struct Opened: Identifiable { let id = UUID(); var layout: TelegramLayout }

    var body: some View {
        QuietButton(title: "New layout", icon: "plus") { opened = Opened(layout: TelegramLayout(text: page.start)) }
            .appSheet(item: $opened) { TelegramLayoutView(layout: $0.layout, page: page, saved: again) }
        if page.layouts.isEmpty { Quiet(icon: "text.alignleft", title: "No layouts yet", words: "Groups get the usual message until you make one.") }
        ForEach(page.layouts) { layout in
            let users = page.places.filter { $0.layout == layout.id }
            Button {
                opened = Opened(layout: layout)
            } label: {
                Panel(padding: 15, radius: 18) {
                    VStack(alignment: .leading, spacing: 8) {
                        HStack {
                            Words(layout.name).font(.strong); Spacer();
                            Tag(text: layout.kind == .text ? "Text" : layout.kind == .graphic ? "Picture" : "Text and logo", tint: Look.cream)
                        }
                        Text(layout.text).font(.small).foregroundStyle(Look.quiet).lineLimit(3).multilineTextAlignment(.leading)
                        Text(users.isEmpty ? "No group uses it" : "Used by \(users.map(\.name).joined(separator: ", "))").font(.small).foregroundStyle(Look.faint)
                    }
                }
            }
            .buttonStyle(.press)
        }
    }
}

private struct TelegramLayoutView: View {
    @State var layout: TelegramLayout
    var page: TelegramPage
    var saved: (String?) -> Void
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var preview: TelegramPreview?
    @State private var problem: String?
    @State private var selection: TextSelection?
    @State private var isRemoving = false

    var body: some View {
        FormSheet(
            title: layout.id == 0 ? "New layout" : "Layout", action: "Save", problem: { layout.problem },
            send: {
                try await person.workspace.saveTelegramLayout(layout); saved("\(layout.name) is saved.")
            }
        ) {
            Section {
                TextField("Name", text: $layout.name.limited(to: 100)).named("Name")
                Picker("Kind", selection: $layout.kind) { ForEach(TelegramLayout.Kind.allCases) { Text($0.title).tag($0) } }
                Toggle("Right to left", isOn: $layout.isRightToLeft).tint(Look.gold)
            }
            Section {
                tools
                TextField("Message", text: $layout.text.limited(to: 3000), selection: $selection, axis: .vertical).font(.system(.callout, design: .monospaced)).lineLimit(6 ... 24)
                    .autocorrectionDisabled().textInputAutocapitalization(.never)
                    .environment(\.layoutDirection, layout.isRightToLeft ? .rightToLeft : .leftToRight)
                Menu("Start from") {
                    Button("The usual message") { layout.text = page.start }; Button("Short, with ticks") { layout.text = TelegramLayout.short }
                }.foregroundStyle(Look.cream)
            } header: {
                Text("Message")
            } footer: {
                Text("\(layout.text.count) of 3000. Words in {{ }} become the real client, date and state.")
            }
            Section("In Telegram, with an example") {
                if let picture = preview?.picture, let image = UIImage(data: picture) { Image(uiImage: image).resizable().scaledToFit().clipShape(.rect(cornerRadius: 12)) }
                if let text = preview?.text, !text.pieces.isEmpty {
                    Text(text.shown).font(.text).frame(maxWidth: .infinity, alignment: .leading).environment(\.layoutDirection, layout.isRightToLeft ? .rightToLeft : .leftToRight)
                }
                if let problem { Text(problem).font(.note).foregroundStyle(Look.late) } else if preview == nil { ProgressView().frame(maxWidth: .infinity) }
            }
            Section {
                Menu("Send this as a test") {
                    ForEach(page.places.filter(\.isOn)) { place in
                        Button(place.name) {
                            Task { await person.change("The example is on its way to \(place.name).") { try await person.workspace.tryTelegramLayout(layout, at: place.id) } }
                        }
                    }
                }.foregroundStyle(Look.cream).disabled(layout.text.isEmpty || !page.places.contains(where: \.isOn))
                if layout.id > 0 { Button("Remove this layout", role: .destructive) { isRemoving = true } }
            } footer: {
                Text("The test shows an example and changes nothing in Production.")
            }
            if layout.id > 0 {
                Section("Used by") {
                    ForEach(page.places) { place in
                        LabeledContent(place.name) {
                            if place.layout == layout.id {
                                Image(systemName: "checkmark").foregroundStyle(Look.cream)
                            } else {
                                Button("Use here") { use(place) }.foregroundStyle(Look.cream)
                            }
                        }
                    }
                }
            }
        }
        .task(id: layout) {
            guard !layout.text.isEmpty else { preview = nil; return }
            try? await Task.sleep(for: .milliseconds(900))
            guard !Task.isCancelled else { return }
            do { (preview, problem) = (try await person.workspace.previewTelegram(layout), nil) } catch is CancellationError {} catch { problem = error.localizedDescription }
        }
        .confirmationDialog("Remove \(layout.name)?", isPresented: $isRemoving, titleVisibility: .visible) {
            Button("Remove", role: .destructive) {
                Task {
                    if await person.change("The layout is removed.", { try await person.workspace.removeTelegramLayout(layout.id) }) { dismiss() }; saved(nil)
                }
            }
        } message: {
            Text("Groups that use it get the usual message again.")
        }
    }

    private var tools: some View {
        VStack(alignment: .leading, spacing: 10) {
            ScrollView(.horizontal) {
                HStack(spacing: 8) {
                    ForEach(TelegramLayout.marks, id: \.title) { one in
                        Button(one.title, systemImage: one.icon) { insert(one.before, one.after, one.sample) }.labelStyle(.iconOnly).frame(width: 38, height: 34).background(
                            Look.inset, in: .rect(cornerRadius: 9))
                    };
                    ForEach(TelegramLayout.icons, id: \.self) { one in Button(one) { insert(one) }.frame(width: 38, height: 34).background(Look.inset, in: .rect(cornerRadius: 9)) }
                }
            }.scrollIndicators(.hidden)
            ScrollView(.horizontal) {
                HStack(spacing: 8) {
                    ForEach(TelegramLayout.words, id: \.self) { one in
                        Button(one.replacingOccurrences(of: "_", with: " ")) { insert("{{\(one)}}") }.font(.small).padding(.horizontal, 11).frame(height: 32).background(
                            Look.inset, in: .capsule)
                    }
                }
            }.scrollIndicators(.hidden)
        }
        .buttonStyle(.plain).foregroundStyle(.white)
    }

    private func insert(_ before: String, _ after: String = "", _ sample: String = "") {
        var range = layout.text.endIndex ..< layout.text.endIndex
        if case .selection(let chosen) = selection?.indices, chosen.upperBound <= layout.text.endIndex { range = chosen }
        let inside = range.isEmpty ? sample : String(layout.text[range]), start = layout.text.distance(from: layout.text.startIndex, to: range.lowerBound)
        layout.text.replaceSubrange(range, with: before + inside + after)
        let end = layout.text.index(layout.text.startIndex, offsetBy: min(layout.text.count, start + before.count + inside.count))
        selection = TextSelection(insertionPoint: end)
    }

    private func use(_ place: TelegramPlace) {
        var place = place
        place.layout = layout.id
        Task {
            if await person.change("\(place.name) uses \(layout.name).", { try await person.workspace.saveTelegramPlace(place) }) { dismiss() }; saved(nil)
        }
    }
}

private extension TelegramText {
    var shown: AttributedString {
        pieces.reduce(into: AttributedString()) { all, piece in
            var part = AttributedString(piece.text)
            var intent = InlinePresentationIntent()
            if piece.style.contains(.bold) { intent.insert(.stronglyEmphasized) }
            if piece.style.contains(.italic) { intent.insert(.emphasized) }
            if piece.style.contains(.code) { part.font = .system(.footnote, design: .monospaced) } else if !intent.isEmpty { part.inlinePresentationIntent = intent }
            if piece.style.contains(.underline) { part.underlineStyle = .single }
            if piece.style.contains(.strike) { part.strikethroughStyle = .single }
            if piece.style.contains(.hidden) { part.foregroundColor = Look.faint }
            all += part
        }
    }
}

// MARK: Names

private struct TelegramNames: View {
    var page: TelegramPage
    var again: (String?) -> Void
    @Environment(SignedIn.self) private var person
    @State private var search = ""
    @State private var chosen: Set<Int> = []
    @State private var opened: TelegramPerson?
    @State private var isAdding = false
    @State private var isClearing = false

    var body: some View {
        Text("A message mentions these names, so the right person gets an alert in Telegram.").font(.note).foregroundStyle(Look.quiet)
        Field(label: "Search") { TextField("Name or email", text: $search).autocorrectionDisabled().textInputAutocapitalization(.never) }
        HStack(spacing: 10) {
            QuietButton(title: chosen.isEmpty ? "Choose everyone" : "Choose nobody", icon: "checklist") {
                withAnimation(.snappy) { chosen = chosen.isEmpty ? Set(page.people.filter(\.isActive).map(\.id)) : [] }
            }
            if !chosen.isEmpty { QuietButton(title: "Add to \(chosen.count)", icon: "at", tint: Look.cream) { isAdding = true } }
        }
        .appSheet(item: $opened) { one in
            TelegramNameSheet(title: one.name, text: one.names.joined(separator: ", "), footer: "Remove a name to stop mentioning it. Ten names at most.") { names in
                try await person.workspace.saveTelegramNames(names, of: one.id); again("\(one.name)'s names are saved.")
            }
        }
        ForEach(page.people.filter { search.isEmpty || $0.name.localizedStandardContains(search) || $0.email.localizedStandardContains(search) }) { one in
            Panel(padding: 13, radius: 18) {
                HStack(spacing: 12) {
                    Button("Choose \(one.name)", systemImage: chosen.contains(one.id) ? "checkmark.circle.fill" : "circle") {
                        if !chosen.insert(one.id).inserted { chosen.remove(one.id) }
                    }.labelStyle(.iconOnly).font(.system(size: 21)).foregroundStyle(chosen.contains(one.id) ? Look.cream : Look.faint)
                    Button {
                        opened = one
                    } label: {
                        HStack {
                            VStack(alignment: .leading, spacing: 3) {
                                Words(one.name).font(.strong);
                                Text(one.names.isEmpty ? "No name yet" : one.names.joined(separator: ", ")).font(.small).foregroundStyle(
                                    one.names.isEmpty ? Look.faint : Look.cream)
                            }; Spacer(); Image(systemName: "pencil").foregroundStyle(Look.faint)
                        }.contentShape(.rect)
                    }
                    .buttonStyle(.press)
                }
            }
            .opacity(one.isActive ? 1 : 0.6)
        }
        QuietButton(title: "Remove every name", icon: "trash", tint: Look.late) { isClearing = true }
            .appSheet(isPresented: $isAdding) {
                TelegramNameSheet(title: "Add names", text: "", footer: "They are added to \(chosen.count) people. The names they have stay.") { names in
                    try await person.workspace.addTelegramNames(names, to: chosen); chosen = []; again("The names are added.")
                }
            }
            .confirmationDialog("Remove every Telegram name?", isPresented: $isClearing, titleVisibility: .visible) {
                Button("Remove them all", role: .destructive) {
                    Task {
                        await person.change("Every name is removed.") { try await person.workspace.clearTelegramNames() }; again(nil)
                    }
                }
            } message: {
                Text("Accounts, groups and layouts stay. This cannot be undone.")
            }
    }
}

private struct TelegramNameSheet: View {
    var title: String
    @State var text: String
    var footer: String
    var save: ([String]) async throws -> Void
    var body: some View {
        FormSheet(
            title: title, action: "Save",
            problem: { TelegramPerson.names(text) == nil ? "A Telegram name has 5 to 32 letters, numbers or _, and starts with a letter. Ten at most." : nil },
            send: { try await save(TelegramPerson.names(text) ?? []) }
        ) {
            Section {
                TextField("@name, @other", text: $text, axis: .vertical).textInputAutocapitalization(.never).autocorrectionDisabled().keyboardType(.twitter)
            } footer: {
                Text(footer)
            }
        }
    }
}

// MARK: Log

private struct TelegramLog: View {
    var page: TelegramPage
    var again: (String?) -> Void
    @Environment(SignedIn.self) private var person
    @State private var older: [TelegramDelivery] = []
    @State private var last = 1
    @State private var hasMore: Bool?
    @State private var isBusy = false

    var body: some View {
        let all = page.deliveries + older.filter { one in !page.deliveries.contains { $0.id == one.id } }
        if all.isEmpty { Quiet(icon: "tray", title: "Nothing sent yet") }
        ForEach(all) { one in
            Panel(padding: 14, radius: 18) {
                VStack(alignment: .leading, spacing: 6) {
                    HStack(alignment: .firstTextBaseline) {
                        Words(one.client ?? "Test message").font(.strong); Spacer();
                        Tag(text: one.statusWords, tint: one.status == "sent" ? Look.done : one.status == "failed" ? Look.late : Look.design)
                    }
                    Text(
                        ["To \(one.to)", one.by.map { "changed by \($0)" }, one.made.map { "\(Clock.shortDay($0)), \(Clock.time($0))" }].compactMap(\.self).joined(separator: ", ")
                    ).font(.small).foregroundStyle(Look.quiet)
                    if let error = one.error { Text(error).font(.small).foregroundStyle(Look.late) }
                    if one.status == "failed" {
                        Button("Try again") {
                            Task {
                                await person.change("It is sent again.") { try await person.workspace.retryTelegram(one.id) }; again(nil)
                            }
                        }.font(.strong).foregroundStyle(Look.cream).padding(.top, 2)
                    }
                }
            }
        }
        if hasMore ?? page.hasMore {
            QuietButton(title: isBusy ? "Loading" : "Older messages") {
                guard !isBusy else { return }
                isBusy = true
                Task {
                    do { let more = try await person.workspace.telegram(page: last + 1); older += more.deliveries; (last, hasMore) = (last + 1, more.hasMore) } catch {
                        person.tell(error.localizedDescription, isProblem: true)
                    }; isBusy = false
                }
            }
        }
    }
}
