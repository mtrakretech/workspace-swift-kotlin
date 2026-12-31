import SwiftUI
import WorkspaceCore

/// What the chats keep on this phone, and the way to take it away. The limit is shown here and changed only by an administrator.
struct ChatStorageView: View {
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    /// The chat to clear, or an empty name for all.
    @State private var clearing: String?
    private var keeper: ChatKeeper { .shared }

    private static let kinds: [(kind: ChatMedia.Kind, name: String, color: Color)] = [
        (.photo, "Photos", Color(hex: 0xE6B455)), (.video, "Videos", Color(hex: 0x6FC7C0)), (.voice, "Voices", Color(hex: 0xE98A9F)), (.file, "Files", Color(hex: 0x8FB4F5))
    ]

    var body: some View {
        let shelf = keeper.shelf, all = shelf.bytes, sizes = shelf.sizes
        VStack(spacing: 0) {
            ChatSheetHead(title: "Storage", words: "Files of chats on this phone") { dismiss() }
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    ring(all, sizes).frame(maxWidth: .infinity).padding(.top, 16).padding(.bottom, 24)
                    VStack(spacing: 0) {
                        ForEach(Self.kinds, id: \.name) { one in
                            let size = sizes[one.kind] ?? 0
                            HStack(spacing: 12) {
                                Circle().fill(one.color).frame(width: 11, height: 11)
                                Text(one.name).font(.viola(16.5, .medium)).foregroundStyle(.white)
                                Spacer(minLength: 0)
                                Text(share(size, all)).font(.viola(14)).foregroundStyle(ChatLook.faint)
                                Text(ChatWords.size(size)).font(.viola(15)).foregroundStyle(ChatLook.soft)
                            }.monospacedDigit().frame(height: 48).accessibilityElement(children: .combine)
                        }
                    }.padding(.horizontal, 18).padding(.vertical, 6).chatCard()
                    note("Your limit is \(keeper.limit) GB. Only an administrator can change it. At least 5\u{A0}GB of the phone always stay free.")

                    title("Keep media")
                    HStack(spacing: 8) {
                        ForEach(ChatShelf.Keep.allCases, id: \.self) { one in
                            let isChosen = keeper.keep == one
                            Button { withAnimation(.snappy(duration: 0.25)) { keeper.set(keep: one) } } label: {
                                Text(one.rawValue).font(.viola(15.5, .medium)).foregroundStyle(isChosen ? Look.onCream : .white).frame(maxWidth: .infinity).frame(height: 48)
                                    .background(isChosen ? Look.cream : ChatLook.cards[0], in: .rect(cornerRadius: 20)).contentShape(.rect)
                            }.buttonStyle(.press).accessibilityAddTraits(isChosen ? .isSelected : [])
                        }
                    }.sensoryFeedback(.selection, trigger: keeper.keep)
                    note("Files that you did not open for this long leave the phone. They stay in Viola cloud.")

                    title("Chats")
                    VStack(spacing: 0) {
                        if shelf.chats.isEmpty { Text("No files on this phone yet").font(.viola(15)).foregroundStyle(ChatLook.soft).frame(maxWidth: .infinity).frame(height: 64) }
                        ForEach(shelf.chats, id: \.chat) { row($0.chat, $0.bytes) }
                    }.padding(.vertical, 4).chatCard()
                }.padding(.horizontal, 16).padding(.bottom, 24)
            }.scrollIndicators(.never)
            MainButton(title: "Clear all") { clearing = "" }.disabled(all == 0).padding(.horizontal, 16).padding(.top, 8).padding(.bottom, 8)
        }
        .chatSheet()
        .confirmationDialog(question, isPresented: Binding { clearing != nil } set: { if !$0 { clearing = nil } }, titleVisibility: .visible, presenting: clearing) { chat in
            Button("Clear", role: .destructive) { withAnimation(.smooth(duration: 0.4)) { keeper.clear(chat.isEmpty ? nil : chat) } }
            Button("Cancel", role: .cancel) {}
        } message: { _ in Text("They leave this phone only. They stay in Viola cloud and come back when you open them.") }
    }

    private func share(_ size: Int, _ all: Int) -> String {
        guard size > 0, all > 0 else { return "0%" }
        let percent = Int((Double(size) / Double(all) * 100).rounded())
        return percent == 0 ? "< 1%" : "\(percent)%"
    }
    private var question: String { clearing.map { $0.isEmpty ? "Clear the files of all chats?" : "Clear the files of “\(name($0))”?" } ?? "" }
    /// One that this person left has files here until they are cleared.
    private func name(_ chat: String) -> String { person.chats.chat(chat)?.name ?? "Other chats" }
    private func title(_ words: String) -> some View { Text(words).font(.viola(23, .bold)).foregroundStyle(.white).padding(.leading, 6).padding(.top, 26).padding(.bottom, 12).accessibilityAddTraits(.isHeader) }
    private func note(_ words: String) -> some View { Text(words).font(.viola(13)).foregroundStyle(ChatLook.soft).fixedSize(horizontal: false, vertical: true).padding(.horizontal, 6).padding(.top, 10) }

    private func row(_ id: String, _ bytes: Int) -> some View {
        HStack(spacing: 13) {
            if let chat = person.chats.chat(id) { ChatFace(chat: chat, size: 42) } else { Image(systemName: "bubble.left.fill").font(.system(size: 16)).foregroundStyle(ChatLook.soft).frame(width: 42, height: 42).background(ChatLook.cards[1], in: .circle) }
            VStack(alignment: .leading, spacing: 2) {
                Text(name(id).sided).font(.viola(16.5, .medium)).foregroundStyle(.white).lineLimit(1)
                Text(ChatWords.size(bytes)).font(.viola(14)).foregroundStyle(ChatLook.soft).monospacedDigit()
            }
            Spacer(minLength: 0)
            Button { clearing = id } label: { Text("Clear").font(.viola(14.5, .semibold)).foregroundStyle(Look.cream).padding(.horizontal, 14).frame(height: 32).background(Look.cream.opacity(0.16), in: .capsule).frame(height: 44).contentShape(.rect) }
                .buttonStyle(.press).accessibilityLabel("Clear the files of \(name(id))")
        }.padding(.horizontal, 16).frame(height: 64)
    }

    private func ring(_ all: Int, _ sizes: [ChatMedia.Kind: Int]) -> some View {
        let shown = Self.kinds.filter { (sizes[$0.kind] ?? 0) > 0 }, gap = shown.count > 1 ? 2.0 / 360 : 0
        return ZStack {
            Circle().stroke(.white.opacity(all == 0 ? 0.1 : 0), lineWidth: 22)
            ForEach(Array(shown.enumerated()), id: \.element.name) { place, one in
                let start = Double(shown.prefix(place).reduce(0) { $0 + (sizes[$1.kind] ?? 0) }) / Double(all), share = Double(sizes[one.kind] ?? 0) / Double(all)
                // Even the smallest part can be seen.
                Circle().trim(from: start + gap / 2, to: max(start + gap / 2 + 0.004, start + share - gap / 2)).stroke(one.color, lineWidth: 22).rotationEffect(.degrees(-90))
            }
            VStack(spacing: 2) {
                Text(ChatWords.size(all)).font(.viola(32, .bold)).foregroundStyle(.white).monospacedDigit().contentTransition(.numericText())
                Text("of \(keeper.limit) GB").font(.viola(15)).foregroundStyle(ChatLook.soft)
            }
        }.padding(11).frame(width: 196, height: 196).accessibilityElement(children: .ignore).accessibilityLabel("\(ChatWords.size(all)) of \(keeper.limit) GB used")
    }
}
