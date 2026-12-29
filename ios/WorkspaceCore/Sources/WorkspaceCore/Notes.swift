import Foundation

/// One line of a note, or a table. The website keeps notes as a small set of HTML tags; the app only ever sees these.
public enum NoteBlock: Sendable, Equatable {
    case line(NoteLine)
    case table([[String]])
}

public struct NoteLine: Sendable, Equatable {
    public enum Kind: Sendable, Equatable { case plain, heading, bullet, number, check(Bool) }
    public struct Run: Sendable, Equatable {
        public var text: String
        public var isBold: Bool
        public var isItalic: Bool
        public var isUnderlined: Bool
        public init(_ text: String, bold: Bool = false, italic: Bool = false, underlined: Bool = false) {
            (self.text, isBold, isItalic, isUnderlined) = (text, bold, italic, underlined)
        }
        fileprivate func looksLike(_ other: Run) -> Bool { isBold == other.isBold && isItalic == other.isItalic && isUnderlined == other.isUnderlined }
    }
    public var kind: Kind
    /// How deep a line of a list is inside other lists.
    public var depth: Int
    public var runs: [Run]
    public init(_ kind: Kind = .plain, _ runs: [Run] = [], depth: Int = 0) { (self.kind, self.runs, self.depth) = (kind, runs, depth) }
    public init(_ kind: Kind = .plain, text: String) { self.init(kind, text.isEmpty ? [] : [Run(text)]) }
    public var text: String { runs.map(\.text).joined() }
}

public enum NoteText {
    static let mark = "<!--viola-rich-->"

    // MARK: Reading

    /// Notes from before the rich editor are plain text without the mark.
    public static func blocks(_ body: String) -> [NoteBlock] {
        guard body.hasPrefix(mark) else { return body.split(separator: "\n", omittingEmptySubsequences: false).map { .line(NoteLine(text: String($0))) } }
        var reader = Reader()
        reader.read(String(body.dropFirst(mark.count)))
        return reader.blocks
    }

