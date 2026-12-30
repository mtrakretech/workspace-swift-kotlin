import SwiftUI
import WorkspaceCore

/// Stories: who posts, who watches, and for how long.
struct StorySettingsView: View {
    @Environment(SignedIn.self) private var person
    @State private var rules: StoryRules?
    @State private var problem: String?
    @State private var isBusy = false
    @State private var setup: String?
    @State private var opened: Opened?
    @State private var checked: Int?
    @State private var check: StoryCheck?
    struct Opened: Identifiable { var rule: StoryRule, name: String; var id: String { "\(rule.scope.rawValue)-\(rule.subject)" } }

    var body: some View {
        List {
            if let rules {
                setups(rules)
                defaults(rules)
                roles(rules)
                people(rules)
                checkPerson(rules)
                Section {
                    NavigationLink {
                        StoryGeneralView(settings: rules.settings) { self.rules = $0 }
                    } label: {
                        Label("Times, emoji and colours", systemImage: "slider.horizontal.3")
                    }
                }
            } else if let problem {
                Quiet(icon: "wifi.slash", title: "This could not be loaded", words: problem) { Task { await load() } }.listRowBackground(Color.clear)
            } else {
                ProgressView().controlSize(.large).frame(maxWidth: .infinity, minHeight: 240).listRowBackground(Color.clear)
            }
        }
        .font(.text).scrollContentBackground(.hidden).disabled(isBusy)
        .navigationTitle("Stories").navigationBarTitleDisplayMode(.inline)
        .task { await load() }
        .appSheet(item: $opened) { one in if let rules { StoryRuleSheet(name: one.name, rule: one.rule, rules: rules) { self.rules = $0 } } }
        .confirmationDialog(
            "Replace all rules?",
            isPresented: Binding {
                setup != nil
            } set: {
                if !$0 { setup = nil }
            }, titleVisibility: .visible, presenting: setup
        ) { one in
            Button("Replace the rules", role: .destructive) { send("Stories are set up again.") { try await person.workspace.setUpStories(one) } }
        } message: { _ in
            Text("Every rule below goes away. You can change everything afterwards.")
        }
        .task(id: checked) {
            check = nil
            if let checked { do { check = try await person.workspace.checkStories(of: checked) } catch { person.tell(error.localizedDescription, isProblem: true) } }
        }
    }

    private func load() async { do { rules = try await person.workspace.storyRules(); problem = nil } catch is CancellationError {} catch { problem = error.localizedDescription } }

    private func send(_ words: String, _ work: @escaping () async throws -> StoryRules) {
        isBusy = true
        Task {
            await person.change(words) { rules = try await work() }
            isBusy = false
        }
    }

    private func setups(_ rules: StoryRules) -> some View {
        Section {
            ForEach(StoryRules.setups, id: \.id) { one in
                Button {
                    if rules.rules.isEmpty { send("Stories are set up.") { try await person.workspace.setUpStories(one.id) } } else { setup = one.id }
                } label: {
                    VStack(alignment: .leading, spacing: 3) {
                        Text(one.title).font(.strong).foregroundStyle(.white); Text(one.words).font(.small).foregroundStyle(Look.quiet)
                    }
                }
            }
        } header: {
            Text("Quick setup")
        }
    }

    private func row(_ name: String, _ words: String, _ rule: StoryRule, photo: String?? = nil) -> some View {
        Button {
            opened = Opened(rule: rule, name: name)
        } label: {
            HStack(spacing: 12) {
                if let photo { Portrait(address: photo, name: name, size: 34) }
                VStack(alignment: .leading, spacing: 3) {
                    Words(name).font(.strong).foregroundStyle(.white); Text(words).font(.small).foregroundStyle(Look.quiet).multilineTextAlignment(.leading)
                }
                Spacer()
                Image(systemName: "chevron.right").font(.system(size: 12, weight: .semibold)).foregroundStyle(Look.faint)
            }
        }
    }

    private func defaults(_ rules: StoryRules) -> some View {
        Section {
            row("Team", rules.rule(.team).summary(rules.standard), rules.rule(.team))
            row("Clients", rules.rule(.clients).summary(rules.standard), rules.rule(.clients))
        } header: {
            Text("Defaults")
        } footer: {
            Text("A person's own rule wins, then their role, then the default.")
        }
    }

