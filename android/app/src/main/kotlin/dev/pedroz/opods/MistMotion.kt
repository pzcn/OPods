package dev.pedroz.opods

import kotlin.math.*
import kotlin.random.Random

/** Persisted IDs. Aurora takes the place of the former Swirl preset, including in backups. */
internal enum class MistStyle(val id: Int) {
    Drift(0), Tide(1), Aurora(2), Nebula(3);

    val strengthKey = "mistStrength$id"
    val inertiaKey = "mistInertia$id"

    companion object {
        val tuningKeys = entries.flatMap { listOf(it.strengthKey, it.inertiaKey) }.toSet()
        fun from(id: Int) = entries.firstOrNull { it.id == id } ?: Drift
    }
}

internal data class MistTuning(val strength: Int = DEFAULT, val inertia: Int = DEFAULT) {
    val gain = strength * .2f
    val memory = .5f + inertia * .1f

    companion object {
        const val DEFAULT = 5
        val steps = 0..10
    }
}

/** The meter, settings and onboarding all feed the same envelopes. A held note only
 * has one attack, even when the display samples the same FFT several times. */
internal class MistSignal {
    var bass = 0f
        private set
    var mid = 0f
        private set
    var high = 0f
        private set
    var kick = 0f
        private set
    private var lastBass = 0f

    private fun band(levels: List<Double>, start: Int, end: Int): Float {
        var energy = 0f
        var peak = 0f
        for (i in start until min(end, levels.size)) {
            val level = levels[i].toFloat().coerceIn(0f, 1f)
            energy += level * level
            peak = max(peak, level)
        }
        return .45f * peak + .55f * sqrt(energy / (end - start))
    }

    fun update(t: Float, dt: Float, levels: List<Double>, sample: Boolean, tuning: MistTuning) {
        val low: Float
        val voice: Float
        val treble: Float
        if (sample) {
            // A smooth pulse with alternating accents. Only the input repeats, never the scene.
            val phase = t * 10.8f
            low = (.5f + .5f * cos(phase)).pow(8) * (.68f + .25f * cos(.5f * phase))
            voice = .38f + .19f * sin(3.7f * t) + .12f * cos(7.2f * t)
            treble = .68f * (.5f + .5f * sin(2f * phase)).pow(6)
        } else {
            low = band(levels, 0, 4)
            voice = band(levels, 4, 12)
            treble = band(levels, 12, 16)
        }
        kick = ((low - lastBass - .012f) * tuning.gain).coerceIn(0f, 1.35f)
        lastBass = low
        fun smooth(value: Float, raw: Float, attack: Float, release: Float): Float {
            val target = raw * tuning.gain
            val tau = if (target > value) attack else release * tuning.memory
            return value + (target - value) * (1f - exp(-dt / tau))
        }
        bass = smooth(bass, low, .045f, .25f)
        mid = smooth(mid, voice, .07f, .33f)
        high = smooth(high, treble, .035f, .14f)
    }
}

/** One simulation per visible effect. Drawing a second time at the same timestamp is inert. */
internal class MistMotion(val style: MistStyle) {
    val sound = MistSignal()
    val field = when (style) {
        MistStyle.Drift -> DriftField()
        MistStyle.Aurora -> AuroraField()
        else -> null
    }
    val stars = if (style == MistStyle.Nebula) StarField() else null
    var swell = 0f
        private set
    var wake = 0f
        private set
    private var velocity = 0f
    private var wakeVelocity = 0f
    private var previous = Float.NaN

    fun advance(time: Float, levels: List<Double>, sample: Boolean, tuning: MistTuning) {
        // Do not try to catch up a long gap on the first frame after scrolling back.
        val elapsed = if (previous.isNaN()) 0f else (time - previous).coerceIn(0f, .1f)
        previous = time
        if (elapsed == 0f) return
        sound.update(time, elapsed, levels, sample, tuning)
        field?.advance(elapsed, sound, tuning.memory)
        if (style == MistStyle.Tide) {
            velocity = min(velocity + sound.kick * 13f, 19f)
            // The outer bank follows the inner one, so a second kick can catch a receding crest.
            val steps = ceil(elapsed * 120f).toInt()
            val dt = elapsed / steps
            val drag = 10f / sqrt(tuning.memory)
            repeat(steps) {
                velocity += ((sound.bass * .28f - swell) * 96f - drag * velocity) * dt
                swell += velocity * dt
                wakeVelocity += ((swell - wake) * 68f - drag * wakeVelocity) * dt
                wake += wakeVelocity * dt
            }
        }
        stars?.advance(elapsed, time, sound, tuning.memory)
    }
}

/** Slow background dust and faster foreground specks. Spawn and retire at zero opacity. */
internal class StarField {
    private val random = Random(37)
    val stars = Array(68) { Star().apply { spawn(random); age = random.nextFloat() } }
    var expansion = 0f
        private set
    private var push = 0f

    init {
        advance(0f, 0f, MistSignal(), 1f)
    }

    class Star {
        var x = 0f
        var y = 0f
        var vx = 0f
        var vy = 0f
        var depth = 0f
        var age = 0f
        var lifetime = 0f
        var phase = 0f
        var opacity = 0f

        fun spawn(random: Random) {
            x = random.nextFloat() - .5f
            y = (random.nextFloat() - .5f) * .46f - .17f * x
            depth = .18f + random.nextFloat() * .82f
            lifetime = 5f + random.nextFloat() * 8f
            phase = random.nextFloat() * 6.28f
            vx = 0f
            vy = 0f
            age = 0f
            opacity = 0f
        }
    }

    fun advance(dt: Float, t: Float, sound: MistSignal, memory: Float) {
        val drag = exp(-dt / (.38f * memory))
        push = min(3f, push * drag + sound.kick * 2f)
        expansion += dt * (push - expansion * 2.9f)
        for (star in stars) with(star) {
            age += dt / lifetime
            if (age >= 1f) {
                spawn(random)
                return@with
            }
            val beat = sound.kick * depth * .43f
            val turn = .11f + .29f * sound.mid
            vx = vx * drag + x * beat - (x * .3f + y * turn) * dt * depth
            vy = vy * drag + y * beat + (x * turn - y * .3f) * dt * depth
            x += vx * dt
            y += vy * dt
            val shimmer = (.5f + .5f * sin(t * (1.4f + depth) + phase)).pow(4)
            val edge = min((.61f - abs(x)) * 7f, (.34f - abs(y)) * 10f).coerceIn(0f, 1f)
            opacity = edge * sin(age * 3.1415927f).pow(2) *
                (.42f + .16f * depth + (.14f + .64f * sound.high) * shimmer).coerceAtMost(1f)
        }
    }
}
