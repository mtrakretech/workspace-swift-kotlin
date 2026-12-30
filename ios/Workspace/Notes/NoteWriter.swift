import SwiftUI
import UIKit
import WorkspaceCore

/// Between the note's lines and what a text view shows. A list's sign stands in the text itself, so the cursor, copying
/// and undoing work as in every other text.
enum NoteLook {
    static let bold = NSAttributedString.Key("note.bold"), italic = NSAttributedString.Key("note.italic"), underlined = NSAttributedString.Key("note.underlined"),
        heading = NSAttributedString.Key("note.heading")
    static let bullet = "•\t", open = "☐\t", done = "☑\t"
    static let ink = UIColor(white: 0.96, alpha: 1), cream = UIColor(red: 0.957, green: 0.91, blue: 0.745, alpha: 1)

    static func sign(_ kind: NoteLine.Kind, _ number: Int) -> String {
        switch kind {
        case .bullet: bullet
        case .number: "\(number).\t"
        case .check(let isDone): isDone ? done : open
        case .plain, .heading: ""
        }
    }

    /// The kind of a line and how much of it is only its sign.
    static func kind(of line: String) -> (kind: NoteLine.Kind, sign: Int) {
        if line.hasPrefix(bullet) { return (.bullet, 2) }
        if line.hasPrefix(open) { return (.check(false), 2) }
        if line.hasPrefix(done) { return (.check(true), 2) }
        if let found = line.prefixMatch(of: #/\d{1,3}\.\t/#) { return (.number, found.output.count) }
        return (.plain, 0)
    }

    static func paragraph(_ kind: NoteLine.Kind, depth: Int = 0) -> NSParagraphStyle {
        let style = NSMutableParagraphStyle()
        style.lineSpacing = 4
        style.paragraphSpacing = kind == .heading ? 6 : 3
        switch kind {
        case .plain, .heading: break
        default:
            let start = CGFloat(depth) * 24
            (style.firstLineHeadIndent, style.headIndent) = (start, start + 30)
            style.tabStops = [NSTextTab(textAlignment: .natural, location: start + 30)]
        }
        return style
    }

    /// What the marks look like.
    static func attributes(
        isBold: Bool = false, isItalic: Bool = false, isUnderlined: Bool = false, isHeading: Bool = false, isFinished: Bool = false, paragraph: NSParagraphStyle
    ) -> [NSAttributedString.Key: Any] {
        var all: [NSAttributedString.Key: Any] = [
            .font: isHeading ? UIFont.viola(22, .semibold, .title2) : UIFont.viola(17, isBold ? .bold : .regular, .body),
            .foregroundColor: isFinished ? ink.withAlphaComponent(0.45) : ink, .paragraphStyle: paragraph
        ]
        if isBold { all[bold] = true }
        if isItalic { (all[italic], all[.obliqueness]) = (true, 0.18) }
        if isUnderlined { (all[underlined], all[.underlineStyle]) = (true, NSUnderlineStyle.single.rawValue) }
        if isHeading { all[heading] = true }
        if isFinished { all[.strikethroughStyle] = NSUnderlineStyle.single.rawValue }
        return all
    }

    static func text(_ lines: [NoteLine]) -> NSMutableAttributedString {
        let text = NSMutableAttributedString()
        var number = 0
        for (index, line) in lines.enumerated() {
            number = line.kind == .number ? number + 1 : 0
            if index > 0 { text.append(NSAttributedString(string: "\n", attributes: attributes(paragraph: paragraph(lines[index - 1].kind, depth: lines[index - 1].depth)))) }
            text.append(one(line, number))
        }
        return text
    }

    private static func one(_ line: NoteLine, _ number: Int) -> NSAttributedString {
        let place = paragraph(line.kind, depth: line.depth), isFinished = line.kind == .check(true)
        let text = NSMutableAttributedString()
        let sign = sign(line.kind, number)
        if !sign.isEmpty {
            var look = attributes(paragraph: place)
            look[.foregroundColor] = cream
            if case .check = line.kind { look[.font] = UIFont.systemFont(ofSize: 21) }
            text.append(NSAttributedString(string: sign, attributes: look))
        }
        for run in line.runs {
            text.append(
                NSAttributedString(
                    string: run.text,
                    attributes: attributes(
                        isBold: run.isBold, isItalic: run.isItalic, isUnderlined: run.isUnderlined, isHeading: line.kind == .heading, isFinished: isFinished, paragraph: place)))
        }
        return text
    }

    static func lines(_ text: NSAttributedString) -> [NoteLine] {
        let whole = text.string as NSString
        var lines: [NoteLine] = [], start = 0
        while true {
            let next = whole.range(of: "\n", range: NSRange(location: start, length: whole.length - start))
            let end = next.location == NSNotFound ? whole.length : next.location
            let range = NSRange(location: start, length: end - start)
            var (kind, sign) = kind(of: whole.substring(with: range))
            if sign == 0, range.length > 0, text.attribute(heading, at: start, effectiveRange: nil) != nil { kind = .heading }
            let indent = range.length > 0 ? (text.attribute(.paragraphStyle, at: start, effectiveRange: nil) as? NSParagraphStyle)?.firstLineHeadIndent ?? 0 : 0
            var runs: [NoteLine.Run] = []
            text.enumerateAttributes(in: NSRange(location: start + sign, length: range.length - sign)) { marks, part, _ in
                let run = NoteLine.Run(whole.substring(with: part), bold: marks[bold] != nil, italic: marks[italic] != nil, underlined: marks[underlined] != nil)
                if let last = runs.last, last.isBold == run.isBold, last.isItalic == run.isItalic, last.isUnderlined == run.isUnderlined {
                    runs[runs.count - 1].text += run.text
                } else {
                    runs.append(run)
                }
            }
            lines.append(NoteLine(kind, runs, depth: kind == .plain || kind == .heading ? 0 : Int(indent / 24)))
            if next.location == NSNotFound { return lines }
            start = end + 1
        }
    }
}

/// One stretch of text between two tables, as high as its words.
struct NoteWriter: UIViewRepresentable {
    var start: [NoteLine]
    var desk: NoteDesk
    var change: ([NoteLine]) -> Void

