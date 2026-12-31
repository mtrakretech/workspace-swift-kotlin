import SwiftUI
import WorkspaceCore

/// The website's own icons for the dock: an outline, and a filled one with cut-outs for the part that is open.
enum DockIcon: String, CaseIterable {
    case home, calendar, tools, profile, production, spaces, reports, chats

    fileprivate struct Piece {
        enum Ink { case line, body, detail, dot }
        var outline: Outline
        var ink: Ink
        init(_ ink: Ink, _ path: String) { (self.ink, outline) = (ink, Outline(path)) }
    }

    /// `body` is filled when the part is open; `detail` is then cut out of it.
    fileprivate static let pieces: [DockIcon: [Piece]] = [
        .home: [Piece(.body, "M4 10a3 3 0 0 1 1.15-2.36l5-3.9a3 3 0 0 1 3.7 0l5 3.9A3 3 0 0 1 20 10v8a2.5 2.5 0 0 1-2.5 2.5H15v-5a3 3 0 0 0-6 0v5H6.5A2.5 2.5 0 0 1 4 18Z")],
        .calendar: [
            Piece(.body, "M7.5 5h9A4.5 4.5 0 0 1 21 9.5v7a4.5 4.5 0 0 1-4.5 4.5h-9A4.5 4.5 0 0 1 3 16.5v-7A4.5 4.5 0 0 1 7.5 5Z"), Piece(.line, "M8 3v4m8-4v4"),
            Piece(.dot, "M6.35 13a1.15 1.15 0 1 0 2.3 0a1.15 1.15 0 1 0-2.3 0Z"), Piece(.dot, "M10.85 13a1.15 1.15 0 1 0 2.3 0a1.15 1.15 0 1 0-2.3 0Z"),
            Piece(.dot, "M15.35 13a1.15 1.15 0 1 0 2.3 0a1.15 1.15 0 1 0-2.3 0Z")
        ],
        .tools: [
            Piece(.line, "M8 6V5a4 4 0 0 1 8 0v1"), Piece(.body, "M7 6h10a4.5 4.5 0 0 1 4.5 4.5v6A4.5 4.5 0 0 1 17 21H7a4.5 4.5 0 0 1-4.5-4.5v-6A4.5 4.5 0 0 1 7 6Z"),
            Piece(.detail, "M3 11c0 3 3 4 7 4m4 0c4 0 7-1 7-4"),
            Piece(.detail, "M11.3 13h1.4a1.3 1.3 0 0 1 1.3 1.3v1.4a1.3 1.3 0 0 1-1.3 1.3h-1.4a1.3 1.3 0 0 1-1.3-1.3v-1.4a1.3 1.3 0 0 1 1.3-1.3Z")
        ],
        .profile: [Piece(.body, "M8 6.7a4 4 0 1 0 8 0a4 4 0 1 0-8 0Z"), Piece(.body, "M4 19a8 6.5 0 0 1 16 0v.5a1.5 1.5 0 0 1-1.5 1.5h-13A1.5 1.5 0 0 1 4 19.5Z")],
        .production: [
            Piece(.body, "m5 5 12-2.6a2.5 2.5 0 0 1 3 1.9l.6 2.7L3 11l-.5-2.5A3 3 0 0 1 5 5Z"), Piece(.body, "M3 11.5h18V19a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2Z"),
            Piece(.detail, "m7 5 2 4m5-5 2 3.5")
        ],
        .spaces: [
            Piece(.body, "M5 3h3a2 2 0 0 1 2 2v3a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2Z"),
            Piece(.body, "M16 14h3a2 2 0 0 1 2 2v3a2 2 0 0 1-2 2h-3a2 2 0 0 1-2-2v-3a2 2 0 0 1 2-2Z"),
            Piece(.line, "M6.5 10v5a2.5 2.5 0 0 0 2.5 2.5h5M10 6.5h5a2.5 2.5 0 0 1 2.5 2.5v5")
        ],
        .chats: [
            Piece(.body, "M12 3.6C17.2 3.6 21 7 21 11.4C21 15.8 17.2 19.2 12 19.2C10.9 19.2 9.9 19.05 9 18.8C7.7 19.7 6.1 20.4 4.4 20.4C3.9 20.4 3.7 19.85 4 19.5C4.7 18.7 5.2 17.8 5.4 16.8C3.9 15.4 3 13.5 3 11.4C3 7 6.8 3.6 12 3.6Z"),
            Piece(.dot, "M6.95 11.4a1.15 1.15 0 1 0 2.3 0a1.15 1.15 0 1 0-2.3 0Z"), Piece(.dot, "M10.85 11.4a1.15 1.15 0 1 0 2.3 0a1.15 1.15 0 1 0-2.3 0Z"),
            Piece(.dot, "M14.75 11.4a1.15 1.15 0 1 0 2.3 0a1.15 1.15 0 1 0-2.3 0Z")
        ],
        .reports: [
            Piece(.line, "M3 3v18h18"), Piece(.body, "M8 12a1 1 0 0 1 1 1v3a1 1 0 0 1-2 0v-3a1 1 0 0 1 1-1Z"), Piece(.body, "M13 6a1 1 0 0 1 1 1v9a1 1 0 0 1-2 0V7a1 1 0 0 1 1-1Z"),
            Piece(.body, "M18 9a1 1 0 0 1 1 1v6a1 1 0 0 1-2 0v-6a1 1 0 0 1 1-1Z")
        ]
    ]
}

nonisolated extension Outline {
    /// Drawn on a field of 24 by 24, made as large as the place it gets.
    func path(in rect: CGRect, field: CGFloat = 24) -> Path {
        let scale = min(rect.width, rect.height) / field
        func point(_ point: Point) -> CGPoint { CGPoint(x: rect.midX + (point.x - field / 2) * scale, y: rect.midY + (point.y - field / 2) * scale) }
        var path = Path()
        for step in steps {
            switch step {
            case .move(let to): path.move(to: point(to))
            case .line(let to): path.addLine(to: point(to))
            case .curve(let first, let second, let to): path.addCurve(to: point(to), control1: point(first), control2: point(second))
            case .close: path.closeSubpath()
            }
        }
        return path
    }
}

struct DockGlyph: View {
    var icon: DockIcon
    var isFilled: Bool
    /// The colour behind a filled icon, seen through its cut-outs.
    var hole: Color = Look.cream
    var size: CGFloat = 24

    var body: some View {
        Canvas { context, space in
            let place = CGRect(origin: .zero, size: space), width = min(space.width, space.height) / 24
            for piece in DockIcon.pieces[icon] ?? [] {
                let path = piece.outline.path(in: place)
                let line = StrokeStyle(lineWidth: (piece.ink == .detail ? 1.7 : 1.9) * width, lineCap: .round, lineJoin: .round)
                switch piece.ink {
                case .line: context.stroke(path, with: .foreground, style: line)
                case .body:
                    if isFilled { context.fill(path, with: .foreground) }
                    context.stroke(path, with: .foreground, style: line)
                case .detail: context.stroke(path, with: isFilled ? .color(hole) : .foreground, style: line)
                case .dot: context.fill(path, with: isFilled ? .color(hole) : .foreground)
                }
            }
        }
        .frame(width: size, height: size).accessibilityHidden(true)
    }
}