    public static func plain(_ body: String) -> String {
        blocks(body).map { block in
            switch block {
            case .line(let line): line.text
            case .table(let rows): rows.map { $0.joined(separator: " · ") }.joined(separator: "\n")
            }
        }.joined(separator: "\n").trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private struct Reader {
        var blocks: [NoteBlock] = []
        private var line: NoteLine?
        /// The lists that are open around a line, true for a numbered one.
        private var lists: [Bool] = []
        private var bold = 0, italic = 0, underlined = 0
        private var table: [[String]]?
        private var isInCell = false

        mutating func read(_ html: String) {
            var rest = Substring(html)
            while let next = rest.first {
                if next == "<" {
                    if rest.hasPrefix("<!--") {
                        rest = rest.range(of: "-->").map { rest[$0.upperBound...] } ?? ""
                        continue
                    }
                    guard let end = rest.firstIndex(of: ">") else { break }
                    tag(rest[rest.index(after: rest.startIndex) ..< end])
                    rest = rest[rest.index(after: end)...]
                } else {
                    let end = rest.firstIndex(of: "<") ?? rest.endIndex
                    add(NoteText.unescape(String(rest[..<end])))
                    rest = rest[end...]
                }
            }
            close()
            if let table { blocks.append(.table(table)) }
        }

        private mutating func add(_ text: String) {
            let words = text.replacingOccurrences(of: "\n", with: " ")
            if table != nil {
                if isInCell, let row = table?.indices.last, let cell = table?[row].indices.last { table?[row][cell] += words }
                return
            }
            // White space between two paragraphs is not a line of its own.
            if line == nil, words.allSatisfy({ $0 == " " || $0 == "\t" }) { return }
            var now = line ?? NoteLine()
            let run = NoteLine.Run(words, bold: bold > 0, italic: italic > 0, underlined: underlined > 0)
            if let last = now.runs.last, last.looksLike(run) { now.runs[now.runs.count - 1].text += words } else { now.runs.append(run) }
            line = now
        }

        private mutating func close() {
            guard var done = line else { return }
            line = nil
            if case .check = done.kind, let first = done.runs.first { done.runs[0].text = String(first.text.drop { $0 == " " || $0 == "\u{a0}" }) }
            done.runs.removeAll { $0.text.isEmpty }
            blocks.append(.line(done))
        }

        private mutating func tag(_ source: Substring) {
            let isEnd = source.hasPrefix("/"), body = isEnd ? source.dropFirst() : source
            let name = body.prefix { !$0.isWhitespace && $0 != "/" }.lowercased()
            switch name {
            case "b", "strong": bold = max(0, bold + (isEnd ? -1 : 1))
            case "i", "em": italic = max(0, italic + (isEnd ? -1 : 1))
            case "u": underlined = max(0, underlined + (isEnd ? -1 : 1))
            case "p", "div", "h2":
                guard table == nil else { return }
                if isEnd {
                    close()
                } else {
                    // A paragraph inside a list's line is the same line.
                    if let line, !line.runs.isEmpty { close() }
                    if line == nil || line?.kind == .plain { line = NoteLine(name == "h2" ? .heading : .plain) }
                }
            case "br":
                if table != nil { return }
                // The browser puts one into an empty paragraph to give it a height.
                if line == nil { line = NoteLine() }
                if line?.runs.isEmpty == false {
                    let kind = line?.kind
                    close()
                    if kind == .heading { line = NoteLine(.heading) }
                }
            case "ul", "ol":
                close()
                if isEnd { _ = lists.popLast() } else { lists.append(name == "ol") }
            case "li":
                close()
                if !isEnd { line = NoteLine(lists.last == true ? .number : .bullet, depth: max(0, lists.count - 1)) }
            case "input":
                var now = line ?? NoteLine()
                now.kind = .check(body.lowercased().contains(" checked"))
                line = now
            case "table":
                if isEnd {
                    if let table { blocks.append(.table(table)) }
                    table = nil
                } else {
                    close()
                    table = []
                }
            case "tr": if !isEnd { table?.append([]) }
            case "td", "th":
                if !isEnd, let row = table?.indices.last { table?[row].append("") }
                isInCell = !isEnd
            default: break
            }
        }
    }

    private static func unescape(_ text: String) -> String {
        guard text.contains("&") else { return text }
        var result = "", rest = Substring(text)
        while let start = rest.firstIndex(of: "&") {
            result += rest[..<start]
            rest = rest[start...]
            guard let end = rest.prefix(12).firstIndex(of: ";") else {
                result.append("&")
                rest = rest.dropFirst()
                continue
            }
            let name = String(rest[rest.index(after: rest.startIndex) ..< end])
            let known = ["amp": "&", "lt": "<", "gt": ">", "quot": "\"", "apos": "'", "nbsp": " "]
            let number = name.hasPrefix("#x") || name.hasPrefix("#X") ? UInt32(name.dropFirst(2), radix: 16) : name.hasPrefix("#") ? UInt32(name.dropFirst()) : nil
            if let letter = known[name] ?? number.flatMap(Unicode.Scalar.init).map({ $0.value == 0xA0 ? " " : String(Character($0)) }) {
                result += letter
            } else {
                result += rest[...end]
            }
            rest = rest[rest.index(after: end)...]
        }
        return result + rest
    }

    // MARK: Writing

    public static func body(_ blocks: [NoteBlock]) -> String {
        var html = mark
        var open: [NoteLine.Kind] = []
        func shut(to depth: Int) { while open.count > depth { html += open.removeLast() == .number ? "</ol>" : "</ul>" } }
        for block in blocks {
            switch block {
            case .table(let rows):
                shut(to: 0)
                html += "<table><tbody>" + rows.map { "<tr>" + $0.map { "<td>\($0.isEmpty ? "<br>" : escape($0))</td>" }.joined() + "</tr>" }.joined() + "</tbody></table>"
            case .line(let line):
                let words = line.runs.map { run in
                    var text = escape(run.text)
                    if run.isUnderlined { text = "<u>\(text)</u>" }
                    if run.isItalic { text = "<i>\(text)</i>" }
                    if run.isBold { text = "<b>\(text)</b>" }
                    return text
                }.joined()
                switch line.kind {
                case .bullet, .number:
                    shut(to: line.depth + 1)
                    if open.count == line.depth + 1, open.last != line.kind { shut(to: line.depth) }
                    while open.count < line.depth + 1 {
                        open.append(line.kind)
                        html += line.kind == .number ? "<ol>" : "<ul>"
                    }
                    html += "<li>\(words.isEmpty ? "<br>" : words)</li>"
                case .plain:
                    shut(to: 0)
                    html += "<div>\(words.isEmpty ? "<br>" : words)</div>"
                case .heading:
                    shut(to: 0)
                    html += "<h2>\(words.isEmpty ? "<br>" : words)</h2>"
                case .check(let isDone):
                    shut(to: 0)
                    html += "<div><input type=\"checkbox\" aria-label=\"Checklist item\" contenteditable=\"false\"\(isDone ? " checked=\"\"" : "")> \(words)</div>"
                }
            }
        }
        shut(to: 0)
        return html
    }