    func makeUIView(context: Context) -> UITextView {
        let view = UITextView()
        view.showsVerticalScrollIndicator = false
        view.backgroundColor = .clear
        view.isScrollEnabled = false
        view.textContainerInset = .zero
        view.textContainer.lineFragmentPadding = 0
        view.tintColor = NoteLook.cream
        view.keyboardAppearance = .dark
        view.setContentCompressionResistancePriority(.defaultLow, for: .horizontal)
        view.attributedText = NoteLook.text(start)
        view.typingAttributes = NoteLook.attributes(paragraph: NoteLook.paragraph(.plain))
        view.delegate = context.coordinator
        view.accessibilityLabel = "Note"
        let tap = UITapGestureRecognizer(target: context.coordinator, action: #selector(Writer.tapped))
        tap.delegate = context.coordinator
        view.addGestureRecognizer(tap)
        context.coordinator.view = view
        return view
    }

    func updateUIView(_ view: UITextView, context: Context) { context.coordinator.change = change }
    func sizeThatFits(_ proposal: ProposedViewSize, uiView: UITextView, context: Context) -> CGSize? {
        guard let width = proposal.width, width.isFinite, width > 0 else { return nil }
        return CGSize(width: width, height: max(30, uiView.sizeThatFits(CGSize(width: width, height: .greatestFiniteMagnitude)).height))
    }
    func makeCoordinator() -> Writer { Writer(desk: desk, change: change) }

    final class Writer: NSObject, UITextViewDelegate, UIGestureRecognizerDelegate {
        let desk: NoteDesk
        var change: ([NoteLine]) -> Void
        weak var view: UITextView?
        init(desk: NoteDesk, change: @escaping ([NoteLine]) -> Void) { (self.desk, self.change) = (desk, change) }

        func textViewDidBeginEditing(_ view: UITextView) { desk.writer = self; look() }
        func textViewDidEndEditing(_ view: UITextView) { if desk.writer === self { desk.writer = nil } }
        func textViewDidChange(_ view: UITextView) { tell() }
        func textViewDidChangeSelection(_ view: UITextView) { look() }

        private func tell() {
            guard let view else { return }
            view.invalidateIntrinsicContentSize()
            change(NoteLook.lines(view.attributedText))
        }

        /// What the toolbar shows as pressed.
        private func look() {
            guard let view, desk.writer === self else { return }
            let marks = view.typingAttributes
            desk.isBold = marks[NoteLook.bold] != nil
            desk.isItalic = marks[NoteLook.italic] != nil
            desk.isUnderlined = marks[NoteLook.underlined] != nil
            desk.kind = kind(at: view.selectedRange.location).kind
        }

        // MARK: Lines

        private func line(at place: Int) -> NSRange {
            let whole = (view?.text ?? "") as NSString
            var range = whole.lineRange(for: NSRange(location: min(place, whole.length), length: 0))
            if range.length > 0, whole.substring(with: NSRange(location: NSMaxRange(range) - 1, length: 1)) == "\n" { range.length -= 1 }
            return range
        }

        private func kind(at place: Int) -> (kind: NoteLine.Kind, sign: Int, range: NSRange) {
            guard let view else { return (.plain, 0, NSRange()) }
            let range = line(at: place)
            var (kind, sign) = NoteLook.kind(of: (view.text as NSString).substring(with: range))
            if sign == 0, range.length > 0, view.textStorage.attribute(NoteLook.heading, at: range.location, effectiveRange: nil) != nil { kind = .heading }
            return (kind, sign, range)
        }

        func textView(_ view: UITextView, shouldChangeTextIn range: NSRange, replacementText text: String) -> Bool {
            let now = kind(at: range.location)
            if text == "\n" {
                if now.sign > 0 {
                    // Return on an empty line of a list ends the list.
                    if now.range.length == now.sign {
                        rewrite(now.range, NoteLine(.plain))
                        return false
                    }
                    let next: NoteLine.Kind = if case .check = now.kind { .check(false) } else { now.kind }
                    insert("\n", then: next, at: range)
                    return false
                }
                if now.kind == .heading {
                    insert("\n", then: .plain, at: range)
                    return false
                }
            }
            // Deleting into the sign of a list takes the whole sign.
            if text.isEmpty, now.sign > 0, range.length == 1, range.location >= now.range.location, range.location < now.range.location + now.sign {
                let old = NoteLook.lines(view.attributedText.attributedSubstring(from: now.range)).first
                rewrite(now.range, NoteLine(.plain, old?.runs ?? []), cursor: now.range.location)
                return false
            }
            return true
        }

        private func insert(_ words: String, then kind: NoteLine.Kind, at range: NSRange) {
            guard let view else { return }
            let line = self.kind(at: range.location)
            let rest = NSRange(location: NSMaxRange(range), length: max(0, NSMaxRange(line.range) - NSMaxRange(range)))
            let tail = NoteLook.lines(view.attributedText.attributedSubstring(from: rest)).first?.runs ?? []
            let number = Int((view.text as NSString).substring(with: line.range).prefix { $0.isNumber }) ?? 0
            let depth = NoteLook.lines(view.attributedText.attributedSubstring(from: line.range)).first?.depth ?? 0
            let new = NSMutableAttributedString(string: words, attributes: view.typingAttributes)
            let next = NoteLook.text([NoteLine(kind, tail, depth: depth)])
            if kind == .number { next.replaceCharacters(in: NSRange(location: 0, length: 2), with: "\(number + 1).") }
            new.append(next)
            let sign = NoteLook.kind(of: next.string).sign
            replace(NSRange(location: range.location, length: range.length + rest.length), new, cursor: range.location + (words as NSString).length + sign)
            view.typingAttributes = NoteLook.attributes(paragraph: NoteLook.paragraph(kind, depth: depth))
        }

        private func rewrite(_ range: NSRange, _ line: NoteLine, cursor: Int? = nil) {
            let text = NoteLook.text([line])
            replace(range, text, cursor: cursor ?? range.location + text.length)
            view?.typingAttributes = NoteLook.attributes(isHeading: line.kind == .heading, paragraph: NoteLook.paragraph(line.kind, depth: line.depth))
        }

        /// Every change of ours can be undone like typing.
        private func replace(_ range: NSRange, _ text: NSAttributedString, cursor: Int) {
            guard let view else { return }
            let before = view.attributedText.attributedSubstring(from: range), old = view.selectedRange.location
            view.undoManager?.registerUndo(withTarget: self) { $0.replace(NSRange(location: range.location, length: text.length), before, cursor: old) }
            view.textStorage.replaceCharacters(in: range, with: text)
            view.selectedRange = NSRange(location: min(cursor, view.textStorage.length), length: 0)
            tell()
            look()
        }

        // MARK: The toolbar

        func mark(_ key: NSAttributedString.Key) {
            guard let view else { return }
            let chosen = view.selectedRange, isOn = view.typingAttributes[key] != nil
            func with(_ marks: [NSAttributedString.Key: Any]) -> [NSAttributedString.Key: Any] {
                NoteLook.attributes(
                    isBold: key == NoteLook.bold ? !isOn : marks[NoteLook.bold] != nil, isItalic: key == NoteLook.italic ? !isOn : marks[NoteLook.italic] != nil,
                    isUnderlined: key == NoteLook.underlined ? !isOn : marks[NoteLook.underlined] != nil,
                    isHeading: marks[NoteLook.heading] != nil, paragraph: marks[.paragraphStyle] as? NSParagraphStyle ?? NoteLook.paragraph(.plain))
            }
            if chosen.length == 0 {
                view.typingAttributes = with(view.typingAttributes)
            } else {
                let new = NSMutableAttributedString(attributedString: view.attributedText.attributedSubstring(from: chosen))
                new.enumerateAttributes(in: NSRange(location: 0, length: new.length)) { marks, part, _ in new.setAttributes(with(marks), range: part) }
                replace(chosen, new, cursor: NSMaxRange(chosen))
                view.selectedRange = chosen
            }
            look()
        }

        func turn(into kind: NoteLine.Kind) {
            guard let view else { return }
            let now = self.kind(at: view.selectedRange.location)
            let isSame =
                switch (now.kind, kind) {
                case (.check, .check): true
                default: now.kind == kind
                }
            let old = NoteLook.lines(view.attributedText.attributedSubstring(from: now.range)).first
            rewrite(now.range, NoteLine(isSame ? .plain : kind, old?.runs ?? [], depth: old?.depth ?? 0))
        }

        func undo() { view?.undoManager?.undo() }
        func close() { view?.resignFirstResponder() }

        // MARK: Ticking a line off

        func gestureRecognizer(_ tap: UIGestureRecognizer, shouldReceive touch: UITouch) -> Bool { check(at: touch.location(in: view)) != nil }

        private func check(at point: CGPoint) -> NSRange? {
            guard let view, let place = view.closestPosition(to: point) else { return nil }
            let now = kind(at: view.offset(from: view.beginningOfDocument, to: place))
            guard case .check = now.kind, let start = view.position(from: view.beginningOfDocument, offset: now.range.location) else { return nil }
            let sign = view.caretRect(for: start)
            return abs(point.x - sign.minX) < 34 && point.y > sign.minY - 6 && point.y < sign.maxY + 6 ? now.range : nil
        }

        @objc func tapped(_ tap: UITapGestureRecognizer) {
            guard let view, let range = check(at: tap.location(in: view)), var line = NoteLook.lines(view.attributedText.attributedSubstring(from: range)).first,
                case .check(let isDone) = line.kind
            else { return }
            line.kind = .check(!isDone)
            let cursor = view.selectedRange.location
            replace(range, NoteLook.text([line]), cursor: cursor)
            UIImpactFeedbackGenerator(style: .light).impactOccurred()
        }
    }
}

/// Which text is being written now, and what the toolbar can do to it.
@Observable
final class NoteDesk {
    fileprivate(set) weak var writer: NoteWriter.Writer?
    fileprivate(set) var isBold = false
    fileprivate(set) var isItalic = false
    fileprivate(set) var isUnderlined = false
    fileprivate(set) var kind = NoteLine.Kind.plain
}
