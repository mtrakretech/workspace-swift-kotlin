import Foundation

/// Writes new names into a font file and leaves everything else in it as it is, byte for byte.
public enum FontFile {
    public struct Problem: LocalizedError, Equatable { public var errorDescription: String?; public init(errorDescription: String?) { self.errorDescription = errorDescription } }

    /// The names that a font carries, by the number the format gives them.
    public static let names: [(id: Int, title: String)] = [
        (1, "Family"), (2, "Style"), (4, "Full name"), (6, "PostScript name"), (5, "Version"), (0, "Copyright"), (7, "Trademark"), (8, "Manufacturer"), (9, "Designer"),
        (10, "Description"),
        (11, "Manufacturer's website"), (12, "Designer's website"), (13, "Licence"), (14, "Licence website"), (16, "Typographic family"), (17, "Typographic style")
    ]

    public static func problem(_ names: [Int: String]) -> String? {
        if names.isEmpty { return "Fill in at least one name." }
        if let script = names[6], script.wholeMatch(of: /[\x21-\x7e]{1,63}/) == nil { return "A PostScript name has 1 to 63 English letters or signs, and no spaces." }
        return nil
    }

    private struct Table { var tag: String; var bytes: [UInt8] }
    private static func two(_ bytes: [UInt8], _ at: Int) -> Int { Int(bytes[at]) << 8 | Int(bytes[at + 1]) }
    private static func four(_ bytes: [UInt8], _ at: Int) -> Int { two(bytes, at) << 16 | two(bytes, at + 2) }
    private static func put(_ value: Int, _ size: Int, _ bytes: inout [UInt8], _ at: Int) {
        for step in 0 ..< size { bytes[at + step] = UInt8(truncatingIfNeeded: value >> (8 * (size - 1 - step))) }
    }

    private static func tables(_ file: [UInt8]) throws -> [Table] {
        guard file.count >= 12, [0x0001_0000, 0x4F54_544F, 0x7472_7565].contains(four(file, 0)) else {
            throw Problem(errorDescription: "Only TTF and OTF files can be renamed. This one stays as it is.")
        }
        let count = two(file, 4)
        guard (1 ... 200).contains(count), 12 + count * 16 <= file.count else { throw Problem(errorDescription: "This font file is damaged.") }
        return try (0 ..< count).map { one in
            let at = 12 + one * 16, offset = four(file, at + 8), length = four(file, at + 12)
            guard offset <= file.count, length <= file.count - offset else { throw Problem(errorDescription: "This font file is damaged.") }
            return Table(tag: String(decoding: file[at ..< at + 4], as: UTF8.self), bytes: Array(file[offset ..< offset + length]))
        }
    }

