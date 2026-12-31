import Foundation

/// The blocks of an answer: headings, lists, tables and code. The words inside a block are left as they are written.
public enum MarkdownBlock: Sendable, Equatable {
    case heading(Int, String)
    case text(String)
    case item(depth: Int, mark: String, text: String)
    case quote(String)
    case code(language: String, text: String)
    case table(head: [String], rows: [[String]])
    case rule

    // Made once: a pattern that is written inside the loop is built again for every line.
    nonisolated(unsafe) private static let title = /(#{1,6})\s+(.*?)\s*#*/
    nonisolated(unsafe) private static let line = /(\*\s*){3,}|(-\s*){3,}|(_\s*){3,}/
    nonisolated(unsafe) private static let under = /\|?\s*:?-+:?\s*(\|\s*:?-+:?\s*)*\|?/
    nonisolated(unsafe) private static let point = /(\s*)([-*+]|\d{1,9}[.)])\s+(.*)/

    public static func read(_ source: String) -> [MarkdownBlock] {
        var blocks: [MarkdownBlock] = [], lines = source.replacingOccurrences(of: "\r\n", with: "\n").components(separatedBy: "\n")[...], words: [String] = []
        func trimmed(_ line: String) -> String { line.trimmingCharacters(in: .whitespaces) }
        func close() { if !words.isEmpty { blocks.append(.text(words.joined(separator: "\n"))); words = [] } }
        while let line = lines.popFirst() {
            let plain = trimmed(line), first = plain.first
            if plain.hasPrefix("```") || plain.hasPrefix("~~~") {
                close()
                let fence = String(plain.prefix(3)), language = trimmed(String(plain.drop { $0 == "`" || $0 == "~" }))
                var code: [String] = []
                // An answer that still grows has no end of its code yet. What is there is code all the same.
                while let next = lines.popFirst() { if trimmed(next).hasPrefix(fence) { break }; code.append(next) }
                blocks.append(.code(language: language, text: code.joined(separator: "\n")))
            } else if plain.isEmpty {
                close()
            } else if first == "#", let found = plain.wholeMatch(of: Self.title) {
                close(); blocks.append(.heading(found.1.count, String(found.2)))
            } else if first == "*" || first == "-" || first == "_", plain.wholeMatch(of: Self.line) != nil {
                close(); blocks.append(.rule)
            } else if plain.contains("|"), let under = lines.first.map(trimmed), under.contains("-"), under.wholeMatch(of: Self.under) != nil {
                close()
                lines.removeFirst()
                let head = cells(plain)
                var rows: [[String]] = []
                while let next = lines.first.map(trimmed), next.contains("|"), !next.isEmpty {
                    lines.removeFirst(); let row = cells(next); rows.append((0 ..< head.count).map { $0 < row.count ? row[$0] : "" })
                }
                blocks.append(.table(head: head, rows: rows))
            } else if first.map({ "-*+".contains($0) || $0.isNumber }) == true, let found = line.wholeMatch(of: Self.point) {
                close()
                blocks.append(
                    .item(depth: min(4, found.1.reduce(0) { $0 + ($1 == "\t" ? 4 : 1) } / 2), mark: "-*+".contains(found.2) ? "•" : String(found.2), text: String(found.3)))
            } else if plain.hasPrefix(">") {
                close()
                let text = trimmed(String(plain.dropFirst()))
                if case .quote(let before)? = blocks.last { blocks[blocks.count - 1] = .quote(before + "\n" + text) } else { blocks.append(.quote(text)) }
            } else if words.isEmpty, line.first?.isWhitespace == true, case .item(let depth, let mark, let before)? = blocks.last {
                blocks[blocks.count - 1] = .item(depth: depth, mark: mark, text: before + "\n" + plain)
            } else {
                words.append(plain)
            }
        }
        close()
        return blocks
    }
    private static func cells(_ line: String) -> [String] {
        var line = line
        if line.hasPrefix("|") { line.removeFirst() }
        if line.hasSuffix("|"), !line.hasSuffix("\\|") { line.removeLast() }
        return line.replacingOccurrences(of: "\\|", with: "\u{1}").split(separator: "|", omittingEmptySubsequences: false).map {
            $0.trimmingCharacters(in: .whitespaces).replacingOccurrences(of: "\u{1}", with: "|")
        }
    }

    /// The name of a file that Viola AI made, when a link in its answer leads to one.
    public static func paper(in link: String) -> (talk: String, name: String)? {
        guard let parts = URLComponents(string: link), let found = parts.path.wholeMatch(of: /\/api\/conversations\/([^\/]+)\/artifacts/),
            let name = parts.queryItems?.first(where: { $0.name == "name" })?.value, !name.isEmpty
        else { return nil }
        return (String(found.1), name)
    }
    /// Every file that is linked in an answer, once, in its order.
    public static func papers(in text: String) -> [String] {
        text.matches(of: /\/api\/conversations\/[^\s)"'>]+/).reduce(into: []) { all, found in
            if let name = paper(in: String(found.output))?.name, !all.contains(name) { all.append(name) }
        }
    }
}
