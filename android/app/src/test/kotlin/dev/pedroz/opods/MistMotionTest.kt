package dev.pedroz.opods

import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class MistMotionTest {
    private val normal = MistTuning()
    private val bass = List(16) { if (it < 4) .8 else 0.0 }
    private val silence = emptyList<Double>()

    @Test fun aSustainedToneDoesNotEmitPeriodicKicks() {
        val s = MistSignal()
        s.update(0f, .04f, bass, false, normal)
        assertEquals(.788f, s.kick, .001f)
        repeat(120) {
            s.update(it * .04f, .04f, bass, false, normal)
            assertEquals(0f, s.kick, 0f)
        }
        assertTrue(s.bass > .79f)
        assertEquals(0f, s.mid + s.high, 0f)
        s.update(5f, .04f, silence, false, normal)
        s.update(5.04f, .04f, bass, false, normal)
        assertTrue(s.kick > .7f)
    }

    @Test fun aSecondBeatAcceleratesTheMovingTideAndSilenceLetsItSettle() {
        val tide = MistMotion(MistStyle.Tide)
        tide.advance(0f, silence, false, normal)
        tide.advance(.02f, bass, false, normal)
        val first = tide.swell
        tide.advance(.06f, silence, false, normal)
        assertTrue(tide.swell > first && tide.wake in 0f..tide.swell)
        val before = tide.swell
        tide.advance(.08f, bass, false, normal)
        assertTrue(tide.swell > before)
        repeat(160) { tide.advance(.1f + it * .02f, silence, false, normal) }
        assertEquals(0f, tide.swell, .001f)
        assertEquals(0f, tide.wake, .001f)
    }

    @Test fun interpolatedGridsCarryThePreviousFrameRatherThanResettingAtTheEdge() {
        for (style in listOf(MistStyle.Drift, MistStyle.Aurora)) {
            val scene = MistMotion(style)
            val field = requireNotNull(scene.field)
            var previous = field.pixels.copyOf()
            var revision = 0
            for (frame in 0..360) {
                scene.advance(frame / 120f, silence, true, normal)
                val current = field.pixels
                if (field.revision != revision) {
                    assertEquals(revision + 1, field.revision)
                    for (i in current.indices) {
                        assertEquals((previous[i] ushr 8) and 255, (current[i] ushr 16) and 255)
                    }
                    previous = current.copyOf()
                    revision = field.revision
                }
            }
            assertTrue(revision in 89..90)
            assertTrue(field.pixels.any { ((it ushr 8) and 255) != 128 })
            scene.advance(3f, bass, false, normal)
            assertEquals(revision, field.revision)
            scene.advance(80f, silence, false, normal)
            assertTrue(field.revision - revision in 2..3)
        }
    }

    @Test fun zeroStrengthDisablesInputWhileLongerInertiaExtendsRelease() {
        val off = MistTuning(strength = 0)
        val s = MistSignal()
        s.update(1f, .02f, bass, false, off)
        assertEquals(0f, s.kick + s.bass, 0f)
        fun residual(memory: Int): Float {
            val signal = MistSignal()
            val tuning = MistTuning(inertia = memory)
            signal.update(0f, .08f, bass, false, tuning)
            signal.update(.3f, .3f, silence, false, tuning)
            return signal.bass
        }
        assertTrue(residual(10) > residual(0))
    }

    @Test fun nebulaStarsHaveIndependentLifetimesAndFadeBeforeRespawning() {
        val scene = MistMotion(MistStyle.Nebula)
        val stars = requireNotNull(scene.stars).stars
        assertTrue(stars.map { it.age }.distinct().size > 50)
        var respawns = 0
        for (frame in 0..480) {
            val before = stars.map { it.age }
            scene.advance(frame / 30f, silence, true, normal)
            for ((i, star) in stars.withIndex()) {
                assertTrue(star.x.isFinite() && star.y.isFinite() && star.opacity in 0f..1f)
                if (star.age < before[i]) {
                    assertEquals(0f, star.opacity, 0f)
                    respawns++
                }
            }
        }
        assertTrue(respawns >= stars.size)
    }

    @Test fun differentRefreshRatesGiveTheSameResponseToAnAttack() {
        fun simulate(fps: Int): Float {
            val scene = MistMotion(MistStyle.Tide)
            for (frame in 0..fps / 4) scene.advance(frame.toFloat() / fps, bass, false, normal)
            return scene.swell
        }
        assertTrue(abs(simulate(60) - simulate(120)) < .05f)
    }
}
