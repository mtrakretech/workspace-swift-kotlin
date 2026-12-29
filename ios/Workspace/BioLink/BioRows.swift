import SwiftUI
import UniformTypeIdentifiers
import WorkspaceCore

// MARK: What the page says

struct BioProfileRows: View {
    var editor: BioEditor

    var body: some View {
        let page = editor.page
        Section {
            HStack(spacing: 14) {
                BioPicture(place: page.photo, side: 60, fills: page[.avatarFit] == "cover") { Text(page.title.first.map { String($0).uppercased() } ?? "").font(.heading) }
                    .frame(width: 60, height: 60).background(Color(bio: page[.avatarBg])).clipShape(.rect(cornerRadius: page[.avatarShape] == "circle" ? 30 : 12))
                BioPictureMenu(title: page.photo.isEmpty ? "Add a photo" : "Change the photo", use: .photo, editor: editor, place: editor.bind(\.photo))
            }
            TextField("Name", text: editor.bind(\.title).limited(to: 64)).named("Name")
            TextField("Short bio", text: editor.bind(\.words).limited(to: 180), axis: .vertical).lineLimit(2 ... 5).named("Short bio")
            TextField("Bottom line", text: editor.bind(\.[BioPage.Copy.bottomLine]).limited(to: 160), axis: .vertical).lineLimit(1 ... 4).named("Bottom line")
        } header: {
            Text("Profile")
        } footer: {
            Text("The bottom line stands at the end of the page. Phone numbers in it can be tapped to call.")
        }
        BioHourRows(editor: editor)
        Section("What shows on the page") {
            ForEach(BioPage.Part.onPage) { part in
                Toggle(part.name, isOn: editor.bind(\.[part])).tint(Look.gold)
                if let copy = part.copy, page[part] {
                    TextField([.brand, .footerBrand].contains(part) ? page.title : "Text", text: editor.bind(\.[copy.key]).limited(to: copy.most), axis: .vertical).foregroundStyle(
                        Look.quiet)
                }
            }
        }
    }
}

private struct BioHourRows: View {
    var editor: BioEditor
    private static let names = ["Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday"]
    /// The week starts on Saturday here.
    private static let order = [6, 0, 1, 2, 3, 4, 5]

    var body: some View {
        Section {
            Toggle(
                "Show open now or closed",
                isOn: Binding {
                    editor.page.hours != nil
                } set: { isOn in
                    withAnimation { editor.page.hours = isOn ? (0 ..< 7).map { $0 == 5 ? nil : BioHours() } : nil }
                }
            ).tint(Look.gold)
            if let week = editor.page.hours {
                ForEach(Self.order, id: \.self) { day in
                    VStack(spacing: 8) {
                        Toggle(
                            Self.names[day],
                            isOn: Binding {
                                week[day] != nil
                            } set: { isOn in
                                withAnimation(.snappy) { set(day, isOn ? week.compactMap(\.self).first ?? BioHours() : nil) }
                            }
                        ).tint(Look.gold)
                        if let hours = week[day] { TimeRow(hours: hours) { set(day, $0) } }
                    }
                }
                Toggle("Tap to see the whole week", isOn: editor.bind(\.[BioPage.Part.hoursWeek])).tint(Look.gold)
            }
        } header: {
            Text("Opening hours")
        } footer: {
            Text("The page changes by itself, in Iraq's time. The same time twice means open all day.")
        }
        if editor.page.hours != nil {
            Section {
                ForEach(editor.page.specialDays.indices, id: \.self) { one in
                    let day = editor.page.specialDays[one]
                    VStack(spacing: 10) {
                        TextField(
                            "Name, like Eid",
                            text: Binding {
                                day.name
                            } set: { name in
                                change(one) { $0.name = String(name.prefix(40)) }
                            })
                        DayRow(
                            title: "From",
                            day: Binding {
                                day.from
                            } set: { from in
                                change(one) {
                                    $0.from = from; $0.to = max(from, $0.to)
                                }
                            })
                        DayRow(
                            title: "To",
                            day: Binding {
                                day.to
                            } set: { to in
                                change(one) { $0.to = max(to, $0.from) }
                            })
                        Toggle(
                            "Open on these days",
                            isOn: Binding {
                                day.hours != nil
                            } set: { isOn in
                                change(one) { $0.hours = isOn ? BioHours() : nil }
                            }
                        ).tint(Look.gold)
                        if let hours = day.hours { TimeRow(hours: hours) { now in change(one) { $0.hours = now } } }
                    }
                }
                .onDelete { gone in editor.page.specialDays.remove(atOffsets: gone) }
                if editor.page.specialDays.count < 30 {
                    Button("Add a special day", systemImage: "plus") {
                        let today = Day(at: .now); withAnimation { editor.page.specialDays.append(SpecialDay(from: today, to: today, name: "", hours: nil)) }
                    }
                }
            } header: {
                Text("Special days")
            } footer: {
                Text("Dates with other hours, like holidays. Swipe one away to remove it.")
            }
        }
    }

