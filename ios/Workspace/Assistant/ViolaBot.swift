import SwiftUI

/// Viola's bot and its three helpers, moving as on the website: it wakes up, calls the others, and shows their names.
struct ViolaBot: View {
    var width: CGFloat = 340
    @Environment(\.accessibilityReduceMotion) private var isStill

    var body: some View {
        TimelineView(.animation(minimumInterval: 1 / 60, paused: isStill)) { time in
            Canvas { canvas, size in
                let share = size.width / 340
                canvas.scaleBy(x: share, y: share)
                Self.draw(&canvas, at: isStill ? 0 : time.date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: 10) / 10)
            }
        }
        .frame(width: width, height: width)
        .accessibilityElement().accessibilityLabel("Viola AI")
    }

    private struct Pose { var at: Double, x = 0.0, y = 0.0, scale = 1.0, turn = 0.0, shine = 1.0 }
    private struct Actor { var light: Color, mid: Color, dark: Color, poses: [Pose], eyes: [Pose] }

    /// The place between two poses, easing in and out as the website does.
    private static func pose(_ poses: [Pose], _ now: Double) -> Pose {
        guard let next = poses.firstIndex(where: { $0.at >= now }), next > 0 else { return poses.last(where: { $0.at <= now }) ?? poses[0] }
        let a = poses[next - 1], b = poses[next], t = b.at == a.at ? 1 : (now - a.at) / (b.at - a.at), ease = t * t * (3 - 2 * t)
        func mix(_ one: Double, _ two: Double) -> Double { one + (two - one) * ease }
        return Pose(at: now, x: mix(a.x, b.x), y: mix(a.y, b.y), scale: mix(a.scale, b.scale), turn: mix(a.turn, b.turn), shine: mix(a.shine, b.shine))
    }

    private static let gold = Color(hex: 0xF5EABE), ivory = Color(hex: 0xF9F4E0), shade = Color(hex: 0xCFC7A5)
    private static let hero = Actor(
        light: ivory, mid: gold, dark: shade,
        poses: [
            Pose(at: 0, turn: -4), Pose(at: 0.06, turn: -4), Pose(at: 0.11, x: -75, y: -75, scale: 0.3839, turn: 3), Pose(at: 0.28, x: -75, y: -75, scale: 0.3839, turn: 3),
            Pose(at: 0.335, turn: -3), Pose(at: 0.505, turn: -3),
            Pose(at: 0.56, x: -106, y: -102, scale: 0.2143), Pose(at: 0.71, x: -106, y: -102, scale: 0.2143), Pose(at: 0.765, turn: -4), Pose(at: 1, turn: -4)
        ],
        eyes: [
            Pose(at: 0, x: 8, y: -3, turn: -3), Pose(at: 0.06, x: 8, y: -3, turn: -3), Pose(at: 0.11, x: -4, y: 2.5, turn: 3), Pose(at: 0.18, x: -4, y: 2.5, turn: 3),
            Pose(at: 0.22, x: 6, y: -2, turn: -2), Pose(at: 0.28, x: 6, y: -2, turn: -2),
            Pose(at: 0.335, x: 7), Pose(at: 0.38, x: 7), Pose(at: 0.42, x: -10, y: 1.5, turn: -2), Pose(at: 0.505, x: -10, y: 1.5, turn: -2), Pose(at: 0.56, x: 6, y: -1.5),
            Pose(at: 0.71, x: 6, y: -1.5), Pose(at: 0.765, x: 8, y: -3, turn: -3), Pose(at: 1, x: 8, y: -3, turn: -3)
        ])
    private static func helper(
        _ light: UInt32, _ mid: UInt32, _ dark: UInt32, late: Double, from: (Double, Double), out: (Double, Double), turn: Double, away: (Double, Double), row: Double,
        gone: (Double, Double)
    ) -> Actor {
        let look = [Pose(at: 0, x: -3), Pose(at: 0.2, x: 5, y: -2), Pose(at: 0.6, x: 6, y: -1), Pose(at: 1, x: -3)]
        return Actor(
            light: Color(hex: light), mid: Color(hex: mid), dark: Color(hex: dark),
            poses: [
                Pose(at: 0, x: from.0, y: from.1, scale: 0.18, shine: 0), Pose(at: 0.065 + late, x: from.0, y: from.1, scale: 0.18, shine: 0),
                Pose(at: 0.115 + late, x: out.0, y: out.1, scale: 0.3839, turn: turn), Pose(at: 0.245, x: out.0, y: out.1, scale: 0.3839, turn: turn),
                Pose(at: 0.275, x: out.0, y: out.1 + 12, scale: 0.36, shine: 0.45), Pose(at: 0.325, x: away.0, y: away.1, scale: 0.16, shine: 0),
                Pose(at: 0.515 + late, x: away.0, y: away.1, scale: 0.16, shine: 0),
                Pose(at: 0.565 + late, x: -106, y: row, scale: 0.2143), Pose(at: 0.71, x: -106, y: row, scale: 0.2143),
                Pose(at: 0.755, x: gone.0, y: gone.1, scale: 0.12, shine: 0), Pose(at: 1, x: gone.0, y: gone.1, scale: 0.12, shine: 0)
            ], eyes: look)
    }
    private static let helpers = [
        helper(0xBCA4FF, 0x7C4DFF, 0x4B24B8, late: 0.01, from: (105, 115), out: (75, 75), turn: -5, away: (35, 50), row: 102, gone: (-85, 124)),
        helper(0xFF8A8E, 0xE13A3E, 0x991B1E, late: 0.005, from: (-25, 125), out: (-75, 75), turn: -3, away: (-35, 50), row: 34, gone: (-85, 56)),
        helper(0xFFC078, 0xE88B2D, 0xA6560E, late: 0, from: (65, -20), out: (75, -75), turn: 4, away: (35, -30), row: -34, gone: (-85, -12))
    ]
    private static let rings: [(fill: Color, line: Color, poses: [Pose])] = {
        func ring(_ late: Double, _ from: (Double, Double), _ out: (Double, Double), _ away: (Double, Double)) -> [Pose] {
            [
                Pose(at: 0, x: from.0, y: from.1, scale: 0.5, shine: 0), Pose(at: 0.065 + late, x: from.0, y: from.1, scale: 0.5, shine: 0),
                Pose(at: 0.115 + late, x: out.0, y: out.1), Pose(at: 0.245, x: out.0, y: out.1), Pose(at: 0.275, x: out.0, y: out.1 + 12, scale: 0.95, shine: 0.45),
                Pose(at: 0.325, x: away.0, y: away.1, scale: 0.45, shine: 0), Pose(at: 1, x: away.0, y: away.1, scale: 0.45, shine: 0)
            ]
        }
        return [
            (
                gold.opacity(0.05), gold.opacity(0.25),
                [
                    Pose(at: 0, x: -75, y: -75, scale: 0.7, shine: 0), Pose(at: 0.065, x: -75, y: -75, scale: 0.7, shine: 0), Pose(at: 0.11, x: -75, y: -75),
                    Pose(at: 0.28, x: -75, y: -75), Pose(at: 0.325, scale: 1.2, shine: 0), Pose(at: 1, scale: 1.2, shine: 0)
                ]
            ),
            (Color(hex: 0x2B190B).opacity(0.58), Color(hex: 0xE88B2D).opacity(0.38), ring(0, (65, -20), (75, -75), (35, -30))),
            (Color(hex: 0x2E0E12).opacity(0.58), Color(hex: 0xE13A3E).opacity(0.38), ring(0.005, (-25, 125), (-75, 75), (-35, 50))),
            (Color(hex: 0x191134).opacity(0.58), Color(hex: 0x7C4DFF).opacity(0.38), ring(0.01, (105, 115), (75, 75), (35, 50)))
        ]
    }()
    private static let names: [(text: String, y: Double, width: Double, fill: Color, line: Color, ink: Color)] = [
        ("Viola Ai", 36, 236, Color(hex: 0x24231F), gold.opacity(0.28), gold),
        ("Viola Agency", 104, 266, Color(hex: 0x261609).opacity(0.68), Color(hex: 0xE88B2D).opacity(0.42), Color(hex: 0xE59849)),
        ("Creative Viola", 172, 276, Color(hex: 0x2A0C11).opacity(0.68), Color(hex: 0xE13A3E).opacity(0.42), Color(hex: 0xD96B70)),
        ("Viola Clients", 240, 258, Color(hex: 0x160F2E).opacity(0.68), Color(hex: 0x7C4DFF).opacity(0.42), Color(hex: 0x8C6FF7))
    ]

    private static func draw(_ canvas: inout GraphicsContext, at now: Double) {
        var glow = canvas
        glow.addFilter(.blur(radius: 18))
        glow.fill(
            Path(ellipseIn: CGRect(x: 58, y: 238, width: 224, height: 51)),
            with: .radialGradient(Gradient(colors: [gold.opacity(0.18), .clear]), center: CGPoint(x: 170, y: 263), startRadius: 0, endRadius: 100))
        for ring in rings {
            let pose = pose(ring.poses, now), side = 138 * pose.scale
            guard pose.shine > 0.01 else { continue }
            var layer = canvas
            layer.opacity = pose.shine
            let circle = Path(ellipseIn: CGRect(x: 170 + pose.x - side / 2, y: 170 + pose.y - side / 2, width: side, height: side))
            layer.fill(circle, with: .color(ring.fill))
            layer.stroke(circle, with: .color(ring.line), lineWidth: 1.6)
        }
        // The names unroll from their circles, and roll up again.
        let open = Self.pose(
            [
                Pose(at: 0, y: 12, scale: 0, shine: 0), Pose(at: 0.545, y: 12, scale: 0, shine: 0), Pose(at: 0.585), Pose(at: 0.705), Pose(at: 0.745, y: 14, scale: 0, shine: 0),
                Pose(at: 1, y: 14, scale: 0, shine: 0)
            ], now)
        if open.shine > 0.01 {
            for name in names {
                var layer = canvas
                layer.opacity = open.shine
                let room = CGRect(x: 28, y: name.y + open.y, width: 64 + (name.width - 64) * open.scale, height: 64), pill = Path(roundedRect: room, cornerRadius: 32)
                layer.fill(pill, with: .color(name.fill))
                layer.stroke(pill, with: .color(name.line), lineWidth: 1.5)
                layer.clip(to: pill)
                layer.draw(Text(name.text).font(Font.viola(20, .medium, .title3)).foregroundStyle(name.ink), at: CGPoint(x: 98, y: room.midY), anchor: .leading)
            }
        }
        for actor in helpers + [hero] { draw(actor, on: canvas, at: now) }
    }

    private static func draw(_ actor: Actor, on canvas: GraphicsContext, at now: Double) {
        let place = pose(actor.poses, now)
        guard place.shine > 0.01 else { return }
        var layer = canvas
        layer.opacity = place.shine
        layer.translateBy(x: 170 + place.x, y: 170 + place.y)
        layer.rotate(by: .degrees(place.turn))
        layer.scaleBy(x: place.scale, y: place.scale)
        layer.translateBy(x: -112, y: -112)
        var body = layer
        body.addFilter(.shadow(color: .black.opacity(0.4), radius: 11, y: 10))
        body.drawLayer { on in for part in parts { on.fill(part.path, with: .color(part.colour(actor))) } }
        // The eyes look around inside the dark visor, and blink.
        let look = pose(actor.eyes, now), blink = [0.03, 0.2, 0.42, 0.64, 0.88].contains { abs(now - $0) < 0.006 } ? 0.12 : 1.0
        layer.clip(to: visor)
        layer.translateBy(x: 112 + look.x, y: 113 + look.y)
        layer.rotate(by: .degrees(look.turn))
        layer.addFilter(.shadow(color: Color(hex: 0xFFECB3).opacity(0.85), radius: 6))
        for x in [-27.0, 15] { layer.fill(Path(roundedRect: CGRect(x: x, y: -10 * blink, width: 12, height: 20 * blink), cornerRadius: 6), with: .color(Color(hex: 0xFFF6D6))) }
    }

    private static func shape(_ points: [(Double, Double)]) -> Path {
        Path { path in
            path.addLines(points.map { CGPoint(x: $0.0, y: $0.1) }); path.closeSubpath()
        }
    }
    private static let visor = shape([(58, 72), (112, 102), (166, 72), (166, 118), (112, 152), (58, 118)])
    private static let parts: [(path: Path, colour: (Actor) -> Color)] = [
        (shape([(56, 70), (112, 102), (168, 70), (168, 120), (112, 154), (56, 120)]), { _ in Color(hex: 0x121318) }),
        (shape([(58, 73), (112, 103), (166, 73), (166, 94), (112, 124), (58, 94)]), { _ in .white.opacity(0.05) }),
        (shape([(58, 28), (112, 60), (166, 28), (166, 72), (112, 102), (58, 72)]), { $0.mid }),
        (shape([(58, 28), (112, 60), (112, 102), (58, 72)]), { $0.light.opacity(0.4) }),
        (shape([(58, 66), (112, 96), (166, 66), (166, 72), (112, 102), (58, 72)]), { $0.dark }),
        (shape([(16, 52), (58, 78), (58, 118), (112, 151), (166, 118), (166, 78), (208, 52), (208, 130), (112, 198), (16, 130)]), { $0.mid }),
        (shape([(16, 52), (58, 78), (58, 118), (112, 151), (112, 198), (16, 130)]), { $0.light.opacity(0.34) }),
        (shape([(16, 121), (112, 189), (208, 121), (208, 130), (112, 198), (16, 130)]), { $0.dark })
    ]
}

/// Lines that write themselves and go away again.
struct TypedLines: View {
    private static let lines = ["What can I help you with?", "Bring your ideas to life.", "Create something with Viola Ai", "Creative Viola"]
    @State private var shown = lines[0]
    @Environment(\.accessibilityReduceMotion) private var isStill

    var body: some View {
        Text(shown + (isStill ? "" : " ")).font(.viola(26, .medium, .title1)).multilineTextAlignment(.center).frame(minHeight: 36).frame(maxWidth: .infinity)
            .accessibilityLabel(Self.lines[0])
            .task(id: isStill) {
                guard !isStill else { shown = Self.lines[0]; return }
                var line = 0
                while !Task.isCancelled {
                    let words = Self.lines[line % Self.lines.count]
                    for count in 0 ... words.count { shown = String(words.prefix(count)); try? await Task.sleep(for: .milliseconds(70)) }
                    try? await Task.sleep(for: .seconds(2.2))
                    for count in stride(from: words.count, through: 0, by: -1) { shown = String(words.prefix(count)); try? await Task.sleep(for: .milliseconds(32)) }
                    line += 1
                }
            }
    }
}
