package dev.wuyx.opentts.engine

import android.util.Log
import dev.wuyx.opentts.data.NoiseLevel

/**
 * RNNoise (Xiph.Org / Mozilla, BSD-3) speech denoiser, built from source into `librnnoise_jni.so`.
 * Operates on 48 kHz mono in 10 ms frames; callers resample in and out.
 */
object RnNoise {
    private const val TAG = "RnNoise"
    const val RATE = 48000

    @Volatile
    private var handle: Long = 0
    private var frameSize = 0

    init {
        runCatching {
            System.loadLibrary("rnnoise_jni")
            frameSize = nativeFrameSize()
        }.onFailure { Log.w(TAG, "RNNoise unavailable, falling back to spectral denoiser", it) }
    }

    val available: Boolean get() = frameSize > 0

    private fun state(): Long {
        if (handle == 0L) handle = nativeCreate()
        return handle
    }

    /**
     * Denoises 48 kHz mono audio (samples in [-1, 1]). RNNoise works on ±32768-scaled floats, so the
     * signal is scaled in and out. Strength is emulated by wet/dry mixing: Light keeps half of the
     * original, Standard is fully denoised, Strong runs the denoiser twice.
     */
    @Synchronized
    fun process(input: FloatArray, level: NoiseLevel): FloatArray {
        require(frameSize > 0) { "RNNoise not available" }
        if (input.isEmpty()) return input
        val st = state()
        val out = FloatArray(input.size)
        val inFrame = FloatArray(frameSize)
        val outFrame = FloatArray(frameSize)
        var pos = 0
        while (pos < input.size) {
            val n = minOf(frameSize, input.size - pos)
            java.util.Arrays.fill(inFrame, 0f)
            for (i in 0 until n) inFrame[i] = input[pos + i] * 32768f
            nativeProcessFrame(st, inFrame, outFrame)
            for (i in 0 until n) out[pos + i] = (outFrame[i] / 32768f).coerceIn(-1f, 1f)
            pos += n
        }
        return when (level) {
            NoiseLevel.LIGHT -> FloatArray(out.size) { (out[it] * 0.5f + input[it] * 0.5f) }
            NoiseLevel.STRONG -> process(out, NoiseLevel.STANDARD)
            else -> out
        }
    }

    private external fun nativeFrameSize(): Int
    private external fun nativeCreate(): Long
    private external fun nativeProcessFrame(handle: Long, input: FloatArray, output: FloatArray): Float
    private external fun nativeDestroy(handle: Long)
}
