import Charts
import SwiftUI
import WorkspaceCore

/// Which days Live Sponsor looks at.
struct SponsorDays: Hashable {
    var span: SponsorSpan? = .thisMonth
    var from = Month(of: Day(at: .now)).first
    var to = Day(at: .now)
    init() {}
    mutating func choose(_ span: SponsorSpan) { self.span = span; (from, to) = span.days(Day(at: .now)) }
    var words: String { span?.rawValue ?? "\(Clock.shortDay(from.start)) to \(Clock.shortDay(to.start))" }
}

/// The paid campaigns: what they cost and what they brought.
struct SponsorView: View {
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    @State private var days = SponsorDays()
    @State private var state: Campaign.State? = .running
    @State private var client: String?
    @State private var order = CampaignOrder.newest
    @State private var search = ""
    @State private var isChoosingDays = false
    @State private var fresh = Fresh()

    /// The server keeps an answer for ten minutes. A pull asks Meta again.
    final class Fresh { var isWanted = false; func take() -> Bool { defer { isWanted = false }; return isWanted } }

    var body: some View {
        Loaded(days, width: 900, keeps: true) {
            try await person.workspace.campaigns(from: days.from, to: days.to, fresh: fresh.take())
        } pulled: {
            fresh.isWanted = true
        } content: { page, _ in
            let clients = page.clients, chosen = clients.contains { $0.name == client } ? client : nil
            let found = page.campaigns.filter { one in
                (chosen == nil || one.client?.name == chosen)
                    && (search.isEmpty || one.name.localizedStandardContains(search) || one.client?.name.localizedStandardContains(search) == true)
            }
            let shown = order.sort(found.filter { state == nil || $0.state == state })
            if let at = page.fetched {
                TimelineView(.everyMinute) {
                    Text("\(page.stale ? "Last saved" : "Updated") \(Clock.distance(from: $0.date, to: at))").font(.small).foregroundStyle(page.stale ? Look.late : Look.faint)
                        .padding(.horizontal, 4)
                }
            }
            Choices(all: states(found), chosen: $state)
            if !shown.isEmpty { sums(CampaignSums(shown), count: shown.count) }
            if shown.isEmpty {
                Quiet(
                    icon: "megaphone",
                    title: found.isEmpty
                        ? search.isEmpty && chosen == nil ? "No campaigns in these days" : "Nothing found" : "No \((state?.words ?? "").lowercased()) campaigns in these days"
                ).padding(.top, 20)
                if !found.isEmpty { QuietButton(title: "Show all \(found.count)") { withAnimation { state = nil } }.frame(maxWidth: 220).frame(maxWidth: .infinity) }
            }
            ForEach(shown) { one in
                Button {
                    navigator.open(.campaign(id: one.id, days: days))
                } label: {
                    CampaignRow(campaign: one)
                }.buttonStyle(.press)
            }
            if shown.contains(where: { $0.budget?.isSaved == true }) {
                Text("Planned budgets are the last saved values, not checked live.").font(.small).foregroundStyle(Look.faint).padding(.horizontal, 4)
            }
        }
        .beside { page, _ in
            let clients = page.clients
            Color.clear.toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Menu("Order and client", systemImage: "line.3.horizontal.decrease") {
                        Picker("Order", selection: $order) { ForEach(CampaignOrder.allCases) { Text($0.rawValue).tag($0) } }.pickerStyle(.menu)
                        if clients.count > 1 {
                            Picker("Client", selection: $client) {
                                Text("All clients").tag(String?.none); ForEach(clients) { Text($0.name).tag(String?.some($0.name)) }
                            }.pickerStyle(.menu)
                        }
                    }
                }
            }
        }
        .safeAreaInset(edge: .top) { SponsorDaysBar(days: $days, isChoosing: $isChoosingDays) }
        .searchable(text: $search, prompt: "Campaign or client")
        .navigationTitle("Live Sponsor").navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if person.access.isAdmin { ToolbarItem(placement: .topBarTrailing) { Button("Sponsor settings", systemImage: "gearshape") { navigator.open(.sponsorSettings) } } }
        }
        .task { await person.seen(.liveSponsor) }
    }

    private func states(_ found: [Campaign]) -> [(value: Campaign.State?, title: String)] {
        [(nil, "All \(found.count)")]
            + Campaign.State.allCases.compactMap { one in
                let count = found.count { $0.state == one }
                return count > 0 || one == state || one == .running ? (one, "\(one.words) \(count)") : nil
            }
    }

    private func sums(_ sum: CampaignSums, count: Int) -> some View {
        LazyVGrid(columns: [GridItem(.adaptive(minimum: 150), spacing: 10)], spacing: 10) {
            SumCard(name: "Spent", value: sum.spend.money, words: count == 1 ? "1 campaign" : "\(count) campaigns", tint: Look.cream)
            ForEach(sum.kinds) { kind in
                SumCard(name: ResultWords.many(kind.type).capitalizedFirst, value: kind.count.plain, words: "\((kind.spend / kind.count).money) per \(ResultWords.one(kind.type))")
            }
            SumCard(name: "Times seen", value: sum.impressions.plain, words: sum.impressions > 0 ? "\((sum.spend / sum.impressions * 1000).money) per 1,000" : "")
            SumCard(
                name: "All clicks", value: sum.clicks.plain,
                words: sum.impressions > 0 ? "\((sum.clicks / sum.impressions * 100).formatted(.number.precision(.fractionLength(2))))% click rate" : "")
        }
    }
}

