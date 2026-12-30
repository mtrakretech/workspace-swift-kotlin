import SwiftUI
import WorkspaceCore

struct ClientProductionView: View {
    var id: Int
    var month: String?
    @Environment(SignedIn.self) private var person
    @State private var model: ClientProduction?
    @State private var isAsking = false
    @State private var goTo: Int?
    @State private var marked: String?
    @State private var isPast = false

    var body: some View {
        ScrollViewReader { reader in
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 12) {
                    if let model, let page = model.month {
                        if let problem = model.error { OldNews(problem: problem) }
                        ClientHeading(page: page) { months in Task { await model.step(months) } }
                        if !page.waiting.isEmpty {
                            WaitingPlaces(places: page.waiting) { place in
                                Task {
                                    await model.open(place.month, page: place.page)
                                    goTo = place.position
                                }
                            }
                        }
                        if page.rows.isEmpty { Quiet(icon: "movieclapper", title: "No videos are planned", words: "A client's package, or an extra video, brings rows here.") }
                        ForEach(groups(page), id: \.month) { group in
                            // The page is one month, so only a video that was filmed in another one needs a word above it.
                            if let month = group.month, month.text != page.month {
                                Text(Clock.month(month.first.start)).font(.small).foregroundStyle(Look.quiet).padding(.leading, 4).padding(.top, 6).accessibilityAddTraits(
                                    .isHeader)
                            }
                            ForEach(group.rows) { row in
                                if let editor = model.editor(row) {
                                    let key = "\(page.month)-\(row.position)"
                                    ProductionRowCard(editor: editor, canFill: page.canFill, isMarked: marked == key).id(key)
                                }
                            }
                        }
                        if page.pageCount > 1 { pages(page, model) }
                    } else if let problem = model?.error {
                        Quiet(icon: "wifi.slash", title: "This client could not be loaded", words: problem) { Task { await model?.refresh() } }
                    } else {
                        ProgressView().controlSize(.large).frame(maxWidth: .infinity, minHeight: 240)
                    }
                }
                .padding(.horizontal, 14).padding(.vertical, 8).frame(maxWidth: 760).frame(maxWidth: .infinity)
            }
            .scrollDismissesKeyboard(.interactively)
            .refreshable { await model?.refresh() }
            .onChange(of: goTo) {
                guard let place = goTo, let page = model?.month else { return }
                goTo = nil
                let key = "\(page.month)-\(place)"
                Task {
                    // The new rows are laid out first.
                    try? await Task.sleep(for: .milliseconds(80))
                    withAnimation(.smooth) { reader.scrollTo(key, anchor: .center) }
                    marked = key
                    try? await Task.sleep(for: .seconds(1.8))
                    if marked == key { marked = nil }
                }
            }
        }
        .onScrollGeometryChange(for: Bool.self) {
            $0.contentOffset.y + $0.contentInsets.top > 70
        } action: {
            isPast = $1
        }
        .navigationTitle(model?.month?.client.name ?? "").navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if let page = model?.month {
                // The first card says whose page this is, and the bar once that is scrolled away.
                ToolbarItem(placement: .principal) {
                    HStack(spacing: 8) {
                        Logo(address: page.client.logoUrl, name: page.client.name, size: 28).accessibilityHidden(true)
                        Words(page.client.name).font(.title).lineLimit(1)
                    }
                    .opacity(isPast ? 1 : 0).animation(.smooth(duration: 0.2), value: isPast).accessibilityHidden(!isPast)
                }
                if page.canFill { ToolbarItem(placement: .topBarTrailing) { Button("Add an extra video", systemImage: "plus") { isAsking = true } } }
            }
        }
        .alert("Add an extra video?", isPresented: $isAsking, presenting: model?.month) { _ in
            Button("Add extra video") { Task { goTo = await model?.addExtra() } }
            Button("Cancel", role: .cancel) {}
        } message: { page in
            Text(
                "It is counted beyond the \(page.client.monthlyReels) videos of the package, in \(Month(page.month).map { Clock.month($0.first.start) } ?? page.month). The package stays the same."
            )
        }
        .task {
            let opened = model ?? person.production.client(id, month: month)
            model = opened
            if let aim = person.production.takeAim(id) {
                await opened.open(aim.month, page: (aim.position + 19) / 20)
                goTo = aim.position
            } else {
                await opened.refresh()
            }
        }
    }

    /// The rows stand under the month they were filmed in, the newest first. Those without a day come last.
    private func groups(_ page: ProductionMonth) -> [(month: Month?, rows: [ProductionRow])] {
        Dictionary(grouping: page.rows) { $0.day.map(Month.init(of:)) }.map { (month: $0.key, rows: $0.value) }
            .sorted { left, right in left.month.map { one in right.month.map { one.first > $0.first } ?? true } ?? false }
    }

    private func pages(_ page: ProductionMonth, _ model: ClientProduction) -> some View {
        HStack(spacing: 12) {
            if page.page > 1 { Button("Previous rows") { Task { await model.open(page.month, page: page.page - 1) } } }
            Text("Page \(page.page) of \(page.pageCount)").foregroundStyle(Look.quiet).monospacedDigit()
            if page.page < page.pageCount { Button("Next rows") { Task { await model.open(page.month, page: page.page + 1) } } }
        }
        .font(.strong).buttonStyle(.glass).buttonBorderShape(.capsule).controlSize(.large).frame(maxWidth: .infinity).padding(.top, 12)
    }
}

