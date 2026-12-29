import SwiftUI
import WorkspaceCore

/// Search opens out of its capsule in the top bar, as one piece of glass that grows with what it finds. The page stays behind it.
struct SearchPanel: View {
    @Environment(AppModel.self) private var app
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    @FocusState private var isTyping: Bool
    @State private var found: [Finding]?
    @State private var problem: String?
    @State private var isAsking = false
    @State private var height: CGFloat = 0

    var body: some View {
        @Bindable var navigator = navigator
        VStack(spacing: 0) {
            HStack(spacing: 10) {
                Image(systemName: "magnifyingglass").font(.system(size: 17, weight: .medium)).foregroundStyle(Look.cream).accessibilityHidden(true)
                TextField("Clients, tasks, files", text: $navigator.searchWords).font(.text).foregroundStyle(.white).focused($isTyping).submitLabel(.search)
                    .autocorrectionDisabled().accessibilityLabel("Search")
                if isAsking { ProgressView().controlSize(.small) }
                Button("Close search", systemImage: "xmark", action: navigator.closeSearch).labelStyle(.iconOnly).font(.system(size: 13, weight: .bold)).foregroundStyle(.white)
                    .frame(width: 34, height: 34).background(.white.opacity(0.12), in: .circle).contentShape(.circle).buttonStyle(.plain)
            }
            .padding(.leading, 18).padding(.trailing, 9).frame(height: TopBar.height)
            if problem != nil || found != nil {
                ScrollView {
                    answers.padding(.horizontal, 10).padding(.top, 2).padding(.bottom, 12)
                        .onGeometryChange(for: CGFloat.self) {
                            $0.size.height
                        } action: {
                            height = $0
                        }
                }
                .scrollBounceBehavior(.basedOnSize).scrollDismissesKeyboard(.interactively).frame(maxHeight: height)
                .transition(.opacity)
            }
        }
        .clipShape(.rect(cornerRadius: TopBar.height / 2))
        .task(id: navigator.searchWords) { await search() }
        .onAppear { isTyping = true }
        .accessibilityAddTraits(.isModal).accessibilityAction(.escape, navigator.closeSearch)
    }

    @ViewBuilder private var answers: some View {
        if let problem {
            line("wifi.slash", problem)
        } else if let found, found.isEmpty {
            line("magnifyingglass", "Nothing found")
        } else if let found {
            let groups = Dictionary(grouping: found, by: \.category), logos = person.clientLogos
            VStack(alignment: .leading, spacing: 6) {
                ForEach(found.map(\.category).uniqued(), id: \.self) { category in
                    Text(category).font(.small).foregroundStyle(Look.quiet).padding(.horizontal, 8).padding(.top, 8).accessibilityAddTraits(.isHeader)
                    ForEach(groups[category] ?? []) { row($0, logo: logos.logo(in: [$0.title, $0.subtitle])) }
                }
            }
        }
    }

    private func line(_ icon: String, _ words: String) -> some View {
        Label(words, systemImage: icon).labelStyle(TightLabel()).font(.note).foregroundStyle(Look.quiet).frame(maxWidth: .infinity, minHeight: 52)
    }

    private func row(_ one: Finding, logo: String?) -> some View {
        Button {
            navigator.closeSearch()
            app.open(link: one.url)
        } label: {
            HStack(spacing: 12) {
                if let logo { Logo(address: logo, name: one.title, size: 34) }
                VStack(alignment: .leading, spacing: 2) {
                    Paragraph(one.title).font(.strong).foregroundStyle(.white).lineLimit(2)
                    if !one.subtitle.isEmpty { Paragraph(one.subtitle).font(.small).foregroundStyle(Look.quiet).lineLimit(1) }
                }
            }
            .padding(.horizontal, 12).padding(.vertical, 10).frame(minHeight: 52).background(.white.opacity(0.07), in: .rect(cornerRadius: 16)).contentShape(.rect(cornerRadius: 16))
        }
        .buttonStyle(.press)
    }

    private func search() async {
        let wanted = navigator.searchWords.trimmingCharacters(in: .whitespaces)
        guard wanted.count >= 2 else {
            withAnimation(.smooth(duration: 0.25)) { (found, problem, isAsking) = (nil, nil, false) }
            return
        }
        // Waits for a pause in the typing. A new letter cancels this and starts again.
        do {
            try await Task.sleep(for: .milliseconds(300))
            isAsking = true
            let answer = try await person.workspace.search(String(wanted.prefix(100)))
            try Task.checkCancellation()
            withAnimation(.smooth(duration: 0.3)) { (found, problem, isAsking) = (answer, nil, false) }
        } catch WorkspaceError.signedOut {
            app.expired()
        } catch {
            // The search for the newer words goes on and says itself how it went.
            if !Task.isCancelled { withAnimation(.smooth(duration: 0.3)) { (found, problem, isAsking) = (nil, error.localizedDescription, false) } }
        }
    }
}
