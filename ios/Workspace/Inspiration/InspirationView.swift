import SwiftUI
import WorkspaceCore

/// The board of ideas: a card for each category with its newest picture.
struct InspirationView: View {
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    @State private var isAdding = false
    @State private var name = ""

    var body: some View {
        let team = person.access.sharesInspiration
        Loaded(areas: ["inspiration"], width: 1000, keeps: true) {
            try await person.workspace.inspiration(team: team)
        } content: { board, remote in
            if board.categories.isEmpty { Quiet(icon: "sparkles", title: "No categories yet", words: "Add the first one with the plus above.").padding(.top, 60) }
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 158), spacing: 14)], spacing: 14) {
                ForEach(Array(board.categories.enumerated()), id: \.element.id) { index, one in
                    let ideas = board.ideas(in: one)
                    Button {
                        navigator.open(.ideas(one))
                    } label: {
                        CategoryCard(category: one, count: ideas.count, cover: ideas.lazy.compactMap(\.thumbnail).first)
                    }.buttonStyle(.press).arriving(index)
                }
            }
        }
        .beside { board, remote in
            Color.clear
                .alert("New category", isPresented: $isAdding) {
                    TextField("Category name", text: $name)
                    Button("Cancel", role: .cancel) {}
                    Button("Add") { add(name, to: board, remote, team) }
                }
        }
        .navigationTitle("Inspirations").navigationBarTitleDisplayMode(.inline)
        .toolbar { ToolbarItem(placement: .topBarTrailing) { Button("Add category", systemImage: "plus") { (name, isAdding) = ("", true) } } }
        .task { await person.seen(.inspiration) }
    }

    private func add(_ typed: String, to board: InspirationBoard, _ remote: Remote<InspirationBoard>, _ team: Bool) {
        let name = String(typed.split(whereSeparator: \.isWhitespace).joined(separator: " ").prefix(60))
        guard !name.isEmpty else { return }
        guard !board.categories.contains(where: { $0.name.lowercased() == name.lowercased() }) else {
            return person.tell("A category with this name already exists.", isProblem: true)
        }
        guard board.categories.count < 40 else { return person.tell("There are already 40 categories.", isProblem: true) }
        let new = IdeaCategory(name: name)
        Task {
            do {
                let board = try await person.workspace.changeInspiration(team: team) { $0.add(new) }
                withAnimation(.smooth) { remote.change { $0 = board } }
            } catch { person.tell(error.localizedDescription, isProblem: true) }
        }
    }
}

private struct CategoryCard: View {
    var category: IdeaCategory
    var count: Int
    var cover: String?

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            IdeaPicture(address: cover) { Image(systemName: category.icon).font(.system(size: 34, weight: .light)).foregroundStyle(Look.cream) }
                .aspectRatio(4 / 3, contentMode: .fit).overlay {
                    LinearGradient(colors: [.clear, .black.opacity(0.4)], startPoint: .center, endPoint: .bottom).allowsHitTesting(false)
                }
                .overlay(alignment: .topTrailing) {
                    Text(count == 1 ? "1 idea" : "\(count) ideas").font(.viola(11, .bold, .caption2)).padding(.horizontal, 9).padding(.vertical, 4).background(
                        .black.opacity(0.7), in: .capsule
                    ).overlay { Capsule().strokeBorder(.white.opacity(0.1)) }.padding(8)
                }
                .clipShape(.rect(cornerRadius: 18))
            HStack(spacing: 9) {
                Image(systemName: category.icon).font(.system(size: 14, weight: .medium)).foregroundStyle(Look.cream).frame(width: 32, height: 32).background(
                    Look.inset, in: .circle
                ).overlay { Circle().strokeBorder(Look.line) }
                Words(category.name).font(.strong).foregroundStyle(.white).lineLimit(2)
                Spacer(minLength: 0)
                Image(systemName: "chevron.right").font(.system(size: 12, weight: .semibold)).foregroundStyle(Look.faint)
            }
            .frame(minHeight: 36).padding(.horizontal, 2)
        }
        .padding(11).background(Look.raised, in: .rect(cornerRadius: 26)).overlay { RoundedRectangle(cornerRadius: 26).strokeBorder(.white.opacity(0.1)) }.contentShape(
            .rect(cornerRadius: 26)
        ).accessibilityElement(children: .combine)
    }
}

/// A picture that fills its place, with something else in its place when there is none.
struct IdeaPicture<Other: View>: View {
    var address: String?
    @ViewBuilder var other: Other
    @State private var picture: UIImage?