/// The client on a card of its own, with the month and how much of it is posted.
private struct ClientHeading: View {
    var page: ProductionMonth
    var step: (Int) -> Void

    var body: some View {
        let done = page.allXams.count { $0.month == page.month && !$0.archived && $0.has(.posted) }
        VStack(alignment: .leading, spacing: 16) {
            HStack(spacing: 16) {
                Logo(address: page.client.logoUrl, name: page.client.name, size: 64).accessibilityHidden(true)
                Paragraph(page.client.name).font(.viola(20, .bold, .title3)).lineLimit(3).accessibilityAddTraits(.isHeader)
            }
            HStack {
                Button("Month before", systemImage: "chevron.left") { step(-1) }
                Spacer()
                VStack(spacing: 2) {
                    Text(Month(page.month).map { Clock.month($0.first.start) } ?? page.month).font(.title).contentTransition(.numericText())
                    Text("\(done) of \(page.rowCount) finished" + (page.extraCount > 0 ? ", \(page.extraCount) extra" : "")).font(.small).foregroundStyle(Look.quiet)
                }
                Spacer()
                Button("Next month", systemImage: "chevron.right") { step(1) }
            }
            .labelStyle(.iconOnly).buttonStyle(.glass).buttonBorderShape(.circle).controlSize(.large)
            ProgressView(value: page.rowCount == 0 ? 0 : min(1, Double(done) / Double(page.rowCount))).tint(VideoStep.posted.color).animation(.smooth, value: done)
        }
        .padding(.horizontal, 20).padding(.vertical, 16).frame(maxWidth: .infinity, alignment: .leading)
        .background(
            LinearGradient(colors: [.white.opacity(0.05), Color(hex: 0x181818).opacity(0.6)], startPoint: .topLeading, endPoint: .bottomTrailing), in: .rect(cornerRadius: 22)
        )
        .overlay { RoundedRectangle(cornerRadius: 22).strokeBorder(.white.opacity(0.08)) }
        if !page.canFill { Text("You can look here. An administrator can let you fill the rows.").font(.small).foregroundStyle(Look.quiet).padding(.horizontal, 4) }
    }
}

/// Every video of this client that is not posted yet, from all months. A press goes to its row.
private struct WaitingPlaces: View {
    var places: [ProductionMonth.Place]
    var open: (ProductionMonth.Place) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("Not posted yet").font(.viola(15, .semibold, .subheadline))
                Spacer(minLength: 8)
                Text("\(places.count)").font(.viola(12, .bold, .caption1)).monospacedDigit().foregroundStyle(Color(hex: 0xFFB2BE)).padding(.horizontal, 6).frame(
                    minWidth: 28, minHeight: 28
                )
                .background(Color(hex: 0x49232C), in: .capsule).overlay { Capsule().strokeBorder(Color(hex: 0xFD8297).opacity(0.27)) }
            }
            .padding(.horizontal, 14).accessibilityElement(children: .combine).accessibilityAddTraits(.isHeader)
            ScrollView(.horizontal) {
                LazyHStack(spacing: 8) {
                    ForEach(places) { place in
                        Button {
                            open(place)
                        } label: {
                            VStack(alignment: .leading, spacing: 4) {
                                Paragraph(place.recordingName).font(.viola(14, .semibold, .subheadline)).lineLimit(1)
                                Text(place.day.map { Clock.shortDay($0.start) } ?? "No recording date").font(.small).foregroundStyle(Look.quiet)
                                Steps(video: place).padding(.top, 6)
                            }
                            .foregroundStyle(.white).padding(12).frame(width: 176).background(Color(hex: 0x303030), in: .rect(cornerRadius: 14))
                            .overlay { RoundedRectangle(cornerRadius: 14).strokeBorder(.white.opacity(0.09)) }.contentShape(.rect(cornerRadius: 14))
                        }
                        .buttonStyle(.press)
                    }
                }
                .padding(.horizontal, 14)
            }
            .scrollIndicators(.hidden)
        }
        .padding(.vertical, 14).background(Color(hex: 0x242424), in: .rect(cornerRadius: 22)).overlay { RoundedRectangle(cornerRadius: 22).strokeBorder(.white.opacity(0.125)) }
    }
}
