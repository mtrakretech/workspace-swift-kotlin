import SwiftUI

/// The website's movement on Reports: what comes on screen draws itself, and does so again when it comes back.
nonisolated enum Arrival {
    /// cubic-bezier(.16, 1, .3, 1)
    static func rise(_ seconds: Double) -> Animation { .timingCurve(0.16, 1, 0.3, 1, duration: seconds) }
    /// 1 - (1 - t)³, the curve of the website's counter.
    static func count(_ seconds: Double) -> Animation { .timingCurve(1 / 3, 1, 2 / 3, 1, duration: seconds) }

    /// A chart draws for 0.9 seconds, and each of its parts begins a moment after the one before it.
    static let chart = 1.2
    static func part(_ time: Double, _ place: Int, set: Int = 0) -> Double {
        let share = min(1, max(0, (time - min(Double(place) * 0.035 + Double(set) * 0.065, 0.3)) / 0.9))
        return share < 0.5 ? 4 * share * share * share : 1 - pow(2 - 2 * share, 3) / 2
    }
}

extension EnvironmentValues {
    /// How high the whole screen is, with what lies behind its bars.
    @Entry var arrivalHeight: CGFloat = 0
}

extension View {
    /// Says when it comes into the screen and when it leaves. SwiftUI's own way does not count what is seen behind the glass bars.
    fileprivate func seen(_ share: CGFloat, _ action: @escaping (Bool) -> Void) -> some View { modifier(Seen(share: share, action: action)) }

    /// Follows the scrolling. A new `key` plays the arrival again while the view is on screen.
    func arrives(_ isIn: Binding<Bool>, key: some Equatable = 0, isOnce: Bool = false) -> some View { modifier(Arrives(isIn: isIn, key: key, isOnce: isOnce)) }

    /// A card comes up a little, once.
    func cardArrives(after delay: Double = 0) -> some View { modifier(CardArrives(delay: delay)) }
}

private struct Seen: ViewModifier {
    var share: CGFloat
    var action: (Bool) -> Void
    @Environment(\.arrivalHeight) private var high

    func body(content: Content) -> some View {
        content.onGeometryChange(for: Bool.self) { [high, share] place in
            let frame = place.frame(in: .global)
            return high > 0 && frame.height > 0 && min(frame.maxY, high) - max(frame.minY, 0) >= frame.height * share
        } action: {
            action($0)
        }
    }
}

private struct Arrives<Key: Equatable>: ViewModifier {
    @Binding var isIn: Bool
    var key: Key
    var isOnce: Bool
    @State private var isSeen = false

    func body(content: Content) -> some View {
        content
            .seen(0.15) { seen in
                isSeen = seen
                if seen { isIn = true } else if !isOnce { isIn = false }
            }
            .onChange(of: key) {
                guard isSeen, !isOnce else { return }
                isIn = false
                // The empty chart has to be drawn once before it can grow again.
                Task {
                    try? await Task.sleep(for: .milliseconds(30))
                    if isSeen { isIn = true }
                }
            }
    }
}

private struct CardArrives: ViewModifier {
    var delay: Double
    @State private var isHere = false
    @Environment(\.accessibilityReduceMotion) private var isCalm

    func body(content: Content) -> some View {
        let isThere = isHere || isCalm
        content.opacity(isThere ? 1 : 0).scaleEffect(isThere ? 1 : 0.97).offset(y: isThere ? 0 : 12)
            .onAppear { withAnimation(Arrival.rise(0.32).delay(delay)) { isHere = true } }
    }
}

/// A number that counts up when it comes on screen, and rolls to the next one when the month or the client changes.
struct CountUp: View {
    var value: Int
    var delay = 0.0
    var alignment: Alignment = .leading
    @State private var shown = 0.0
    @State private var isSeen = false
    @Environment(\.accessibilityReduceMotion) private var isCalm

    var body: some View {
        // The last number holds the place, so nothing beside it moves.
        Text("\(value)").monospacedDigit().hidden()
            .overlay(alignment: alignment) { Counting(number: isCalm ? Double(value) : shown).monospacedDigit().fixedSize().opacity(isSeen || isCalm ? 1 : 0) }
            .seen(0.2) { seen in
                isSeen = seen
                if seen { withAnimation(Arrival.count(1.1).delay(0.4 + delay)) { shown = Double(value) } } else { shown = 0 }
            }
            .onChange(of: value) { if isSeen { withAnimation(Arrival.count(0.9)) { shown = Double(value) } } }
            .accessibilityElement().accessibilityLabel("\(value)")
    }
}

private struct Counting: View, Animatable {
    var number: Double
    var animatableData: Double {
        get { number }
        set { number = newValue }
    }
    var body: some View { Text("\(Int(number + 0.0001))") }
}
