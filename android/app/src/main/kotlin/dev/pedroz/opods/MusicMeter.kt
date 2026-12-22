package dev.pedroz.opods

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.audiofx.Visualizer
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import io.flutter.plugin.common.BinaryMessenger
import io.flutter.plugin.common.EventChannel
import kotlin.math.sqrt

/** The platform visualizer exposes a mix. Only use it while ListeningObserver
 * confirms local media playback on the very headset shown on the dashboard. */
internal class MusicMeter(private val app: Context, messenger: BinaryMessenger) :
    EventChannel.StreamHandler, AutoCloseable {
    private val channel = EventChannel(messenger, "opods/music").apply { setStreamHandler(this@MusicMeter) }
    private var sink: EventChannel.EventSink? = null
    private var address: String? = null
    private var capture: Capture? = null
    var resumed = false
        set(value) {
            field = value
            sync()
        }

    override fun onListen(arguments: Any?, events: EventChannel.EventSink) {
        address = arguments as? String
        sink = events
        sync()
    }

    override fun onCancel(arguments: Any?) {
        sink = null
        address = null
        sync()
    }

    fun sync() {
        val active = resumed && Live.playing && !address.isNullOrBlank() &&
            address.equals(Live.address, true) && app.prefs().getBoolean("musicReactive", false) &&
            app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!active) {
            capture?.close()
            capture = null
        } else if (capture == null) {
            capture = Capture { source, levels ->
                // A late sample from the previous route must not animate its successor.
                if (source === capture) {
                    if (levels == null) sink?.error("music_unavailable", null, null)
                    else sink?.success(levels)
                }
            }
        }
    }

    override fun close() {
        onCancel(null)
        channel.setStreamHandler(null)
    }

    /** Keep audio server calls off the UI thread. No waveform or recording is requested. */
    private class Capture(private val send: (Capture, List<Double>?) -> Unit) :
        Visualizer.OnDataCaptureListener, AutoCloseable {
        private val main = Handler(Looper.getMainLooper())
        private val thread = HandlerThread("OPods-Music").apply { start() }
        private val worker = Handler(thread.looper)
        private var effect: Visualizer? = null
        @Volatile private var closed = false

        init {
            worker.post {
                if (closed) return@post
                try {
                    val meter = Visualizer(0)
                    effect = meter
                    check(!meter.enabled)
                    val size = Visualizer.getCaptureSizeRange().last().coerceAtMost(1024)
                    check(meter.setCaptureSize(size) == Visualizer.SUCCESS)
                    val rate = minOf(18_000, Visualizer.getMaxCaptureRate()) // millihertz
                    check(meter.setDataCaptureListener(this, rate, false, true) == Visualizer.SUCCESS)
                    check(meter.setEnabled(true) == Visualizer.SUCCESS)
                } catch (_: RuntimeException) {
                    unavailable()
                } catch (_: LinkageError) {
                    unavailable()
                }
            }
        }

        override fun onFftDataCapture(visualizer: Visualizer, fft: ByteArray, samplingRate: Int) {
            if (closed) return
            val levels = musicLevels(fft, samplingRate)
            main.post { send(this, levels) }
        }

        override fun onWaveFormDataCapture(visualizer: Visualizer, waveform: ByteArray, samplingRate: Int) = Unit

        override fun close() {
            if (closed) return
            closed = true
            worker.post { release() }
        }

        private fun unavailable() {
            // Avoid retrying on every headset status change. Allow the next subscription to retry.
            closed = true
            release()
            main.post { send(this, null) }
        }

        private fun release() {
            runCatching { effect?.release() }
            effect = null
            thread.quitSafely()
        }
    }
}

/** Send bass, total, mids and highs. Skip the packed DC and Nyquist bins.
 * Compress each band's energy gently so transients retain headroom. */
internal fun musicLevels(fft: ByteArray, rateMilliHz: Int): List<Double> {
    if (rateMilliHz <= 0 || fft.size < 4) return listOf(0.0, 0.0, 0.0, 0.0)
    val binHz = rateMilliHz / 1000.0 / fft.size
    var bass = 0.0
    var mid = 0.0
    var high = 0.0
    var total = 0.0
    for (bin in 1 until fft.size / 2) {
        val hz = bin * binHz
        if (hz < 20) continue
        if (hz > 14_000) break
        val re = fft[2 * bin].toInt()
        val im = fft[2 * bin + 1].toInt()
        val power = re * re + im * im
        when {
            hz <= 200 -> bass += power
            hz <= 2_500 -> mid += power
            else -> high += power
        }
        total += power
    }
    fun strength(power: Double, knee: Double): Double {
        val amplitude = sqrt(power)
        return amplitude / (amplitude + knee)
    }
    return listOf(strength(bass, 14.0), strength(total, 36.0), strength(mid, 24.0), strength(high, 16.0))
}
