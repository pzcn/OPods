package dev.pedroz.opods

import androidx.activity.BackEventCompat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackMotionTest {
    @Test fun onlyDirectionalMiuixGesturesSlide() {
        assertEquals(1f, backDirection(BackEventCompat.EDGE_LEFT, false))
        assertEquals(-1f, backDirection(BackEventCompat.EDGE_RIGHT, false))
        assertEquals(0f, backDirection(BackEventCompat.EDGE_NONE, false))
        assertEquals(0f, backDirection(BackEventCompat.EDGE_LEFT, true))
        assertEquals(0f, backDirection(BackEventCompat.EDGE_RIGHT, true))
        assertEquals(0f, backDirection(BackEventCompat.EDGE_NONE, true))
    }

    @Test fun velocityUsesFrameTimesAndDropsOnPauseOrReversal() {
        fun event(progress: Float, frame: Long) =
            BackEventCompat(Float.NaN, Float.NaN, progress, BackEventCompat.EDGE_NONE, frame)
        val speed = BackGestureSpeed()
        speed.add(event(.1f, 20), 600)
        speed.add(event(.2f, 40), 600)
        assertTrue(speed.release(608) in 3f..4f)
        assertEquals(0f, speed.release(720))
        speed.add(event(.15f, 60), 740)
        assertEquals(0f, speed.release(741))
        // Android 14 may provide no event timestamps.
        speed.add(event(.3f, 0), 760)
        assertTrue(speed.release(762) > 0f)
    }

    @Test fun quickOrLongSwipesHaveLessMotionLeftAfterRelease() {
        for (motion in BackMotion.entries) {
            val slow = motion.settleMillis(.2f, 0f)
            assertTrue(motion.settleMillis(.2f, 4f) < slow)
            assertTrue(motion.settleMillis(motion.previewLimit, 0f) < slow)
            assertTrue(motion.settleMillis(motion.previewLimit, 5f) >= 100)
        }
    }
}