    /// Gives every language's record of these names the new words. A name that the font does not have is not added.
    public static func rename(_ data: Data, _ names: [Int: String]) throws -> Data {
        let file = [UInt8](data)
        var tables = try tables(file)
        if let sign = tables.first(where: { $0.tag == "DSIG" }), sign.bytes.count != 8 || two(sign.bytes, 4) != 0 {
            throw Problem(errorDescription: "This font is signed by its maker, and a change would break the signature.")
        }
        guard let place = tables.firstIndex(where: { $0.tag == "name" }), tables[place].bytes.count >= 6 else { throw Problem(errorDescription: "This font has no names.") }
        let table = tables[place].bytes, count = two(table, 2), storage = two(table, 4)
        guard two(table, 0) == 0, 6 + count * 12 <= table.count, storage <= table.count else {
            throw Problem(errorDescription: "The names of this font are written in a way that can't be changed here.")
        }
        var header = Array(table[0 ..< 6 + count * 12]), words: [UInt8] = [], found: Set<Int> = []
        put(header.count, 2, &header, 4)
        for record in 0 ..< count {
            let at = 6 + record * 12, platform = two(table, at), id = two(table, at + 6), length = two(table, at + 8), offset = two(table, at + 10)
            guard storage + offset + length <= table.count else { throw Problem(errorDescription: "This font file is damaged.") }
            var text = Array(table[storage + offset ..< storage + offset + length])
            if let name = names[id] {
                found.insert(id)
                if platform == 0 || platform == 3 {
                    text = name.utf16.flatMap { [UInt8($0 >> 8), UInt8($0 & 255)] }
                } else if platform == 1, name.utf8.allSatisfy({ (0x20 ... 0x7E).contains($0) }) {
                    text = Array(name.utf8)
                } else {
                    throw Problem(errorDescription: "This font keeps an old copy of the name that only holds English letters.")
                }
            }
            guard text.count <= 65535, words.count + text.count <= 65535 else { throw Problem(errorDescription: "The names are too long.") }
            put(text.count, 2, &header, at + 8)
            put(words.count, 2, &header, at + 10)
            words += text
        }
        if let missing = names.keys.sorted().first(where: { !found.contains($0) }) {
            throw Problem(errorDescription: "This font has no \((self.names.first { $0.id == missing }?.title ?? "such name").lowercased()), so it was not changed.")
        }
        tables[place].bytes = header + words
        guard let head = tables.firstIndex(where: { $0.tag == "head" }), tables[head].bytes.count >= 12 else { throw Problem(errorDescription: "This font file is damaged.") }
        put(0, 4, &tables[head].bytes, 8)
        var out = Array(file[0 ..< 12]) + [UInt8](repeating: 0, count: tables.count * 16), headAt = 0
        for (one, table) in tables.enumerated() {
            let at = 12 + one * 16
            if one == head { headAt = out.count }
            out.replaceSubrange(at ..< at + 4, with: file[at ..< at + 4])
            put(sum(table.bytes), 4, &out, at + 4)
            put(out.count, 4, &out, at + 8)
            put(table.bytes.count, 4, &out, at + 12)
            out += table.bytes + [UInt8](repeating: 0, count: (4 - table.bytes.count % 4) % 4)
        }
        put(0xB1B0_AFBA - sum(out), 4, &out, headAt + 8)
        return Data(out)
    }

    private static func sum(_ bytes: [UInt8]) -> Int {
        var sum: UInt32 = 0, at = 0
        while at < bytes.count {
            var word: UInt32 = 0
            for step in 0 ..< 4 { word = word << 8 | (at + step < bytes.count ? UInt32(bytes[at + step]) : 0) }
            sum &+= word
            at += 4
        }
        return Int(sum)
    }

    /// A file's name without signs that other systems refuse.
    public static func safe(_ name: String) -> String {
        let plain = String(name.map { "\\/:*?\"<>|".contains($0) || $0.unicodeScalars.allSatisfy { $0.value < 32 } ? "_" : $0 }.prefix(160))
        return plain.isEmpty ? "font" : plain
    }
}

/// Small ZIP files: made without packing, read with the phone's own unpacking.
public enum ZipFile {
    public struct Problem: LocalizedError, Equatable { public var errorDescription: String?; public init(errorDescription: String?) { self.errorDescription = errorDescription } }

    private static let sums: [UInt32] = (0 ..< 256).map { start in (0 ..< 8).reduce(UInt32(start)) { value, _ in value & 1 == 1 ? 0xEDB8_8320 ^ (value >> 1) : value >> 1 } }
    static func sum(_ data: Data) -> UInt32 { ~data.reduce(~UInt32(0)) { sums[Int(($0 ^ UInt32($1)) & 255)] ^ ($0 >> 8) } }

    private static func little(_ value: Int, _ size: Int) -> Data { Data((0 ..< size).map { UInt8(truncatingIfNeeded: value >> (8 * $0)) }) }

