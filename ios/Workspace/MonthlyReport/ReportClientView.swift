import SwiftUI
import WorkspaceCore

/// One client's report: what was published against what was planned, every post, and the links that correct it.
struct ReportClientView: View {
    var id: String
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    @State private var isEditing = false
    @State private var isDeleting = false

    var body: some View {
        let model = person.studio
        ScrollView {
            if let studio = model.studio, let client = studio.clients.first(where: { $0.id == id }) {
                let posts = studio.posts(of: client)
                LazyVStack(alignment: .leading, spacing: 14) {
                    HStack(spacing: 14) {
                        ReportLogo(client: client, size: 62)
                        VStack(alignment: .leading, spacing: 4) {
                            Words(client.name).font(.heading)
                            Text(client.handle.ifEmpty("No profile yet")).font(.note).foregroundStyle(Look.quiet)
                            Text(studio.settings.period).font(.note).foregroundStyle(Look.cream)
                        }
                    }
                    if let problem = client.problem { Message(text: problem.ifEmpty("The posts could not be read."), isProblem: true) }
                    package(studio.package(of: client, posts: posts, plans: model.plans), isWeekly: studio.settings.isWeekly)
                    if let reading = model.reading {
                        Label(reading.isStopping ? "Stopping" : "Reading \(reading.name)", systemImage: "arrow.trianglehead.2.clockwise").symbolEffect(.rotate).font(.note)
                            .foregroundStyle(Look.cream)
                    } else {
                        HStack(spacing: 10) {
                            QuietButton(title: "Read new posts", icon: "arrow.trianglehead.2.clockwise") { model.read([client]) }; ReportButton(clients: [client])
                        }
                    }
                    SectionTitle(text: "Posts", count: posts.count).padding(.top, 6)
                    if posts.isEmpty {
                        Quiet(icon: "square.grid.3x3", title: "No posts in these days", words: client.fetched == nil ? "Read the posts from the client's channels first." : nil)
                    }
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 108), spacing: 8)], spacing: 8) { ForEach(posts) { post in PostTile(post: post) { leave(post, out: client) } } }
                    PostLinks(
                        title: "Left out", words: "These posts are in no report.", empty: "No posts are left out.", links: client.excluded,
                        check: { ReportStudio.key($0).isEmpty ? "Paste a link to an Instagram, TikTok or Facebook post." : nil }
                    ) { change in await links(client, \.excluded, change) }
                    PostLinks(
                        title: "Missing posts", words: "Instagram leaves some posts out of a profile. These are read on their own.", empty: "No links yet.", links: client.recovery,
                        check: { ReportStudio.isInstagramPost($0) ? nil : "Paste a link to an Instagram post or reel." }
                    ) { change in await links(client, \.recovery, change) }
                }
                .padding(.horizontal, 16).padding(.vertical, 8).frame(maxWidth: 760).frame(maxWidth: .infinity)
                .toolbar {
                    ToolbarItem(placement: .topBarTrailing) {
                        Menu("More", systemImage: "ellipsis") {
                            Button("Edit", systemImage: "pencil") { isEditing = true }
                            ForEach(ReportStudio.Channel.allCases.filter { $0.owns(client[$0]) }) { channel in
                                if let url = URL(string: client[channel]) { Link(destination: url) { Label("Open \(channel.title)", systemImage: "arrow.up.right") } }
                            }
                            if client.calendarId.isEmpty { Button("Delete", systemImage: "trash", role: .destructive) { isDeleting = true } }
                        }
                    }
                }
                .appSheet(isPresented: $isEditing) { ReportClientSheet(client: client) }
                .confirmationDialog("Delete \(client.name) and its \(client.posts.count) posts from the report?", isPresented: $isDeleting, titleVisibility: .visible) {
                    Button("Delete", role: .destructive) {
                        Task {
                            let id = id; if await model.save("The client is deleted.", { $0.clients.removeAll { $0.id == id } }) { navigator.back() }
                        }
                    }
                }
            } else {
                ProgressView().controlSize(.large).frame(maxWidth: .infinity, minHeight: 300)
            }
        }
        .scrollDismissesKeyboard(.interactively).refreshable { await model.remote.refresh() }
        .task { if model.remote.value == nil { await model.remote.refresh() } }
        .navigationTitle("Report").navigationBarTitleDisplayMode(.inline)
    }

    private func package(_ package: ReportStudio.Package, isWeekly: Bool) -> some View {
        Panel(padding: 18, radius: 22) {
            VStack(spacing: 16) {
                line("Designs", package.published.designs, package.target?.designs, Look.design)
                line("Reels", package.published.reels, package.target?.reels, Look.reel)
                Text(
                    package.target == nil
                        ? "No package is set for this client in the calendar." : isWeekly ? "Against what the calendar has planned for these days." : "Against the monthly package."
                ).font(.small).foregroundStyle(Look.faint).frame(maxWidth: .infinity, alignment: .leading)
            }
        }
    }

    private func line(_ name: String, _ done: Int, _ target: Int?, _ tint: Color) -> some View {
        VStack(spacing: 8) {
            HStack {
                Text(name).font(.strong); Spacer();
                Text("\(Text("\(done)").font(.title).foregroundStyle(tint))\(Text(target.map { " of \($0)" } ?? "").font(.note).foregroundStyle(Look.quiet))")
            }.monospacedDigit()
            if let target, target > 0 {
                GeometryReader { room in
                    Capsule().fill(Look.inset).overlay(alignment: .leading) { Capsule().fill(tint).frame(width: room.size.width * min(1, Double(done) / Double(target))) }
                }.frame(height: 6).accessibilityHidden(true)
            }
        }
        .accessibilityElement(children: .combine)
    }

    private func leave(_ post: ReportStudio.Post, out client: ReportStudio.Client) {
        Task { await links(client, \.excluded) { all in if !all.contains(where: { ReportStudio.key($0) == ReportStudio.key(post.address) }) { all.append(post.address) } } }
    }

    @discardableResult
    private func links(
        _ client: ReportStudio.Client, _ path: WritableKeyPath<ReportStudio.Client, [String]> & Sendable, _ change: @escaping @Sendable (inout [String]) -> Void
    ) async -> Bool {
        let id = client.id
        return await person.studio.save(nil) { studio in if let place = studio.clients.firstIndex(where: { $0.id == id }) { change(&studio.clients[place][keyPath: path]) } }
    }
}