    private func roles(_ rules: StoryRules) -> some View {
        let ruled = rules.ruledRoles
        return Section {
            ForEach(ruled) { role in row(role.name, rules.rule(.role, role.id).summary(), rules.rule(.role, role.id)) }
                .onMove { from, to in
                    var order = ruled.map(\.id)
                    order.move(fromOffsets: from, toOffset: to)
                    send("The order is saved.") { try await person.workspace.orderStoryRoles(order) }
                }
                .onDelete { gone in
                    if let role = gone.first.map({ ruled[$0] }) { send("The rule is removed.") { try await person.workspace.removeStoryRule(rules.rule(.role, role.id)) } }
                }
            if !rules.freeRoles.isEmpty {
                Menu {
                    ForEach(rules.freeRoles) { role in Button(role.name) { opened = Opened(rule: rules.rule(.role, role.id), name: role.name) } }
                } label: {
                    Label("Add a role", systemImage: "plus")
                }.foregroundStyle(Look.cream)
            }
        } header: {
            Text("Roles")
        } footer: {
            if ruled.count > 1 { Text("Somebody with several roles gets the highest one. Hold a role and drag it to change the order.") }
        }
    }

    private func people(_ rules: StoryRules) -> some View {
        let ruled = rules.ruledPeople
        return Section("People") {
            ForEach(ruled) { one in row(one.name, rules.rule(.user, one.id).summary(), rules.rule(.user, one.id), photo: .some(one.avatar)) }
                .onDelete { gone in
                    if let one = gone.first.map({ ruled[$0] }) { send("The rule is removed.") { try await person.workspace.removeStoryRule(rules.rule(.user, one.id)) } }
                }
            if !rules.freePeople.isEmpty {
                Menu {
                    ForEach(rules.freePeople) { one in Button(one.client ? "\(one.name) (client)" : one.name) { opened = Opened(rule: rules.rule(.user, one.id), name: one.name) } }
                } label: {
                    Label("Add a person", systemImage: "plus")
                }.foregroundStyle(Look.cream)
            }
        }
    }

    private func checkPerson(_ rules: StoryRules) -> some View {
        Section {
            Picker("Person", selection: $checked) {
                Text("Choose").tag(Int?.none); ForEach(rules.users) { Text($0.name).tag(Int?.some($0.id)) }
            }
            if let check {
                ForEach(StoryRule.switches.map(\.key) + StoryRule.amounts.map(\.key) + StoryRule.lists.map(\.key), id: \.self) { key in
                    VStack(alignment: .leading, spacing: 3) {
                        HStack(alignment: .firstTextBaseline) {
                            Text(StoryRule.title(key)).font(.note); Spacer();
                            Text(rules.words(key, check.values[key])).font(.note).foregroundStyle(Look.cream).multilineTextAlignment(.trailing)
                        }
                        if let source = check.sources[key] { Text(source).font(.small).foregroundStyle(Look.faint) }
                    }
                }
            } else if checked != nil {
                ProgressView().frame(maxWidth: .infinity)
            }
        } header: {
            Text("Check a person")
        } footer: {
            Text("Shows what somebody can really do, and which rule says so.")
        }
    }
}

private struct StoryRuleSheet: View {
    var name: String
    @State var rule: StoryRule
    var rules: StoryRules
    var saved: (StoryRules) -> Void
    @Environment(SignedIn.self) private var person
    @State private var hours = ""

    private var isDefault: Bool { rule.scope == .team || rule.scope == .clients }
    private var isClient: Bool {
        rule.scope == .clients || (rule.scope == .user && rules.users.first { $0.id == rule.subject }?.client == true)
            || (rule.scope == .role && rules.roles.first { $0.id == rule.subject }?.slug == "client")
    }
    private func open(_ key: String) -> String { isDefault ? "Standard: \(rules.words(key, rules.standard[value: key]))" : "Same as the next rule" }

