import QuickLook
import SwiftUI
import UniformTypeIdentifiers
import WorkspaceCore

/// Administrators have the whole tool. Everybody else reads the published posts of their own clients.
struct MonthlyReportView: View {
    @Environment(SignedIn.self) private var person
    var body: some View { if person.access.isAdmin { StudioView() } else { PublishedReportsView() } }
}

extension ReportStudio.Channel {
    var icon: String {
        switch self {
        case .instagram: "camera";
        case .tiktok: "music.note";
        case .facebook: "f.cursive"
        }
    }
}

/// The month between two arrows.
struct MonthStepper: View {
    var title: String
    var step: (Int) -> Void
    var body: some View {
        HStack {
            Button("Before", systemImage: "chevron.left") { step(-1) }
            Spacer()
            Text(title).font(.strong).lineLimit(1).minimumScaleFactor(0.7).contentTransition(.numericText())
            Spacer()
            Button("Next", systemImage: "chevron.right") { step(1) }
        }
        .labelStyle(.iconOnly).font(.system(size: 15, weight: .semibold)).buttonStyle(.glass).buttonBorderShape(.circle).sensoryFeedback(.selection, trigger: title)
    }
}

// MARK: Reading

private struct PublishedReportsView: View {
    @Environment(SignedIn.self) private var person
    @State private var id: String?
    @State private var month = Month.now

    var body: some View {
        Loaded(areas: ["report", "clients"]) {
            try await person.workspace.publishedReports(person.access)
        } content: { reports, _ in
            if let report = reports.first(where: { $0.id == id }) ?? reports.first {
                let posts = report.posts(in: month), reels = posts.count { $0.isReel }
                if reports.count > 1 { picker(reports, report) } else { Words(report.name).font(.heading).padding(.horizontal, 4) }
                MonthStepper(title: Clock.month(month.first.start)) { step in withAnimation(.smooth) { month = month.adding(step) } }
                HStack(spacing: 10) {
                    Figure(name: "Published posts", value: "\(posts.count)", tint: Look.cream); Figure(name: "Reels", value: "\(reels)", tint: Look.reel);
                    Figure(name: "Other posts", value: "\(posts.count - reels)", tint: Look.design)
                }
                if posts.isEmpty { Quiet(icon: "square.stack", title: "Nothing published in this month").padding(.top, 20) }
                ForEach(Array(posts.enumerated()), id: \.offset) { _, post in row(post) }
                if !posts.isEmpty, person.access.can("workspace-reports-export"),
                    let file = Paper.file(Data(PublishedReport.table(posts).utf8), named: "monthly-report-\(month.text).csv")
                {
                    ShareLink(item: file) { Label("Share as a table", systemImage: "square.and.arrow.up").font(.strong).frame(maxWidth: .infinity, minHeight: 30) }.buttonStyle(
                        .glass
                    ).controlSize(.large).padding(.top, 8)
                }
            } else {
                Quiet(icon: "chart.bar", title: "No report yet", words: "No reports are linked to your clients yet. Ask your admin to link them.").padding(.top, 60)
            }
        }
        .navigationTitle("Monthly Report").navigationBarTitleDisplayMode(.inline)
        .task { await person.seen(.monthlyReport) }
    }

    private func picker(_ reports: [PublishedReport], _ report: PublishedReport) -> some View {
        Menu {
            Picker(
                "Client",
                selection: Binding {
                    report.id
                } set: {
                    id = $0
                }
            ) { ForEach(reports) { Text($0.name).tag($0.id) } }
        } label: {
            HStack {
                Words(report.name).font(.strong); Spacer(); Image(systemName: "chevron.up.chevron.down").font(.system(size: 13)).foregroundStyle(Look.quiet)
            }
            .foregroundStyle(.white).padding(.horizontal, 16).frame(minHeight: 50).background(Look.raised, in: .capsule).overlay { Capsule().strokeBorder(Look.line) }
        }
    }

    private func row(_ post: PublishedReport.Post) -> some View {
        Link(destination: post.url.flatMap { URL(string: $0) } ?? AppModel.site) {
            Panel(padding: 14, radius: 18) {
                HStack(spacing: 12) {
                    Image(systemName: post.isReel ? "movieclapper" : "photo").foregroundStyle(post.isReel ? Look.reel : Look.design).frame(width: 40, height: 40).background(
                        Look.inset, in: .rect(cornerRadius: 12))
                    VStack(alignment: .leading, spacing: 3) {
                        Text(post.type ?? "Post").font(.strong).foregroundStyle(.white); Text(post.channel?.title ?? post.platform ?? "").font(.note).foregroundStyle(Look.quiet)
                    }
                    Spacer()
                    if let day = post.day { Text(Clock.shortDay(day.start)).font(.note).foregroundStyle(Look.quiet) }
                    Image(systemName: "arrow.up.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Look.faint)
                }
            }
        }
        .disabled(post.url.flatMap { URL(string: $0) } == nil).buttonStyle(.press)
    }
}

// MARK: The whole tool

private struct StudioView: View {
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    @State private var isChoosing = false
    @State private var isPicking = false
    @State private var isAdding = false
    @State private var isImporting = false
    @State private var isSettings = false
    @State private var imported: ReportStudio?

