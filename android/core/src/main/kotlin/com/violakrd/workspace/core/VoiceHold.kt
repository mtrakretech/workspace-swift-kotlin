package com.violakrd.workspace.core

/**
 * What a finger on the microphone means. The recording begins with the touch itself: held it ends with the finger,
 * after a short press it goes on by itself.
 */
public class VoiceHold {
    public enum class Act { Start, Send, Cancel, Lock }
    public var isLocked: Boolean = false
        private set
    private var isDown = false
    private var isOver = false

    public fun down(): Act? {
        if (isDown || isLocked) return null
        isDown = true; isOver = false
        return Act.Start
    }
    /** How far the finger went, in dp. */
    public fun moved(x: Float, y: Float): Act? {
        if (!isDown || isOver || isLocked) return null
        if (x < CANCELS) { isOver = true; return Act.Cancel }
        if (y < LOCKS) { isLocked = true; return Act.Lock }
        return null
    }
    public fun up(after: Long): Act? {
        if (!isDown) return null
        isDown = false
        if (isOver || isLocked) return null
        if (after < PRESS) { isLocked = true; return Act.Lock }
        return Act.Send
    }
    /** Sent, thrown away or not begun at all. */
    public fun end() { isLocked = false; isDown = false; isOver = false }

    public companion object {
        /** Shorter than this it was a press and not a hold. */
        public const val PRESS: Long = 350
        public const val CANCELS: Float = -120f
        public const val LOCKS: Float = -80f
    }
}
