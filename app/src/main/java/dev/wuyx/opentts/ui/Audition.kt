package dev.wuyx.opentts.ui

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import dev.wuyx.opentts.engine.Pcm
import dev.wuyx.opentts.engine.Wav
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Plays a short PCM16 clip through AudioTrack for the in-app audition button. */
class Audition {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var track: AudioTrack? = null
    private var job: Job? = null
    private val _playing = MutableStateFlow(false)
    val playing: StateFlow<Boolean> = _playing

    fun play(pcm: Pcm) {
        stop()
        val bytes = Wav.toBytes(pcm.samples)
        if (bytes.isEmpty()) return
        job = scope.launch {
            try {
                val minBuf = AudioTrack.getMinBufferSize(pcm.sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
                val t = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(pcm.sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(maxOf(minBuf, bytes.size))
                    .build()
                track = t
                t.write(bytes, 0, bytes.size)
                t.play()
                _playing.value = true
                delay(pcm.samples.size * 1000L / pcm.sampleRate.coerceAtLeast(1))
            } finally {
                _playing.value = false
                runCatching { track?.release() }
                track = null
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        runCatching { track?.stop(); track?.release() }
        track = null
        _playing.value = false
    }
}