    var body: some View {
        Color.clear.overlay { if let picture { Image(uiImage: picture).resizable().scaledToFill().transition(.opacity) } else { other } }
            .frame(maxWidth: .infinity, maxHeight: .infinity).background(Color(hex: 0x141517)).clipped()
            .task(id: address) {
                let found = await Pictures.shared.picture(address, side: 600)
                withAnimation(.easeOut(duration: 0.2)) { picture = found }
            }
    }
}

/// The ideas of one category.
struct IdeasView: View {
    var category: IdeaCategory
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    @State private var isAdding = false
    @State private var writing: Idea?
    @State private var doomed: Idea?
    @State private var isRenaming = false
    @State private var isDeleting = false
    @State private var name = ""
    @State private var shown: Shown?

    private struct Shown: Identifiable { var pictures: [PictureViewer.Picture]; var place: Int; var id: Int { place } }

    var body: some View {
        let team = person.access.sharesInspiration
        Loaded(areas: ["inspiration"], width: 1000, keeps: true) {
            try await person.workspace.inspiration(team: team)
        } content: { board, remote in
            let now = board.categories.first { $0.id == category.id } ?? category, ideas = board.ideas(in: category)
            HStack(spacing: 16) {
                Image(systemName: now.icon).font(.system(size: 28, weight: .light)).foregroundStyle(Look.cream).frame(width: 68, height: 68).background(
                    Look.raised, in: .rect(cornerRadius: 20)
                ).overlay { RoundedRectangle(cornerRadius: 20).strokeBorder(Look.line) }
                VStack(alignment: .leading, spacing: 4) {
                    Words(now.name).font(.viola(28, .bold, .title1))
                    Text(ideas.count == 1 ? "1 saved idea" : "\(ideas.count) saved ideas").font(.note).foregroundStyle(Look.quiet)
                }
            }
            .padding(.vertical, 6).accessibilityElement(children: .combine)
            .appSheet(isPresented: $isAdding, onDismiss: remote.refreshSoon) { IdeaForm(category: now) }
            .appSheet(item: $writing, onDismiss: remote.refreshSoon) { IdeaForm(category: now, idea: $0) }
            .alert("Rename category", isPresented: $isRenaming) {
                TextField("Category name", text: $name)
                Button("Cancel", role: .cancel) {}
                Button("Save") {
                    let new = String(name.trimmingCharacters(in: .whitespacesAndNewlines).prefix(60))
                    if !new.isEmpty, new != now.name { change(remote) { $0.rename(now, to: new) } }
                }
            }
            .confirmationDialog("Delete \(now.name) and its \(ideas.count) ideas for everyone? This cannot be undone.", isPresented: $isDeleting, titleVisibility: .visible) {
                Button("Delete category", role: .destructive) { change(remote, then: { dismiss() }) { $0.delete(now) } }
            }
            if ideas.isEmpty { Quiet(icon: "photo.on.rectangle.angled", title: "Nothing saved here yet", words: "Add a picture or a link with the plus above.").padding(.top, 40) }
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 158), spacing: 14, alignment: .top)], spacing: 20) {
                ForEach(ideas) { idea in
                    IdeaCard(idea: idea) {
                        open(idea, in: ideas)
                    } edit: {
                        writing = idea
                    }
                    .contextMenu {
                        if let link = idea.link { Link(destination: link) { Label(idea.platform.map { "Open on \($0.rawValue)" } ?? "Open link", systemImage: "arrow.up.right") } }
                        Button("Edit note and link", systemImage: "pencil") { writing = idea }
                        Button("Delete", systemImage: "trash", role: .destructive) { doomed = idea }
                    }
                }
            }
        }
        .beside { _, remote in
            Color.clear
                .confirmationDialog(
                    "Delete this idea? This cannot be undone.",
                    isPresented: Binding {
                        doomed != nil
                    } set: {
                        if !$0 { doomed = nil }
                    }, titleVisibility: .visible, presenting: doomed
                ) { idea in
                    Button("Delete idea", role: .destructive) { change(remote) { $0.delete(idea) } }
                }
        }
        .navigationTitle(category.name).navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if person.access.isAdmin {
                ToolbarItem(placement: .topBarTrailing) {
                    Menu("Category", systemImage: "ellipsis") {
                        Button("Rename category", systemImage: "pencil") { (name, isRenaming) = (category.name, true) }
                        Button("Delete category", systemImage: "trash", role: .destructive) { isDeleting = true }
                    }
                }
            }
            ToolbarItem(placement: .topBarTrailing) { Button("Add inspiration", systemImage: "plus") { isAdding = true } }
        }
        .appCover(item: $shown) { PictureViewer(pictures: $0.pictures, shown: $0.place) }
    }

    private func open(_ idea: Idea, in ideas: [Idea]) {
        if let link = idea.link, idea.opensSource || idea.picture == nil { return openURL(link) }
        let withPictures = ideas.filter { $0.picture != nil && !$0.opensSource }
        if let place = withPictures.firstIndex(where: { $0.id == idea.id }) {
            shown = Shown(pictures: withPictures.compactMap { $0.picture.map(PictureViewer.Picture.address) }, place: place)
        }
    }

    private func change(_ remote: Remote<InspirationBoard>, then finish: (() -> Void)? = nil, _ how: @escaping @Sendable (inout InspirationBoard) -> Void) {
        let before = remote.value
        withAnimation(.smooth) { remote.change(how) }
        Task {
            do {
                let board = try await person.workspace.changeInspiration(team: person.access.sharesInspiration, how)
                remote.change { $0 = board }
                finish?()
            } catch {
                if let before { remote.change { $0 = before } }
                person.tell(error.localizedDescription, isProblem: true)
            }
        }
    }
}

