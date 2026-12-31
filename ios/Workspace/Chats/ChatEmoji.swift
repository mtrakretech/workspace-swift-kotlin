import SwiftUI

/// Every emoji this phone can draw, in groups, with a name to search for.
enum EmojiBook {
    struct One: Identifiable { var id: String; var name: String }
    struct Group: Identifiable { var id: String; var icon: String; var all: [One] }

    static let groups: [Group] = [
        make("Smileys", "face.smiling", [0x1F600 ... 0x1F64F, 0x1F910 ... 0x1F92F, 0x1F970 ... 0x1F97A, 0x1FAE0 ... 0x1FAE8]),
        make("People", "hand.raised", [0x1F442 ... 0x1F4AA, 0x1F590 ... 0x1F596, 0x1F918 ... 0x1F91F, 0x1F930 ... 0x1F93E, 0x1F9B5 ... 0x1F9DF, 0x1FAF0 ... 0x1FAF8]),
        make("Nature", "leaf", [0x1F400 ... 0x1F43F, 0x1F980 ... 0x1F9AE, 0x1F330 ... 0x1F344, 0x1F30D ... 0x1F321, 0x2600 ... 0x2604, 0x26C4 ... 0x26C5]),
        make("Food", "fork.knife", [0x1F345 ... 0x1F37F, 0x1F950 ... 0x1F96F, 0x1F9C0 ... 0x1F9CB]),
        make("Activity", "soccerball", [0x1F380 ... 0x1F3C6, 0x1F3C8 ... 0x1F3D3, 0x26BD ... 0x26BE, 0x1F947 ... 0x1F94F]),
        make("Places", "car", [0x1F680 ... 0x1F6C5, 0x1F3D4 ... 0x1F3F0, 0x1F5FB ... 0x1F5FF, 0x1F6F4 ... 0x1F6FC]),
        make("Things", "lightbulb", [0x231A ... 0x231B, 0x1F4AB ... 0x1F53D, 0x1F56F ... 0x1F570, 0x1F9E0 ... 0x1F9FF]),
        make("Symbols", "heart", [0x2763 ... 0x2764, 0x1F493 ... 0x1F49F, 0x2705 ... 0x2705, 0x2728 ... 0x2728, 0x274C ... 0x274C, 0x2753 ... 0x2757, 0x1F534 ... 0x1F535, 0x1F7E0 ... 0x1F7EB, 0x26A0 ... 0x26A1, 0x2B50 ... 0x2B50])
    ]
    static let quick = ["👍", "❤️", "🙏", "🤣", "🔥", "👌", "😁"]

    private static func make(_ name: String, _ icon: String, _ ranges: [ClosedRange<UInt32>]) -> Group {
        let all = ranges.joined().compactMap(Unicode.Scalar.init).filter { $0.properties.isEmoji && !$0.properties.isEmojiModifier && $0.properties.generalCategory != .unassigned }
        return Group(id: name, icon: icon, all: all.map { One(id: $0.properties.isEmojiPresentation ? String($0) : "\($0)\u{FE0F}", name: ($0.properties.name ?? "").lowercased()) })
    }

    static func found(_ words: String) -> [One] {
        let words = words.lowercased().split(separator: " ")
        var seen = Set<String>()
        return groups.flatMap(\.all).filter { one in words.allSatisfy { one.name.contains($0) } && seen.insert(one.id).inserted }
    }

    private static let key = "chat-emoji"
    static var recent: [String] { UserDefaults.standard.stringArray(forKey: key) ?? quick }
    static func use(_ one: String) { UserDefaults.standard.set(Array(([one] + recent.filter { $0 != one }).prefix(24)), forKey: key) }
}

/// Groups on top, search under them, and all emoji: in place of the keyboard, and over a message for a reaction.
struct EmojiPanel: View {
    var choose: (String) -> Void
    @State private var words = ""
    @State private var recent = EmojiBook.recent
    @State private var place: String?
    private let columns = [GridItem(.adaptive(minimum: 40), spacing: 2)]

    var body: some View {
        VStack(spacing: 8) {
            HStack(spacing: 0) {
                tab("Recent", "clock")
                ForEach(EmojiBook.groups) { tab($0.id, $0.icon) }
            }
            HStack(spacing: 8) {
                Image(systemName: "magnifyingglass").foregroundStyle(ChatLook.soft)
                TextField("Search", text: $words, prompt: Text("Search").foregroundStyle(ChatLook.soft)).font(.text).autocorrectionDisabled()
                if !words.isEmpty { Button("Clear", systemImage: "xmark.circle.fill") { words = "" }.labelStyle(.iconOnly).foregroundStyle(ChatLook.soft) }
            }
            .padding(.horizontal, 12).frame(height: 38).background(ChatLook.cards[0], in: .capsule)
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 6) {
                    if words.isEmpty {
                        grid("Recent", recent)
                        ForEach(EmojiBook.groups) { grid($0.id, $0.all.map(\.id)) }
                    } else {
                        grid("Found", EmojiBook.found(words).map(\.id))
                    }
                }
                .scrollTargetLayout()
            }
            .scrollPosition(id: $place, anchor: .top).scrollIndicators(.never)
        }
        .padding(.horizontal, 12).padding(.top, 10)
    }

    private func tab(_ name: String, _ icon: String) -> some View {
        Button {
            words = ""
            withAnimation(.smooth(duration: 0.3)) { place = name }
        } label: {
            Image(systemName: icon).font(.system(size: 17)).foregroundStyle((place ?? "Recent") == name ? Look.cream : ChatLook.soft).frame(maxWidth: .infinity, minHeight: 34).contentShape(.rect)
        }.buttonStyle(.plain).accessibilityLabel(name)
    }

    private func grid(_ name: String, _ all: [String]) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(name.uppercased()).font(.small).foregroundStyle(ChatLook.faint)
            LazyVGrid(columns: columns, spacing: 4) {
                ForEach(all, id: \.self) { one in
                    Button {
                        EmojiBook.use(one)
                        choose(one)
                    } label: {
                        Text(one).font(.system(size: 31)).frame(maxWidth: .infinity, minHeight: 42).contentShape(.rect)
                    }.buttonStyle(.press)
                }
            }
        }
        .id(name)
    }
}
