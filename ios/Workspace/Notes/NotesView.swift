import SwiftUI
import WorkspaceCore

/// Everybody's own notes. Nobody else can open them.
struct NotesView: View {
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    @State private var notes: [Note]?
    @State private var problem: String?
    @State private var search = ""
    @State private var doomed: Note?

    var body: some View {
        List {
            if let problem, notes == nil {
                Quiet(icon: "wifi.slash", title: "Your notes could not be loaded", words: problem) { Task { await load() } }.listRowBackground(Color.clear).listRowSeparator(
                    .hidden)
            } else if notes == nil {
                ProgressView().controlSize(.large).frame(maxWidth: .infinity, minHeight: 260).listRowBackground(Color.clear).listRowSeparator(.hidden)
            } else if groups.isEmpty {
                Quiet(icon: "note.text", title: search.isEmpty ? "No notes yet" : "Nothing found", words: search.isEmpty ? "Only you can see your notes." : nil).padding(.top, 60)
                    .listRowBackground(Color.clear).listRowSeparator(.hidden)
            }
            ForEach(groups, id: \.name) { group in
                Section {
                    ForEach(group.notes) { note in
                        Button {
                            navigator.open(.note(id: note.id))
                        } label: {
                            row(note)
                        }
                        .swipeActions { Button("Delete", systemImage: "trash", role: .destructive) { doomed = note }.tint(Look.late) }
                        .contextMenu {
                            ShareLink(item: "\(note.title)\n\(NoteText.plain(note.body))"); Button("Delete", systemImage: "trash", role: .destructive) { doomed = note }
                        }
                    }
                } header: {
                    Text(group.name).font(.strong)
                }
                .listRowBackground(Look.raised)
            }
        }
        .scrollContentBackground(.hidden).searchable(text: $search, prompt: "Search your notes")
        .refreshable { await load() }
        .navigationTitle("Notes").navigationBarTitleDisplayMode(.inline)
        .toolbar { ToolbarItem(placement: .topBarTrailing) { Button("New note", systemImage: "square.and.pencil") { navigator.open(.note(id: nil)) } } }
        .onAppear { Task { await load() } }
        .confirmationDialog(
            "Delete this note? This cannot be undone.",
            isPresented: Binding {
                doomed != nil
            } set: {
                if !$0 { doomed = nil }
            }, titleVisibility: .visible, presenting: doomed
        ) { note in
            Button("Delete note", role: .destructive) { Task { await delete(note) } }
        }
    }

    private var groups: [(name: String, notes: [Note])] {
        let found = (notes ?? []).filter { search.isEmpty || $0.title.localizedStandardContains(search) || NoteText.plain($0.body).localizedStandardContains(search) }.sorted {
            $0.updated > $1.updated
        }
        let today = Day(at: .now)
        let groups = Dictionary(grouping: found) { note in
            let day = Day(at: note.updated)
            return day == today ? "Today" : day > today.adding(days: -7) ? "Previous 7 days" : "Earlier"
        }
        return ["Today", "Previous 7 days", "Earlier"].compactMap { name in groups[name].map { (name, $0) } }
    }

    private func row(_ note: Note) -> some View {
        let text = NoteText.plain(note.body)
        return VStack(alignment: .leading, spacing: 5) {
            Paragraph(note.title.isEmpty ? String(text.prefix(while: { $0 != "\n" })).ifEmpty("New note") : note.title).font(.strong).foregroundStyle(.white).lineLimit(1)
            HStack(spacing: 8) {
                Text(Day(at: note.updated) == Day(at: .now) ? Clock.time(note.updated) : Clock.shortDay(note.updated)).foregroundStyle(Look.cream)
                Paragraph(text.replacingOccurrences(of: "\n", with: " ")).foregroundStyle(Look.quiet).lineLimit(1)
            }
            .font(.note)
            if !note.files.isEmpty { Label("\(note.files.count)", systemImage: "paperclip").labelStyle(TightLabel()).font(.small).foregroundStyle(Look.faint) }
        }
        .padding(.vertical, 5).frame(maxWidth: .infinity, alignment: .leading)
    }

    private func load() async { do { (notes, problem) = (try await person.workspace.notes(), nil) } catch is CancellationError {} catch { problem = error.localizedDescription } }

    private func delete(_ note: Note) async {
        do {
            notes = try await person.workspace.deleteNote(note.id)
            person.tell("The note is deleted.")
        } catch { person.tell(error.localizedDescription, isProblem: true) }
    }
}

nonisolated extension String {
    func ifEmpty(_ other: String) -> String { isEmpty ? other : self }
}