struct SponsorDaysBar: View {
    @Binding var days: SponsorDays
    @Binding var isChoosing: Bool

    var body: some View {
        ScrollViewReader { reader in
            ScrollView(.horizontal) {
                HStack(spacing: 6) {
                    ForEach([SponsorSpan.today, .yesterday, .thisWeek, .last7, .thisMonth, .last30, .all]) { one in
                        chip(one == .all ? "All time" : one.rawValue, isOn: days.span == one) { days.choose(one) }.id(one.rawValue)
                    }
                    chip(days.span == nil ? days.words : "Other days", isOn: days.span == nil) { isChoosing = true }.id("")
                }
                .padding(.horizontal, 16)
            }
            .scrollIndicators(.hidden).padding(.vertical, 6).sensoryFeedback(.selection, trigger: days)
            .onAppear { reader.scrollTo(days.span?.rawValue ?? "", anchor: .center) }
            .onChange(of: days) { withAnimation(.snappy(duration: 0.25)) { reader.scrollTo(days.span?.rawValue ?? "", anchor: .center) } }
        }
        .appSheet(isPresented: $isChoosing) {
            DaysSheet(range: DayRange(days.span == .all ? Month(of: days.to).first : days.from, days.to)) { range in
                days.span = nil; (days.from, days.to) = (range.from, range.to)
            }
        }
    }

    private func chip(_ title: String, isOn: Bool, _ press: @escaping () -> Void) -> some View {
        Button(title, action: press).font(.note).foregroundStyle(isOn ? Look.onCream : .white).padding(.horizontal, 14).frame(minHeight: 36).glassEffect(
            isOn ? .regular.tint(Look.cream).interactive() : .regular.interactive(), in: .capsule
        ).buttonStyle(.plain).accessibilityAddTraits(isOn ? .isSelected : [])
    }
}

private struct SumCard: View {
    var name: String
    var value: String
    var words: String
    var tint: Color = .white
    var body: some View {
        VStack(alignment: .leading, spacing: 5) {
            Text(name).font(.small).foregroundStyle(Look.quiet)
            Text(value).font(.heading).foregroundStyle(tint).monospacedDigit().lineLimit(1).minimumScaleFactor(0.6).contentTransition(.numericText())
            Text(words.isEmpty ? " " : words).font(.small).foregroundStyle(Look.faint).lineLimit(1).minimumScaleFactor(0.8)
        }
        .padding(14).frame(maxWidth: .infinity, alignment: .leading).background(Look.raised, in: .rect(cornerRadius: 18)).overlay {
            RoundedRectangle(cornerRadius: 18).strokeBorder(.white.opacity(0.09))
        }.accessibilityElement(children: .combine)
    }
}

private struct CampaignRow: View {
    var campaign: Campaign

