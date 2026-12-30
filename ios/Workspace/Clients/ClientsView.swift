import PhotosUI
import SwiftUI
import WorkspaceCore

struct ClientsView: View {
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    @Environment(\.accessibilityReduceMotion) private var isCalm
    @Environment(\.accessibilityVoiceOverEnabled) private var isSpoken
    @State private var search = ""
    @State private var editing: ClientDraft?
    @State private var deleting: Client?
    @State private var opened: Int?
    @State private var opening: Task<Void, Never>?
    @State private var isSeen = false
    @State private var arrivals = FolderArrivals()

    var body: some View {
        let remote = person.clients.page
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 14) {
                if let page = remote.value {
                    if let problem = remote.error { OldNews(problem: problem) }
                    let fitting = page.clients.filter { search.isEmpty || $0.name.localizedStandardContains(search) }
                    if !person.access.isClient { bar(page.clients.count) }
                    if page.clients.isEmpty {
                        Quiet(icon: "folder", title: "No clients yet")
                    } else if fitting.isEmpty {
                        Quiet(icon: "magnifyingglass", title: "Nothing fits that")
                    }
                    ForEach([true, false], id: \.self) { active in
                        let group = fitting.filter { $0.isActive == active }
                        if !group.isEmpty {
                            if !person.access.isClient { heading(active ? "Active clients" : "Inactive clients", group.count) }
                            LazyVGrid(columns: [GridItem(.adaptive(minimum: 150), spacing: 24)], spacing: 24) {
                                ForEach(Array(group.enumerated()), id: \.element.id) { folder($1, page, $0) }
                            }
                            .padding(.bottom, 16)
                        }
                    }
                } else if let problem = remote.error {
                    Quiet(icon: "wifi.slash", title: "The clients could not be loaded", words: problem, retry: remote.refreshSoon)
                } else {
                    ProgressView().controlSize(.large).frame(maxWidth: .infinity, minHeight: 240)
                }
            }
            .padding(.horizontal, 16).padding(.vertical, 8).frame(maxWidth: 1000).frame(maxWidth: .infinity)
        }
        .searchable(text: $search, prompt: "Client")
        .refreshable { await remote.refresh() }
        .navigationTitle("Client Assets")
        .sheet(item: $editing) { ClientForm(draft: $0) }
        .confirmationDialog(
            "Delete \(deleting?.name ?? "")?",
            isPresented: Binding {
                deleting != nil
            } set: {
                if !$0 { deleting = nil }
            }, titleVisibility: .visible, presenting: deleting
        ) { client in
            Button("Delete the client", role: .destructive) { Task { await person.clients.delete(client) } }
            Button("Keep it", role: .cancel) {}
        } message: { _ in
            Text("Its tasks are deleted too, and nobody can bring them back.")
        }
        .task { await remote.refresh() }
        // Whoever comes back sees the folder close again.
        .onAppear { (isSeen, opened) = (true, nil) }
        .onDisappear {
            isSeen = false
            opening?.cancel()
        }
        .sensoryFeedback(.impact(flexibility: .soft, intensity: 0.7), trigger: opened) { _, now in now != nil }
        #if DEBUG
        .onChange(of: Demo.cards.folder, initial: true) { _, id in
            guard let id, let page = remote.value, let client = page.clients.first(where: { $0.id == id }) else { return }
            Demo.cards.folder = nil
            if Demo.cards.isFolderHeld { opened = id } else { press(client, page.filled(client).count) }
        }
        #endif
    }

    private func bar(_ count: Int) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(count == 1 ? "1 client" : "\(count) clients").font(.small).foregroundStyle(Look.quiet).contentTransition(.numericText())
            if person.access.isAdmin {
                Button {
                    editing = ClientDraft()
                } label: {
                    Text("+ New Client").font(.viola(14, .semibold)).foregroundStyle(Color(hex: 0x211B0F)).frame(maxWidth: .infinity, minHeight: 44)
                        .background(Look.cream, in: .rect(cornerRadius: 11))
                }
                .buttonStyle(.press).accessibilityLabel("New client")
            }
        }
        .padding(14).frame(maxWidth: .infinity, alignment: .leading)
        .background(Color(hex: 0x161616), in: .rect(cornerRadius: 20))
        .overlay { RoundedRectangle(cornerRadius: 20).strokeBorder(.white.opacity(0.08)) }
    }

    private func heading(_ title: String, _ count: Int) -> some View {
        HStack(spacing: 9) {
            Text(title).font(.viola(15, .bold))
            Text("\(count)").font(.viola(13, .medium)).foregroundStyle(Color(hex: 0xAAAAB3))
            Rectangle().fill(.white.opacity(0.106)).frame(height: 1)
        }
        .padding(.top, 14).accessibilityElement(children: .combine).accessibilityAddTraits(.isHeader)
    }

    private func folder(_ client: Client, _ page: ClientsPage, _ place: Int) -> some View {
        let sections = page.filled(client)
        return ClientFolder(
            client: client, sections: sections, unread: person.updates.value?.clients["\(client.id)"] ?? 0, isOpen: opened == client.id, isSeen: isSeen,
            open: { press(client, sections.count) }, choose: { go(.clientFiles(id: client.id, section: $0)) }
        ) {
            if person.access.isAdmin {
                Button("Manage files", systemImage: "folder") { go(.client(id: client.id)) }
                Button("Edit client", systemImage: "pencil") { editing = ClientDraft(client) }
                Button("Delete client", systemImage: "trash", role: .destructive) { deleting = client }
            }
        }
        .modifier(FolderArriving(id: client.id, place: place, arrivals: arrivals))
        // Its labels fly over the folders around it.
        .zIndex(opened == client.id ? 2 : 0)
    }

    /// The folder opens first, and the client follows when the last label is out. A second press does not wait for that.
    private func press(_ client: Client, _ labels: Int) {
        let place = Place.client(id: client.id)
        guard opened != client.id, !isCalm, !isSpoken else { return go(place) }
        opening?.cancel()
        opened = client.id
        let tab = navigator.tab
        opening = Task {
            try? await Task.sleep(for: FolderMotion.whole(labels))
            // The person may have gone somewhere else meanwhile.
            guard !Task.isCancelled, navigator.tab == tab, navigator.stacks[tab]?.last == .clients else { return }
            go(place)
        }
    }

    private func go(_ place: Place) {
        opening?.cancel()
        navigator.open(place)
    }
}