    var body: some View {
        FormSheet(
            title: name, action: "Save", problem: { rule.problem },
            send: {
                saved(try await person.workspace.saveStoryRule(rule))
                person.tell("The rule is saved.")
            }
        ) {
            Section {
                ForEach(StoryRule.switches, id: \.key) { one in
                    Picker(
                        selection: Binding {
                            rule[isOn: one.key]
                        } set: {
                            rule[isOn: one.key] = $0
                        }
                    ) {
                        Text(open(one.key)).tag(Bool?.none); Text("Yes").tag(Bool?.some(true)); Text("No").tag(Bool?.some(false))
                    } label: {
                        Text(one.title)
                    }
                }
            }
            Section("Limits") {
                ForEach(StoryRule.amounts, id: \.key) { one in
                    LabeledContent(one.title) {
                        TextField(
                            rules.standard[amount: one.key].map(String.init) ?? "",
                            text: Binding {
                                rule[amount: one.key].map(String.init) ?? ""
                            } set: {
                                rule[amount: one.key] = Int($0).map { min(max($0, one.range.lowerBound), one.range.upperBound) }
                            }
                        ).keyboardType(.numberPad).multilineTextAlignment(.trailing)
                    }
                }
            }
            Section {
                own("watch_from", rules.standard[value: "watch_from"])
                if let from = rule.from {
                    Toggle(
                        "The whole team",
                        isOn: Binding {
                            from.team
                        } set: {
                            rule.from?.team = $0
                        }
                    ).tint(Look.gold)
                    if !isClient {
                        Toggle(
                            "All clients",
                            isOn: Binding {
                                from.clients
                            } set: {
                                rule.from?.clients = $0
                            }
                        ).tint(Look.gold)
                    }
                    NavigationLink {
                        Chooser(
                            title: "Roles", all: rules.roles.filter { $0.slug != "client" }.map { ($0.id, $0.name) },
                            chosen: Binding {
                                from.roles
                            } set: {
                                rule.from?.roles = $0
                            })
                    } label: {
                        LabeledContent("Chosen roles", value: "\(from.roles.count)")
                    }
                    NavigationLink {
                        Chooser(
                            title: "People", all: rules.users.map { ($0.id, $0.name) },
                            chosen: Binding {
                                from.users
                            } set: {
                                rule.from?.users = $0
                            })
                    } label: {
                        LabeledContent("Chosen people", value: "\(from.users.count)")
                    }
                }
            } footer: {
                if isClient { Text("A client still sees only stories that were shared with clients or with them by name.") }
            }
            Section {
                own("share", rules.standard[value: "share"])
                if rule[shares: "share"] != nil { ForEach(StoryRule.Share.allCases) { share("share", $0) } }
                own("share_default", rules.standard[value: "share_default"])
                if rule[shares: "share_default"] != nil { ForEach([StoryRule.Share.team, .clients]) { share("share_default", $0) } }
            } footer: {
                if rule[shares: "share"]?.contains(.clients) == true { Text("They can make stories that clients see.") }
            }
            Section {
                own("hours", .list(rules.settings.hours.map(JSON.int)))
                if rule.hours != nil {
                    TextField(
                        "12, 24, 48",
                        text: Binding {
                            hours
                        } set: {
                            hours = $0; rule.hours = Array(StoryRule.hours($0).prefix(8))
                        }
                    ).keyboardType(.numbersAndPunctuation)
                }
                own("ring", .list(rules.settings.ringNew.map(JSON.string)))
                if let ring = rule.ring, ring.count == 2 {
                    RingColours(
                        colours: Binding {
                            ring
                        } set: {
                            rule.ring = $0
                        })
                }
            } footer: {
                if rule.hours != nil { Text("Times in hours, with commas between them.") }
            }
        }
        .onAppear { hours = (rule.hours ?? []).map(String.init).joined(separator: ", ") }
    }

    private func own(_ key: String, _ start: JSON?) -> some View {
        Picker(
            selection: Binding {
                rule[value: key] != nil
            } set: { isOwn in
                withAnimation {
                    rule.own(key, isOwn ? start : nil); if key == "hours" { hours = (rule.hours ?? []).map(String.init).joined(separator: ", ") }
                }
            }
        ) {
            Text(open(key)).tag(false); Text("Choose here").tag(true)
        } label: {
            Text(StoryRule.title(key))
        }
    }
    private func share(_ key: String, _ one: StoryRule.Share) -> some View {
        Toggle(
            one.title,
            isOn: Binding {
                rule[shares: key]?.contains(one) == true
            } set: { isOn in
                if isOn { rule[shares: key]?.insert(one) } else { rule[shares: key]?.remove(one) }
            }
        ).tint(Look.gold)
    }
}

