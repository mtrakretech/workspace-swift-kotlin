import SwiftUI
import WorkspaceCore

/// Bio Link: one page of links for each client, and how many people came.
struct BioPagesView: View {
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    @State private var search = ""
    @State private var isMaking = false
    @State private var addressing: BioSummary?
    @State private var coding: BioSummary?
    @State private var deleting: BioSummary?

    var body: some View {
        Loaded(areas: ["bio"], width: 1000, keeps: true) {
            try await person.workspace.bioPages()
        } content: { pages, remote in
            HStack(spacing: 10) {
                Figure(name: "Pages", value: "\(pages.count)")
                Figure(name: "Visits", value: pages.reduce(0) { $0 + $1.views }.formatted())
                Figure(name: "Link taps", value: pages.reduce(0) { $0 + $1.taps }.formatted(), tint: Look.cream)
            }
            Text("Visits and taps are from the last 30 days.").font(.small).foregroundStyle(Look.faint).padding(.horizontal, 4)
            let words = search.trimmingCharacters(in: .whitespaces).lowercased()
            let shown = words.isEmpty ? pages : pages.filter { $0.title.localizedStandardContains(words) || $0.slug.contains(words) || $0.address?.name.contains(words) == true }
            if shown.isEmpty { Quiet(icon: "link", title: words.isEmpty ? "No pages yet" : "No page matches “\(words)”") }
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 300), spacing: 14, alignment: .top)], spacing: 14) {
                ForEach(shown) { page in card(page) }
            }
        }
        .beside { pages, remote in
            Color.clear
                .appSheet(isPresented: $isMaking) {
                    NewBioPageSheet(pages: pages) { slug in
                        remote.refreshSoon(); navigator.open(.bioPage(slug: slug))
                    }
                }
                .appSheet(item: $addressing) { page in BioAddressSheet(page: page) { remote.refreshSoon() } }
                .confirmationDialog(
                    deleting.map { "Delete \($0.title)?" } ?? "",
                    isPresented: Binding {
                        deleting != nil
                    } set: {
                        if !$0 { deleting = nil }
                    }, titleVisibility: .visible, presenting: deleting
                ) { page in
                    Button("Delete page", role: .destructive) {
                        Task {
                            if await person.change("\(page.title) is deleted.", { try await person.workspace.deleteBioPage(page.slug) }) { person.bio.forget(page.slug) };
                            remote.refreshSoon()
                        }
                    }
                } message: { page in
                    Text("The page at \(address(page)) stops working and its visit numbers are removed. This cannot be undone.")
                }
        }
        .appSheet(item: $coding) { page in
            QRSheet(title: page.title, slug: page.slug, address: page.link(person.workspace.site), photo: page.photo, text: page.colour(.text), panel: page.colour(.panel))
        }
        .searchable(text: $search, prompt: "Search pages")
        .navigationTitle("Bio Link").navigationBarTitleDisplayMode(.inline)
        .toolbar { ToolbarItem(placement: .topBarTrailing) { Button("New client page", systemImage: "plus") { isMaking = true } } }
    }

    private func address(_ page: BioSummary) -> String { page.link(person.workspace.site).absoluteString.replacingOccurrences(of: "https://", with: "") }

    private func card(_ page: BioSummary) -> some View {
        Panel(padding: 0, radius: 24) {
            VStack(alignment: .leading, spacing: 0) {
                Button {
                    navigator.open(.bioPage(slug: page.slug))
                } label: {
                    BioCardLook(page: page)
                }.buttonStyle(.press).accessibilityLabel("Edit \(page.title)")
                VStack(alignment: .leading, spacing: 12) {
                    HStack(alignment: .firstTextBaseline) {
                        Words(page.title).font(.title).lineLimit(1)
                        if page.isAgency { Tag(text: "Agency") }
                        Spacer()
                        if let changed = page.changed { Text(edited(changed)).font(.small).foregroundStyle(Look.faint) }
                    }
                    Button {
                        UIPasteboard.general.url = page.link(person.workspace.site); person.tell("Link copied.")
                    } label: {
                        HStack(spacing: 7) {
                            Text(address(page)).lineLimit(1).truncationMode(.middle); Image(systemName: "doc.on.doc").imageScale(.small)
                        }.font(.note).foregroundStyle(Look.cream)
                    }
                    .buttonStyle(.press).accessibilityHint("Copies the link")
                    if let own = page.address, !own.isReady { Label("\(own.host) is not switched on yet", systemImage: "clock").font(.small).foregroundStyle(Look.design) }
                    HStack {
                        number("Visits", page.views); number("Taps", page.taps); number("Links", page.links)
                    }
                    HStack(spacing: 8) {
                        MainButton(title: "Edit") { navigator.open(.bioPage(slug: page.slug)) }
                        QuietButton(title: "QR code", icon: "qrcode") { coding = page }
                        Menu("More", systemImage: "ellipsis") {
                            ShareLink("Share", item: page.link(person.workspace.site))
                            Button("Address", systemImage: "link") { addressing = page }
                            if !page.isAgency { Button("Delete", systemImage: "trash", role: .destructive) { deleting = page } }
                        }
                        .labelStyle(.iconOnly).foregroundStyle(.white).frame(width: 46, height: 46).glassEffect(.regular.interactive(), in: .circle)
                    }
                }
                .padding(16)
            }
        }
        .contextMenu {
            Button("Edit", systemImage: "pencil") { navigator.open(.bioPage(slug: page.slug)) }
            Button("Address", systemImage: "link") { addressing = page }
            ShareLink("Share", item: page.link(person.workspace.site))
        }
    }

    private func number(_ name: String, _ value: Int) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(value.formatted()).font(.title).monospacedDigit().contentTransition(.numericText()); Text(name).font(.small).foregroundStyle(Look.quiet)
        }.frame(maxWidth: .infinity, alignment: .leading)
    }

    private func edited(_ date: Date) -> String {
        let days = Day(at: date).days(to: Day(at: .now))
        return days <= 0 ? "Edited today" : days == 1 ? "Edited yesterday" : days < 30 ? "Edited \(days) days ago" : "Edited \(Clock.shortDay(date))"
    }
}

