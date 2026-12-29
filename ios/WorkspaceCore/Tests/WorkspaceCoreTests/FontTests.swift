import Foundation
import Testing
@testable import WorkspaceCore

struct FontTests {
    private func big(_ value: Int, _ size: Int) -> [UInt8] { (0 ..< size).map { UInt8(truncatingIfNeeded: value >> (8 * (size - 1 - $0))) } }
    private func number(_ data: Data, _ at: Int, _ size: Int) -> Int { data[at ..< at + size].reduce(0) { $0 << 8 | Int($1) } }

    /// A font with a head, one drawing and three names.
    private var font: Data {
        let family = "Old".utf16.flatMap { big(Int($0), 2) }, mac = Array("Old".utf8), full = "Old Bold".utf16.flatMap { big(Int($0), 2) }
        let records = [(3, 1, 0x409, 1, family.count, 0), (1, 0, 0, 1, mac.count, family.count), (3, 1, 0x409, 4, full.count, family.count + mac.count)]
        let name =
            big(0, 2) + big(3, 2) + big(6 + 36, 2) + records.flatMap { big($0.0, 2) + big($0.1, 2) + big($0.2, 2) + big($0.3, 2) + big($0.4, 2) + big($0.5, 2) } + family + mac
            + full
        let tables: [(String, [UInt8])] = [("glyf", [1, 2, 3, 4, 5]), ("head", [UInt8](repeating: 7, count: 54)), ("name", name)]
        var file = big(0x0001_0000, 4) + big(3, 2) + big(32, 2) + big(1, 2) + big(16, 2), at = 12 + 48, body: [UInt8] = []
        for (tag, bytes) in tables {
            file += Array(tag.utf8) + big(0, 4) + big(at, 4) + big(bytes.count, 4)
            let whole = bytes + [UInt8](repeating: 0, count: (4 - bytes.count % 4) % 4)
            body += whole
            at += whole.count
        }
        return Data(file + body)
    }

    @Test func aFontGetsNewNames() throws {
        let made = try FontFile.rename(font, [1: "Viola New"])
        // A font's words add up to one fixed number when its checksums are right.
        let sum = stride(from: 0, to: made.count, by: 4).reduce(UInt32(0)) { $0 &+ UInt32(number(made, $1, 4)) }
        #expect(sum == 0xB1B0_AFBA && made.count % 4 == 0)
        #expect(
            made.range(of: Data("Viola New".utf8)) != nil && made.range(of: Data("Viola New".utf16.flatMap { big(Int($0), 2) })) != nil
                && made.range(of: Data("Old Bold".utf16.flatMap { big(Int($0), 2) })) != nil)
        #expect(made.range(of: Data([1, 2, 3, 4, 5, 0, 0, 0])) != nil)
        #expect(try FontFile.rename(made, [1: "Old"]) == FontFile.rename(font, [1: "Old"]))
    }

    @Test func whatCannotBeRenamedStays() {
        #expect(throws: FontFile.Problem.self) { try FontFile.rename(font, [9: "Somebody"]) }
        #expect(throws: FontFile.Problem.self) { try FontFile.rename(Data("wOF2 and more bytes".utf8), [1: "A"]) }
        #expect(throws: FontFile.Problem.self) { try FontFile.rename(font, [1: "ڤیۆلا"]) }
        #expect(
            FontFile.problem([6: "Viola Bold"]) != nil && FontFile.problem([6: "Viola-Bold"]) == nil && FontFile.problem([:]) != nil && FontFile.safe("a/b:c.ttf") == "a_b_c.ttf")
    }

    @Test func zipFiles() throws {
        #expect(ZipFile.sum(Data("123456789".utf8)) == 0xCBF4_3926)
        let made = ZipFile.make([("A.ttf", Data("one".utf8)), ("a.ttf", Data("two".utf8)), ("ڤیۆلا.otf", Data())])
        let back = try ZipFile.read(made, most: 100, wants: { _ in true }) { $0 }
        #expect(back.map(\.name) == ["A.ttf", "a-2.ttf", "ڤیۆلا.otf"] && back[1].data == Data("two".utf8))
        let other = Data(
            base64Encoded:
                "UEsDBBQAAAAAACYWnV2GphA2BQAAAAUAAAALAAAAZm9udHMvQS50dGZoZWxsb1BLAwQUAAAAAAAmFp1dHyiqZwIAAAACAAAADgAAAF9fTUFDT1NYL3gudHRmbm9QSwMEFAAAAAAAJhadXcenizsEAAAABAAAAAsAAAByZWFkIG1lLnR4dHRleHRQSwECFAMUAAAAAAAmFp1dhqYQNgUAAAAFAAAACwAAAAAAAAAAAAAAgAEAAAAAZm9udHMvQS50dGZQSwECFAMUAAAAAAAmFp1dHyiqZwIAAAACAAAADgAAAAAAAAAAAAAAgAEuAAAAX19NQUNPU1gveC50dGZQSwECFAMUAAAAAAAmFp1dx6eLOwQAAAAEAAAACwAAAAAAAAAAAAAAgAFcAAAAcmVhZCBtZS50eHRQSwUGAAAAAAMAAwCuAAAAiQAAAAAA"
        )!
        let fonts = try ZipFile.read(other, most: 100, wants: { $0.hasSuffix(".ttf") }) { $0 }
        #expect(fonts.count == 1 && fonts[0].name == "A.ttf" && fonts[0].data == Data("hello".utf8))
        #expect(throws: ZipFile.Problem.self) { try ZipFile.read(other, most: 3, wants: { _ in true }) { $0 } }
        #expect(throws: ZipFile.Problem.self) { try ZipFile.read(Data("no zip".utf8), most: 3, wants: { _ in true }) { $0 } }
    }
}
