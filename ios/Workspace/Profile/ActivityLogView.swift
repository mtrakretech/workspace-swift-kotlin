import QuickLook
import SwiftUI
import WorkspaceCore

/// Who did what, for two months. A manager and an administrator can look at everybody.
struct ActivityLogView: View {
    @Environment(SignedIn.self) private var person
    @State private var book: ActivityBook?
    @State private var filter = ActivityFilter()
    @State private var entries: [ActivityEntry] = []
    @State private var hasMore = false
    @State private var isLoading = true
    @State private var isLoadingMore = false
    @State private var problem: String?
    @State private var opened: ActivityEntry?

    var body: some View {
        ScrollView {
            LazyVStack(spacing: 10) {
                if let book, book.users.count > 1 || book.categories.count > 1 { filters(book) }
                if let problem {
                    if entries.isEmpty {
                        Quiet(icon: "wifi.slash", title: "The log could not be loaded", words: problem) { Task { await load() } }
                    } else {
                        OldNews(problem: problem)
                    }
                }
                if isLoading, entries.isEmpty {
                    ProgressView().controlSize(.large).frame(minHeight: 260)
                } else if entries.isEmpty, problem == nil {
                    Quiet(icon: "waveform.path.ecg", title: "No matching activity", words: "New events appear here by themselves.").padding(.top, 40)
                }
                ForEach(days, id: \.day) { day, list in
                    Text(Self.name(of: day)).font(.strong).foregroundStyle(Look.quiet).frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 4).padding(.top, 10)
                    ForEach(list) { one in
                        Button {
                            opened = one
                        } label: {
                            EntryRow(one: one)
                        }.buttonStyle(.press)
                    }
                }
                if hasMore { ProgressView().frame(height: 60).onAppear { Task { await loadMore() } } }
            }
            .padding(.horizontal, 16).padding(.vertical, 8).frame(maxWidth: 760).frame(maxWidth: .infinity)
        }
        .refreshable { await load() }
        .searchable(text: $filter.search, prompt: "Person, client, action")
        .navigationTitle("Activity log").navigationBarTitleDisplayMode(.inline)
        .appSheet(item: $opened) { EntrySheet(one: $0) }
        .task {
            guard book == nil else { return }
            book = try? await person.workspace.activityBook()
        }
        .task(id: filter) {
            if !filter.search.isEmpty { try? await Task.sleep(for: .milliseconds(350)) }
            // New entries appear by themselves while the log is open.
            while !Task.isCancelled {
                await load()
                try? await Task.sleep(for: .seconds(8))
            }
        }
    }

    private var days: [(day: Day, list: [ActivityEntry])] {
        let groups = Dictionary(grouping: entries) { Day(at: $0.at) }
        return groups.keys.sorted(by: >).map { ($0, groups[$0] ?? []) }
    }

    static func name(of day: Day) -> String {
        let today = Day(at: .now)
        return day == today ? "Today" : day == today.adding(days: -1) ? "Yesterday" : Clock.day(day.start)
    }

    private func filters(_ book: ActivityBook) -> some View {
        HStack(spacing: 8) {
            if book.users.count > 1 {
                pill(book.users.first { $0.id == filter.personId }?.name, "Everyone", "person") {
                    Picker("Person", selection: $filter.personId) {
                        Text("Everyone").tag(Int?.none); ForEach(book.users) { Text($0.name).tag(Int?.some($0.id)) }
                    }
                }
            }
            pill(filter.category?.capitalized, "Everything", "line.3.horizontal.decrease") {
                Picker("Kind", selection: $filter.category) {
                    Text("Everything").tag(String?.none); ForEach(book.categories, id: \.self) { Text($0.capitalized).tag(String?.some($0)) }
                }
            }
        }
    }

    private func pill<Items: View>(_ chosen: String?, _ all: String, _ icon: String, @ViewBuilder _ items: () -> Items) -> some View {
        Menu(content: items) {
            HStack(spacing: 8) {
                Image(systemName: icon); Words(chosen ?? all).lineLimit(1)
            }.font(.strong).foregroundStyle(chosen == nil ? .white : Look.cream).padding(.horizontal, 14).frame(maxWidth: .infinity, minHeight: 42).background(
                Look.inset, in: .capsule)
        }
    }

    private func load() async {
        isLoading = true
        defer { isLoading = false }
        do {
            let page = try await person.workspace.activity(filter)
            guard !Task.isCancelled else { return }
            // Older ones that were already fetched stay under the fresh first page.
            if let last = page.items.last, page.hasMore, entries.first.map({ first in entries.contains { $0.id == last.id } && first.id <= page.items[0].id }) == true {
                let known = Set(page.items.map(\.id))
                entries = page.items + entries.filter { $0.id < last.id && !known.contains($0.id) }
            } else {
                (entries, hasMore) = (page.items, page.hasMore)
            }
            problem = nil
        } catch WorkspaceError.signedOut { person.app.expired() } catch is CancellationError {} catch { if !Task.isCancelled { problem = error.localizedDescription } }
    }

    private func loadMore() async {
        guard !isLoadingMore, let last = entries.last else { return }
        isLoadingMore = true
        defer { isLoadingMore = false }
        guard let page = try? await person.workspace.activity(filter, before: last.id) else { hasMore = false; return }
        let known = Set(entries.map(\.id))
        entries += page.items.filter { !known.contains($0.id) }
        hasMore = page.hasMore
    }
}

