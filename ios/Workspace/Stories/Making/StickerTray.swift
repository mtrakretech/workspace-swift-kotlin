import PhotosUI
import SwiftUI
import UniformTypeIdentifiers
import WorkspaceCore

/// Stickers for a story: your own pictures first, then the ready ones, moving as they will move on the story.
struct StickerTray: View {
    var model: StoryEditorModel
    @Environment(\.dismiss) private var dismiss
    @State private var part = ""
    private static let mine = "Mine"

    var body: some View {
        NavigationStack {
            ScrollViewReader { reader in
                VStack(spacing: 0) {
                    if model.canAdd {
                        Choices(all: [(Self.mine, Self.mine)] + StoryExtras.groups.map { ($0.name, $0.name) }, chosen: $part).padding(.bottom, 6)
                        ScrollView {
                            LazyVStack(alignment: .leading, spacing: 12) {
                                if model.canUseOwn { OwnStickerShelf(model: model).id(Self.mine) }
                                ForEach(StoryExtras.groups, id: \.name) { group in
                                    Paragraph(group.name).font(.note).foregroundStyle(Look.quiet).padding(.top, 8).id(group.name).accessibilityAddTraits(.isHeader)
                                    shelf(group)
                                }
                            }
                            .padding(.horizontal, 18).padding(.bottom, 28)
                        }
                        .onChange(of: part) { withAnimation(.smooth(duration: 0.35)) { reader.scrollTo(part, anchor: .top) } }
                    } else {
                        Quiet(icon: "square.on.square", title: "This story is full", words: "It already has 20 stickers. Remove one first.")
                    }
                }
            }
            .navigationTitle("Stickers").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark", role: .close) { dismiss() } } }
        }
        .onAppear { if part.isEmpty { part = model.canUseOwn ? Self.mine : StoryExtras.groups.first?.name ?? "" } }
        .presentationDetents([.medium, .large]).presentationDragIndicator(.visible)
    }

    private func shelf(_ group: StoryExtras.Group) -> some View {
        LazyVGrid(columns: [GridItem(.adaptive(minimum: 150), spacing: 10)], spacing: 10) {
            ForEach(group.stickers, id: \.text) { one in
                Button {
                    model.add(one)
                } label: {
                    StickerView(sticker: one, unit: one.text.count > 13 ? 11.5 : 15).fixedSize().frame(maxWidth: .infinity, minHeight: 74).contentShape(.rect)
                }.buttonStyle(.press).accessibilityLabel("Add \(one.text)")
            }
        }
    }
}

/// The person's own pictures as stickers.
private struct OwnStickerShelf: View {
    var model: StoryEditorModel
    @State private var chosen: PhotosPickerItem?
    @State private var hasPhotos = false
    @State private var hasFiles = false
    @State private var isBusy = false
    @State private var problem: String?
    private let own = OwnStickers.shared

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 78), spacing: 10)], spacing: 10) {
                Menu {
                    Button("From your photos", systemImage: "photo.on.rectangle") { hasPhotos = true }
                    Button("From your files", systemImage: "folder") { hasFiles = true }
                } label: {
                    VStack(spacing: 6) {
                        if isBusy { ProgressView() } else { Image(systemName: "plus").font(.system(size: 22, weight: .semibold)).foregroundStyle(Look.cream) }
                        Text("Upload").font(.small).foregroundStyle(.white)
                    }
                    .frame(maxWidth: .infinity, minHeight: 78).contentShape(.rect)
                    .overlay { RoundedRectangle(cornerRadius: 18).strokeBorder(Look.cream.opacity(0.6), style: StrokeStyle(lineWidth: 1.5, dash: [6, 5])) }
                }
                .disabled(isBusy).accessibilityLabel("Upload a sticker of your own")
                ForEach(own.names, id: \.self) { name in
                    Button {
                        model.add(StoryExtras.Sticker(StoryExtras.own, name))
                    } label: {
                        Group { if let picture = own.picture(name) { Image(uiImage: picture).resizable().scaledToFit() } else { Color.clear } }
                            .padding(8).frame(maxWidth: .infinity).frame(height: 78).background(Look.inset, in: .rect(cornerRadius: 18)).contentShape(.rect(cornerRadius: 18))
                    }
                    .buttonStyle(.press).accessibilityLabel("Add your own sticker")
                    .contextMenu { Button("Delete this sticker", systemImage: "trash", role: .destructive) { withAnimation(.snappy) { own.remove(name) } } }
                }
            }
            if let problem { Text(problem).font(.note).foregroundStyle(Look.late) }
            Text(own.names.isEmpty ? "Square PNG pictures with a see-through ground look best." : "Hold a sticker to delete it. They stay on this phone.").font(.small).foregroundStyle(
                Look.quiet)
        }
        .photosPicker(isPresented: $hasPhotos, selection: $chosen, matching: .images, preferredItemEncoding: .current)
        .fileImporter(isPresented: $hasFiles, allowedContentTypes: [.png]) { answer in
            switch answer {
            case .success(let file):
                add {
                    let isOpen = file.startAccessingSecurityScopedResource()
                    defer { if isOpen { file.stopAccessingSecurityScopedResource() } }
                    return try Data(contentsOf: file)
                }
            case .failure(let error): problem = error.localizedDescription
            }
        }
        .onChange(of: chosen) {
            guard let item = chosen else { return }
            chosen = nil
            add { try await item.loadTransferable(type: Data.self) }
        }
    }

    private func add(_ read: @escaping () async throws -> Data?) {
        guard !isBusy else { return }
        (isBusy, problem) = (true, nil)
        Task {
            do {
                guard let data = try await read() else { throw Trouble("This picture cannot be opened here.") }
                try await own.add(data)
            } catch { problem = error.localizedDescription }
            isBusy = false
        }
    }
}