    private func set(_ day: Int, _ hours: BioHours?) { editor.page.hours?[day] = hours }
    private func change(_ one: Int, _ edit: (inout SpecialDay) -> Void) {
        var days = editor.page.specialDays
        guard days.indices.contains(one) else { return }
        edit(&days[one])
        editor.page.specialDays = days
    }
}

private struct TimeRow: View {
    var hours: BioHours
    var change: (BioHours) -> Void

    var body: some View {
        HStack {
            picker("Opens", hours.open) { change(BioHours(open: $0, close: hours.close)) }
            Image(systemName: "arrow.right").foregroundStyle(Look.faint)
            picker("Closes", hours.close) { change(BioHours(open: hours.open, close: $0)) }
            Spacer()
        }
    }

    private func picker(_ title: String, _ time: String, _ set: @escaping (String) -> Void) -> some View {
        DatePicker(
            title,
            selection: Binding {
                ErbilTime.calendar.date(bySettingHour: Int(time.prefix(2)) ?? 0, minute: Int(time.suffix(2)) ?? 0, second: 0, of: Day(at: .now).start) ?? .now
            } set: { date in
                let parts = ErbilTime.calendar.dateComponents([.hour, .minute], from: date)
                set(String(format: "%02d:%02d", parts.hour ?? 0, parts.minute ?? 0))
            }, displayedComponents: .hourAndMinute
        ).labelsHidden().environment(\.timeZone, ErbilTime.zone).environment(\.calendar, ErbilTime.calendar)
    }
}

extension Binding where Value == String {
    func limited(to most: Int) -> Binding {
        Binding {
            wrappedValue
        } set: {
            wrappedValue = String($0.prefix(most))
        }
    }
}

// MARK: Links

struct BioLinkRows: View {
    var editor: BioEditor
    @State private var opened: Opened?
    private struct Opened: Identifiable { var id: String }

