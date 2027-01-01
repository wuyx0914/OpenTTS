package dev.wuyx.opentts.engine

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Mono 16-bit PCM audio. [truncated]: decoded from a video container that was cut off at [AudioDecoder.VIDEO_MAX_SECONDS]. */
class Pcm(val samples: ShortArray, val sampleRate: Int, val truncated: Boolean = false)

/** One synthesis result: decoded PCM plus its WAV encoding (the only format the on-device engine produces). */
/** [genMs] = pure engine time (no pauses), for the RTF toast. */
class Audio(val pcm: Pcm, val encoded: ByteArray, val mime: String, val genMs: Long = 0) {
    fun withGain(gain: Float): Audio {
        if (gain == 1f) return this
        val out = ShortArray(pcm.samples.size)
        for (i in out.indices) out[i] = (pcm.samples[i] * gain).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        val p = Pcm(out, pcm.sampleRate)
        return Audio(p, Wav.encode(p), mime, genMs)
    }

    val durationSec: Float get() = pcm.samples.size.toFloat() / pcm.sampleRate
}

class TtsException(message: String, val status: Int = 500) : Exception(message)

/** Small in-memory ring buffer surfaced on the benchmark screen and in diagnostic exports. */
object Logs {
    private const val MAX = 300
    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines

    fun add(message: String) {
        val line = java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US).format(java.util.Date()) + "  " + message
        _lines.value = (_lines.value + line).takeLast(MAX)
    }

    fun clear() {
        _lines.value = emptyList()
    }

    fun dump(): String = _lines.value.joinToString("\n")
}
