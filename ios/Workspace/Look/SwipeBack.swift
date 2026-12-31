import SwiftUI

extension View {
    /// From the left edge back, as on every page, also where a view covers the whole screen.
    /// The view goes with the finger. With `follows` off it only closes, for views that leave in a way of their own or ask first.
    func swipesBack(isOn: Bool = true, follows: Bool = true, _ close: @escaping () -> Void) -> some View { modifier(EdgeBack(isOn: isOn, follows: follows, close: close)) }
}

private struct EdgeBack: ViewModifier {
    var isOn: Bool
    var follows: Bool
    var close: () -> Void
    @State private var pull: CGFloat = 0
    @State private var width: CGFloat = 0
    @State private var isGone = false

    @ViewBuilder func body(content: Content) -> some View {
        if follows { pulled(content).presentationBackground(.clear) } else { pulled(content) }
    }

    private func pulled(_ content: Content) -> some View {
        content.offset(x: follows ? pull : 0)
            .background { if follows { Color.black.opacity(width > 0 ? 0.45 * (1 - pull / width) : 0).ignoresSafeArea() } }
            .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
            .gesture(EdgePull(isOn: isOn && !isGone) { pull = max(0, $0) } ended: { way, speed in
                guard way + speed * 0.2 > width * 0.4 else { return withAnimation(.snappy(duration: 0.25)) { pull = 0 } }
                isGone = true
                guard follows else {
                    close()
                    // A question may come first, and the answer may be to stay.
                    return (pull, isGone) = (0, false)
                }
                withAnimation(.easeOut(duration: 0.2)) { pull = width } completion: {
                    var still = Transaction()
                    still.disablesAnimations = true
                    withTransaction(still) { close() }
                }
            })
    }
}

/// The system's own pull from the left edge. Whatever else a finger could do waits for it, which takes no time away from the edge.
private struct EdgePull: UIGestureRecognizerRepresentable {
    var isOn: Bool
    var moved: (CGFloat) -> Void
    var ended: (CGFloat, CGFloat) -> Void

    final class First: NSObject, UIGestureRecognizerDelegate {
        func gestureRecognizer(_ gesture: UIGestureRecognizer, shouldBeRequiredToFailBy other: UIGestureRecognizer) -> Bool { true }
    }
    func makeCoordinator(converter: CoordinateSpaceConverter) -> First { First() }
    func makeUIGestureRecognizer(context: Context) -> UIScreenEdgePanGestureRecognizer {
        let pull = UIScreenEdgePanGestureRecognizer()
        pull.edges = .left
        pull.delegate = context.coordinator
        return pull
    }
    func updateUIGestureRecognizer(_ pull: UIScreenEdgePanGestureRecognizer, context: Context) { pull.isEnabled = isOn }
    func handleUIGestureRecognizerAction(_ pull: UIScreenEdgePanGestureRecognizer, context: Context) {
        let way = pull.translation(in: pull.view).x
        switch pull.state {
        case .changed: moved(way)
        case .ended: ended(way, pull.velocity(in: pull.view).x)
        case .cancelled, .failed: ended(0, 0)
        default: break
        }
    }
}