    var body: some View {
        let model = person.studio
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 12) {
                if let studio = model.studio {
                    if let problem = model.remote.error { OldNews(problem: problem) }
                    PeriodPanel(model: model, isChoosing: $isChoosing)
                    totals(model, studio)
                    if let reading = model.reading {
                        ReadingPanel(reading: reading, stop: model.stop)
                    } else {
                        HStack(spacing: 10) {
                            QuietButton(title: "Read new posts", icon: "arrow.trianglehead.2.clockwise") { model.read(model.selected) }
                            ReportButton(clients: model.selected)
                        }
                        .disabled(model.selected.isEmpty)
                    }
                    HStack {
                        SectionTitle(text: "Clients", count: model.clients.count)
                        Spacer()
                        Button(isPicking ? "Done" : "Choose") { withAnimation(.snappy) { isPicking.toggle() } }.font(.strong).foregroundStyle(Look.cream)
                    }
                    .padding(.top, 10)
                    if isPicking {
                        HStack(spacing: 10) {
                            QuietButton(title: "All") { model.chosen = nil }; QuietButton(title: "None") { model.chosen = [] }
                        }
                    }
                    if model.clients.isEmpty { Quiet(icon: "person.2", title: "No clients yet") }
                    ForEach(model.clients) { client in
                        Button {
                            if isPicking { toggle(client, model) } else { navigator.open(.reportClient(id: client.id)) }
                        } label: {
                            row(client, studio, isOn: isPicking ? model.chosen?.contains(client.id) ?? true : nil)
                        }.buttonStyle(.press)
                    }
                } else if let problem = model.remote.error {
                    Quiet(icon: "wifi.slash", title: "This could not be loaded", words: problem, retry: model.remote.refreshSoon)
                } else {
                    ProgressView().controlSize(.large).frame(maxWidth: .infinity, minHeight: 260)
                }
            }
            .padding(.horizontal, 16).padding(.vertical, 8).frame(maxWidth: 760).frame(maxWidth: .infinity)
        }
        .refreshable { await model.remote.refresh() }
        .task(id: person.moves(of: ["report", "clients"])) { if model.reading == nil { await model.remote.refresh() } }
        .task { await person.seen(.monthlyReport) }
        .navigationTitle("Monthly Report").navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Menu("More", systemImage: "ellipsis") {
                    Button("Add a client", systemImage: "plus") { isAdding = true }
                    Button("Report settings", systemImage: "gearshape") { isSettings = true }
                    if let studio = model.remote.value?.studio, let file = Paper.file(studio.file, named: "viola-report-\(Day(at: .now)).json") {
                        ShareLink(item: file) { Label("Save a copy", systemImage: "square.and.arrow.up") }
                    }
                    Button("Load a copy", systemImage: "square.and.arrow.down") { isImporting = true }
                }
                .disabled(model.studio == nil)
            }
        }
        .sheet(isPresented: $isChoosing) {
            DaysSheet(range: DayRange(model.settings.from ?? Month.now.first, model.settings.to ?? Day(at: .now))) { model.settings.choose(from: $0.from, to: $0.to) }
        }
        .sheet(isPresented: $isAdding) { ReportClientSheet(client: nil) }
        .sheet(isPresented: $isSettings) { ReportSettingsSheet() }
        .fileImporter(isPresented: $isImporting, allowedContentTypes: [.json]) { result in
            guard case .success(let file) = result else { return }
            let isOpen = file.startAccessingSecurityScopedResource()
            defer { if isOpen { file.stopAccessingSecurityScopedResource() } }
            if let data = try? Data(contentsOf: file), let studio = ReportStudio(file: data) {
                imported = studio
            } else {
                person.tell("This file is not a saved report.", isProblem: true)
            }
        }
        .confirmationDialog(
            "Replace the whole report?",
            isPresented: Binding {
                imported != nil
            } set: {
                if !$0 { imported = nil }
            }, titleVisibility: .visible, presenting: imported
        ) { studio in
            Button("Replace it", role: .destructive) {
                Task {
                    await person.change("The report is replaced.") { try await person.workspace.replaceReport(studio) }; await model.remote.refresh()
                }
            }
        } message: { studio in
            Text("Every client and post in it is replaced by the \(studio.clients.count) clients of this file, for everyone.")
        }
    }

    private func toggle(_ client: ReportStudio.Client, _ model: StudioModel) {
        var all = model.chosen ?? Set(model.clients.map(\.id))
        all.formSymmetricDifference([client.id])
        model.chosen = all.count == model.clients.count ? nil : all
    }

    private func totals(_ model: StudioModel, _ studio: ReportStudio) -> some View {
        let posts = model.selected.flatMap(studio.posts), reels = posts.count { $0.kind == .reel }
        return HStack(spacing: 10) {
            Figure(name: "Designs", value: "\(posts.count - reels)", tint: Look.design); Figure(name: "Reels", value: "\(reels)", tint: Look.reel);
            Figure(name: "Total posted", value: "\(posts.count)", tint: Look.cream)
        }
    }

    private func row(_ client: ReportStudio.Client, _ studio: ReportStudio, isOn: Bool?) -> some View {
        Panel(padding: 14, radius: 18) {
            HStack(spacing: 12) {
                if let isOn { Image(systemName: isOn ? "checkmark.circle.fill" : "circle").font(.system(size: 22)).foregroundStyle(isOn ? Look.cream : Look.faint) }
                ReportLogo(client: client, size: 44)
                VStack(alignment: .leading, spacing: 4) {
                    Words(client.name).font(.strong).foregroundStyle(.white).lineLimit(1)
                    HStack(spacing: 6) {
                        ForEach(ReportStudio.Channel.allCases.filter { !client[$0].isEmpty }) { Image(systemName: $0.icon).font(.system(size: 11)) }
                        Text(client.problem.map { _ in "Could not be read" } ?? client.fetched.map { "Read \(Clock.shortDay($0))" } ?? "Not read yet").foregroundStyle(
                            client.problem == nil ? Look.quiet : Look.late)
                    }
                    .font(.note).foregroundStyle(Look.quiet).lineLimit(1)
                }
                Spacer(minLength: 6)
                let count = studio.posts(of: client).count
                VStack(spacing: 1) {
                    Text("\(count)").font(.title).foregroundStyle(count > 0 ? .white : Look.faint).monospacedDigit();
                    Text(count == 1 ? "post" : "posts").font(.small).foregroundStyle(Look.faint)
                }
            }
        }
        .accessibilityElement(children: .combine).accessibilityAddTraits(isOn == true ? .isSelected : [])
    }
}