    /// Two files with one name get a number each.
    public static func make(_ files: [(name: String, data: Data)]) -> Data {
        var body = Data(), list = Data(), used: Set<String> = []
        for file in files {
            var name = file.name, number = 2
            while !used.insert(name.lowercased()).inserted {
                let dot = file.name.lastIndex(of: ".") ?? file.name.endIndex
                name = "\(file.name[..<dot])-\(number)\(file.name[dot...])"
                number += 1
            }
            let title = Data(name.utf8), size = file.data.count
            // Bit 11 says that the names are UTF-8. The day is 1 January 1980: a ZIP must have one.
            let about =
                little(20, 2) + little(0x800, 2) + little(0, 2) + little(0, 2) + little(33, 2) + little(Int(sum(file.data)), 4) + little(size, 4) + little(size, 4)
                + little(title.count, 2) + little(0, 2)
            list += little(0x0201_4B50, 4) + little(20, 2) + about + little(0, 2) + little(0, 2) + little(0, 2) + little(0, 4) + little(body.count, 4) + title
            body += little(0x0403_4B50, 4) + about + title + file.data
        }
        return body + list + little(0x0605_4B50, 4) + little(0, 4) + little(files.count, 2) + little(files.count, 2) + little(list.count, 4) + little(body.count, 4) + little(0, 2)
    }

    /// The files in a ZIP that `wants` asks for. `unpack` opens a packed one; its size is known before.
    public static func read(_ data: Data, most: Int, wants: (String) -> Bool, unpack: (Data) throws -> Data) throws -> [(name: String, data: Data)] {
        let file = [UInt8](data)
        func number(_ at: Int, _ size: Int) -> Int { (0 ..< size).reduce(0) { $0 | Int(file[at + $1]) << (8 * $1) } }
        let broken = Problem(errorDescription: "This ZIP file can't be opened.")
        guard file.count >= 22, let end = stride(from: file.count - 22, through: max(0, file.count - 65557), by: -1).first(where: { number($0, 4) == 0x0605_4B50 }) else {
            throw broken
        }
        var at = number(end + 16, 4), total = 0, found: [(name: String, data: Data)] = []
        for _ in 0 ..< number(end + 10, 2) {
            guard at + 46 <= file.count, number(at, 4) == 0x0201_4B50 else { throw broken }
            let way = number(at + 10, 2), packed = number(at + 20, 4), size = number(at + 24, 4), long = number(at + 28, 2), start = number(at + 42, 4)
            guard at + 46 + long <= file.count else { throw broken }
            let name = String(decoding: file[at + 46 ..< at + 46 + long], as: UTF8.self)
            at += 46 + long + number(at + 30, 2) + number(at + 32, 2)
            guard !name.hasSuffix("/"), !name.hasPrefix("__MACOSX/"), wants(name) else { continue }
            total += size
            guard total <= most else { throw Problem(errorDescription: "The files in this ZIP are too big together.") }
            guard start + 30 <= file.count, number(start, 4) == 0x0403_4B50 else { throw broken }
            let from = start + 30 + number(start + 26, 2) + number(start + 28, 2)
            guard from + packed <= file.count, way == 0 || way == 8 else { throw broken }
            let part = Data(file[from ..< from + packed]), whole = way == 0 ? part : try unpack(part)
            guard whole.count == size else { throw broken }
            found.append((String(name.split(separator: "/").last ?? "file"), whole))
        }
        return found
    }
}

/// A font that the team keeps.
public struct SharedFont: Decodable, Identifiable, Sendable, Equatable {
    var raw: [String: JSON]
    public init(from decoder: any Decoder) throws { raw = try [String: JSON](from: decoder) }
    public var id: String { raw["id"].words }
    public var name: String { raw["name"].words }
}

public extension Workspace {
    func sharedFonts() async throws -> [SharedFont] {
        struct Answer: Decodable, Sendable { var files: [SharedFont] }
        let answer: Answer = try await http.get("workspace/fonts")
        return answer.files
    }
    func shareFont(_ name: String, original: Data, edited: Data) async throws {
        var form = FormBody()
        form.add("name", name)
        form.add("original", file: original, named: name, type: "application/octet-stream")
        form.add("edited", file: edited, named: name, type: "application/octet-stream")
        _ = try await http.post("workspace/fonts", form: form)
    }
    nonisolated func sharedFont(_ font: SharedFont, isEdited: Bool) -> URL {
        http.site.appending(path: "clients-calendar/workspace/fonts/\(font.id)/\(isEdited ? "edited" : "original")")
    }
}
