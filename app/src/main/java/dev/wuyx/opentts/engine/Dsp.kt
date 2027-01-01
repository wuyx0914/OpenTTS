package dev.wuyx.opentts.engine

import dev.wuyx.opentts.data.NoiseLevel
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Mono float <-> short conversions. */
object PcmMath {
    fun toFloat(s: ShortArray): FloatArray = FloatArray(s.size) { s[it] / 32768f }
    fun toShort(f: FloatArray): ShortArray = ShortArray(f.size) { (f[it].coerceIn(-1f, 1f) * 32767f).toInt().toShort() }

    /** Slices [startSec, endSec) out of a mono stream. */
    fun slice(samples: FloatArray, sampleRate: Int, startSec: Float, endSec: Float): FloatArray {
        val a = (startSec.coerceAtLeast(0f) * sampleRate).toInt().coerceIn(0, samples.size)
        val b = (endSec * sampleRate).toInt().coerceIn(a, samples.size)
        return samples.copyOfRange(a, b)
    }

    /** Peak-normalizes so the loudest sample reaches [target]; never amplifies a loud clip above it. */
    fun normalize(samples: FloatArray, target: Float = 0.9f): FloatArray {
        var peak = 0f
        for (s in samples) peak = max(peak, kotlin.math.abs(s))
        if (peak < 1e-4f) return samples
        val g = target / peak
        if (g >= 0.98f && g <= 1.02f) return samples
        return FloatArray(samples.size) { (samples[it] * g).coerceIn(-1f, 1f) }
    }
}

/** Windowed-sinc (Blackman) resampler with anti-aliasing when downsampling. */
object Resampler {
    private const val HALF = 16

    fun resample(input: FloatArray, inRate: Int, outRate: Int): FloatArray {
        if (inRate == outRate || input.isEmpty() || inRate <= 0 || outRate <= 0) return input
        val ratio = inRate.toDouble() / outRate
        val cutoff = if (ratio > 1) 1.0 / ratio else 1.0
        val outN = (input.size / ratio).toInt().coerceAtLeast(1)
        val out = FloatArray(outN)
        for (i in 0 until outN) {
            val center = i * ratio
            val left = ceil(center - HALF).toInt()
            val right = floor(center + HALF).toInt()
            var acc = 0.0
            var norm = 0.0
            for (k in left..right) {
                if (k < 0 || k >= input.size) continue
                val d = k - center
                val w = 0.42 + 0.5 * cos(PI * d / HALF) + 0.08 * cos(2 * PI * d / HALF)
                val s = sinc(cutoff * d) * cutoff * w
                acc += input[k] * s
                norm += s
            }
            out[i] = if (norm > 1e-9) (acc / norm).toFloat() else 0f
        }
        return out
    }

    private fun sinc(x: Double) = if (x == 0.0) 1.0 else sin(PI * x) / (PI * x)
}

/** Finds the non-silent region of a clip by frame RMS relative to the loudest frame. */
object SilenceTrimmer {
    /** Returns [startSec, endSec]. */
    fun bounds(samples: FloatArray, sampleRate: Int, thresholdDb: Float = 40f, padSec: Float = 0.05f): FloatArray {
        if (samples.isEmpty() || sampleRate <= 0) return floatArrayOf(0f, 0f)
        val frame = max(1, sampleRate / 100)
        val n = samples.size / frame
        if (n == 0) return floatArrayOf(0f, samples.size.toFloat() / sampleRate)
        val rms = FloatArray(n) { f ->
            var s = 0.0
            for (i in f * frame until (f + 1) * frame) s += samples[i].toDouble() * samples[i]
            sqrt(s / frame).toFloat()
        }
        var peak = 0f
        for (r in rms) peak = max(peak, r)
        if (peak <= 1e-5f) return floatArrayOf(0f, 0f)
        val thr = peak * 10.0.pow(-thresholdDb / 20.0).toFloat()
        var a = 0
        while (a < n && rms[a] < thr) a++
        var b = n - 1
        while (b > a && rms[b] < thr) b--
        val start = max(0f, a * frame.toFloat() / sampleRate - padSec)
        val end = min(samples.size.toFloat() / sampleRate, (b + 1) * frame.toFloat() / sampleRate + padSec)
        return floatArrayOf(start, end)
    }
}

/**
 * Noise reduction for reference audio. Prefers RNNoise (neural, BSD-3, built into the app) and falls
 * back to spectral subtraction when the native library is unavailable.
 */
object NoiseReducer {
    private const val N = 512
    private const val HOP = N / 2

    fun process(input: FloatArray, sampleRate: Int, level: NoiseLevel): FloatArray {
        if (level == NoiseLevel.OFF || input.size < N * 2 || sampleRate <= 0) return input
        if (RnNoise.available) {
            val at48 = if (sampleRate == RnNoise.RATE) input else Resampler.resample(input, sampleRate, RnNoise.RATE)
            val clean = RnNoise.process(at48, level)
            return if (sampleRate == RnNoise.RATE) clean else Resampler.resample(clean, RnNoise.RATE, sampleRate)
        }
        return spectral(input, level)
    }

