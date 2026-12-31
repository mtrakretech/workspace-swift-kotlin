import SwiftUI
import WorkspaceCore

/// The page of Viola AI. While it answers, colour pours down from the upper edge.
struct AssistantPage: View {
    var model: AssistantModel
    /// Nothing is drawn once the colour has gone.
    @State private var isThere = false
    @State private var isLit = false

    var body: some View {
        ZStack {
            ChatPage(isLow: true)
            if isThere { AnswerGlow(isCalm: model.reply.map { !$0.text.isEmpty && $0.activity == nil } ?? true).opacity(isLit ? 1 : 0) }
        }
        .onChange(of: model.isAnswering, initial: true) { _, isAnswering in
            if isAnswering {
                isThere = true
                withAnimation(.smooth(duration: 0.9)) { isLit = true }
            } else if isThere {
                withAnimation(.smooth(duration: 1.8)) { isLit = false } completion: { if !model.isAnswering { isThere = false } }
            }
        }
    }
}

/// Cream, gold, honey, bronze and olive go from left to right over a lower edge that moves like a slow wave.
/// Full while Viola AI thinks, calmer as soon as there are words to read.
private struct AnswerGlow: View {
    var isCalm: Bool
    @State private var start = Date.now
    @State private var isOpen = false
    @Environment(\.accessibilityReduceMotion) private var isStill

    private typealias Tone = SIMD3<Double>
    private static func tone(_ hex: UInt32) -> Tone { Tone(Double(hex >> 16 & 255), Double(hex >> 8 & 255), Double(hex & 255)) / 255 }
    /// One round of the colours: the cream of the app, and only its near neighbours. The cream stays longest.
    private static let round: [(at: Double, tone: Tone)] = [
        (0, tone(0xB5A472)), (0.2, tone(0xB5A472)), (0.36, tone(0xB98F3A)), (0.52, tone(0xB87430)), (0.66, tone(0x9C5F3C)), (0.8, tone(0xA88A4A)), (0.9, tone(0x8C8A55)), (1, tone(0xB5A472))
    ]
    private static let seconds = 9.0, columns = 5
    /// How far down each row of the net lies, and how much colour is left there.
    private static let rows: [(y: Double, colour: Double)] = [(0, 0.95), (0.19, 0.44), (0.41, 0.13), (0.66, 0)]

    var body: some View {
        TimelineView(.animation(minimumInterval: 1 / 30, paused: isStill)) { time in
            let now = isStill ? 0 : max(0, time.date.timeIntervalSince(start))
            MeshGradient(width: Self.columns, height: Self.rows.count, points: Self.points(now), colors: Self.colours(now))
        }
        .scaleEffect(y: isOpen ? isCalm ? 0.74 : 1 : 0.35, anchor: .top).opacity(isCalm ? 0.62 : 1)
        .animation(.smooth(duration: 1.4), value: isCalm)
        .onAppear { withAnimation(.smooth(duration: 1.3)) { isOpen = true } }
        .ignoresSafeArea().allowsHitTesting(false).accessibilityHidden(true)
    }

    private static func points(_ now: Double) -> [SIMD2<Float>] {
        rows.indices.flatMap { row in
            (0 ..< columns).map { column in
                let x = Double(column) / Double(columns - 1), depth = Double(row) / Double(rows.count - 1)
                let wave = sin(now * 0.85 + x * 4.6) * 0.08 + sin(now * 0.53 - x * 2.8) * 0.06
                return SIMD2(Float(x), Float(rows[row].y + wave * depth))
            }
        }
    }

    private static func colours(_ now: Double) -> [Color] {
        rows.flatMap { row in
            (0 ..< columns).map { column in
                // The right side follows the left one.
                let tone = tone(at: now / seconds - Double(column) / Double(columns - 1) * 0.13)
                return Color(red: tone.x, green: tone.y, blue: tone.z, opacity: row.colour)
            }
        }
    }

    private static func tone(at way: Double) -> Tone {
        guard way > 0 else { return round[0].tone }
        let place = way.truncatingRemainder(dividingBy: 1), next = round.firstIndex { $0.at >= place } ?? round.count - 1
        guard next > 0 else { return round[0].tone }
        let (a, b) = (round[next - 1], round[next]), part = (place - a.at) / (b.at - a.at), ease = part * part * (3 - 2 * part)
        return a.tone + (b.tone - a.tone) * ease
    }
}