private struct EntryRow: View {
    var one: ActivityEntry

    var body: some View {
        Panel(padding: 14, radius: 18) {
            HStack(alignment: .top, spacing: 12) {
                Portrait(address: one.userAvatar, name: one.userName ?? "?", size: 40)
                    .overlay(alignment: .bottomTrailing) {
                        Image(systemName: one.icon).font(.system(size: 9, weight: .bold)).foregroundStyle(one.hasFailed ? .white : Look.onCream).frame(width: 18, height: 18)
                            .background(one.hasFailed ? Look.late : Look.cream, in: .circle).offset(x: 4, y: 4)
                    }
                VStack(alignment: .leading, spacing: 4) {
                    HStack(alignment: .firstTextBaseline) {
                        Words(one.userName ?? "Unknown").font(.strong)
                        Spacer(minLength: 8)
                        Text(Clock.time(one.at)).font(.small).foregroundStyle(Look.faint)
                    }
                    Words(one.title).font(.note).foregroundStyle(Look.quiet).lineLimit(3)
                    if let client = one.metadata?.context?.client {
                        HStack(spacing: 7) {
                            Logo(address: client.logoUrl, name: client.name, size: 20); Words(client.name).lineLimit(1)
                        }.font(.small).foregroundStyle(.white).padding(.top, 2)
                    }
                }
            }
        }
        .foregroundStyle(.white)
    }
}

private struct EntrySheet: View {
    var one: ActivityEntry
    @Environment(SignedIn.self) private var person
    @State private var previewed: URL?
    @State private var fetching: String?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    HStack(spacing: 12) {
                        Portrait(address: one.userAvatar, name: one.userName ?? "?", size: 48)
                        VStack(alignment: .leading, spacing: 2) {
                            Words(one.userName ?? "Unknown").font(.title); Text("\(Clock.day(one.at)), \(Clock.time(one.at))").font(.small).foregroundStyle(Look.quiet)
                        }
                    }
                    Paragraph(one.title).font(.text)
                    if one.hasFailed { Message(text: "This did not go through. What was sent below was not saved.", isProblem: true) }
                    if let work = one.metadata?.context?.task {
                        Inset {
                            fact("Task", work.name); fact("Day", work.date ?? "No day"); fact("People", work.assignees.isEmpty ? "Nobody" : work.assignees.joined(separator: ", "))
                        }
                    }
                    ForEach(Array(one.changes.enumerated()), id: \.offset) { _, part in
                        Panel(radius: 18) {
                            Words(part.title).font(.strong).padding(.bottom, 10)
                            ForEach(part.changes) { change in
                                VStack(alignment: .leading, spacing: 4) {
                                    Text(change.field).font(.small).foregroundStyle(Look.quiet)
                                    if change.before.isEmpty {
                                        Paragraph(change.after)
                                    } else {
                                        Words(change.before).foregroundStyle(Look.faint).strikethrough()
                                        Paragraph(change.after)
                                    }
                                }
                                .font(.note).textSelection(.enabled).padding(.vertical, 7)
                            }
                        }
                    }
                    if let files = one.metadata?.files, !files.isEmpty {
                        Panel(radius: 18) {
                            Text("Kept files").font(.strong).padding(.bottom, 8)
                            ForEach(files) { file in
                                Button {
                                    fetch(file)
                                } label: {
                                    HStack {
                                        Image(systemName: file.mime?.hasPrefix("image/") == true ? "photo" : "doc"); Words(file.name).lineLimit(1); Spacer();
                                        if fetching == file.id { ProgressView() } else { Text(Int64(file.size), format: .byteCount(style: .file)).foregroundStyle(Look.quiet) }
                                    }.font(.note).padding(.vertical, 8)
                                }
                            }
                        }
                    }
                    Inset {
                        fact("Address", one.ipAddress ?? "Unknown")
                        fact("Device", one.device)
                        if let code = one.statusCode { fact("Answer", "\(code)") }
                    }
                }
                .padding(18)
            }
            .navigationTitle("Event #\(one.id)").navigationBarTitleDisplayMode(.inline)
            .quickLookPreview($previewed)
        }
        .presentationDetents([.medium, .large]).presentationDragIndicator(.visible)
    }

    private func fact(_ name: String, _ words: String) -> some View {
        HStack(alignment: .firstTextBaseline) {
            Text(name).foregroundStyle(Look.quiet).frame(width: 78, alignment: .leading); Words(words); Spacer(minLength: 0)
        }.font(.note)
    }

    private func fetch(_ file: ActivityEntry.File) {
        guard fetching == nil else { return }
        fetching = file.id
        Task {
            defer { fetching = nil }
            let address = AppModel.site.appending(path: "clients-calendar/activity-logs/\(one.id)/files/\(file.id)")
            do { previewed = try await Downloads.file(address, named: file.name) } catch { person.tell("This file could not be opened.", isProblem: true) }
        }
    }
}