    var body: some View {
        Panel(padding: 16, radius: 20) {
            VStack(alignment: .leading, spacing: 14) {
                HStack(spacing: 12) {
                    ClientMark(campaign: campaign, size: 44)
                    VStack(alignment: .leading, spacing: 3) {
                        Words(campaign.name).font(.strong).foregroundStyle(.white).lineLimit(2);
                        if let name = campaign.client?.name { Words(name).font(.note).foregroundStyle(Look.quiet).lineLimit(1) }
                    }
                    Spacer(minLength: 6)
                    CampaignState(campaign: campaign)
                }
                if let part = campaign.part(.now) {
                    GeometryReader { room in Capsule().fill(Look.inset).overlay(alignment: .leading) { Capsule().fill(Look.done).frame(width: room.size.width * part) } }.frame(
                        height: 4
                    ).accessibilityHidden(true)
                }
                HStack(alignment: .top, spacing: 8) {
                    number("Spent", campaign.spend.money, campaign.budget?.plannedTotal.map { "of \(Optional($0).money)" })
                    number(ResultWords.many(campaign.resultType).capitalizedFirst, campaign.results.plain, nil)
                    number("Cost each", campaign.costPerResult.money, "per \(ResultWords.one(campaign.resultType))")
                }
                if campaign.state == .error, !campaign.problem.isEmpty {
                    Label {
                        Paragraph(campaign.problem)
                    } icon: {
                        Image(systemName: "exclamationmark.triangle")
                    }.labelStyle(TightLabel()).font(.note).foregroundStyle(Look.late)
                }
            }
        }
    }

    private func number(_ name: String, _ value: String, _ words: String?) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(name).font(.small).foregroundStyle(Look.quiet).lineLimit(1)
            Text(value).font(.title).foregroundStyle(.white).monospacedDigit().lineLimit(1).minimumScaleFactor(0.7)
            if let words { Text(words).font(.small).foregroundStyle(Look.faint).lineLimit(1).minimumScaleFactor(0.8) }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

struct ClientMark: View {
    var campaign: Campaign
    var size: CGFloat
    var body: some View {
        Logo(address: campaign.client?.logo, name: campaign.client?.name ?? campaign.name, size: size * 0.72).frame(width: size, height: size).background(
            Look.inset, in: .rect(cornerRadius: size * 0.3))
    }
}

struct CampaignState: View {
    var campaign: Campaign
    var body: some View {
        let tint = campaign.state?.tint ?? Look.quiet
        VStack(alignment: .trailing, spacing: 4) {
            HStack(spacing: 6) {
                Circle().fill(tint).frame(width: 7, height: 7); Text(campaign.state?.words ?? "Unknown")
            }.font(.small).foregroundStyle(tint).lineLimit(1)
            let (words, isSoon) = time
            Text(words).font(.small).foregroundStyle(isSoon ? Look.late : Look.faint).lineLimit(1)
        }
        .fixedSize()
    }

    private var time: (String, Bool) {
        guard let end = campaign.ends else { return ("No end date", false) }
        let left = end.timeIntervalSinceNow
        if left <= 0 { return ("Ended \(Clock.shortDay(end))", false) }
        guard campaign.state == .running else { return ("Until \(Clock.shortDay(end))", false) }
        let hours = left / 3600
        return (hours < 1 ? "\(max(1, Int(left / 60))) min left" : hours < 48 ? "\(Int(hours.rounded())) h left" : "\(Int((hours / 24).rounded())) days left", hours < 24)
    }
}

extension Campaign.State {
    var tint: Color {
        switch self {
        case .running: Look.done
        case .inReview: Look.design
        case .notDelivering, .paused: Look.quiet
        case .error: Look.late
        case .finished: Look.cream
        }
    }
}

nonisolated extension Double {
    /// Cents for normal amounts, three decimals for the tiny price of one click.
    var money: String { formatted(.currency(code: "USD").locale(Locale(identifier: "en_US")).precision(.fractionLength(2 ... (self > 0 && self < 1 ? 3 : 2)))) }
    var plain: String { formatted(.number.locale(Locale(identifier: "en_US")).precision(.fractionLength(0))) }
}
nonisolated extension Double? {
    var money: String { self?.money ?? "—" }
    var plain: String { self?.plain ?? "—" }
}
nonisolated extension String { var capitalizedFirst: String { prefix(1).uppercased() + dropFirst() } }

/// One campaign in full.
struct CampaignView: View {
    var id: String
    @State var days: SponsorDays
    @Environment(SignedIn.self) private var person
    @State private var isChoosingDays = false
    @State private var fresh = SponsorView.Fresh()