private struct PostTile: View {
    var post: ReportStudio.Post
    var leaveOut: () -> Void
    @Environment(SignedIn.self) private var person
    @Environment(\.openURL) private var openURL
    @State private var picture: UIImage?
    @State private var isAsked = false

    var body: some View {
        Button {
            if let url = URL(string: post.address) { openURL(url) }
        } label: {
            Color.clear.aspectRatio(0.8, contentMode: .fit).overlay {
                if let picture {
                    Image(uiImage: picture).resizable().scaledToFill()
                } else if isAsked {
                    Image(systemName: "photo").font(.system(size: 22)).foregroundStyle(Look.faint)
                } else {
                    ProgressView()
                }
            }
            .background(Look.raised).clipShape(.rect(cornerRadius: 14))
            .overlay(alignment: .bottom) {
                HStack {
                    Text(post.moment.map(Clock.shortDay) ?? "").font(.small); Spacer();
                    Image(systemName: post.kind == .reel ? "movieclapper.fill" : post.kind == .carousel ? "square.stack.fill" : "photo.fill").font(.system(size: 11))
                }
                .foregroundStyle(.white).padding(8).background(LinearGradient(colors: [.clear, .black.opacity(0.75)], startPoint: .top, endPoint: .bottom)).clipShape(
                    .rect(cornerRadius: 14))
            }
        }
        .buttonStyle(.press).accessibilityLabel("\(post.kind.rawValue), \(post.moment.map(Clock.shortDay) ?? "")")
        .contextMenu {
            if let url = URL(string: post.address) { Link(destination: url) { Label("Open the post", systemImage: "arrow.up.right") }; ShareLink(item: url) }
            if !ReportStudio.key(post.address).isEmpty { Button("Leave it out", systemImage: "eye.slash", action: leaveOut) }
        }
        .task(id: post.id) {
            picture = await ReportPaper.picture(of: post, person.workspace, side: 400); isAsked = true
        }
    }
}