/// Several of a list, with a search.
struct Chooser: View {
    var title: String
    var all: [(id: Int, name: String)]
    @Binding var chosen: Set<Int>
    @State private var search = ""

    var body: some View {
        List(all.filter { search.isEmpty || $0.name.localizedStandardContains(search) }, id: \.id) { one in
            Button {
                if !chosen.insert(one.id).inserted { chosen.remove(one.id) }
            } label: {
                HStack {
                    Words(one.name).foregroundStyle(.white); Spacer(); if chosen.contains(one.id) { Image(systemName: "checkmark").foregroundStyle(Look.cream) }
                }
            }.accessibilityAddTraits(chosen.contains(one.id) ? .isSelected : [])
        }
        .font(.text).searchable(text: $search, placement: .navigationBarDrawer(displayMode: .always)).navigationTitle(title).navigationBarTitleDisplayMode(.inline)
    }
}

private struct RingColours: View {
    @Binding var colours: [String]
    var body: some View {
        HStack(spacing: 14) {
            Circle().strokeBorder(LinearGradient(colors: colours.map { Color(bio: $0) }, startPoint: .topLeading, endPoint: .bottomTrailing), lineWidth: 4).frame(
                width: 40, height: 40)
            Spacer()
            ForEach(colours.indices, id: \.self) { one in
                ColorPicker(
                    "Colour \(one + 1)",
                    selection: Binding {
                        CGColor.bio(colours[one])
                    } set: {
                        colours[one] = $0.bioHex ?? colours[one]
                    }, supportsOpacity: false
                ).labelsHidden()
            }
        }
    }
}

private struct StoryGeneralView: View {
    @State var settings: StorySettings
    var saved: (StoryRules) -> Void
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var hours = ""
    @State private var emoji = ""
    @State private var isBusy = false

    var body: some View {
        Form {
            Section {
                Toggle("Stories are on", isOn: $settings.isOn).tint(Look.gold)
            } footer: {
                Text("Off hides stories from everyone. Nothing is deleted.")
            }
            Section {
                Toggle("Clients see other clients' stories", isOn: $settings.seesClients).tint(Look.gold)
            } footer: {
                if settings.seesClients { Text("Your clients will see each other's names, photos and stories.") }
            }
            Section {
                Stepper("A photo or text stays \(settings.seconds) seconds", value: $settings.seconds, in: 2 ... 30)
                Stepper("The longest time is \(StoryRules.hours(settings.mostHours))", value: $settings.mostHours, in: 1 ... 720, step: settings.mostHours >= 24 ? 24 : 1)
                LabeledContent("Times to choose from") { TextField("12, 24, 48", text: $hours).keyboardType(.numbersAndPunctuation).multilineTextAlignment(.trailing) }
                LabeledContent("Emoji") { TextField("", text: $emoji).multilineTextAlignment(.trailing) }
            } footer: {
                Text("Times are in hours. Put a space between two emoji.")
            }
            if settings.ringNew.count == 2 { Section("Ring of a new story") { RingColours(colours: $settings.ringNew) } }
            if settings.ringClients.count == 2 { Section("Ring of a story for clients") { RingColours(colours: $settings.ringClients) } }
        }
        .font(.text).scrollContentBackground(.hidden).scrollDismissesKeyboard(.interactively).page()
        .navigationTitle("Times, emoji and colours").navigationBarTitleDisplayMode(.inline)
        .toolbar { ToolbarItem(placement: .confirmationAction) { if isBusy { ProgressView() } else { Button("Save") { save() } } } }
        .onAppear { (hours, emoji) = (settings.hours.map(String.init).joined(separator: ", "), settings.emoji.joined(separator: " ")) }
    }

    private func save() {
        settings.hours = StoryRule.hours(hours)
        settings.emoji = emoji.split(separator: " ").map(String.init).reduce(into: []) { if !$0.contains($1) { $0.append($1) } }
        if let problem = settings.problem { return person.tell(problem, isProblem: true) }
        isBusy = true
        Task {
            if await person.change("The settings are saved.", { saved(try await person.workspace.saveStorySettings(settings)) }) { dismiss() }
            isBusy = false
        }
    }
}
