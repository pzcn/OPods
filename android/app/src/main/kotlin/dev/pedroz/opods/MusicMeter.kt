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
import kotlin.math.ln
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

/** State belongs to one active capture. The wire order is bass, overall, mids,
 * highs, attack and midrange spectral position. All six values are in 0..1. */
internal class MusicSpectrum(captureRateMilliHz: Int = 24_000) {
    private val dt = 1000.0 / captureRateMilliHz
    private val volumeGain = 1.0 - exp(-dt / 0.85)
    private val fluxGain = 1.0 - exp(-dt / 0.32)
    private val toneGain = 1.0 - exp(-dt / 0.10)
    private val average = doubleArrayOf(14.0, 36.0, 24.0, 16.0)
    private var previous = DoubleArray(0)
    private var sampleRate = 0
    private var baseline = 0.0
    private var tone = 0.5

    // Follow sustained loudness slowly, keeping headroom for the next beat.
    private fun strength(index: Int, power: Double, floor: Double): Double {
        val amplitude = sqrt(power)
        val reference = average[index].coerceAtLeast(floor)
        average[index] += (amplitude - average[index]) * volumeGain
        return amplitude / (amplitude + reference)
    }

    fun levels(fft: ByteArray, rateMilliHz: Int): List<Double> {
        if (rateMilliHz <= 0 || fft.size < 4) return listOf(0.0, 0.0, 0.0, 0.0, 0.0, 0.5)
        if (previous.size != fft.size / 2 || sampleRate != rateMilliHz) {
            previous = DoubleArray(fft.size / 2)
            sampleRate = rateMilliHz
            baseline = 0.0
            tone = 0.5
        }
        val binHz = rateMilliHz / 1000.0 / fft.size
        var bass = 0.0
        var mid = 0.0
        var high = 0.0
        var rise = 0.0
        var mass = 0.0
        var moment = 0.0
        var midBins = 0
        // Bin zero contains the packed DC and Nyquist coefficients.
        for (bin in 1 until previous.size) {
            val hz = bin * binHz
            if (hz < 20) continue
            if (hz > 14_000) break
            val re = fft[2 * bin].toInt()
            val im = fft[2 * bin + 1].toInt()
            val power = (re * re + im * im).toDouble()
            val magnitude = sqrt(power)
            // Positive spectral flux also catches a note change at equal volume.
            val delta = magnitude - previous[bin] - 1.0
            if (delta > 0) rise += delta * delta
            previous[bin] = magnitude
            when {
                hz <= 200 -> bass += power
                hz <= 2_500 -> {
                    mid += power
                    midBins++
                    mass += power * power
                    moment += hz * power * power
                }
                else -> high += power
            }
        }
        val total = bass + mid + high
        val flux = sqrt(rise) / (sqrt(total) + 6.0)
        val onset = ((flux - 1.2 * baseline - 0.055) * 1.8).coerceIn(0.0, 1.0)
        baseline += (flux - baseline) * fluxGain

        // A coarse log-frequency centroid tracks melodic movement. Weight
        // peaks more strongly and return to neutral for diffuse noise.
        val target = if (mass > 0.0) {
            val concentration = mass / (mid * mid) - 1.0 / midBins
            val confidence = ((concentration - 0.03) * 7).coerceIn(0.0, 1.0) * mid / (mid + 64)
            val position = ln(moment / mass / 200.0) / ln(2_500.0 / 200.0)
            0.5 + confidence * (position - 0.5)
        } else 0.5
        tone += (target - tone) * toneGain
        return listOf(
            strength(0, bass, 6.0), strength(1, total, 16.0),
            strength(2, mid, 10.0), strength(3, high, 8.0), onset, tone,
        )
    }
}