private struct IdeaCard: View {
    var idea: Idea
    var open: () -> Void
    var edit: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 9) {
            HStack(spacing: 8) {
                Portrait(address: idea.authorPhoto, name: idea.authorName, size: 26); Text(idea.authorName).font(.small).lineLimit(1)
            }.accessibilityElement(children: .combine).accessibilityLabel("Added by \(idea.authorName)")
            Button(action: open) {
                IdeaPicture(address: idea.thumbnail) {
                    if idea.picture == nil {
                        VStack(spacing: 8) {
                            Image(systemName: "arrow.up.right.square").font(.system(size: 28, weight: .light)).foregroundStyle(Look.cream);
                            Text(idea.platform?.rawValue ?? "Saved link").font(.strong); Text("Open original post").font(.small).foregroundStyle(Look.quiet)
                        }
                    } else {
                        ProgressView()
                    }
                }
                .aspectRatio(1, contentMode: .fit).clipShape(.rect(cornerRadius: 20)).overlay { RoundedRectangle(cornerRadius: 20).strokeBorder(.white.opacity(0.1)) }
                .overlay(alignment: .bottomTrailing) {
                    if idea.opensSource, idea.picture != nil {
                        Image(systemName: "arrow.up.right").font(.system(size: 12, weight: .bold)).frame(width: 28, height: 28).background(.black.opacity(0.65), in: .circle)
                            .padding(8)
                    }
                }
            }
            .buttonStyle(.press).foregroundStyle(.white).accessibilityLabel(idea.opensSource ? "Open the original post" : "Open \(idea.title)")
            if let link = idea.link {
                Link(destination: link) {
                    HStack(spacing: 7) {
                        Image(systemName: "link").foregroundStyle(Look.cream); Text(idea.platform?.rawValue ?? (link.host() ?? "").replacing("www.", with: "")).lineLimit(1);
                        Spacer(minLength: 0); Image(systemName: "arrow.up.right").foregroundStyle(Look.faint)
                    }
                    .font(.small).foregroundStyle(.white).padding(.horizontal, 12).frame(minHeight: 40).background(Look.inset, in: .rect(cornerRadius: 13))
                }
            }
            Button(action: edit) {
                Group { if idea.note.isEmpty { Text("Add a note…").foregroundStyle(Look.faint) } else { Paragraph(idea.note).foregroundStyle(.white).lineLimit(3) } }.font(.note)
                    .padding(.horizontal, 12).padding(.vertical, 10).frame(maxWidth: .infinity, minHeight: 42, alignment: .leading).background(
                        Look.inset, in: .rect(cornerRadius: 13))
            }.buttonStyle(.press)
        }
    }
}

/// New ideas from photos or a link, or the words of one that is there.
private struct IdeaForm: View {
    var category: IdeaCategory
    var idea: Idea?
    @Environment(SignedIn.self) private var person
    @State private var files: [Upload] = []
    @State private var link: String
    @State private var note: String

    init(category: IdeaCategory, idea: Idea? = nil) {
        (self.category, self.idea) = (category, idea)
        (_link, _note) = (State(initialValue: idea?.linkText ?? ""), State(initialValue: idea?.note ?? ""))
    }

