import Foundation
import Testing
@testable import WorkspaceCore

private func apart(_ name: String) -> String { "\u{2068}\(name)\u{2069}" }

@Test func kurdishIsReadFromTheRightAlsoBehindALatinName() {
    #expect("سڵاو Karo، کارەکەت ئامادەیە".readsFromRight)
    #expect("Karo و 1 کەسی تر ستۆرییەکەتیان بەدڵ بوو.".readsFromRight)
    #expect("\(apart("Cedar Cafe Restaurant and Bakery")) پۆست کرا".readsFromRight)
    #expect("12 ڕیل".readsFromRight)
    #expect(!"Meeting with ئارام about the new menu".readsFromRight)
    #expect(!"Cedar Cafe".readsFromRight && !"".readsFromRight && !"14:20".readsFromRight)
    #expect(apart("سیدار").readsFromRight && !apart("Cedar").readsFromRight)
}

@Test func aSentenceThatBeginsWithALatinNameKeepsItsSide() {
    #expect("Karo ستۆرییەکەتی بەدڵ بوو".sided.unicodeScalars.first == "\u{200F}")
    #expect("ستۆری نوێ".sided == "ستۆری نوێ" && "New story".sided == "New story")
}

@Test func aNotificationShowsTheClientItIsAbout() throws {
    let known = [("Cedar", "cedar"), ("Cedar Cafe", "cafe"), ("Sample Bakery", "bakery"), ("سیدار", "kurdish"), ("AB", "short"), ("Karo Test", "")].compactMap { ClientLogo($0.0, $0.1) }
    #expect(known.count == 5)
    #expect(known.logo(in: ["پۆستی نوێ", "سڵاو Karo، ڕیلی \(apart("Sample Bakery")) پۆست کرا."]) == "bakery")
    // The employee's name is set apart too and is nobody's logo.
    #expect(known.logo(in: ["بۆ \(apart("cedar cafe")) لەلایەن \(apart("Lana Test"))"]) == "cafe")
    #expect(known.logo(in: ["Calendar reminder", "Cedar Cafe"]) == "cafe")
    #expect(known.logo(in: ["Cedarی نوێ"]) == "cedar")
    #expect(known.logo(in: ["Cedarwood is ready"]) == nil)
    #expect(known.logo(in: ["About Cedarwood and Cedar"]) == "cedar")
    #expect(known.logo(in: ["کاری سیدار تەواو بوو"]) == "kurdish")
    #expect(known.logo(in: ["Karo shared a story", "AB"]) == nil)
}