    var body: some View {
        Loaded(days, keeps: true) {
            try await person.workspace.campaign(id, from: days.from, to: days.to, fresh: fresh.take())
        } pulled: {
            fresh.isWanted = true
        } content: { report, _ in
            let one = report.campaign
            HStack(spacing: 14) {
                ClientMark(campaign: one, size: 58)
                VStack(alignment: .leading, spacing: 4) {
                    Words(one.name).font(.heading); if let name = one.client?.name { Words(name).font(.note).foregroundStyle(Look.quiet) }
                }
                Spacer(minLength: 0)
                CampaignState(campaign: one)
            }
            .padding(.vertical, 4)
            if !one.problem.isEmpty { Message(text: one.problem, isProblem: true) }
            HStack(spacing: 10) {
                SumCard(name: "Spent", value: one.spend.money, words: days.span == .all ? "All time" : days.words, tint: Look.cream)
                SumCard(
                    name: ResultWords.many(one.resultType).capitalizedFirst, value: one.results.plain, words: "\(one.costPerResult.money) per \(ResultWords.one(one.resultType))")
            }
            if !report.daily.isEmpty { SpendChart(daily: report.daily) }
            facts("Numbers", numbers(one), note: "People reached is added up per day, so one person can count more than once.")
            facts("Details", details(one))
        }
        .safeAreaInset(edge: .top) { SponsorDaysBar(days: $days, isChoosing: $isChoosingDays) }
        .navigationTitle("Campaign").navigationBarTitleDisplayMode(.inline)
    }

    private func numbers(_ one: Campaign) -> [(String, String)] {
        var all = [("Times seen", one.impressions.plain), ("People reached", one.reach.plain), ("All clicks", one.clicks.plain)]
        all.append(
            ("Click rate", one.impressions.flatMap { seen in seen > 0 ? "\(((one.clicks ?? 0) / seen * 100).formatted(.number.precision(.fractionLength(2))))%" : nil } ?? "—"))
        if one.resultType != "link_clicks" { all.append(("Link clicks", one.linkClicks.plain)) }
        if one.resultType != "messages" { all.append(("Messages", one.messages.plain)) }
        return all + [("Likes, comments and views", one.engagement.plain)]
    }

    private func details(_ one: Campaign) -> [(String, String)] {
        let planned = one.budget?.plannedTotal
        let all: [(String, String?)] = [
            ("Started", one.starts.map(Clock.day)), ("Ends", one.ends.map(Clock.day)), ("Goal", one.objective.map { ResultWords.many($0).lowercased().capitalizedFirst }),
            ("Budget", one.budget.flatMap { budget in budget.amount.map { "\($0.money) \(budget.type)" } }), ("Planned total", planned?.money),
            ("Planned, not spent in these days", planned.map { max(0, $0 - (one.spend ?? 0)).money }),
            ("Budget checked", one.budget?.isSaved == true ? "Saved \(one.budget?.saved.map(Clock.shortDay) ?? "earlier"), not live" : nil),
            ("Page", one.page == "Unassigned" ? nil : one.page), ("Instagram", one.instagram), ("Business", one.business), ("Ad account", one.adAccount), ("Campaign ID", one.id)
        ]
        return all.compactMap { name, value in value.flatMap { $0.isEmpty ? nil : (name, $0) } }
    }

    private func facts(_ title: String, _ all: [(String, String)], note: String? = nil) -> some View {
        Panel(padding: 18, radius: 22) {
            VStack(alignment: .leading, spacing: 12) {
                Text(title).font(.title)
                ForEach(all, id: \.0) { name, value in
                    HStack(alignment: .firstTextBaseline) {
                        Text(name).foregroundStyle(Look.quiet); Spacer(minLength: 16); Text(value).monospacedDigit().multilineTextAlignment(.trailing).textSelection(.enabled)
                    }.font(.text)
                }
                if let note { Text(note).font(.small).foregroundStyle(Look.faint) }
            }
        }
    }
}

/// What was spent each day. A finger on it reads one day; the table under it has every number.
private struct SpendChart: View {
    var daily: [CampaignReport.Daily]
    @State private var read: Date?
    @State private var isTable = false

