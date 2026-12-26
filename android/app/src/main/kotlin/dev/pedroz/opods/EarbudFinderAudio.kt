package dev.pedroz.opods

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioRouting
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.os.Build
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/** A stereo locator tone. The firmware ring command only supports both buds. */
internal object EarbudFinderAudio {
    private const val SAMPLE_RATE = 44100
    private const val TIMEOUT_MS = 20_000L
    private val main = Handler(Looper.getMainLooper())

    private var track: AudioTrack? = null
    private var focusRequest: AudioFocusRequest? = null
    private var appContext: Context? = null
    private var rampStep = 0
    private var outputId: Int? = null
    private val routeListener = AudioRouting.OnRoutingChangedListener { source ->
        if (source === track && !routeMatches()) stop()
    }

    private fun routeMatches(): Boolean {
        val target = outputId ?: return false
        return runCatching { track?.routedDevice?.id == target }.getOrDefault(false)
    }

    @Volatile var activeSide: String? = null
        private set

    private val stopTimeout = Runnable { stop(notify = true) }

    private val rampRunnable = object : Runnable {
        override fun run() {
            val t = track ?: return
            if (!routeMatches()) return stop()
            rampStep++
            val gain = (0.25f + 0.75f * (rampStep / 10f)).coerceIn(0.25f, 1.0f)
            if (runCatching { t.setVolume(gain) }.getOrNull() != AudioTrack.SUCCESS) return stop()
            if (rampStep < 10) main.postDelayed(this, 220L)
        }
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        if (change < 0) {
            stop(notify = true)
        }
    }

    internal fun buildPcm(side: String): ShortArray {
        val frames = SAMPLE_RATE // 1.0s seamless loop
        val pcm = ShortArray(frames * 2)
        val left = side == "left"
        // Three crisp dual-tone locator chirps per second: [0..110ms], [180..290ms], [360..470ms]
        val pulses = listOf(0.0 to 0.11, 0.18 to 0.29, 0.36 to 0.47)
        val fade = 0.012
        for (i in 0 until frames) {
            val t = i.toDouble() / SAMPLE_RATE
            val env = pulses.firstNotNullOfOrNull { (start, end) ->
                if (t < start || t > end) null
                else {
                    val rise = ((t - start) / fade).coerceIn(0.0, 1.0)
                    val fall = ((end - t) / fade).coerceIn(0.0, 1.0)
                    min(rise, fall)
                }
            } ?: 0.0
            val wave = if (env > 0.0) {
                val base = 0.65 * sin(2.0 * PI * 2850.0 * t) + 0.35 * sin(2.0 * PI * 3420.0 * t)
                (base * env * 30_000.0).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            } else 0
            pcm[i * 2] = if (left) wave else 0
            pcm[i * 2 + 1] = if (left) 0 else wave
        }
        return pcm
    }

    fun start(context: Context, side: String): Boolean {
        // Android 8 does not expose output addresses. Never fall back to the default speaker.
        if (Build.VERSION.SDK_INT < 28 || Live.service?.freshWear(side) != true || !Live.canRingSide(side)) return false
        val address = Live.address?.takeIf { it.isNotBlank() } ?: return false
        if (!SessionPolicy.currentSelection(address, DeviceStore.selectedAddress(context), Live.preview)) return false
        val app = context.applicationContext
        val am = app.getSystemService(AudioManager::class.java) ?: return false
        val output = runCatching {
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull {
                (it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    (Build.VERSION.SDK_INT >= 31 && it.type == AudioDeviceInfo.TYPE_BLE_HEADSET)) &&
                    it.address.equals(address, ignoreCase = true)
            }
        }.getOrNull() ?: return false
        stop()
        appContext = app
        try {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attrs)
                .setOnAudioFocusChangeListener(focusListener, main)
                .build()
            if (am.requestAudioFocus(req) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false
            focusRequest = req
            WhiteNoiseManager.stop(notify = true)
            val pcm = buildPcm(side)
            val format = AudioFormat.Builder()
                .setSampleRate(SAMPLE_RATE)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                .build()
            val at = AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(format)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.size * 2)
                .build()
            track = at
            outputId = output.id
            check(at.setPreferredDevice(output))
            check(at.write(pcm, 0, pcm.size) == pcm.size)
            check(at.setLoopPoints(0, pcm.size / 2, -1) == AudioTrack.SUCCESS)
            // A preferred device is only a hint. Verify the actual route before unmuting.
            check(at.setVolume(0f) == AudioTrack.SUCCESS)
            at.addOnRoutingChangedListener(routeListener, main)
            at.play()
            check(routeMatches())
            check(at.setVolume(0.25f) == AudioTrack.SUCCESS)
            activeSide = side
            rampStep = 0
            main.postDelayed(rampRunnable, 220L)
            main.postDelayed(stopTimeout, TIMEOUT_MS)
            Live.updateRingSide(side)
            return true
        } catch (e: Exception) {
            Log.w("OPods", "Single-earbud finder tone failed", e)
            stop(notify = true)
            return false
        }
    }

    fun onDeviceUpdate() {
        val side = activeSide ?: return
        if (!Live.canRingSide(side) || !routeMatches()) stop()
    }

    private inline fun cleanup(action: () -> Unit) {
        try {
            action()
        } catch (e: RuntimeException) {
            Log.w("OPods", "Finder audio cleanup failed", e)
        }
    }

    fun stop(notify: Boolean = true) {
        main.removeCallbacks(rampRunnable)
        main.removeCallbacks(stopTimeout)
        val wasActive = activeSide != null
        activeSide = null
        val t = track
        track = null
        outputId = null
        if (t != null) {
            cleanup { t.removeOnRoutingChangedListener(routeListener) }
            cleanup { t.stop() }
            cleanup { t.release() }
        }
        val ctx = appContext
        val req = focusRequest
        focusRequest = null
        if (ctx != null && req != null) {
            cleanup { ctx.getSystemService(AudioManager::class.java)?.abandonAudioFocusRequest(req) }
        }
        if (notify && wasActive) {
            Live.updateRingSide(null)
        }
    }
}
