import SwiftUI
import WorkspaceCore

/// Branding Presentation: work shown to clients, page by page, behind links of their own.
struct BrandingView: View {
    enum Part: String, CaseIterable { case library = "Presentations", links = "Shared links" }
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    @State private var part = Part.library
    @State private var search = ""
    @State private var isMaking = false

    var body: some View {
        Group { if part == .library { library } else { links } }
            .safeAreaInset(edge: .top, spacing: 0) { Choices(all: Part.allCases.map { ($0, $0.rawValue) }, chosen: $part).padding(.horizontal, 16).padding(.vertical, 8) }
            .searchable(text: $search, prompt: "Presentation or client")
            .navigationTitle("Branding").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .topBarTrailing) { Button("New presentation", systemImage: "plus") { isMaking = true } } }
            .sheet(isPresented: $isMaking) { PresentationDetailsSheet(presentation: nil) { navigator.open(.presentation(id: $0)) } }
    }

    private var library: some View {
        Loaded(areas: ["branding"], width: 1000) {
            try await person.workspace.presentations()
        } content: { all, _ in
            HStack(spacing: 10) {
                Figure(name: "Presentations", value: "\(all.count)")
                Figure(name: "Open links", value: "\(all.reduce(0) { $0 + $1.openLinks })")
                Figure(name: "Times opened", value: all.reduce(0) { $0 + $1.views }.formatted(), tint: Look.cream)
            }
            let shown = all.filter { search.isEmpty || $0.title.localizedStandardContains(search) || $0.client.localizedStandardContains(search) }
            if shown.isEmpty {
                Quiet(
                    icon: "rectangle.on.rectangle.angled", title: search.isEmpty ? "No presentations yet" : "Nothing found",
                    words: search.isEmpty ? "Start one, then add your PDFs and pictures." : nil)
            }
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 260), spacing: 14, alignment: .top)], spacing: 14) {
                ForEach(shown) { one in
                    Button {
                        navigator.open(.presentation(id: one.id))
                    } label: {
                        PresentationCard(presentation: one, number: (all.firstIndex(of: one) ?? 0) + 1)
                    }.buttonStyle(.press)
                }
            }
        }
    }

    private var links: some View {
        Loaded(areas: ["branding"]) {
            try await person.workspace.presentationLinks()
        } content: { all, remote in
            let shown = all.filter { search.isEmpty || $0.label.localizedStandardContains(search) || $0.presentation.localizedStandardContains(search) }
            if shown.isEmpty {
                Quiet(icon: "link", title: search.isEmpty ? "No links yet" : "Nothing found", words: search.isEmpty ? "Open a presentation to make a link for its client." : nil)
            }
            ForEach(shown) { link in PresentationLinkRow(link: link, showsPresentation: true) { remote.refreshSoon() } }
        }
    }
}

private struct PresentationCard: View {
    var presentation: Presentation
    var number: Int
    private static let covers: [Color] = [Color(hex: 0xE6EADF), Color(hex: 0xE9E6DD), Color(hex: 0xE0E6E9), Color(hex: 0xE5E0E9)]

    var body: some View {
        Panel(padding: 0, radius: 24) {
            VStack(alignment: .leading, spacing: 0) {
                VStack(alignment: .leading) {
                    Text("VIOLA / PRESENTATION \(number < 10 ? "0" : "")\(number)").font(.viola(10, .medium)).tracking(1.2).opacity(0.6)
                    Spacer()
                    Words(presentation.title).font(.heading).lineLimit(2).multilineTextAlignment(.leading)
                }
                .foregroundStyle(Color(hex: 0x23261F)).padding(18).frame(maxWidth: .infinity, alignment: .leading).frame(height: 150).background(Self.covers[(number - 1) % 4])
                VStack(alignment: .leading, spacing: 8) {
                    Words(presentation.client.ifEmpty("Studio project")).font(.strong).lineLimit(1)
                    HStack(spacing: 14) {
                        Label("\(presentation.files)", systemImage: "doc").accessibilityLabel("\(presentation.files) files")
                        Label("\(presentation.openLinks)", systemImage: "link").accessibilityLabel("\(presentation.openLinks) open links")
                        Label("\(presentation.views)", systemImage: "eye").accessibilityLabel("Opened \(presentation.views) times")
                    }
                    .font(.note).foregroundStyle(Look.quiet).labelStyle(TightLabel())
                }
                .padding(16)
            }
        }
    }
}

/// The title, client and notes of a presentation, new or not.
struct PresentationDetailsSheet: View {
    var presentation: Presentation?
    var saved: (String) -> Void
    @Environment(SignedIn.self) private var person
    @State private var title = ""
    @State private var client = ""
    @State private var notes = ""

    var body: some View {
        FormSheet(
            title: presentation == nil ? "New presentation" : "Details", action: presentation == nil ? "Create" : "Save",
            problem: { title.trimmingCharacters(in: .whitespaces).isEmpty ? "Give the presentation a title." : nil },
            send: {
                if let presentation {
                    try await person.workspace.savePresentation(presentation.id, title: title, client: client, notes: notes)
                    saved(presentation.id)
                } else {
                    saved(try await person.workspace.addPresentation(title: title, client: client, notes: notes))
                }
            }
        ) {
            Section {
                TextField("Title", text: $title.limited(to: 160)).named("Title")
                TextField("Client or project", text: $client.limited(to: 160)).named("Client or project")
            }
            Section {
                TextField("Notes", text: $notes.limited(to: 2000), axis: .vertical).sided(like: notes).lineLimit(3 ... 10).named("Notes")
            } footer: {
                Text("Only the studio sees the notes.")
            }
        }
        .onAppear { if let presentation { (title, client, notes) = (presentation.title, presentation.client, presentation.notes) } }
    }
}