    var body: some View {
        let links = editor.page.links
        Section {
            if links.isEmpty { Text("No links yet. Add the first one.").foregroundStyle(Look.quiet) }
            ForEach(links) { link in
                HStack(spacing: 13) {
                    Button {
                        opened = Opened(id: link.id)
                    } label: {
                        HStack(spacing: 13) {
                            LinkIcon(name: link.icon, tint: Look.cream, side: 21).frame(width: 40, height: 40).background(Look.inset, in: .rect(cornerRadius: 12))
                            VStack(alignment: .leading, spacing: 3) {
                                Words(link.title.ifEmpty("Link")).font(.strong).lineLimit(1)
                                Text(link.address.isEmpty ? "Hidden until it has an address" : link.value).font(.small).foregroundStyle(
                                    link.address.isEmpty ? Look.design : Look.quiet
                                ).lineLimit(1).truncationMode(.middle)
                            }
                            Spacer(minLength: 0)
                            if link.isSmall { Tag(text: "Icon", tint: Look.quiet) }
                        }
                        .contentShape(.rect)
                    }
                    .buttonStyle(.plain)
                    Toggle(
                        "Show \(link.title)",
                        isOn: Binding {
                            link.isOn
                        } set: { isOn in
                            change(link.id) { $0.isOn = isOn }
                        }
                    ).labelsHidden().tint(Look.gold)
                }
            }
            .onMove { from, to in editor.page.links.move(fromOffsets: from, toOffset: to) }
            .onDelete { gone in editor.page.links.remove(atOffsets: gone) }
            if links.count < 60 {
                Menu {
                    ForEach(BioLink.Kind.allCases) { kind in
                        Button(kind.title) {
                            add(
                                BioLink(
                                    kind,
                                    title: kind == .link ? BioLink.newTitle : kind == .phone ? "Call us" : kind == .maps ? "Find us" : kind == .email ? "Email us" : kind.title))
                        }
                    }
                } label: {
                    Label("Add a link", systemImage: "plus")
                }
                .foregroundStyle(Look.cream)
            }
        } header: {
            Text("Links")
        } footer: {
            Text("Hold a link and drag it to another place. Swipe one away to remove it. The first link is seen the most.")
        }
        .sheet(item: $opened) { BioLinkSheet(id: $0.id, editor: editor) }
        Section {
            Toggle(
                "3 dots on each link",
                isOn: Binding {
                    editor.page[.linkAction] == "menu"
                } set: {
                    editor.page[.linkAction] = $0 ? "menu" : "none"
                }
            ).tint(Look.gold)
        } footer: {
            Text("They let a visitor copy or share that one link.")
        }
    }

    private func add(_ link: BioLink) {
        withAnimation { editor.page.links.append(link) }
        opened = Opened(id: link.id)
    }
    private func change(_ id: String, _ edit: (inout BioLink) -> Void) {
        guard let place = editor.page.links.firstIndex(where: { $0.id == id }) else { return }
        edit(&editor.page.links[place])
    }
}

private struct BioLinkSheet: View {
    var id: String
    var editor: BioEditor
    @Environment(\.dismiss) private var dismiss
    @State private var isPicking = false

    private var link: BioLink { editor.page.links.first { $0.id == id } ?? BioLink() }
    private func bind<Value>(_ path: WritableKeyPath<BioLink, Value>) -> Binding<Value> {
        Binding {
            link[keyPath: path]
        } set: { value in
            if let place = editor.page.links.firstIndex(where: { $0.id == id }) { editor.page.links[place][keyPath: path] = value }
        }
    }

    var body: some View {
        let link = link
        NavigationStack {
            Form {
                Section {
                    Picker("Kind", selection: bind(\.kind)) { ForEach(BioLink.Kind.allCases) { Text($0.title).tag($0) } }
                    TextField(link.kind.example, text: bind(\.value), axis: .vertical).lineLimit(1 ... 4).textInputAutocapitalization(.never).autocorrectionDisabled()
                        .keyboardType(link.kind == .email ? .emailAddress : [.phone, .whatsapp, .sms].contains(link.kind) ? .phonePad : link.kind == .link ? .URL : .default)
                } header: {
                    Text(link.kind.ask)
                } footer: {
                    Text(
                        link.address.isEmpty ? link.value.isEmpty ? "The link shows on the page once it has an address." : "This does not look right yet." : "Opens \(link.address)"
                    ).foregroundStyle(link.address.isEmpty && !link.value.isEmpty ? Look.design : Look.quiet)
                }
                Section("Words") {
                    TextField("Title", text: bind(\.title).limited(to: 80)).named("Title")
                    TextField("Short description", text: bind(\.words).limited(to: 120)).named("Short description")
                }
                Section {
                    Picker("Show as", selection: bind(\.isSmall)) {
                        Text("Button").tag(false); Text("Small icon").tag(true)
                    }.pickerStyle(.segmented)
                    HStack {
                        LinkIcon(name: link.icon, tint: Look.cream, side: 24).frame(width: 44, height: 44).background(Look.inset, in: .rect(cornerRadius: 13));
                        BioPictureMenu(
                            title: "Use a picture", use: .icon, editor: editor,
                            place: Binding {
                                link.icon.contains("/") ? link.icon : ""
                            } set: {
                                bind(\.icon).wrappedValue = $0.ifEmpty(link.kind.icon)
                            })
                    }
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 46), spacing: 8)], spacing: 8) {
                        ForEach(BioLink.icons, id: \.self) { icon in
                            Button {
                                bind(\.icon).wrappedValue = icon
                            } label: {
                                LinkIcon(name: icon, tint: link.icon == icon ? Look.onCream : .white, side: 22).frame(maxWidth: .infinity).frame(height: 46).background(
                                    link.icon == icon ? Look.cream : Look.inset, in: .rect(cornerRadius: 13))
                            }
                            .buttonStyle(.press).accessibilityLabel(LinkDrawing.name(icon)).accessibilityAddTraits(link.icon == icon ? .isSelected : [])
                        }
                    }
                    .listRowInsets(EdgeInsets(top: 12, leading: 12, bottom: 12, trailing: 12))
                } header: {
                    Text("Icon")
                }
                Section {
                    Toggle("Show on the page", isOn: bind(\.isOn)).tint(Look.gold)
                    Button("Remove this link", role: .destructive) {
                        dismiss(); editor.page.links.removeAll { $0.id == id }
                    }
                }
            }
            .font(.text).scrollDismissesKeyboard(.interactively)
            .navigationTitle(link.title.ifEmpty("Link")).navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done", systemImage: "checkmark", role: .confirm) { dismiss() } } }
        }
    }
}

