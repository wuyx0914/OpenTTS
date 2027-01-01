package dev.wuyx.opentts.engine

import android.util.Log
import java.io.File

/**
 * bgub/pokka (Apache-2.0) pure-Rust runtime, bundled as `libpokka_jni.so` and driven through JNI.
 * Pokka Mini: 15 languages incl. zh/ja/ko, zero-shot cloning from 5–10 s of audio (no transcript),
 * streaming-friendly, ~40× real-time on a desktop CPU.
 */
object PokkaNative {
    private const val TAG = "PokkaNative"

    init {
        runCatching { System.loadLibrary("pokka_jni") }
            .onFailure { Log.w(TAG, "libpokka_jni unavailable", it) }
    }

    val available: Boolean = runCatching { nativeSelfTest() }.getOrDefault(false)

    class Stats(val totalMs: Long, val samples: Long, val ttfaMs: Float, val steps: Int, val prefillMs: Float)

    class Handle(private val ptr: Long) {
        val isValid: Boolean get() = ptr != 0L

        fun encodeVoice(samples: FloatArray): FloatArray = nativeEncodeVoice(ptr, samples)
        fun synthesize(text: String, lang: String, latents: FloatArray?, voiceId: String?, seed: Long): FloatArray =
            nativeSynthesize(ptr, text, lang, latents ?: FloatArray(0), voiceId ?: "", seed)
        fun lastStats(): Stats {
            val s = nativeLastStats(ptr)
            return Stats(s[0], s[1], s[2] / 10f, s[3].toInt(), s[4] / 10f)
        }
        fun listVoices(): List<String> = nativeListVoices(ptr).toList()
        fun close() = nativeDestroy(ptr)
    }

    fun create(dir: File, backend: String = "cpu"): Handle = Handle(nativeCreate(dir.absolutePath, backend))

    private external fun nativeSelfTest(): Boolean
    private external fun nativeCreate(dir: String, backend: String): Long
    private external fun nativeDestroy(handle: Long)
    private external fun nativeEncodeVoice(handle: Long, samples: FloatArray): FloatArray
    private external fun nativeSynthesize(handle: Long, text: String, lang: String, latents: FloatArray, voiceId: String, seed: Long): FloatArray
    private external fun nativeLastStats(handle: Long): LongArray
    private external fun nativeListVoices(handle: Long): Array<String>
}