    var body: some View {
        let days = daily.compactMap { one in one.day.map { (day: $0, one: one) } }
        let shown = read.flatMap { date in days.min { abs($0.day.start.timeIntervalSince(date)) < abs($1.day.start.timeIntervalSince(date)) } }
        Panel(padding: 18, radius: 22) {
            VStack(alignment: .leading, spacing: 12) {
                Text("Spent per day").font(.title)
                Text(
                    shown.map { "\(Clock.shortDay($0.day.start)): \($0.one.spend.money), seen \($0.one.impressions.plain) times, \($0.one.clicks.plain) clicks" }
                        ?? "Hold a day to read it"
                ).font(.note).foregroundStyle(shown == nil ? Look.faint : .white).lineLimit(2, reservesSpace: true)
                Chart(days, id: \.day) { one in
                    BarMark(x: .value("Day", one.day.start, unit: .day), y: .value("Spent", one.one.spend ?? 0), width: .ratio(0.7)).foregroundStyle(
                        Look.cream.opacity(shown == nil || shown?.day == one.day ? 1 : 0.35)
                    ).cornerRadius(4)
                }
                .chartXSelection(value: $read)
                .chartXAxis {
                    AxisMarks(values: .automatic(desiredCount: 4)) { value in
                        AxisValueLabel { if let date = value.as(Date.self) { Text(Clock.shortDay(date)).font(.small).foregroundStyle(Look.faint) } }
                    }
                }
                .chartYAxis {
                    AxisMarks(position: .leading, values: .automatic(desiredCount: 3)) { value in
                        AxisGridLine().foregroundStyle(.white.opacity(0.08));
                        AxisValueLabel { if let amount = value.as(Double.self) { Text("$\(amount.plain)").font(.small).foregroundStyle(Look.faint) } }
                    }
                }
                .frame(height: 170).environment(\.timeZone, ErbilTime.zone).sensoryFeedback(.selection, trigger: shown?.day)
                Button(isTable ? "Hide the numbers" : "Every day in numbers", systemImage: isTable ? "chevron.up" : "chevron.down") { withAnimation(.smooth) { isTable.toggle() } }
                    .labelStyle(TightLabel()).font(.note).foregroundStyle(Look.cream)
                if isTable {
                    ScrollView(.horizontal) {
                        Grid(alignment: .trailing, horizontalSpacing: 18, verticalSpacing: 9) {
                            GridRow {
                                Text("Day").gridColumnAlignment(.leading); Text("Spent"); Text("Seen"); Text("Clicks"); Text("Link clicks")
                            }.foregroundStyle(Look.quiet)
                            ForEach(days, id: \.day) { one in
                                GridRow {
                                    Text(Clock.shortDay(one.day.start)); Text(one.one.spend.money); Text(one.one.impressions.plain); Text(one.one.clicks.plain);
                                    Text(one.one.linkClicks.plain)
                                }
                            }
                        }
                        .font(.note).monospacedDigit()
                    }
                    .scrollBounceBehavior(.basedOnSize, axes: .horizontal)
                    Text("Daily numbers are saved now and then, so they can be a little behind the totals.").font(.small).foregroundStyle(Look.faint)
                }
            }
        }
    }
}

/// The connection to Meta and which pages a client sees. For administrators.
struct SponsorSettingsView: View {
    @Environment(SignedIn.self) private var person
    @State private var address: String?
    @State private var key = ""
    @State private var isBusy = false
    @State private var check: SponsorCheck?
    @State private var problem: String?
    @State private var opened: SponsorClient?

