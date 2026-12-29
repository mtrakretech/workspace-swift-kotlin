import PhotosUI
import SwiftUI
import WorkspaceCore

struct ClientsView: View {
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    @State private var search = ""
    @State private var editing: ClientDraft?
    @State private var deleting: Client?

    var body: some View {
        let remote = person.clients.page
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 16) {
                if let page = remote.value {
                    if let problem = remote.error { OldNews(problem: problem) }
                    let fitting = page.clients.filter { search.isEmpty || $0.name.localizedStandardContains(search) }
                    if page.clients.isEmpty { Quiet(icon: "folder", title: "No clients yet") }
                    ForEach([true, false], id: \.self) { active in
                        let group = fitting.filter { $0.isActive == active }
                        if !group.isEmpty {
                            if !person.access.isClient { SectionTitle(text: active ? "Active clients" : "Inactive clients", count: group.count) }
                            LazyVGrid(columns: [GridItem(.adaptive(minimum: 156), spacing: 14)], spacing: 16) { ForEach(group) { folder($0, page) } }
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
        .toolbar { if person.access.isAdmin { ToolbarItem(placement: .topBarTrailing) { Button("New client", systemImage: "plus") { editing = ClientDraft() } } } }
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
    }

    private func folder(_ client: Client, _ page: ClientsPage) -> some View {
        let count = page.filled(client).count
        return Button {
            navigator.open(.client(id: client.id))
        } label: {
            FolderCard(color: client.isActive ? Color(server: client.primaryColor) ?? Color(hex: 0x303036) : Color(hex: 0x303036)) {
                Portrait(address: client.logoUrl, name: client.name, size: 58, ring: .white.opacity(0.2))
                Spacer(minLength: 8)
                Words(client.name).font(.strong).lineLimit(1)
                Text(count == 0 ? "Empty" : count == 1 ? "1 folder in use" : "\(count) folders in use").font(.small).foregroundStyle(.white.opacity(0.7))
            }
            .overlay(alignment: .topTrailing) { Unread(count: person.updates.value?.clients["\(client.id)"] ?? 0).padding(8) }
        }
        .buttonStyle(.press)
        .contextMenu {
            if person.access.isAdmin {
                Button("Edit client", systemImage: "pencil") { editing = ClientDraft(client) }
                Button("Delete client", systemImage: "trash", role: .destructive) { deleting = client }
            }
        }
    }
}

extension ClientDraft: @retroactive Identifiable {}

/// A paper folder: a darker back with its tab, and the front leaning over it.
struct FolderCard<Content: View>: View {
    var color: Color
    @ViewBuilder var content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 0) { content }
            .padding(.horizontal, 14).padding(.bottom, 12).padding(.top, 40)
            .frame(maxWidth: .infinity, minHeight: 178, maxHeight: 178, alignment: .topLeading)
            .background {
                ZStack {
                    FolderBack().fill(color.mix(with: .black, by: 0.35))
                    RoundedRectangle(cornerRadius: 22)
                        .fill(
                            LinearGradient(
                                colors: [color.mix(with: Color(hex: 0x202127), by: 0.25), color.mix(with: Color(hex: 0x202127), by: 0.6)], startPoint: .top, endPoint: .bottom)
                        )
                        .overlay {
                            RoundedRectangle(cornerRadius: 22).strokeBorder(
                                LinearGradient(colors: [.white.opacity(0.28), .white.opacity(0.04)], startPoint: .top, endPoint: .bottom))
                        }
                        .padding(.top, 28)
                }
            }
            .clipShape(.rect(cornerRadius: 22)).foregroundStyle(.white)
    }
}

private struct FolderBack: Shape {
    func path(in rect: CGRect) -> Path {
        var path = Path()
        let top: CGFloat = 18
        path.move(to: .zero)
        path.addLine(to: CGPoint(x: rect.width * 0.38, y: 0))
        path.addCurve(to: CGPoint(x: rect.width * 0.54, y: top), control1: CGPoint(x: rect.width * 0.46, y: 0), control2: CGPoint(x: rect.width * 0.46, y: top))
        path.addLine(to: CGPoint(x: rect.width, y: top))
        path.addLine(to: CGPoint(x: rect.width, y: rect.height))
        path.addLine(to: CGPoint(x: 0, y: rect.height))
        path.closeSubpath()
        return path
    }
}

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

    var body: some View {
        let model = person.clients.client(id)
        ScrollView {
            if let page = model.page.value {
                VStack(spacing: 16) {
                    if let problem = model.page.error { OldNews(problem: problem) }
                    VStack(spacing: 8) {
                        Portrait(address: page.client.logoUrl, name: page.client.name, size: 108, ring: Color(server: page.client.primaryColor) ?? Look.line)
                        Text(page.client.isActive ? "Active client" : "Inactive client").font(.small).foregroundStyle(page.client.isActive ? Look.done : Look.quiet)
                        if let words = page.client.description, !words.isEmpty { Words(words).font(.note).foregroundStyle(Look.quiet).multilineTextAlignment(.center).lineLimit(3) }
                    }
                    .padding(.vertical, 8)
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 156), spacing: 12)], spacing: 12) {
                        ForEach(ClientSection.allCases) { section in
                            let count = page.inside(section).count
                            Button {
                                navigator.open(.clientFiles(id: id, section: section))
                            } label: {
                                Panel {
                                    HStack(alignment: .top) {
                                        Image(systemName: section.icon).font(.system(size: 20)).foregroundStyle(section.color).frame(width: 46, height: 46).background(
                                            section.color.opacity(0.14), in: .rect(cornerRadius: 16))
                                        Spacer()
                                        if count > 0 { Text("\(count)").font(.small).padding(.horizontal, 8).frame(minHeight: 22).background(Look.line, in: .capsule) }
                                    }
                                    Spacer(minLength: 14)
                                    Text(section.rawValue).font(.title)
                                }
                                .foregroundStyle(.white).frame(height: 126)
                            }
                            .buttonStyle(.press).accessibilityLabel("\(section.rawValue), \(count)")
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
        .task { await model.open() }
    }
}

/// A new client, or a change to one: name, plan, logo, and the colors of the printed calendar.
struct ClientForm: View {
    @State var draft: ClientDraft
    @State private var logo: [Upload] = []
    @Environment(SignedIn.self) private var person

    var body: some View {
        FormSheet(title: draft.id == nil ? "New client" : "Edit client", action: "Save", problem: { draft.problem }) {
            try await person.workspace.save(draft)
            person.added(draft.id == nil ? "The client is added." : "The client is changed.")
            person.clients.page.refreshSoon()
        } content: {
            Section {
                TextField("Name", text: $draft.name).font(.text).named("Name")
                TextField("Description", text: $draft.description, axis: .vertical).font(.text).lineLimit(2 ... 6).named("Description")
                Toggle("Active client", isOn: $draft.isActive).font(.text)
            }
            Section("Planned for each month") {
                number("Reels", $draft.reels)
                number("Designs", $draft.designs)
                number("Stories", $draft.stories)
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