    var body: some View {
        FormSheet(title: idea == nil ? "Add to \(category.name)" : "Edit idea", action: idea == nil ? "Add" : "Save", problem: problem, send: send) {
            if idea == nil {
                Section {
                    UploadRows(files: $files, most: 20, picturesOnly: true)
                } footer: {
                    Text("Each picture becomes an idea of its own.")
                }
            }
            Section {
                TextField("https://", text: $link).font(.text).keyboardType(.URL).textContentType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
            } header: {
                Text("Link")
            } footer: {
                if idea == nil { Text("Posts from Instagram, TikTok, Pinterest, Facebook and X bring their cover when the site gives it.") }
            }
            Section("Note") { TextField("What do you like about it?", text: $note, axis: .vertical).sided(like: note).font(.text).lineLimit(2 ... 8) }
        }
    }

    private var fullLink: String { let typed = link.trimmingCharacters(in: .whitespacesAndNewlines); return typed.lowercased().hasPrefix("www.") ? "https://" + typed : typed }

    private func problem() -> String? {
        if !fullLink.isEmpty {
            guard let url = URL(string: fullLink), ["https", "http"].contains(url.scheme?.lowercased()), url.host() != nil else { return "Enter a link that starts with https://." }
        }
        if idea == nil, files.isEmpty, fullLink.isEmpty { return "Choose a picture or enter a link." }
        return note.count > 4000 ? "The note can have 4000 letters at most." : nil
    }

    private func send() async throws {
        let team = person.access.sharesInspiration, workspace = person.workspace, link = fullLink, note = note.trimmingCharacters(in: .whitespacesAndNewlines)
        if let idea {
            _ = try await workspace.changeInspiration(team: team) { $0.write(idea, note: note, link: link) }
        } else if files.isEmpty {
            _ = try await workspace.addIdea(link: link, note: note, to: category, team: team)
        } else {
            // What has arrived leaves the list, so another try sends only the rest.
            while let file = files.first {
                try await workspace.addIdea(file, note: note, link: link, to: category, team: team)
                files.removeFirst()
            }
        }
        person.tell("Saved.")
    }
}

extension IdeaCategory {
    /// A sign that fits the name, from the website's own list of words.
    var icon: String {
        let known: [(String, String)] = [
            ("laundry|laundries|dry clean", "washer"), ("3d|logos?", "cube.transparent"), ("christmas|xmas|festive|holidays?", "gift"),
            ("rest[ao]?u?ra?u?nts?|food|dining|catering|kitchen", "fork.knife"), ("gyms?|fitness|workouts?|training|sports?", "dumbbell"),
            ("coffee|caf[eé]s?|baker(y|ies)", "cup.and.saucer"), ("juice|drinks?|beverages?|bars?", "wineglass"), ("lasers?", "rays"),
            ("beauty|salon|spa|cosmetics?|makeup|skincare|flowers?|florist", "camera.macro"), ("cleaning|cleaners?|car wash", "sparkles"),
            ("interiors?|furniture|decor(ation)?", "sofa"), ("real estate|propert(y|ies)|construction|arch(itects?|itecture|itectural)?|building", "building.2"),
            ("cars?|automotive|auto|vehicles?|garage", "car"), ("jewell?ery|jewels?|luxury|diamonds?", "diamond"),
            ("technology|tech|software|digital|computers?|it", "cpu"), ("health(care)?|medical|clinic|hospital|dent(al|ist)|pharmacy", "heart.text.square"),
            ("fashion|cloth(ing|es)|apparel|boutique", "tshirt"), ("education|school|university|learning|courses?", "graduationcap"),
            ("travel|tourism|tours?|airline|flights?", "airplane"), ("hotels?|hospitality|resorts?|accommodation", "bed.double"),
            ("finance|bank(ing)?|accounting|investment", "building.columns"), ("photograph(y|er)|camera|video|film", "camera"), ("pets?|animals?|vet(erinary)?", "pawprint"),
            ("gam(es?|ing)|toys?|play", "gamecontroller"), ("art(ists?|work)?|illustrat(ion|or)", "paintpalette"), ("agenc(y|ies)|advertising|marketing|branding", "megaphone"),
            ("products?|goods|packaging", "shippingbox"), ("services?|maintenance|repair", "wrench.and.screwdriver"),
            ("shops?|shopping|store|retail|market", "bag")
        ]
        return known.first { name.range(of: "\\b(\($0.0))\\b", options: [.regularExpression, .caseInsensitive]) != nil }?.1 ?? "square.3.layers.3d"
    }
}