    var body: some View {
        Loaded {
            async let settings = person.workspace.sponsorSettings(); async let clients = person.workspace.sponsorClients(); return try await (settings: settings, clients: clients)
        } content: { page, remote in
            Panel(padding: 18, radius: 22) {
                VStack(alignment: .leading, spacing: 16) {
                    Text("Meta Ads connection").font(.title)
                    if let problem { Message(text: problem, isProblem: true) }
                    Field(label: "Address") {
                        TextField(
                            "https://",
                            text: Binding {
                                address ?? page.settings.address
                            } set: {
                                address = $0; check = nil
                            }
                        ).keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
                    }
                    Field(label: page.settings.hasKey ? "New key. Leave it empty to keep the saved one." : "Key") { SecretInput(text: $key) }
                    if let check {
                        Inset {
                            Text(check.connected ? "Connected" : "The connection failed").font(.strong).foregroundStyle(check.connected ? Look.done : Look.late)
                            ForEach(check.results) { step in
                                HStack {
                                    Image(systemName: step.passed ? "checkmark" : "xmark").foregroundStyle(step.passed ? Look.done : Look.late); Text(step.step.capitalizedFirst);
                                    Spacer(); if let count = step.count { Text("\(count)") }
                                }.font(.note); if let error = step.error { Text(error).font(.small).foregroundStyle(Look.late) }
                            }
                        }
                    }
                    HStack(spacing: 10) {
                        QuietButton(title: "Test") { run { check = try await person.workspace.checkSponsor() } }.disabled(!page.settings.hasKey || !key.isEmpty || isBusy)
                        MainButton(title: "Save", isBusy: isBusy) {
                            run {
                                try await person.workspace.saveSponsorSettings(address: address ?? page.settings.address, key: key); key = ""; check = nil; person.tell("Saved.");
                                remote.refreshSoon()
                            }
                        }
                    }
                }
            }
            SectionTitle(text: "Client pages", count: page.clients.count).padding(.top, 10)
            Text("Choose which pages each client sees in Live Sponsor.").font(.note).foregroundStyle(Look.quiet).padding(.horizontal, 4)
            if page.clients.isEmpty { Quiet(icon: "person", title: "No client accounts yet") }
            ForEach(page.clients) { one in
                Button {
                    opened = one
                } label: {
                    Panel(padding: 14, radius: 18) {
                        HStack(spacing: 12) {
                            Logo(address: one.logo ?? one.avatar, name: one.clientName ?? one.name, size: 40);
                            VStack(alignment: .leading, spacing: 3) {
                                Words(one.clientName ?? one.name).font(.strong).foregroundStyle(.white); Text(one.email).font(.note).foregroundStyle(Look.quiet).lineLimit(1)
                            }; Spacer(); Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Look.faint)
                        }
                    }
                }
                .buttonStyle(.press)
            }
        }
        .navigationTitle("Sponsor settings").navigationBarTitleDisplayMode(.inline)
        .appSheet(item: $opened) { SponsorPagesSheet(client: $0) }
    }

    private func run(_ work: @escaping () async throws -> Void) {
        (isBusy, problem) = (true, nil)
        Task {
            do { try await work() } catch { problem = error.localizedDescription }
            isBusy = false
        }
    }
}

private struct SponsorPagesSheet: View {
    var client: SponsorClient
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var pages: [SponsorPages.Page]?
    @State private var selected: Set<String> = []
    @State private var search = ""
    @State private var problem: String?
    @State private var isBusy = false

    var body: some View {
        NavigationStack {
            List {
                if let problem { Label(problem, systemImage: "exclamationmark.circle").foregroundStyle(Look.late) }
                if pages == nil, problem == nil { ProgressView().frame(maxWidth: .infinity) }
                Section {
                    ForEach((pages ?? []).filter { search.isEmpty || $0.name.localizedStandardContains(search) || $0.instagram?.localizedStandardContains(search) == true }) {
                        page in
                        let isOn = selected.contains(page.id)
                        Button {
                            selected.formSymmetricDifference([page.id])
                        } label: {
                            HStack {
                                VStack(alignment: .leading, spacing: 2) {
                                    Words(page.name.ifEmpty(page.instagram ?? "Page")).foregroundStyle(.white);
                                    if let instagram = page.instagram { Text(instagram).font(.small).foregroundStyle(Look.quiet) }
                                }; Spacer(); Image(systemName: isOn ? "checkmark.circle.fill" : "circle").font(.system(size: 21)).foregroundStyle(isOn ? Look.cream : Look.faint)
                            }
                        }.accessibilityAddTraits(isOn ? .isSelected : [])
                    }
                } footer: {
                    if pages != nil { Text(selected.isEmpty ? "This client sees no campaigns until a page is chosen." : "\(selected.count) pages chosen") }
                }
            }
            .font(.text).searchable(text: $search, placement: .navigationBarDrawer(displayMode: .always), prompt: "Page or Instagram").navigationTitle(client.clientName ?? client.name).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark", role: .cancel) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    if isBusy { ProgressView() } else { Button("Save", systemImage: "checkmark", role: .confirm, action: save).disabled(pages == nil) }
                }
            }
        }
        .task {
            do { let answer = try await person.workspace.sponsorPages(of: client.id); (pages, selected) = (answer.pages.filter { !$0.id.isEmpty }, Set(answer.selected)) } catch {
                problem = error.localizedDescription
            }
        }
    }

    private func save() {
        isBusy = true
        Task {
            do { try await person.workspace.saveSponsorPages(selected.sorted(), of: client.id); person.tell("Saved."); dismiss() } catch { problem = error.localizedDescription }
            isBusy = false
        }
    }
}
