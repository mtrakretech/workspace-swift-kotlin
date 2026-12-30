import SwiftUI
import WorkspaceCore

// The one place that says which colour work has, after the website.

nonisolated extension WorkState {
    /// Nothing for open work: it stays dark, and its buttons carry the colours.
    var tint: Color? {
        switch self {
        case .open: nil
        case .done: Look.design
        case .published: Look.done
        }
    }

    fileprivate var strength: (from: Double, to: Double, line: Double) { self == .published ? (0.18, 0.05, 0.25) : (0.2, 0.045, 0.3) }

    var words: String {
        switch self {
        case .open: ""
        case .done: "Done"
        case .published: "Published"
        }
    }
}

nonisolated extension WorkType {
    private var names: String { "\(slug) \(name)".lowercased() }
    private var isVideo: Bool { names.contains("reel") || names.contains("video") }
    private var isDesign: Bool { names.contains("design") || slug == "post" || slug == "over-post" }

    /// Designs are yellow and reels red. Every other kind has the colour the server gives it.
    var accent: Color { isVideo ? Look.reel : isDesign ? Look.design : Color(server: color) ?? Look.quiet }
    var icon: String { isVideo ? "video" : isDesign ? "paintpalette" : "square.3.layers.3d" }
}

extension View {
    /// The surface of a card with work on it, in the colour of how far the work is.
    func surface(of state: WorkState, radius: CGFloat = 16) -> some View {
        background {
            RoundedRectangle(cornerRadius: radius).fill(Color(hex: 0x1D1D1D))
            if let tint = state.tint {
                RoundedRectangle(cornerRadius: radius).fill(
                    LinearGradient(colors: [tint.opacity(state.strength.from), tint.opacity(state.strength.to)], startPoint: .topLeading, endPoint: .bottomTrailing))
            }
        }
        .overlay { RoundedRectangle(cornerRadius: radius).strokeBorder((state.tint ?? .white).opacity(state.tint == nil ? 0.07 : state.strength.line)) }
        .animation(.smooth(duration: 0.35), value: state)
    }
}

/// A client's logo in the month. Work that is finished steps back to its dark outline there, as on the website.
struct MonthLogo: View {
    var entry: CalendarEntry
    var size: CGFloat

    var body: some View {
        let logo = Logo(address: entry.logoUrl ?? entry.client?.mainLogoUrl, name: entry.client?.name ?? "", size: size)
        if entry.status == .completed { Color(hex: 0x404040).frame(width: size, height: size).mask { logo } } else { logo }
    }
}

/// Comes in from a little below when it is first seen, as the website's cards do. Only inside something that scrolls.
private struct Rising: ViewModifier {
    var delay: Double
    var duration: Double
    var distance: CGFloat
    var scale: CGFloat
    @State private var isHere = false
    @Environment(\.accessibilityReduceMotion) private var isCalm

    func body(content: Content) -> some View {
        content.opacity(isHere || isCalm ? 1 : 0).scaleEffect(isHere || isCalm ? 1 : scale).offset(y: isHere || isCalm ? 0 : distance)
            .onScrollVisibilityChange(threshold: 0.08) { isSeen in
                if isSeen, !isHere { withAnimation(.timingCurve(0.16, 1, 0.3, 1, duration: duration).delay(delay)) { isHere = true } }
            }
    }
}

extension View {
    func rising(after delay: Double = 0, duration: Double = 0.32, from distance: CGFloat = 12, scale: CGFloat = 1) -> some View {
        modifier(Rising(delay: delay, duration: duration, distance: distance, scale: scale))
    }
}

/// A number that counts up to itself when it is first seen.
struct CountOnce: View {
    var value: Int
    @State private var shown = 0.0
    @State private var isSeen = false
    @Environment(\.accessibilityReduceMotion) private var isCalm

    var body: some View {
        Counting(value: isCalm ? Double(value) : shown).monospacedDigit().accessibilityElement().accessibilityLabel("\(value)")
            .onScrollVisibilityChange(threshold: 0.08) { seen in
                guard seen, !isSeen else { return }
                isSeen = true
                withAnimation(.timingCurve(0.33, 1, 0.68, 1, duration: 1.1).delay(0.4)) { shown = Double(value) }
            }
            .onChange(of: value) { if isSeen { withAnimation(.timingCurve(0.33, 1, 0.68, 1, duration: 0.6)) { shown = Double(value) } } }
    }

    private struct Counting: View, Animatable {
        var value: Double
        var animatableData: Double {
            get { value }
            set { value = newValue }
        }
        var body: some View { Text("\(Int(value + 0.001))") }
    }
}