    private static func escape(_ text: String) -> String {
        text.replacingOccurrences(of: "&", with: "&amp;").replacingOccurrences(of: "<", with: "&lt;").replacingOccurrences(of: ">", with: "&gt;")
    }
}

/// One note as the server keeps it. Fields the app does not know stay as they were.
public struct Note: Sendable, Identifiable, Equatable {
    public struct File: Sendable, Equatable, Identifiable {
        public var id: String
        public var name: String
        public init(id: String, name: String) { (self.id, self.name) = (id, name) }
    }
    var raw: [String: JSON]

    public init() { raw = ["id": .string(UUID().uuidString.lowercased()), "title": .string(""), "body": .string(""), "updatedAt": .string(Self.stamp(.now))] }
    init?(_ value: JSON) {
        guard case .object(let raw) = value, case .string? = raw["id"] else { return nil }
        self.raw = raw
    }

    private static func stamp(_ date: Date) -> String { date.formatted(Date.ISO8601FormatStyle(includingFractionalSeconds: true)) }
    private func text(_ field: String) -> String { if case .string(let text)? = raw[field] { text } else { "" } }
    public var id: String { text("id") }
    public var title: String {
        get { text("title") }
        set { raw["title"] = .string(String(newValue.prefix(500))) }
    }
    public var body: String {
        get { text("body") }
        set { raw["body"] = .string(newValue) }
    }
    public var updated: Date { ErbilTime.moment(text("updatedAt")) ?? .distantPast }
    public mutating func touch(_ now: Date = .now) { raw["updatedAt"] = .string(Self.stamp(now)) }

    /// The drawing over the text, as a PNG.
    public var sketch: Data? {
        get { text("sketch").split(separator: ",").last.flatMap { Data(base64Encoded: String($0)) } }
        set { raw["sketch"] = newValue.map { .string("data:image/png;base64,\($0.base64EncodedString())") } }
    }
    public var files: [File] {
        get {
            guard case .list(let all)? = raw["attachments"] else { return [] }
            return all.compactMap { one in
                guard case .object(let fields) = one, case .string(let id)? = fields["id"], case .string(let name)? = fields["name"] else { return nil }
                return File(id: id, name: name)
            }
        }
        set { raw["attachments"] = .list(newValue.map { .object(["id": .string($0.id), "name": .string($0.name)]) }) }
    }
    public var isEmpty: Bool { title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && NoteText.plain(body).isEmpty && raw["sketch"] == nil && files.isEmpty }
}

private struct NoteList: Decodable, Sendable { @Fallback<Empty<JSON>> var notes: [JSON] }

public extension Workspace {
    func notes() async throws -> [Note] { try await http.get("workspace/notes", as: NoteList.self).notes.compactMap(Note.init) }

    /// The server only takes the whole list. So the newest one is asked for first, and only this note changes in it.
    func save(_ note: Note) async throws -> [Note] {
        try await changeNotes { all in
            if let place = all.firstIndex(where: { $0.id == note.id }) {
                if note.isEmpty { all.remove(at: place) } else { all[place] = note }
            } else if !note.isEmpty {
                all.insert(note, at: 0)
            }
        }
    }
    func deleteNote(_ id: String) async throws -> [Note] { try await changeNotes { $0.removeAll { $0.id == id } } }

    private func changeNotes(_ change: (inout [Note]) -> Void) async throws -> [Note] {
        var all = try await notes()
        change(&all)
        try await http.post("workspace/notes", ["notes": .list(all.map { .object($0.raw) })])
        return all
    }

    func addNoteFile(_ file: Data, named name: String, type: String) async throws -> Note.File {
        struct Answer: Decodable { var id: String; var name: String }
        var form = FormBody()
        form.add("file", file: file, named: name, type: type)
        let answer = try JSONDecoder().decode(Answer.self, from: try await http.post("workspace/note-attachments", form: form))
        return Note.File(id: answer.id, name: answer.name)
    }
}
