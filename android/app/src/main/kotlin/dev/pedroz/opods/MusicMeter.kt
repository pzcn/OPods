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
import kotlin.math.exp
import kotlin.math.sqrt

/** The platform visualizer exposes a mix. Only use it while ListeningObserver
 * confirms local media playback on the headset shown on screen. */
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
            address.equals(Live.address, true) && app.prefs().getBoolean("playbackEffects", true) &&
            app.prefs().getBoolean("musicReactive", false) &&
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
        private lateinit var spectrum: MusicSpectrum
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
                    val rate = minOf(24_000, Visualizer.getMaxCaptureRate()) // millihertz
                    check(rate > 0)
                    spectrum = MusicSpectrum(rate)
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
            val levels = spectrum.levels(fft, samplingRate)
            main.post { if (!closed) send(this, levels) }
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

/** One capture sends 16 independent levels in 0..1, from bass to treble. */
internal class MusicSpectrum(captureRateMilliHz: Int = 24_000) {
    // Give the first four FFT bins at 44.1/48 kHz (1024 samples) their own
    // directions. Above them, each band spans approximately half an octave.
    private val upperHz = intArrayOf(
        65, 110, 155, 210, 300, 420, 600, 850,
        1200, 1700, 2400, 3400, 4800, 6800, 9600, 14000,
    )
    private val power = DoubleArray(upperHz.size)
    private val average = DoubleArray(upperHz.size) { 12.0 }
    private val volumeGain = 1.0 - exp(-1000.0 / captureRateMilliHz / 0.85)

    fun levels(fft: ByteArray, rateMilliHz: Int): List<Double> {
        if (rateMilliHz <= 0 || fft.size < 4) return List(upperHz.size) { 0.0 }
        val binHz = rateMilliHz / 1000.0 / fft.size
        power.fill(0.0)
        var band = 0
        // Bin zero contains the packed DC and Nyquist coefficients.
        for (bin in 1 until fft.size / 2) {
            val hz = bin * binHz
            if (hz < 20) continue
            if (hz > upperHz.last()) break
            while (hz > upperHz[band]) band++
            val re = fft[2 * bin].toInt()
            val im = fft[2 * bin + 1].toInt()
            // Suppress one-bit quantization noise before summing wide treble bands.
            power[band] += (re * re + im * im - 2).coerceAtLeast(0).toDouble()
        }
        // Adapt gain per band slowly without delaying onsets or filling pauses.
        return List(upperHz.size) { i ->
            val amplitude = sqrt(power[i])
            val reference = average[i].coerceAtLeast(8.0)
            average[i] += (amplitude - average[i]) * volumeGain
            amplitude / (amplitude + reference)
        }
    }
}