/// Links to posts, with a field to add one.
private struct PostLinks: View {
    var title: String
    var words: String
    var empty: String
    var links: [String]
    var check: (String) -> String?
    var change: (@escaping @Sendable (inout [String]) -> Void) async -> Bool
    @State private var text = ""
    @State private var problem: String?
    @State private var isBusy = false

    var body: some View {
        Panel(padding: 18, radius: 22) {
            VStack(alignment: .leading, spacing: 12) {
                VStack(alignment: .leading, spacing: 4) {
                    Text(title).font(.title); Text(words).font(.note).foregroundStyle(Look.quiet)
                }
                if links.isEmpty { Text(empty).font(.note).foregroundStyle(Look.faint) }
                ForEach(links, id: \.self) { link in
                    HStack {
                        if let url = URL(string: link) {
                            Link(link.replacingOccurrences(of: "https://www.", with: "").replacingOccurrences(of: "https://", with: ""), destination: url).font(.note).lineLimit(1)
                                .truncationMode(.middle)
                        } else {
                            Text(link).font(.note).lineLimit(1)
                        }
                        Spacer()
                        Button("Remove", systemImage: "xmark") { send { $0.removeAll { $0 == link } } }.labelStyle(.iconOnly).foregroundStyle(Look.quiet).frame(
                            width: 36, height: 36)
                    }
                }
                HStack(spacing: 8) {
                    TextField("Paste a link", text: $text).font(.text).keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled().padding(.horizontal, 14)
                        .frame(minHeight: 46).background(Look.inset, in: .rect(cornerRadius: 14)).onSubmit(add)
                    Button("Add", systemImage: "plus", action: add).labelStyle(.iconOnly).font(.system(size: 17, weight: .semibold)).frame(width: 46, height: 46).background(
                        Look.cream, in: .rect(cornerRadius: 14)
                    ).foregroundStyle(Look.onCream).disabled(text.isEmpty)
                }
                if let problem { Text(problem).font(.note).foregroundStyle(Look.late) }
            }
            .disabled(isBusy).opacity(isBusy ? 0.6 : 1)
        }
    }

    private func add() {
        let link = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !link.isEmpty else { return }
        problem = check(link)
        guard problem == nil else { return }
        if links.contains(where: { ReportStudio.key($0) == ReportStudio.key(link) }) { problem = "This post is there already."; return }
        send { $0.append(link) }
        text = ""
    }

    private func send(_ how: @escaping @Sendable (inout [String]) -> Void) {
        isBusy = true
        Task {
            _ = await change(how); isBusy = false
        }
    }
}

/// A client's name and channels.
struct ReportClientSheet: View {
    var client: ReportStudio.Client?
    @Environment(SignedIn.self) private var person
    @State private var name = ""
    @State private var links: [ReportStudio.Channel: String] = [:]

    var body: some View {
        FormSheet(title: client == nil ? "New client" : "Edit client", action: "Save", problem: problem, send: send) {
            Section { TextField("Business name", text: $name) }
            Section("Profiles") {
                ForEach(ReportStudio.Channel.allCases) { channel in
                    Label {
                        TextField(
                            channel.title + " link",
                            text: Binding {
                                links[channel] ?? ""
                            } set: {
                                links[channel] = $0
                            }
                        ).keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
                    } icon: {
                        Image(systemName: channel.icon).foregroundStyle(Look.cream)
                    }
                }
            }
        }
        .onAppear { if let client, name.isEmpty { name = client.name; for channel in ReportStudio.Channel.allCases { links[channel] = client[channel] } } }
    }

    private var clean: [ReportStudio.Channel: String] { links.mapValues { $0.trimmingCharacters(in: .whitespacesAndNewlines) } }

    private func problem() -> String? {
        if name.trimmingCharacters(in: .whitespaces).isEmpty { return "Write the business name." }
        if client?.calendarId.isEmpty != false, clean.values.allSatisfy(\.isEmpty) { return "Add at least one profile link." }
        return ReportStudio.Channel.allCases.first { !(clean[$0] ?? "").isEmpty && !$0.owns(clean[$0] ?? "") }.map { "This is not a \($0.title) link." }
    }

