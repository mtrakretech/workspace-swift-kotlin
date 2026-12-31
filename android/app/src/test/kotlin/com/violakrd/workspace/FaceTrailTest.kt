package com.violakrd.workspace

import androidx.compose.ui.geometry.Offset
import com.violakrd.workspace.ui.chats.FaceTrail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Where a small face comes from when somebody has read further. */
class FaceTrailTest {
    private val trail = FaceTrail()

    @Test fun `a face comes from the message it stood under`() {
        assertNull("nowhere before", trail.from(2, "a", now = 0))
        trail.stands(2, "a", Offset(300f, 100f))
        assertEquals(Offset(300f, 100f), trail.from(2, "b", now = 10))
        assertNull("somebody else", trail.from(3, "b", now = 10))
    }

    @Test fun `scrolled away and back it stays where it is`() {
        trail.stands(2, "a", Offset(300f, 100f))
        trail.left(2, "a", now = 50)
        assertNull(trail.from(2, "a", now = 60))
    }

    @Test fun `it still comes from a place that was left a moment ago, not from one left long ago`() {
        trail.stands(2, "a", Offset(300f, 100f))
        trail.left(2, "a", now = 50)
        assertEquals(Offset(300f, 100f), trail.from(2, "b", now = 100))
        assertNull(trail.from(2, "b", now = 5_000))
    }

    @Test fun `the old place going away does not forget the new one`() {
        trail.stands(2, "a", Offset(300f, 100f))
        trail.stands(2, "b", Offset(300f, 400f))
        trail.left(2, "a", now = 50)
        assertEquals(Offset(300f, 400f), trail.from(2, "c", now = 5_000))
    }
}