struct ReportLogo: View {
    var client: ReportStudio.Client
    var size: CGFloat
    @Environment(SignedIn.self) private var person
    @State private var picture: UIImage?

    var body: some View {
        ZStack {
            if let picture {
                Image(uiImage: picture).resizable().scaledToFit().clipShape(.rect(cornerRadius: size * 0.2)).padding(size * 0.1)
            } else {
                Text(client.name.initials).font(.system(size: size * 0.34, weight: .semibold)).foregroundStyle(Look.cream)
            }
        }
        .frame(width: size, height: size).background(Look.inset, in: .rect(cornerRadius: size * 0.3)).accessibilityHidden(true)
        .task(id: client.id) {
            picture = await Pictures.shared.picture(person.logo(ofReport: client), side: size * 3)
            if picture == nil, ReportStudio.Channel.instagram.owns(client[.instagram]) {
                picture = await Pictures.shared.picture(person.workspace.profilePicture(client[.instagram]).absoluteString, side: size * 3)
            }
        }
    }
}

extension SignedIn {
    func logo(ofReport client: ReportStudio.Client) -> String? { clients.page.value?.clients.first { String($0.id) == client.calendarId }?.logoUrl }
}

/// Monthly or weekly, which days, and which channels.
private struct PeriodPanel: View {
    var model: StudioModel
    @Binding var isChoosing: Bool