/// The page on its card in the list: its colours, photo and first links.
private struct BioCardLook: View {
    var page: BioSummary

    var body: some View {
        VStack(spacing: 9) {
            BioPicture(place: page.photo, side: 54, fills: true) {
                Text(page.title.first.map { String($0).uppercased() } ?? "").font(.heading).foregroundStyle(Color(bio: page.colour(.text))).frame(width: 54, height: 54).background(
                    Color(bio: page.colour(.button)))
            }
            .frame(width: 54, height: 54).clipShape(.rect(cornerRadius: page.isRound ? 27 : 14))
            Words(page.title).font(.strong).lineLimit(1)
            ForEach(page.firstLinks.indices, id: \.self) { one in
                Words(page.firstLinks[one]).font(.small).lineLimit(1).frame(maxWidth: .infinity).frame(height: 27).background(
                    Color(bio: page.colour(.button)), in: .rect(cornerRadius: CGFloat(min(page.radius, 14))))
            }
            Spacer(minLength: 0)
        }
        .foregroundStyle(Color(bio: page.colour(.text))).padding(.horizontal, 16).padding(.top, 18).frame(maxWidth: 210).frame(height: 196).background(
            Color(bio: page.colour(.panel)), in: .rect(topLeadingRadius: 22, topTrailingRadius: 22)
        )
        .padding(.top, 18).frame(maxWidth: .infinity).background(Color(bio: page.colour(.page))).clipped()
    }
}

/// A new page: a client fills everything in, or a name is typed.
private struct NewBioPageSheet: View {
    var pages: [BioSummary]
    var made: (String) -> Void
    @Environment(SignedIn.self) private var person
    @State private var clients: [BioClient]?
    @State private var problem: String?
    @State private var search = ""
    @State private var picked: BioClient?
    @State private var title = ""
    @State private var slug = ""
    @State private var hasOwnSlug = false
    /// The client whose logo failed: the next try makes the page without it.
    @State private var withoutLogo: String?

    private var shownSlug: String { hasOwnSlug ? slug : BioAddress.clean(title) }

    var body: some View {
        FormSheet(
            title: "New client page", action: "Create",
            problem: {
                title.trimmingCharacters(in: .whitespaces).isEmpty ? "Choose a client or type a name." : shownSlug.isEmpty ? "Give the page an address in English letters." : nil
            }, send: create
        ) {
            Section {
                TextField("Client name", text: $title)
                LabeledContent("Address") {
                    TextField(
                        "alfarabi",
                        text: Binding {
                            shownSlug
                        } set: {
                            hasOwnSlug = true; slug = BioAddress.clean($0)
                        }
                    ).textInputAutocapitalization(.never).autocorrectionDisabled().multilineTextAlignment(.trailing)
                }
            } footer: {
                Text("\(person.workspace.site.host() ?? "")/bio-link/\(shownSlug)")
            }
            Section {
                if let problem { Text(problem).foregroundStyle(Look.late) }
                if let clients {
                    if clients.count > 6 { TextField("Search workspace clients", text: $search) }
                    let shown = clients.filter { search.isEmpty || $0.name.localizedStandardContains(search) }
                    if shown.isEmpty { Text("No client with this name. You can type it above.").foregroundStyle(Look.quiet) }
                    ClientTiles(
                        clients: shown, picked: picked?.id,
                        note: { client in pages.contains { !$0.isAgency && client.owns(title: $0.title, clientId: $0.clientId) } ? "Has a page" : nil }
                    ) { client in
                        let isAgain = picked?.id == client.id
                        (picked, title, hasOwnSlug) = (isAgain ? nil : client, isAgain ? "" : client.name, false)
                    }
                    .listRowInsets(EdgeInsets(top: 12, leading: 12, bottom: 12, trailing: 12))
                } else if problem == nil {
                    ProgressView().frame(maxWidth: .infinity)
                }
            } header: {
                Text("Workspace clients")
            } footer: {
                Text("The name, logo, tab icon and brand colours fill in by themselves.")
            }
        }
        .task { do { clients = try await person.workspace.bioClients() } catch { problem = error.localizedDescription } }
    }

