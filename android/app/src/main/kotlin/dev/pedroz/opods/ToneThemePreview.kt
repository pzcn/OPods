package dev.pedroz.opods

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import java.io.File

// Preview is owned by the dialog, independent of the service that transfers the earbud package.
@Composable internal fun TonePreview(tone: OfficialTones.Tone, finished: (error: Boolean) -> Unit): Boolean {
    val app = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var playing by remember(tone) { mutableStateOf(false) }
    LaunchedEffect(tone, lifecycle) {
        val task = coroutineContext.job
        fun stop() {
            if (task.isActive) {
                finished(false)
                task.cancel()
            }
        }
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) stop() }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = stop()
        }
        var registered = false
        try {
            lifecycle.addObserver(observer)
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect stop()
            ContextCompat.registerReceiver(app, receiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED)
            registered = true
            val file = withContext(Dispatchers.IO) { OfficialTones.preview(app.cacheDir, tone) }
            playPreview(app, file) { playing = true }
            finished(false)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            finished(true)
        } finally {
            lifecycle.removeObserver(observer)
            if (registered) app.unregisterReceiver(receiver)
        }
    }
    return playing
}

private suspend fun playPreview(app: Context, file: File, started: () -> Unit) {
    val audio = checkNotNull(app.getSystemService(AudioManager::class.java))
    val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    val ended = CompletableDeferred<Boolean>()
    val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(attributes)
        .setOnAudioFocusChangeListener { if (it < 0) ended.complete(true) }
        .build()
    val player = MediaPlayer()
    var focused = false
    try {
        player.setAudioAttributes(attributes)
        player.setDataSource(file.absolutePath)
        player.setOnCompletionListener { ended.complete(true) }
        player.setOnErrorListener { _, _, _ -> ended.complete(false); true }
        player.setOnPreparedListener {
            if (!ended.isCompleted) {
                try {
                    check(!app.zenCallActive())
                    focused = audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
                    check(focused)
                    it.start()
                    started()
                } catch (_: RuntimeException) {
                    ended.complete(false)
                }
            }
        }
        player.prepareAsync()
        check(ended.await())
    } finally {
        ended.cancel()
        player.release()
        if (focused) audio.abandonAudioFocusRequest(focus)
    }
}
