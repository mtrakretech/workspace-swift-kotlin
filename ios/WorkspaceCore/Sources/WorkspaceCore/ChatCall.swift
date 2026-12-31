import Foundation

/// Calling somebody by name in a message: "@Sara Ali". The words are all that is sent, and the server finds the person in them again.
public enum ChatCall {
    private static func isLetter(_ one: Character) -> Bool { one.isLetter || one.isNumber || one == "_" }
    /// An address such as sara@example.com calls nobody.
    private static func opens(_ at: String.Index, in text: String) -> Bool {
        guard at > text.startIndex else { return true }
        let before = text[text.index(before: at)]
        return !isLetter(before) && before != "."
    }

    /// Where the name that is being written at the end begins, at its "@".
    private static func start(in text: String) -> String.Index? {
        guard let at = text.lastIndex(of: "@"), opens(at, in: text) else { return nil }
        let name = text[at...]
        return name.count <= 60 && !name.contains(where: \.isNewline) ? at : nil
    }

    /// Who can be meant by the name at the end of these words.
    public static func offers(for text: String, among people: [ChatPerson], me: Int) -> [ChatPerson] {
        guard let start = start(in: text) else { return [] }
        let name = text[text.index(after: start)...].lowercased()
        return people.filter { one in
            let whole = one.name.lowercased()
            return one.id != me && !whole.isEmpty && (whole.hasPrefix(name) || whole.split(separator: " ").contains { $0.hasPrefix(name) })
        }
    }

    public static func filled(_ text: String, with person: ChatPerson) -> String {
        guard let start = start(in: text) else { return text }
        return text[..<start] + "@" + person.name + " "
    }

    /// Every name that is called in these words. The longest one counts, so "@Sara Ali" is not Sara.
    public static func ranges(in text: String, names: [String]) -> [Range<String.Index>] {
        guard text.contains("@") else { return [] }
        let names = names.filter { !$0.isEmpty }.sorted { $0.count > $1.count }
        var found: [Range<String.Index>] = [], from = text.startIndex
        while let at = text[from...].firstIndex(of: "@") {
            from = text.index(after: at)
            guard opens(at, in: text) else { continue }
            for name in names {
                guard let range = text.range(of: name, options: [.caseInsensitive, .anchored], range: from ..< text.endIndex), range.upperBound == text.endIndex || !isLetter(text[range.upperBound]) else { continue }
                found.append(at ..< range.upperBound)
                from = range.upperBound
                break
            }
        }
        return found
    }
}
