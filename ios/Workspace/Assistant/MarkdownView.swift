import SwiftUI
import WorkspaceCore

/// An answer with its headings, lists, tables and code.
struct MarkdownView: View {
    var text: String
    /// More words are coming, so this state of it is not worth keeping.
    var isGrowing = false
    /// A link to a file that Viola AI made.
    var openPaper: (String) -> Void = { _ in }

    var body: some View {
        VStack(alignment: .leading, spacing: 11) { ForEach(Array(MarkdownText.blocks(text, keeps: !isGrowing).enumerated()), id: \.offset) { MarkdownPart(block: $1) } }
            .font(.text).tint(Look.cream).textSelection(.enabled)
            .environment(
                \.openURL,
                OpenURLAction { url in
                    if let paper = MarkdownBlock.paper(in: url.absoluteString) { openPaper(paper.name); return .handled }
                    return ["http", "https", "mailto", "tel"].contains(url.scheme ?? "") ? .systemAction : .discarded
                })
    }
}

/// Every answer is read once, and not again with each drawing.
enum MarkdownText {
    private final class Box<Kept> { let kept: Kept; init(_ kept: Kept) { self.kept = kept } }
    private static let read = { let all = NSCache<NSString, Box<[MarkdownBlock]>>(); all.countLimit = 120; return all }()
    private static let linked = { let all = NSCache<NSString, Box<[String]>>(); all.countLimit = 400; return all }()

    static func blocks(_ text: String, keeps: Bool = true) -> [MarkdownBlock] {
        if let known = read.object(forKey: text as NSString) { return known.kept }
        let made = MarkdownBlock.read(text)
        if keeps { read.setObject(Box(made), forKey: text as NSString) }
        return made
    }
    static func papers(in text: String) -> [String] {
        guard text.contains("/artifacts") else { return [] }
        if let known = linked.object(forKey: text as NSString) { return known.kept }
        let made = MarkdownBlock.papers(in: text)
        linked.setObject(Box(made), forKey: text as NSString)
        return made
    }
}

private struct MarkdownPart: View {
    var block: MarkdownBlock

    var body: some View {
        switch block {
        case .heading(let level, let text):
            line(text).font(level == 1 ? .heading : level == 2 ? .viola(19, .semibold, .title3) : .title).padding(.top, 5).accessibilityAddTraits(.isHeader)
        case .text(let text): line(text).lineSpacing(3)
        case .item(let depth, let mark, let text):
            let isRight = text.readsFromRight
            HStack(alignment: .firstTextBaseline, spacing: 9) {
                Text(mark).font(mark == "•" ? .text : .note).foregroundStyle(Look.cream); line(text).lineSpacing(3)
            }
            .padding(.leading, CGFloat(depth) * 17).environment(\.layoutDirection, isRight ? .rightToLeft : .leftToRight)
        case .quote(let text): line(text).foregroundStyle(ChatLook.soft).padding(.leading, 13).overlay(alignment: .leading) { Capsule().fill(Look.cream.opacity(0.5)).frame(width: 3) }
        case .code(let language, let text): CodeBox(language: language, text: text)
        case .table(let head, let rows): TableBox(head: head, rows: rows)
        case .rule: Rectangle().fill(Look.line).frame(height: 1).padding(.vertical, 4)
        }
    }
    private func line(_ text: String) -> some View {
        Text(text.boardText).sided(like: text).frame(maxWidth: .infinity, alignment: text.readsFromRight ? .trailing : .leading)
            .fixedSize(horizontal: false, vertical: true)
    }
}

private struct CodeBox: View {
    var language: String
    var text: String
    @State private var isCopied = false
    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack {
                Text(language.ifEmpty("Text")).font(.small).foregroundStyle(ChatLook.soft)
                Spacer()
                Button(isCopied ? "Copied" : "Copy", systemImage: isCopied ? "checkmark" : "doc.on.doc") {
                    UIPasteboard.general.string = text; isCopied = true;
                    Task {
                        try? await Task.sleep(for: .seconds(1.6)); isCopied = false
                    }
                }.font(.small).foregroundStyle(Look.cream)
            }
            .padding(.horizontal, 13).frame(height: 38)
            Rectangle().fill(Look.line).frame(height: 1)
            ScrollView(.horizontal) { Text(text).font(.system(.footnote, design: .monospaced)).padding(13) }.scrollIndicators(.hidden)
        }
        .background(.white.opacity(0.06), in: .rect(cornerRadius: 16)).environment(\.layoutDirection, .leftToRight)
    }
}

private struct TableBox: View {
    var head: [String]
    var rows: [[String]]
    var body: some View {
        ScrollView(.horizontal) {
            Grid(alignment: .topLeading, horizontalSpacing: 18, verticalSpacing: 0) {
                GridRow { ForEach(head.indices, id: \.self) { cell(head[$0]).font(.strong) } }
                ForEach(rows.indices, id: \.self) { row in
                    Rectangle().fill(Look.line).frame(height: 1).gridCellUnsizedAxes(.horizontal)
                    GridRow { ForEach(rows[row].indices, id: \.self) { cell(rows[row][$0]) } }
                }
            }
            .padding(.horizontal, 14)
        }
        .scrollIndicators(.hidden).background(.white.opacity(0.06), in: .rect(cornerRadius: 16))
        .environment(\.layoutDirection, head.joined().readsFromRight ? .rightToLeft : .leftToRight)
    }
    private func cell(_ text: String) -> some View {
        Text(text.boardText).font(.note).frame(maxWidth: 230, alignment: .leading).fixedSize(horizontal: false, vertical: true).padding(.vertical, 10)
    }
}