    private func send() async throws {
        let id = client?.id, name = name.trimmingCharacters(in: .whitespaces), links = clean
        try await person.workspace.changeReport(person.studio.plans) { studio in
            var one = studio.clients.first { $0.id == id } ?? ReportStudio.newClient(name: name)
            one.name = name
            for (channel, link) in links { one[channel] = link }
            let first = ReportStudio.Channel.allCases.lazy.map { one[$0] }.first { !$0.isEmpty }
            if !one[.instagram].isEmpty || one.handle.isEmpty { one.handle = ReportStudio.handle(one[.instagram].isEmpty ? first ?? "" : one[.instagram], name: name) }
            if let place = studio.clients.firstIndex(where: { $0.id == one.id }) { studio.clients[place] = one } else { studio.clients.append(one) }
        }
        person.tell("Saved.")
        await person.studio.remote.refresh()
    }
}

/// The name on the pages, and the sources that read the posts.
struct ReportSettingsSheet: View {
    @Environment(SignedIn.self) private var person
    @State private var draft: ReportStudio.Settings?
    @State private var keys = ""

    var body: some View {
        let model = person.studio, now = model.remote.value?.studio.settings ?? model.settings
        FormSheet(title: "Report settings", action: "Save", problem: { keyList.contains { $0.count < 20 } ? "A source key has at least 20 letters." : nil }, send: send) {
            Section("On the pages") {
                TextField(
                    "Agency name",
                    text: Binding {
                        (draft ?? now).agency
                    } set: {
                        edit(now) { $0.agency = $1 }($0)
                    })
            }
            Section {
                ForEach(ReportStudio.Channel.allCases) { channel in
                    LabeledContent(channel.title) {
                        TextField(
                            "Source",
                            text: Binding {
                                (draft ?? now)[source: channel]
                            } set: {
                                edit(now) { $0[source: channel] = $1 }($0)
                            }
                        ).multilineTextAlignment(.trailing).textInputAutocapitalization(.never).autocorrectionDisabled()
                    }
                }
                Stepper(
                    "At most \((draft ?? now).most) posts",
                    value: Binding {
                        (draft ?? now).most
                    } set: {
                        edit(now) { $0.most = $1 }($0)
                    }, in: 50 ... 1000, step: 50)
            } header: {
                Text("Where posts are read")
            } footer: {
                Text("Each reading uses credit of the source's account.")
            }
            Section {
                LabeledContent("Saved keys", value: "\(model.remote.value?.keys ?? 0)")
                TextField("New keys, one on each line", text: $keys, axis: .vertical).lineLimit(2 ... 5).textInputAutocapitalization(.never).autocorrectionDisabled()
            } header: {
                Text("Source keys")
            } footer: {
                Text("They are kept encrypted on the server. New keys replace all the saved ones.")
            }
        }
    }

    private var keyList: [String] { keys.split(whereSeparator: \.isWhitespace).map(String.init) }

    /// Changes one part of the draft, which starts as what is saved.
    private func edit<Part>(_ now: ReportStudio.Settings, _ change: @escaping (inout ReportStudio.Settings, Part) -> Void) -> (Part) -> Void {
        { part in
            var next = draft ?? now
            change(&next, part)
            draft = next
        }
    }

    private func send() async throws {
        if !keyList.isEmpty { try await person.workspace.saveSourceKeys(keyList) }
        if let draft {
            try await person.workspace.changeReport(person.studio.plans) { studio in
                (studio.settings.agency, studio.settings.most) = (draft.agency, draft.most)
                for channel in ReportStudio.Channel.allCases { studio.settings[source: channel] = draft[source: channel] }
            }
            (person.studio.settings.agency, person.studio.settings.most) = (draft.agency, draft.most)
            for channel in ReportStudio.Channel.allCases { person.studio.settings[source: channel] = draft[source: channel] }
        }
        person.tell("Saved.")
        await person.studio.remote.refresh()
    }
}
