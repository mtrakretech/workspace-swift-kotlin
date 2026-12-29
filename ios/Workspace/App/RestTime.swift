import UIKit

/// The time that iOS gives for work which goes on when the app leaves the screen. iOS closes an app that does not hand the
/// time back before it is over, so this always does.
final class RestTime {
    private var id = UIBackgroundTaskIdentifier.invalid

    /// `isOver` runs when iOS wants the time back before the work is done.
    init(_ name: String, isOver: (@MainActor () -> Void)? = nil) {
        id = UIApplication.shared.beginBackgroundTask(withName: name) {
            isOver?()
            self.end()
        }
    }

    func end() {
        guard id != .invalid else { return }
        UIApplication.shared.endBackgroundTask(id)
        id = .invalid
    }
}