// MARK: Numbers

struct BioNumberRows: View {
    var editor: BioEditor
    @Environment(SignedIn.self) private var person
    @State private var days = 30
    @State private var stats: BioStats?
    @State private var problem: String?
    @State private var clients: [BioClient]?
    @State private var message: BioMessage?

    var body: some View {
        Section {
            Picker("Days", selection: $days) {
                Text("7 days").tag(7); Text("30 days").tag(30); Text("90 days").tag(90)
            }.pickerStyle(.segmented).listRowSeparator(.hidden)
            if let stats {
                HStack {
                    number("Visits", stats.totals.views); number("Link taps", stats.totals.clicks);
                    number(
                        "Taps per visit",
                        stats.totals.views > 0 ? (Double(stats.totals.clicks) / Double(stats.totals.views)).formatted(.percent.precision(.fractionLength(0))) : "0%")
                }
                if editor.page[.contactStats], let contacts = stats.contacts {
                    HStack {
                        number("Calls", contacts.calls); number("WhatsApp", contacts.whatsapp); Spacer().frame(maxWidth: .infinity)
                    }
                }
            } else if let problem {
                Text(problem).foregroundStyle(Look.late)
            } else {
                ProgressView().frame(maxWidth: .infinity)
            }
            Toggle("Calls and WhatsApp on their own", isOn: editor.bind(\.[BioPage.Part.contactStats])).tint(Look.gold)
        } header: {
            Text("Performance")
        } footer: {
            Text("Only counts. Nothing about the visitors is kept.")
        }
        .task(id: days) {
            do { stats = try await person.workspace.bioStats(editor.slug, days: days); problem = nil } catch is CancellationError {} catch { problem = error.localizedDescription }
        }
        if let stats, !editor.page.links.isEmpty {
            let links = editor.page.links.map { ($0, stats.taps($0)) }.sorted { $0.1 > $1.1 }, most = max(1, links.first?.1 ?? 1)
            Section("Taps on each link") {
                ForEach(links, id: \.0.id) { link, taps in
                    VStack(alignment: .leading, spacing: 7) {
                        HStack {
                            Words(link.title).lineLimit(1); Spacer(); Text(taps.formatted()).font(.strong).monospacedDigit()
                        }
                        Capsule().fill(Look.inset).frame(height: 6).overlay {
                            GeometryReader { room in Capsule().fill(Look.cream).frame(width: max(taps > 0 ? 6 : 0, room.size.width * CGFloat(taps) / CGFloat(most))) }
                        }
                    }
                }
            }
        }
        monthly
    }