    private func create() async throws {
        var pictures: (photo: String, icon: String)?
        if let picked, !picked.logo.isEmpty, withoutLogo != picked.id {
            let look = picked.themes.first ?? BioLook.themes[2]
            do { pictures = try await LogoArt.pictures(of: picked, surface: look.colours[.panel] ?? "#ffffff", text: look.colours[.text] ?? "#161616", person.workspace) } catch {
                withoutLogo = picked.id
                throw LogoProblem(errorDescription: "\(error.localizedDescription) Press Create again to go on without the logo.")
            }
        }
        made(
            try await person.workspace.addBioPage(title: title.trimmingCharacters(in: .whitespaces), slug: shownSlug, client: picked, photo: pictures?.photo, icon: pictures?.icon))
    }
}

/// The two addresses of a page: a short one, and the one that always works.
struct BioAddressSheet: View {
    var page: BioSummary
    var changed: () -> Void
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var address: BioAddress?
    @State private var name = ""
    @State private var slug = ""
    @State private var busy: String?
    @State private var problem: String?

    var body: some View {
        NavigationStack {
            Form {
                if let problem { Label(problem, systemImage: "exclamationmark.circle").font(.note).foregroundStyle(Look.late) }
                Section {
                    HStack(spacing: 0) {
                        TextField(
                            page.isAgency ? "links" : String(page.slug.split(separator: "-").first ?? ""),
                            text: Binding {
                                name
                            } set: {
                                name = clean($0)
                            }
                        ).textInputAutocapitalization(.never).autocorrectionDisabled()
                        Text(".\(BioAddress.domain)").foregroundStyle(Look.quiet)
                    }
                    button("Save", "save", isOff: name.isEmpty || name == address?.name) {
                        address = try await person.workspace.bioAddress(page.slug, name: BioAddress.clean(name))
                    }
                    if let address {
                        Label(
                            address.isReady ? "\(address.host) works." : "\(address.host) is saved but not switched on yet. Add it as a subdomain at the website's host.",
                            systemImage: address.isReady ? "checkmark.circle.fill" : "clock"
                        ).font(.note).foregroundStyle(address.isReady ? Look.done : Look.design)
                        button("Check again", "check") { self.address = try await person.workspace.bioAddress(page.slug, name: nil) }
                        button("Remove", "remove", role: .destructive) {
                            self.address = try await person.workspace.bioAddress(page.slug, name: ""); name = ""
                        }
                    }
                } header: {
                    Text("Short address")
                } footer: {
                    Text("Easy to remember, and best for QR codes and Instagram.")
                }
                Section {
                    if page.isAgency {
                        Text("\(person.workspace.site.host() ?? "")/bio-link")
                    } else {
                        HStack(spacing: 0) {
                            Text("bio-link/").foregroundStyle(Look.quiet);
                            TextField(
                                "",
                                text: Binding {
                                    slug
                                } set: {
                                    slug = clean($0)
                                }
                            ).textInputAutocapitalization(.never).autocorrectionDisabled()
                        }
                        button("Save", "rename", isOff: slug.isEmpty || BioAddress.clean(slug) == page.slug) {
                            try await person.workspace.moveBioPage(page.slug, to: BioAddress.clean(slug)); person.bio.forget(page.slug); dismiss()
                        }
                    }
                } header: {
                    Text("Workspace address")
                } footer: {
                    Text(page.isAgency ? "The agency page always has this address." : "Always works. If you change it, links and QR codes with the old one stop working.")
                }
            }
            .font(.text).disabled(busy != nil)
            .navigationTitle(page.title).navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark", role: .close) { dismiss() } } }
        }
        .onAppear { (address, name, slug) = (page.address, page.address?.name ?? "", page.slug) }
        .presentationDetents([.medium, .large])
    }

    /// While somebody types, a hyphen at the end stays.
    private func clean(_ text: String) -> String { BioAddress.clean(text) + (text.count > 1 && (text.hasSuffix("-") || text.hasSuffix(" ")) ? "-" : "") }

    private func button(_ title: String, _ key: String, role: ButtonRole? = nil, isOff: Bool = false, _ work: @escaping () async throws -> Void) -> some View {
        Button(role: role) {
            (busy, problem) = (key, nil)
            Task {
                do { try await work(); changed() } catch { problem = error.localizedDescription }
                busy = nil
            }
        } label: {
            HStack {
                Text(title); if busy == key { Spacer(); ProgressView() }
            }
        }.disabled(isOff)
    }
}
