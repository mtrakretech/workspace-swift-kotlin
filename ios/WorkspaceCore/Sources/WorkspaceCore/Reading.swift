import Foundation

extension String {
    /// Kurdish and Arabic are read from the right. A Kurdish sentence may begin with a Latin name, so the letters are
    /// counted; a name that the server set apart with invisible marks says nothing about the sentence around it.
    public var readsFromRight: Bool {
        let sentence = Sides(self, withNames: false)
        let sides = sentence.isEmpty ? Sides(self, withNames: true) : sentence
        return sides.beginsRight || (sides.right > 0 && sides.right * 2 >= sides.left)
    }

    /// The same text for the screen. When a Kurdish sentence begins with a Latin name, a mark that nobody sees keeps the
    /// name at the sentence's beginning, on the right.
    public var sided: String { readsFromRight && !Sides(self, withNames: false).beginsRight ? "\u{200F}" + self : self }

    /// The parts that the server set apart: names of clients and people inside a sentence.
    var namesSetApart: [String] {
        var names: [String] = [], name: String?
        for letter in unicodeScalars {
            switch letter.value {
            case 0x2066 ... 0x2068: name = ""
            case 0x2069:
                if let name { names.append(name) }
                name = nil
            default: name?.unicodeScalars.append(letter)
            }
        }
        return names
    }
}

private struct Sides {
    var right = 0, left = 0, beginsRight = false
    var isEmpty: Bool { right + left == 0 }

    init(_ text: String, withNames: Bool) {
        var depth = 0
        for letter in text.unicodeScalars {
            switch letter.value {
            case 0x2066 ... 0x2068: depth += 1
            case 0x2069: depth = max(0, depth - 1)
            default:
                guard withNames || depth == 0, letter.properties.isAlphabetic else { continue }
                if letter.isFromRight {
                    if isEmpty { beginsRight = true }
                    right += 1
                } else {
                    left += 1
                }
            }
        }
    }
}

extension Unicode.Scalar {
    fileprivate var isFromRight: Bool { (0x0590 ... 0x08FF).contains(value) || (0xFB1D ... 0xFEFC).contains(value) }
}

/// A client's name with its logo, for places where the server sends only words.
public struct ClientLogo: Sendable, Equatable {
    public var name: String
    public var logo: String

    public init?(_ name: String?, _ logo: String?) {
        guard let name = name?.trimmingCharacters(in: .whitespacesAndNewlines), !name.isEmpty, let logo, !logo.isEmpty else { return nil }
        (self.name, self.logo) = (name, logo)
    }
}

extension [ClientLogo] {
    /// The logo of the client that a notification is about. A name that the server set apart counts first, then a whole
    /// name anywhere in the words, the longest one before a shorter one inside it.
    public func logo(in texts: [String]) -> String? {
        let apart = texts.flatMap(\.namesSetApart).map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
        for name in apart { if let found = first(where: { $0.name.compare(name, options: .caseInsensitive) == .orderedSame }) { return found.logo } }
        // A name of one or two letters is found in half of all sentences.
        let names = filter { $0.name.count > 2 }.sorted { $0.name.count > $1.name.count }
        for text in texts { if let found = names.first(where: { text.holds($0.name) }) { return found.logo } }
        return nil
    }
}

extension String {
    /// Whether the whole name stands in the text, not only as a part of a longer word. Kurdish endings may touch a Latin name.
    fileprivate func holds(_ name: String) -> Bool {
        var from = startIndex
        while let found = range(of: name, options: .caseInsensitive, range: from ..< endIndex) {
            let before = found.lowerBound > startIndex ? unicodeScalars[unicodeScalars.index(before: found.lowerBound)] : nil
            let after = found.upperBound < endIndex ? unicodeScalars[found.upperBound] : nil
            if !Self.isOneWord(before, name.unicodeScalars.first), !Self.isOneWord(name.unicodeScalars.last, after) { return true }
            from = index(after: found.lowerBound)
        }
        return false
    }

    private static func isOneWord(_ one: Unicode.Scalar?, _ other: Unicode.Scalar?) -> Bool {
        guard let one, let other else { return false }
        func isLetter(_ letter: Unicode.Scalar) -> Bool { letter.properties.isAlphabetic || letter.properties.numericType != nil }
        return isLetter(one) && isLetter(other) && one.isFromRight == other.isFromRight
    }
}