    private func number(_ name: String, _ value: Int) -> some View { number(name, value.formatted()) }
    private func number(_ name: String, _ value: String) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(value).font(.heading).monospacedDigit().contentTransition(.numericText()); Text(name).font(.small).foregroundStyle(Look.quiet)
        }.frame(maxWidth: .infinity, alignment: .leading)
    }

    private var monthly: some View {
        let isOn = editor.page[BioPage.Part.monthlySummary], client = clients?.first { $0.owns(title: editor.page.title, clientId: editor.page.clientId) }
        return Section {
            Toggle(
                "Send it every month",
                isOn: Binding {
                    isOn
                } set: { now in
                    if now, editor.page.clientId == nil { editor.page.clientId = client?.id }; editor.page[BioPage.Part.monthlySummary] = now
                }
            ).tint(Look.gold)
            if isOn {
                if let clients {
                    Picker(
                        "Client",
                        selection: Binding {
                            client?.id
                        } set: {
                            editor.page.clientId = $0
                        }
                    ) {
                        if client == nil { Text("Choose").tag(String?.none) }; ForEach(clients) { Text($0.name).tag(String?.some($0.id)) }
                    }
                    if let client {
                        Text(
                            client.accounts == 0
                                ? "\(client.name) has no Workspace account yet, so nobody would get it."
                                : client.accounts == 1 ? "1 person gets it." : "\(client.accounts ?? 0) people get it."
                        ).font(.note).foregroundStyle(client.accounts == 0 ? Look.design : Look.quiet)
                    } else {
                        Text("Choose the client first. Nothing is sent until then.").font(.note).foregroundStyle(Look.design)
                    }
                } else {
                    ProgressView()
                }
            }
            if let message {
                VStack(alignment: .trailing, spacing: 6) {
                    Text(message.title).font(.strong); Text(message.body.replacingOccurrences(of: "{name}", with: client?.name ?? editor.page.title)).font(.note)
                }.multilineTextAlignment(.trailing).frame(maxWidth: .infinity, alignment: .trailing)
                if message.views == 0 { Text("No visits last month, so this message would not be sent.").font(.note).foregroundStyle(Look.quiet) }
            } else {
                Button("See last month's message") {
                    Task { do { message = try await person.workspace.bioMessage(editor.slug) } catch { person.tell(error.localizedDescription, isProblem: true) } }
                }
            }
        } header: {
            Text("Monthly summary for the client")
        } footer: {
            Text("At the start of each month the client gets a notification with last month's visits, taps, calls and WhatsApp taps.")
        }
        .task { if clients == nil { clients = try? await person.workspace.bioClients() } }
    }
}

// MARK: The browser, search and the rest

struct BioSharingRows: View {
    var editor: BioEditor

    var body: some View {
        let page = editor.page, icon = page[BioPage.Search.favicon].ifEmpty(page.photo)
        Section {
            HStack(spacing: 12) {
                HStack(spacing: 8) {
                    BioPicture(place: icon, side: 18) { Image(systemName: "globe").foregroundStyle(.gray) }.frame(width: 18, height: 18);
                    Text(page[BioPage.Search.title].ifEmpty(page.title)).font(.small).foregroundStyle(.black).lineLimit(1)
                }
                .padding(.horizontal, 12).frame(height: 34).background(.white, in: .rect(topLeadingRadius: 11, topTrailingRadius: 11)).padding(.top, 8).padding(.horizontal, 12)
                .frame(maxWidth: .infinity, alignment: .leading).background(Color(hex: 0xDEE1E6))
            }
            .listRowInsets(EdgeInsets())
            BioPictureMenu(
                title: page[BioPage.Search.favicon].isEmpty ? "Choose a tab icon" : "Change the tab icon", use: .tab, editor: editor, place: editor.bind(\.[BioPage.Search.favicon])
            )
            ColourRow(title: "Tab colour", colour: editor.bind(\.[BioLook.Colour.browserTheme]))
        } header: {
            Text("Browser tab")
        } footer: {
            Text("Without its own icon the tab shows the page's photo. A square PNG looks best.")
        }
        Section {
            TextField("Like your name and what you do", text: editor.bind(\.[BioPage.Search.title]).limited(to: 70)).named("Title")
            TextField("What the page is about", text: editor.bind(\.[BioPage.Search.description]).limited(to: 160), axis: .vertical).lineLimit(2 ... 5).named("Summary")
            TextField("With commas between them", text: editor.bind(\.[BioPage.Search.keywords]).limited(to: 300)).named("Search words")
        } header: {
            Text("Search and sharing")
        } footer: {
            Text("These words show in search results and when the link is sent.")
        }
        Section {
            if !page[BioPage.Search.image].isEmpty {
                BioPicture(place: page[BioPage.Search.image], side: 600, fills: true) { Look.inset }.frame(maxWidth: .infinity).aspectRatio(1200 / 630, contentMode: .fit)
                    .clipShape(.rect(cornerRadius: 14))
            }
            BioPictureMenu(
                title: page[BioPage.Search.image].isEmpty ? "Choose a share picture" : "Change the share picture", use: .photo, editor: editor,
                place: editor.bind(\.[BioPage.Search.image]))
        } header: {
            Text("Share picture")
        } footer: {
            Text(warning(page[BioPage.Search.image]) ?? "Without one, a picture is made from the page. Your own should be a PNG or JPG, 1200 by 630.").foregroundStyle(
                warning(page[BioPage.Search.image]) == nil ? Look.quiet : Look.design)
        }
    }

