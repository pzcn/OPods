package dev.pedroz.opods

import kotlin.math.*

/** Run the coarse simulation at 30 Hz and blend its two latest states at display refresh.
 * Red and green contain successive samples, so only one bilinear texture read is needed. */
internal abstract class MistField(val width: Int, val height: Int) {
    protected val count = width * height
    protected val dt = 1f / 30f
    protected var current = FloatArray(count)
    protected var next = FloatArray(count)
    val pixels = IntArray(count)
    var revision = 0
        private set
    var blend = 0f
        private set
    private var pending = 0f

    protected fun initialise() {
        current.copyInto(next)
        pack()
    }

    fun advance(elapsed: Float, sound: MistSignal, memory: Float) {
        pending = min(1.5f, pending + sound.kick)
        blend += elapsed / dt
        while (blend >= 1f) {
            val impulse = pending * .5f
            pending -= impulse
            step(sound, impulse, memory)
            pack()
            val old = current
            current = next
            next = old
            blend -= 1f
            revision++
        }
    }

    protected abstract fun step(sound: MistSignal, impulse: Float, memory: Float)

    private fun pack() {
        for (i in pixels.indices) {
            val a = (current[i] * 255f + .5f).toInt().coerceIn(0, 255)
            val b = (next[i] * 255f + .5f).toInt().coerceIn(0, 255)
            pixels[i] = 0xff000000.toInt() or (a shl 16) or (b shl 8)
        }
    }
}

/** Backtrace both concentration and velocity. The two offset jets entrain nearby
 * vapour. A soft sink at the boundary lets it disperse without wrapping to the centre. */
internal class DriftField : MistField(56, 40) {
    private var vx = FloatArray(count)
    private var vy = FloatArray(count)
    private var ux = FloatArray(count)
    private var uy = FloatArray(count)
    private val jetX = FloatArray(count)
    private val jetY = FloatArray(count)
    private val rollX = FloatArray(count)
    private val rollY = FloatArray(count)
    private val source = FloatArray(count)
    private val air = FloatArray(count)
    private val wisp = FloatArray(count)
    private var time = 0f

    init {
        for (i in 0 until count) {
            val x = ((i % width + .5f) / width - .5f) * 1.6f
            val y = ((i / width + .5f) / height - .5f) * .9f
            val a = sin(x * 14f + 1.9f * cos(y * 15f)) * cos(y * 8f + x * 7f)
            val b = sin(y * 24f - x * 5f + 1.4f * sin(13f * x))
            air[i] = a
            wisp[i] = b
            val jet = exp(-19f * (abs(x) - .15f).pow(2) - 24f * y * y)
            jetX[i] = jet * (2.8f * x + .14f * a)
            jetY[i] = jet * (2.2f * y + .16f * b - .09f)
            val side = sign(x)
            val dx = x - side * .30f
            val dy = y + .03f
            val curl = 5f * side * exp(-21f * (dx * dx + dy * dy))
            rollX[i] = -dy * curl
            rollY[i] = dx * curl
            source[i] = exp(-3.8f * x * x - 8f * y * y)
            current[i] = source[i] * (.62f + .23f * a + .13f * b)
        }
        initialise()
    }

    override fun step(sound: MistSignal, impulse: Float, memory: Float) {
        time += dt
        val drag = exp(-dt / (.42f * memory))
        val wind = cos(time * .71f)
        val swirl = sin(time * 1.23f)
        val roll = .18f * sound.mid + .055f * swirl
        val scaleX = width * dt / 1.6f
        val scaleY = height * dt / .9f
        for (i in 0 until count) {
            val x = i % width
            val y = i / width
            val fromX = x - vx[i] * scaleX
            val fromY = y - vy[i] * scaleY
            val a = air[i]
            val b = wisp[i]
            val edge = 1f - source[i]
            val drive = impulse * (.55f + .08f * a)
            val spin = impulse * (.32f + .12f * wind)
            val u = drag * sample(vx, fromX, fromY) + drive * jetX[i] + spin * rollX[i] +
                (1f - drag) * (.024f * wind + a * (.04f + .09f * sound.high) + roll * rollX[i] + .13f * sound.bass * jetX[i])
            val v = drag * sample(vy, fromX, fromY) + drive * jetY[i] + spin * rollY[i] +
                (1f - drag) * (-.023f + b * (.034f + .075f * sound.high) + roll * rollY[i])
            ux[i] = u.coerceIn(-.65f, .65f) * (1f - .06f * edge)
            uy[i] = v.coerceIn(-.65f, .65f) * (1f - .06f * edge)
            val density = sample(current, x - ux[i] * scaleX, y - uy[i] * scaleY)
            val feed = source[i] * (.56f + .26f * a * wind + .21f * b * swirl)
            next[i] = (density + dt * ((feed - density) * 1.15f - edge * density) +
                impulse * source[i] * (.11f + .07f * b)).coerceIn(0f, 1f)
        }
        val oldX = vx
        val oldY = vy
        vx = ux
        vy = uy
        ux = oldX
        uy = oldY
    }

    private fun sample(values: FloatArray, x: Float, y: Float): Float {
        val px = x.coerceIn(0f, width - 1.001f)
        val py = y.coerceIn(0f, height - 1.001f)
        val i = px.toInt() + py.toInt() * width
        val fx = px - px.toInt()
        val fy = py - py.toInt()
        val top = values[i] + (values[i + 1] - values[i]) * fx
        val bottom = values[i + width] + (values[i + width + 1] - values[i + width]) * fx
        return top + (bottom - top) * fy
    }
}

/** Coupled points along a ribbon. Bass lifts it, vocals bend it, and damped
 * endpoints absorb the travelling fold. Neutral displacement is encoded as 0.5. */
internal class AuroraField : MistField(48, 1) {
    private val velocity = FloatArray(count)
    private val lift = FloatArray(count) { exp(-((it - 20f) / 6f).pow(2)) }
    private val fold = FloatArray(count) { sin(it * .31f) * sin(it * .066f) }
    private var time = 0f

    init {
        current.fill(.5f)
        initialise()
    }

    override fun step(sound: MistSignal, impulse: Float, memory: Float) {
        time += dt
        val drag = exp(-dt * 2.9f / memory)
        val bend = sin(time * 3.4f) * sound.mid
        for (i in 1 until count - 1) {
            val displacement = current[i] - .5f
            val curve = current[i - 1] + current[i + 1] - 2f * current[i]
            val end = (1f - min(i, count - 1 - i) / 8f).coerceAtLeast(0f)
            velocity[i] = velocity[i] * drag * (1f - .44f * end) + curve * .46f -
                displacement * .026f + impulse * .064f * lift[i] + .007f * bend * fold[i]
            next[i] = (current[i] + velocity[i]).coerceIn(.03f, .97f)
        }
    }
}
