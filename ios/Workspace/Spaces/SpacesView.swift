import SwiftUI
import WorkspaceCore

/// Spaces: the boards.
struct SpacesView: View {
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    @State private var naming: Naming?
    @State private var name = ""
    @State private var deleting: SpaceEntry?
    private struct Naming: Identifiable { var space: SpaceEntry?; var id: Int { space?.id ?? 0 } }

    var body: some View {
        Loaded(areas: ["spaces"], width: 900, keeps: true) {
            try await person.workspace.spaces()
        } content: { page, remote in
            if page.spaces.isEmpty {
                Quiet(
                    icon: "square.on.square.dashed", title: "No spaces yet",
                    words: page.canEdit ? "Make one for a client's ideas, then join them to calendar tasks." : "Boards that your team makes show here.")
            }
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 300), spacing: 12)], spacing: 12) {
                ForEach(page.spaces) { space in
                    Button {
                        navigator.open(.space(id: space.id, name: space.name))
                    } label: {
                        Panel(padding: 16, radius: 22) {
                            HStack(spacing: 14) {
                                SpaceMark().frame(width: 58, height: 46).background(Look.inset, in: .rect(cornerRadius: 13))
                                VStack(alignment: .leading, spacing: 4) {
                                    Words(space.name).font(.title).lineLimit(2)
                                    if let date = space.changed { Text("Changed \(date.formatted(.relative(presentation: .named)))").font(.small).foregroundStyle(Look.quiet) }
                                }
                                Spacer(minLength: 0)
                                Image(systemName: "chevron.right").font(.system(size: 12, weight: .semibold)).foregroundStyle(Look.faint)
                            }
                        }
                    }
                    .buttonStyle(.press)
                    .contextMenu {
                        if page.canEdit {
                            Button("Rename", systemImage: "pencil") {
                                name = space.name; naming = Naming(space: space)
                            }
                            Button("Delete", systemImage: "trash", role: .destructive) { deleting = space }
                        }
                    }
                }
            }
        }
        .beside { page, remote in
            Color.clear
                .toolbar {
                    if page.canEdit {
                        ToolbarItem(placement: .topBarTrailing) {
                            Button("New space", systemImage: "plus") {
                                name = ""; naming = Naming()
                            }
                        }
                    }
                }
                .alert(
                    naming?.space == nil ? "New space" : "Rename",
                    isPresented: Binding {
                        naming != nil
                    } set: {
                        if !$0 { naming = nil }
                    }, presenting: naming
                ) { one in
                    TextField("Name", text: $name.limited(to: 255))
                    Button("Cancel", role: .cancel) {}
                    Button("Save") {
                        let words = name.trimmingCharacters(in: .whitespaces)
                        guard !words.isEmpty else { return }
                        Task {
                            await person.change(one.space == nil ? "\(words) is ready." : "The new name is saved.") {
                                if let space = one.space { try await person.workspace.renameSpace(space.id, words) } else { try await person.workspace.addSpace(words) }
                            }; await remote.refresh()
                        }
                    }
                }
                .confirmationDialog(
                    "Delete \(deleting?.name ?? "")?",
                    isPresented: Binding {
                        deleting != nil
                    } set: {
                        if !$0 { deleting = nil }
                    }, titleVisibility: .visible, presenting: deleting
                ) { space in
                    Button("Delete the space", role: .destructive) {
                        Task {
                            await person.change("\(space.name) is deleted.") { try await person.workspace.deleteSpace(space.id) }; await remote.refresh()
                        }
                    }
                } message: { _ in
                    Text("Everything on it goes away. The calendar's tasks stay.")
                }
        }
        .navigationTitle("Spaces").navigationBarTitleDisplayMode(.inline)
    }
}

/// Two small cards with a line between them.
private struct SpaceMark: View {
    var body: some View {
        Canvas { canvas, size in
            let left = CGRect(x: 8, y: 9, width: 17, height: 12), right = CGRect(x: size.width - 25, y: size.height - 21, width: 17, height: 12)
            var line = Path()
            line.move(to: CGPoint(x: left.maxX, y: left.midY))
            line.addCurve(to: CGPoint(x: right.minX, y: right.midY), control1: CGPoint(x: left.maxX + 10, y: left.midY), control2: CGPoint(x: right.minX - 10, y: right.midY))
            canvas.stroke(line, with: .color(Look.cream.opacity(0.7)), lineWidth: 1.5)
            canvas.fill(Path(roundedRect: left, cornerRadius: 4), with: .color(Look.cream))
            canvas.fill(Path(roundedRect: right, cornerRadius: 4), with: .color(Look.cream.opacity(0.45)))
        }
        .accessibilityHidden(true)
    }
}