/// One link: where it goes, who can open it and how often it was.
struct PresentationLinkRow: View {
    var link: PresentationLink
    var showsPresentation = false
    var changed: () -> Void
    @Environment(SignedIn.self) private var person
    @State private var isEditing = false
    @State private var isRevoking = false

    var body: some View {
        let state = link.state(.now), isOpen = state == .active
        Panel(padding: 15, radius: 20) {
            VStack(alignment: .leading, spacing: 11) {
                HStack(alignment: .firstTextBaseline) {
                    Words(link.label).font(.strong).lineLimit(2)
                    Spacer()
                    Tag(text: isOpen ? "Open" : state == .ended ? "Ended" : "Closed", tint: isOpen ? Look.done : Look.faint)
                }
                if showsPresentation, !link.presentation.isEmpty { Words(link.presentation).font(.note).foregroundStyle(Look.quiet).lineLimit(1) }
                FlowRow(spacing: 14, line: 6) {
                    Label(link.isPublic ? "Anyone with the address" : "Needs its private key", systemImage: link.isPublic ? "globe" : "lock")
                    if link.canDownload { Label("Downloads", systemImage: "arrow.down.circle") }
                    Label("Opened \(link.views) times", systemImage: "eye")
                    if let ends = link.ends { Label("\(ends <= .now ? "Ended" : "Until") \(Clock.shortDay(ends)), \(Clock.time(ends))", systemImage: "calendar") }
                }
                .font(.small).foregroundStyle(Look.quiet).labelStyle(TightLabel())
                if isOpen, let url = link.url {
                    HStack(spacing: 9) {
                        QuietButton(title: "Copy", icon: "doc.on.doc") {
                            UIPasteboard.general.url = url; person.tell("Link copied.")
                        }
                        ShareLink(item: url) {
                            Label("Share", systemImage: "square.and.arrow.up").labelStyle(TightLabel()).font(.strong).frame(maxWidth: .infinity).frame(height: 46).glassEffect(
                                .regular.interactive(), in: .capsule)
                        }.buttonStyle(.plain)
                        Menu("More", systemImage: "ellipsis") {
                            Button("Edit", systemImage: "slider.horizontal.3") { isEditing = true }
                            Button("Close this link", systemImage: "xmark.circle", role: .destructive) { isRevoking = true }
                        }
                        .labelStyle(.iconOnly).foregroundStyle(.white).frame(width: 46, height: 46).glassEffect(.regular.interactive(), in: .circle)
                    }
                } else if state == .ended {
                    QuietButton(title: "Open it again", icon: "calendar") { isEditing = true }
                }
            }
        }
        .opacity(isOpen ? 1 : 0.7)
        .sheet(isPresented: $isEditing) { PresentationLinkSheet(presentationId: link.presentationId, title: link.presentation, link: link) { changed() } }
        .confirmationDialog("Close this link?", isPresented: $isRevoking, titleVisibility: .visible) {
            Button("Close the link", role: .destructive) {
                Task {
                    await person.change("The link is closed.") { try await person.workspace.revokePresentationLink(link.presentationId, link.id) }; changed()
                }
            }
        } message: {
            Text("Whoever has it can no longer open the presentation.")
        }
    }
}

struct PresentationLinkSheet: View {
    var presentationId: String
    var title: String
    var link: PresentationLink?
    var changed: () -> Void
    @Environment(SignedIn.self) private var person
    @State private var wish = LinkWish()
    @State private var hasEnd = false

    var body: some View {
        FormSheet(
            title: link == nil ? "New link" : "Edit the link", action: link == nil ? "Create" : "Save", problem: { wish.problem },
            send: {
                let url = try await person.workspace.savePresentationLink(presentationId, wish, changing: link?.id)
                if link == nil, let url { UIPasteboard.general.url = url; person.tell("The link is ready and copied.") } else { person.tell("The link is saved.") }
                changed()
            }
        ) {
            Section {
                TextField("Name, like “Cedar team, first review”", text: $wish.label.limited(to: 160))
                HStack(spacing: 0) {
                    Text("/").foregroundStyle(Look.quiet)
                    TextField(
                        "cedar-cafe",
                        text: Binding {
                            wish.slug
                        } set: {
                            wish.slug = String($0.lowercased().map { $0 == " " ? "-" : $0 }.prefix(80))
                        }
                    ).textInputAutocapitalization(.never).autocorrectionDisabled()
                }
            } footer: {
                Text("The name is for the studio. The address is what the client sees.")
            }
            Section {
                Toggle("Anyone with the address can open it", isOn: $wish.isPublic).tint(Look.gold)
                Toggle("Clients can download the files", isOn: $wish.canDownload).tint(Look.gold)
            } footer: {
                Text(
                    wish.isPublic
                        ? "Without a key, whoever guesses or gets the address sees the presentation."
                        : "The address holds a private key, so only people you send it to can open it.")
            }
            Section {
                Toggle(
                    "Close it by itself",
                    isOn: Binding {
                        hasEnd
                    } set: { isOn in
                        withAnimation {
                            hasEnd = isOn; wish.ends = isOn ? Calendar.current.date(byAdding: .day, value: 14, to: .now) : nil
                        }
                    }
                ).tint(Look.gold)
                if hasEnd {
                    DatePicker(
                        "Until",
                        selection: Binding {
                            wish.ends ?? .now
                        } set: {
                            wish.ends = $0
                        }, in: Date.now...
                    ).environment(\.timeZone, ErbilTime.zone).environment(\.calendar, ErbilTime.calendar)
                }
            }
        }
        .onAppear {
            wish = link.map(LinkWish.init) ?? LinkWish(slug: PresentationLink.name(title))
            hasEnd = wish.ends != nil
        }
    }
}
