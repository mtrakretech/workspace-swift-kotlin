import Foundation
import Testing
@testable import WorkspaceCore

struct OutlineTests {
    @Test func linesAndShortForms() {
        #expect(Outline("M8 3v4m8-4v4").steps == [.move(.init(8, 3)), .line(.init(8, 7)), .move(.init(16, 3)), .line(.init(16, 7))])
        #expect(Outline("m5 5 12-2.6L3 11Z").steps == [.move(.init(5, 5)), .line(.init(17, 2.4)), .line(.init(3, 11)), .close])
    }

    @Test func aHalfCircleGoesOverItsTop() {
        let steps = Outline("M8 12a4 4 0 0 1 8 0").steps
        guard steps.count == 3, case .curve(_, _, let top) = steps[1], case .curve(_, _, let end) = steps[2] else { Issue.record("not two quarters"); return }
        #expect(abs(top.x - 12) < 0.001 && abs(top.y - 8) < 0.001)
        #expect(end == .init(16, 12))
    }

    @Test func theHomeIconEndsWhereItBegan() {
        let steps = Outline("M4 10a3 3 0 0 1 1.15-2.36l5-3.9a3 3 0 0 1 3.7 0l5 3.9A3 3 0 0 1 20 10v8a2.5 2.5 0 0 1-2.5 2.5H15v-5a3 3 0 0 0-6 0v5H6.5A2.5 2.5 0 0 1 4 18Z").steps
        #expect(steps.last == .close)
        #expect(steps.contains(.line(.init(15, 20.5))))
        #expect(steps.contains { if case .curve(_, _, let to) = $0 { to == .init(4, 18) } else { false } })
    }
}
