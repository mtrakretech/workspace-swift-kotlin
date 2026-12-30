import SwiftUI
import WorkspaceCore

/// A screen with one answer of the server behind it. It asks when it opens, when what it shows changes, when somebody
/// changed it on the server, and when it is pulled down. What was there stays while the next answer is on its way.
struct Loaded<Value: Sendable, Key: Hashable, Content: View>: View {
    var key: Key
    var areas: [String]
    var spacing: CGFloat
    var width: CGFloat
    /// The phone keeps the answer, and the screen opens with it the next time. Never for passwords, keys and PINs, nor for what clients write freely.
    var keeps: Bool
    var load: () async throws -> Value
    /// Said before the person's own pull asks again, for answers the server otherwise keeps for a while.
    var pulled: (() -> Void)?
    @ViewBuilder var content: (Value, Remote<Value>) -> Content
    private var side: ((Value, Remote<Value>) -> AnyView)?
    @Environment(SignedIn.self) private var person
    @State private var remote: Remote<Value>?
    @State private var made: Key?

    init(
        _ key: Key, areas: [String] = [], spacing: CGFloat = 12, width: CGFloat = 760, keeps: Bool = false, load: @escaping () async throws -> Value, pulled: (() -> Void)? = nil,
        @ViewBuilder content: @escaping (Value, Remote<Value>) -> Content
    ) {
        (self.key, self.areas, self.spacing, self.width, self.keeps) = (key, areas, spacing, width, keeps)
        (self.load, self.pulled, self.content) = (load, pulled, content)
    }

    /// For the buttons, sheets and questions that need the answer. A long list only holds the rows on screen, so they cannot hang on one of them.
    func beside(@ViewBuilder _ side: @escaping (Value, Remote<Value>) -> some View) -> Self {
        var copy = self
        copy.side = { AnyView(side($0, $1)) }
        return copy
    }

    private struct Wish: Equatable {
        var key: Key
        var moves: Int
    }

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: spacing) {
                if let value = remote?.value, let remote {
                    if let problem = remote.error { OldNews(problem: problem) }
                    content(value, remote)
                } else if let problem = remote?.error {
                    Quiet(icon: "wifi.slash", title: "This could not be loaded", words: problem, retry: remote?.refreshSoon)
                } else {
                    ProgressView().controlSize(.large).frame(maxWidth: .infinity, minHeight: 260)
                }
            }
            .padding(.horizontal, 16).padding(.vertical, 8).frame(maxWidth: width).frame(maxWidth: .infinity)
        }
        .background { if let value = remote?.value, let remote { side?(value, remote) } }
        .scrollDismissesKeyboard(.interactively)
        .refreshable {
            pulled?()
            await remote?.refresh()
        }
        .task(id: Wish(key: key, moves: person.moves(of: areas))) {
            if remote == nil || made != key { (remote, made) = (Remote(person.app, kept: remote?.value, keeps: keeps, load: load), key) }
            await remote?.refresh()
        }
    }
}

extension Loaded where Key == Int {
    init(
        areas: [String] = [], spacing: CGFloat = 12, width: CGFloat = 760, keeps: Bool = false, load: @escaping () async throws -> Value,
        @ViewBuilder content: @escaping (Value, Remote<Value>) -> Content
    ) {
        self.init(0, areas: areas, spacing: spacing, width: width, keeps: keeps, load: load, content: content)
    }
}

/// A few choices beside each other, one of them open: the website's rounded switches.
struct Choices<Value: Hashable>: View {
    var all: [(value: Value, title: String)]
    @Binding var chosen: Value
    @Namespace private var space

    var body: some View {
        ScrollViewReader { reader in
            ScrollView(.horizontal) {
                HStack(spacing: 6) {
                    ForEach(all, id: \.value) { one in
                        let isOn = one.value == chosen
                        Button {
                            withAnimation(.snappy(duration: 0.25)) { chosen = one.value }
                        } label: {
                            Text(one.title).font(.strong).foregroundStyle(isOn ? Look.onCream : .white).padding(.horizontal, 16).frame(minHeight: 38)
                                .background { if isOn { Capsule().fill(Look.cream).matchedGeometryEffect(id: "chosen", in: space) } else { Capsule().fill(Look.inset) } }
                                .contentShape(.capsule)
                        }
                        .buttonStyle(.plain).accessibilityAddTraits(isOn ? .isSelected : [])
                    }
                }
            }
            .scrollIndicators(.hidden).scrollClipDisabled().sensoryFeedback(.selection, trigger: chosen)
            // The chosen one is never half outside.
            .onAppear { reader.scrollTo(chosen, anchor: .center) }
            .onChange(of: chosen) { withAnimation(.snappy(duration: 0.25)) { reader.scrollTo(chosen, anchor: .center) } }
        }
    }
}

/// A number with its name under it, three in a row.
struct Figure: View {
    var name: String
    var value: String
    var tint: Color = .white

    var body: some View {
        VStack(spacing: 4) {
            Text(value).font(.heading).foregroundStyle(tint).monospacedDigit().lineLimit(1).minimumScaleFactor(0.6).contentTransition(.numericText())
            Text(name).font(.small).foregroundStyle(Look.quiet).lineLimit(2).multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity).padding(.vertical, 14).background(Look.inset, in: .rect(cornerRadius: 16)).accessibilityElement(children: .combine)
    }
}