extension ClientDraft: @retroactive Identifiable {}

extension ClientSection {
    var icon: String {
        switch self {
        case .brief: "doc.text"
        case .logos: "photo"
        case .fonts: "textformat"
        case .brandAssets: "paintpalette"
        case .videoOutro: "movieclapper"
        case .notes: "note.text"
        case .links: "link"
        }
    }

    var color: Color {
        switch self {
        case .brief: Color(hex: 0xE4CE92)
        case .logos: Color(hex: 0xF2A6BE)
        case .fonts: Color(hex: 0xA8C4FB)
        case .brandAssets: Color(hex: 0x90DABB)
        case .videoOutro: Color(hex: 0xC8B4FD)
        case .notes: Color(hex: 0xF1CE97)
        case .links: Color(hex: 0xA4DBEB)
        }
    }
}

struct ClientView: View {
    var id: Int
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    @State private var editing: ClientDraft?
    @State private var printing: ClientDraft?

    var body: some View {
        let model = person.clients.client(id)
        ScrollView {
            if let page = model.page.value {
                VStack(spacing: 16) {
                    if let problem = model.page.error { OldNews(problem: problem) }
                    header(page.client)
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 140, maximum: 220), spacing: 16)], spacing: 16) {
                        ForEach(ClientSection.allCases) { section in
                            let count = page.inside(section).count
                            Button {
                                navigator.open(.clientFiles(id: id, section: section))
                            } label: {
                                Subfolder(section: section, count: count)
                            }
                            .buttonStyle(SubfolderStyle()).accessibilityLabel(count == 0 ? section.rawValue : "\(section.rawValue), \(count)")
                        }
                    }
                }
                .padding(.horizontal, 16).padding(.vertical, 8).frame(maxWidth: 1000).frame(maxWidth: .infinity)
            } else if let problem = model.page.error {
                Quiet(icon: "wifi.slash", title: "This client could not be loaded", words: problem, retry: model.page.refreshSoon).padding(.top, 80)
            } else {
                ProgressView().controlSize(.large).frame(maxWidth: .infinity, minHeight: 300)
            }
        }
        .refreshable { await model.page.refresh() }
        .navigationTitle(model.page.value?.client.name ?? "").navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if person.access.isAdmin, let client = model.page.value?.client {
                ToolbarItem(placement: .topBarTrailing) { Button("Edit client", systemImage: "pencil") { editing = ClientDraft(client) } }
            }
        }
        .sheet(item: $editing, onDismiss: model.page.refreshSoon) { ClientForm(draft: $0) }
        .sheet(item: $printing, onDismiss: model.page.refreshSoon) { ClientForm(draft: $0, isPrintOnly: true) }
        .task { await model.open() }
    }

    private func header(_ client: Client) -> some View {
        HStack(spacing: 12) {
            Logo(address: client.logoUrl, name: client.name, size: 56).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 4) {
                Paragraph(client.name).font(.viola(21, .bold, .title2)).accessibilityAddTraits(.isHeader)
                Text(client.isActive ? "Active client" : "Inactive client").font(.viola(13, .regular, .footnote)).foregroundStyle(Color(hex: 0xA1A1AA))
            }
            if person.access.isAdmin {
                Button {
                    printing = ClientDraft(client)
                } label: {
                    WebIcon.printer.line(20).foregroundStyle(Look.cream).frame(width: 44, height: 44)
                        .background(Look.cream.opacity(0.08), in: .rect(cornerRadius: 11))
                        .overlay { RoundedRectangle(cornerRadius: 11).strokeBorder(Look.cream.opacity(0.2)) }
                }
                .buttonStyle(.press).accessibilityLabel("Print settings")
            }
        }
        .padding(18).background(Color(hex: 0x161616), in: .rect(cornerRadius: 24))
        .overlay { RoundedRectangle(cornerRadius: 24).strokeBorder(.white.opacity(0.1)) }
    }
}