    private func warning(_ image: String) -> String? {
        let ending = image.lowercased().split(separator: "?").first?.split(separator: ".").last ?? ""
        return ["svg", "webp", "avif", "gif"].contains(ending) ? "Many apps cannot show this kind of picture, so they get the one made from the page. Use a PNG or JPG." : nil
    }
}

struct BioMoreRows: View {
    var editor: BioEditor
    @Environment(SignedIn.self) private var person
    @State private var isOpening = false
    @State private var isAddressing: BioSummary?
    @State private var found: BioPage?

    var body: some View {
        Section {
            Picker("Language", selection: editor.bind(\.language)) { ForEach(BioPage.Language.allCases) { Text($0.title).tag($0) } }.pickerStyle(.segmented)
        } header: {
            Text("Page language")
        } footer: {
            Text("Kurdish and Arabic pages read from right to left, and the opening hours speak that language. Your own texts stay as you wrote them.")
        }
        Section {
            ShareFileButton(title: "Save a backup", icon: "square.and.arrow.down") {
                Paper.file(editor.page.backup, named: "\(editor.slug == "default" ? "bio-link" : editor.slug)-backup.json")
            }.listRowInsets(EdgeInsets()).listRowBackground(Color.clear)
            Button("Open a backup", systemImage: "folder") { isOpening = true }
        } header: {
            Text("Backup")
        } footer: {
            Text("A backup holds the texts, links and looks of this page. Opening one replaces what is here.")
        }
        .fileImporter(isPresented: $isOpening, allowedContentTypes: [.json]) { result in
            guard case .success(let place) = result else { return }
            let isOpen = place.startAccessingSecurityScopedResource()
            defer { if isOpen { place.stopAccessingSecurityScopedResource() } }
            if let data = try? Data(contentsOf: place), let page = BioPage(backup: data) {
                found = page
            } else {
                person.tell("This is not a backup of a bio page.", isProblem: true)
            }
        }
        .confirmationDialog(
            "Replace this page with the backup?",
            isPresented: Binding {
                found != nil
            } set: {
                if !$0 { found = nil }
            }, titleVisibility: .visible, presenting: found
        ) { page in
            Button("Replace the page", role: .destructive) {
                editor.page = page.at(editor.page.address, clientId: editor.page.clientId); person.tell("The backup is open.")
            }
        } message: { page in
            Text("“\(page.title)” with \(page.links.count) links takes the place of what is here now.")
        }
        Section {
            Button("Address of this page", systemImage: "link") {
                Task {
                    do { isAddressing = try await person.workspace.bioPages().first { $0.slug == editor.slug } } catch { person.tell(error.localizedDescription, isProblem: true) }
                }
            }
        }
        .sheet(item: $isAddressing) { page in BioAddressSheet(page: page) { Task { await editor.load() } } }
    }
}