    var body: some View {
        @Bindable var model = model
        Panel(padding: 16, radius: 22) {
            VStack(spacing: 14) {
                Picker(
                    "Report",
                    selection: Binding {
                        model.settings.isWeekly
                    } set: { weekly in
                        model.settings.isWeekly = weekly
                        if weekly { model.settings.choose(weekOf: Day(at: .now)) } else { model.settings.choose(month: Month(of: model.settings.from ?? Day(at: .now))) }
                    }
                ) {
                    Text("Monthly").tag(false); Text("Weekly").tag(true)
                }.pickerStyle(.segmented)
                MonthStepper(title: model.settings.isWeekly ? model.settings.range : model.settings.period) { step in
                    let day = model.settings.from ?? Day(at: .now)
                    withAnimation(.smooth) {
                        if model.settings.isWeekly { model.settings.choose(weekOf: day.adding(days: step * 7)) } else { model.settings.choose(month: Month(of: day).adding(step)) }
                    }
                }
                if !model.settings.isWeekly {
                    HStack(spacing: 8) {
                        chip("This month") { model.settings.choose(month: .now) }
                        chip("All dates") { model.settings.choose(from: nil, to: nil) }
                        chip("Choose days") { isChoosing = true }
                    }
                }
                HStack(spacing: 8) {
                    ForEach(ReportStudio.Channel.allCases) { channel in
                        let isOn = model.settings.channels.contains(channel)
                        Button {
                            model.settings.channels = ReportStudio.Channel.allCases.filter { ($0 == channel) != model.settings.channels.contains($0) }
                        } label: {
                            Label(channel.title, systemImage: channel.icon).labelStyle(TightLabel()).font(.note).lineLimit(1).minimumScaleFactor(0.8).foregroundStyle(
                                isOn ? Look.cream : Look.faint
                            ).frame(maxWidth: .infinity, minHeight: 40)
                                .background(isOn ? Look.cream.opacity(0.12) : Look.inset, in: .rect(cornerRadius: 12)).overlay {
                                    RoundedRectangle(cornerRadius: 12).strokeBorder(isOn ? Look.cream.opacity(0.4) : .clear)
                                }
                        }
                        .buttonStyle(.press).accessibilityAddTraits(isOn ? .isSelected : [])
                    }
                }
            }
        }
        .sensoryFeedback(.selection, trigger: model.settings)
    }

    private func chip(_ title: String, _ press: @escaping () -> Void) -> some View {
        Button {
            withAnimation(.smooth, press)
        } label: {
            Text(title).font(.note).lineLimit(1).minimumScaleFactor(0.8).foregroundStyle(.white).frame(maxWidth: .infinity, minHeight: 36).background(Look.inset, in: .capsule)
        }.buttonStyle(.press)
    }
}

private struct ReadingPanel: View {
    var reading: StudioModel.Reading
    var stop: () -> Void
    var body: some View {
        Panel(padding: 16, radius: 20) {
            HStack(spacing: 14) {
                Ring(part: Double(reading.done) / Double(max(1, reading.total)), color: Look.cream, width: 5) { ProgressView() }.frame(width: 46, height: 46)
                VStack(alignment: .leading, spacing: 3) {
                    Text(reading.isStopping ? "Stopping" : "Reading \(reading.name)").font(.strong).lineLimit(1)
                    Text(reading.total == 1 ? "New posts from the channels" : "\(reading.done) of \(reading.total) done").font(.note).foregroundStyle(Look.quiet)
                }
                Spacer(minLength: 6)
                Button("Stop", action: stop).font(.strong).foregroundStyle(Look.late).disabled(reading.isStopping)
            }
        }
    }
}

/// Makes the PDF and opens it, to look at, print or share.
struct ReportButton: View {
    var clients: [ReportStudio.Client]
    @Environment(SignedIn.self) private var person
    @State private var part: Double?
    @State private var file: URL?
    @State private var work: Task<Void, Never>?

    var body: some View {
        Button {
            if part == nil { make() } else { work?.cancel(); part = nil }
        } label: {
            HStack(spacing: 8) {
                if let part {
                    ProgressView(value: part).progressViewStyle(.circular).tint(Look.onCream); Text("Cancel")
                } else {
                    Image(systemName: "doc.richtext"); Text("Make the PDF")
                }
            }
            .font(.strong).foregroundStyle(Look.onCream).frame(maxWidth: .infinity, minHeight: 30)
        }
        .buttonStyle(.glassProminent).buttonBorderShape(.capsule).controlSize(.large).tint(Look.cream).quickLookPreview($file).sensoryFeedback(.success, trigger: file) {
            $1 != nil
        }
        .onDisappear { work?.cancel() }
    }

    private func make() {
        guard let studio = person.studio.studio else { return }
        part = 0
        work = Task {
            let logos = Dictionary(clients.map { ($0.calendarId, person.logo(ofReport: $0) ?? "") }) { first, _ in first }
            let made = await ReportPaper.make(clients, studio, plans: person.studio.plans, logos: logos, workspace: person.workspace) { part = $0 }
            guard !Task.isCancelled else { return }
            part = nil
            if let made { file = made } else { person.tell("The PDF could not be made. Try again.", isProblem: true) }
        }
    }
}
