import Foundation
import Testing
@testable import WorkspaceCore

struct NotesTests {
    private var notes: [Note] {
        get throws {
            struct Page: Decodable { var notes: [JSON] }
            return try Fixtures.read("notes", as: Page.self).notes.compactMap(Note.init)
        }
    }

    @Test func aRichNoteIsRead() throws {
        let note = try notes[0]
        let blocks = NoteText.blocks(note.body)
        #expect(
            blocks == [
                .line(NoteLine(.heading, text: "To bring")),
                .line(NoteLine(.check(true), [.init("Two "), .init("lights", bold: true)])),
                .line(NoteLine(.check(false), text: "The 50 mm lens")),
                .line(NoteLine(.plain)),
                .line(NoteLine(.plain, [.init("Call Lana & Rona before "), .init("nine", italic: true), .init(".")])),
                .line(NoteLine(.bullet, text: "Coffee first")),
                .line(NoteLine(.bullet, [.init("Then the "), .init("terrace", bold: true, italic: true)])),
                .table([["10:00", "Bar"], ["11:30", ""]])
            ])
        #expect(note.files.map(\.name) == ["plan.pdf"] && !note.isEmpty)
    }

    @Test func whatIsWrittenIsReadAlike() throws {
        let body = try notes[0].body
        #expect(NoteText.body(NoteText.blocks(body)) == body)
        let deep: [NoteBlock] = [
            .line(NoteLine(.number, text: "One")), .line(NoteLine(.bullet, [.init("a < b & c")], depth: 1)), .line(NoteLine(.number, text: "Two")), .line(NoteLine(.plain)),
            .line(NoteLine(.plain, text: "End"))
        ]
        #expect(NoteText.blocks(NoteText.body(deep)) == deep)
        #expect(NoteText.body(deep).contains("<ol><li>One</li><ul><li>a &lt; b &amp; c</li></ul><li>Two</li></ol><div><br></div><div>End</div>"))
    }

    @Test func plainNotesAndOddHTML() throws {
        #expect(NoteText.blocks(try notes[1].body).count == 2)
        #expect(NoteText.plain(try notes[0].body).hasPrefix("To bring\nTwo lights"))
        #expect(NoteText.blocks("<!--viola-rich-->First<div>Second</div><div>Third<br>Fourth</div>") == ["First", "Second", "Third", "Fourth"].map { .line(NoteLine(text: $0)) })
        #expect(NoteText.blocks("<!--viola-rich--><script").isEmpty)
        #expect(NoteText.blocks("<!--viola-rich--><p>&#1705;&nbsp;x &unknown; &</p>") == [.line(NoteLine(text: "ک x &unknown; &"))])
    }

    @Test func unknownFieldsOfANoteStay() throws {
        var note = try notes[0]
        note.title = "New"
        note.sketch = Data([1, 2, 3])
        #expect(note.raw["color"] == .string("kept") && note.sketch == Data([1, 2, 3]))
        #expect(note.raw["sketch"] == .string("data:image/png;base64,AQID"))
        note.sketch = nil
        #expect(note.raw["sketch"] == nil && Note().isEmpty && Note().id.count == 36)
    }
}