    private fun spectral(input: FloatArray, level: NoiseLevel): FloatArray {
        val floor = when (level) { NoiseLevel.LIGHT -> 0.6f; NoiseLevel.STANDARD -> 0.35f; else -> 0.15f }
        val alpha = when (level) { NoiseLevel.LIGHT -> 1.5f; NoiseLevel.STANDARD -> 2.0f; else -> 2.5f }
        val window = DoubleArray(N) { i -> 0.5 - 0.5 * cos(2 * PI * i / N) }
        val frames = 1 + (input.size - N) / HOP
        val re = Array(frames) { DoubleArray(N) }
        val im = Array(frames) { DoubleArray(N) }
        for (f in 0 until frames) {
            val r = re[f]; val img = im[f]
            for (i in 0 until N) { r[i] = input[f * HOP + i] * window[i]; img[i] = 0.0 }
            fft(r, img)
        }
        // Noise floor per bin: mean of the quietest 10% frames.
        val mag = Array(frames) { f -> DoubleArray(N) { k -> sqrt(re[f][k] * re[f][k] + im[f][k] * im[f][k]) } }
        val frameEnergy = DoubleArray(frames) { f -> var s = 0.0; for (k in 0 until N) s += mag[f][k]; s }
        val quiet = frameEnergy.indices.sortedBy { frameEnergy[it] }.take(max(1, frames / 10))
        val noise = DoubleArray(N) { k -> quiet.sumOf { mag[it][k] } / quiet.size }
        val out = FloatArray(input.size + N)
        val acc = DoubleArray(out.size)
        for (f in 0 until frames) {
            val r = re[f]; val img = im[f]
            for (k in 0 until N) {
                val m = sqrt(r[k] * r[k] + img[k] * img[k])
                val g = if (m < 1e-9) 1.0 else max(floor.toDouble(), 1.0 - alpha * noise[k] / m)
                r[k] *= g; img[k] *= g
            }
            ifft(r, img)
            for (i in 0 until N) {
                val v = r[i] * window[i]
                out[f * HOP + i] += v.toFloat()
                acc[f * HOP + i] += window[i] * window[i]
            }
        }
        val result = FloatArray(input.size)
        for (i in result.indices) result[i] = if (acc[i] > 1e-6) (out[i] / acc[i]).coerceIn(-1.0, 1.0).toFloat() else 0f
        return result
    }

    private fun fft(re: DoubleArray, im: DoubleArray, inverse: Boolean = false) {
        val n = re.size
        var j = 0
        for (i in 0 until n) {
            if (i < j) { var t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t }
            var m = n shr 1
            while (m >= 1 && j and m != 0) { j = j and m.inv(); m = m shr 1 }
            j = j or m
        }
        var len = 2
        while (len <= n) {
            val ang = (2 * PI / len) * (if (inverse) 1 else -1)
            val wr = cos(ang); val wi = sin(ang)
            var i = 0
            while (i < n) {
                var cr = 1.0; var ci = 0.0
                for (k in 0 until len / 2) {
                    val ur = re[i + k]; val ui = im[i + k]
                    val vr = re[i + k + len / 2] * cr - im[i + k + len / 2] * ci
                    val vi = re[i + k + len / 2] * ci + im[i + k + len / 2] * cr
                    re[i + k] = ur + vr; im[i + k] = ui + vi
                    re[i + k + len / 2] = ur - vr; im[i + k + len / 2] = ui - vi
                    val ncr = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = ncr
                }
                i += len
            }
            len = len shl 1
        }
        if (inverse) for (i in 0 until n) { re[i] /= n; im[i] /= n }
    }

    private fun ifft(re: DoubleArray, im: DoubleArray) = fft(re, im, inverse = true)
}

/**
 * WSOLA time-stretch: changes duration by [factor] (1.2 = 20% faster) while keeping pitch.
 * Used for the speed setting on engines that have no native rate control (Pokka).
 */
object TimeScale {
    fun process(samples: FloatArray, factor: Float): FloatArray {
        if (samples.isEmpty() || kotlin.math.abs(factor - 1f) < 0.02f) return samples
        val n = 480                      // 20 ms @ 24 kHz
        val hs = n / 2                   // synthesis hop
        val ha = (hs * factor).toInt().coerceAtLeast(64)
        val tol = n / 4
        val out = ArrayList<Float>((samples.size / factor).toInt() + n)
        val frame = FloatArray(n)
        var pos = 0                      // next analysis position (candidate)
        var prevChosen = -1
        while (pos + n + tol < samples.size) {
            var best = pos
            if (prevChosen >= 0 && tol > 0) {
                // overlap-add keeps the first half of the previous frame; pick the candidate that best
                // matches its "natural continuation" (the second half of the previous frame)
                var bestScore = -1.0
                val prevTail = prevChosen + hs
                for (c in (pos - tol)..(pos + tol)) {
                    if (c < 0 || c + n > samples.size) continue
                    var score = 0.0
                    for (i in 0 until hs) score += samples[prevTail + i].toDouble() * samples[c + i].toDouble()
                    if (score > bestScore) { bestScore = score; best = c }
                }
            }
            for (i in 0 until n) frame[i] = samples[best + i]
            // overlap-add into out: the first hs samples blend with the tail of the previous frame
            val base = out.size - hs
            if (base >= 0) {
                for (i in 0 until hs) {
                    val w = i.toFloat() / hs
                    out[base + i] = out[base + i] * (1f - w) + frame[i] * w
                }
                for (i in hs until n) out += frame[i]
            } else {
                for (i in 0 until n) out += frame[i]
            }
            prevChosen = best
            pos = best + ha
        }
        return out.toFloatArray()
    }
}
