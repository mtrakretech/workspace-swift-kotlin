import CoreGraphics

/// What a finger on the microphone means. The recording begins with the touch itself: held it ends with the finger,
/// after a short press it goes on by itself.
public struct VoiceHold: Sendable, Equatable {
    public enum Act: Sendable, Equatable { case start, send, cancel, lock }
    public private(set) var isLocked = false
    private var isDown = false
    private var isOver = false
    public init() {}

    /// Shorter than this it was a press and not a hold.
    public static let press = 0.35
    public static let cancels: CGFloat = -120
    public static let locks: CGFloat = -80

    public mutating func down() -> Act? {
        guard !isDown, !isLocked else { return nil }
        (isDown, isOver) = (true, false)
        return .start
    }
    public mutating func moved(x: CGFloat, y: CGFloat) -> Act? {
        guard isDown, !isOver, !isLocked else { return nil }
        if x < Self.cancels { isOver = true; return .cancel }
        if y < Self.locks { isLocked = true; return .lock }
        return nil
    }
    public mutating func up(after seconds: Double) -> Act? {
        guard isDown else { return nil }
        isDown = false
        guard !isOver, !isLocked else { return nil }
        if seconds < Self.press { isLocked = true; return .lock }
        return .send
    }
    /// Sent, thrown away or not begun at all.
    public mutating func end() { self = VoiceHold() }
}