/// A new client, or a change to one: name, plan, logo, and the colors of the printed calendar.
struct ClientForm: View {
    @State var draft: ClientDraft
    /// Only what the printed calendar needs: the logo and its colors.
    var isPrintOnly = false
    @State private var logo: [Upload] = []
    @Environment(SignedIn.self) private var person

    var body: some View {
        FormSheet(title: isPrintOnly ? "Print settings" : draft.id == nil ? "New client" : "Edit client", action: "Save", problem: { draft.problem }) {
            try await person.workspace.save(draft)
            person.added(draft.id == nil ? "The client is added." : "The client is changed.")
            person.clients.page.refreshSoon()
        } content: {
            if !isPrintOnly {
                Section {
                    TextField("Name", text: $draft.name).font(.text).named("Name")
                    TextField("Description", text: $draft.description, axis: .vertical).sided(like: draft.description).font(.text).lineLimit(2 ... 6).named("Description")
                    Toggle("Active client", isOn: $draft.isActive).font(.text)
                }
                Section("Planned for each month") {
                    number("Reels", $draft.reels)
                    number("Designs", $draft.designs)
                    number("Stories", $draft.stories)
                }
            }
            Section("Logo") { UploadRows(files: $logo, most: 1, picturesOnly: true) }
            Section("Colors of the printed calendar") {
                color("Main dark color", $draft.primaryColor)
                color("Month and designs", $draft.accentColor)
                color("Reels", $draft.reelColor)
                color("Text", $draft.textColor)
            }
        }
        .onChange(of: logo.map(\.id)) { draft.logo = logo.first }
    }

    private func number(_ name: String, _ value: Binding<Int>) -> some View {
        LabeledContent(name) { TextField("0", value: value, format: .number).keyboardType(.numberPad).multilineTextAlignment(.trailing) }.font(.text)
    }

    private func color(_ name: String, _ text: Binding<String>) -> some View {
        ColorPicker(
            name,
            selection: Binding {
                Color(server: text.wrappedValue) ?? .black
            } set: {
                text.wrappedValue = $0.serverText
            }, supportsOpacity: false
        ).font(.text)
    }
}

private extension Color {
    var serverText: String {
        let parts = resolve(in: EnvironmentValues())
        func byte(_ part: Float) -> Int { Int((min(1, max(0, part)) * 255).rounded()) }
        return String(format: "#%02X%02X%02X", byte(parts.red), byte(parts.green), byte(parts.blue))
    }
}
