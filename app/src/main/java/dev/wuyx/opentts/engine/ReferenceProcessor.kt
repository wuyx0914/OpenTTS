package dev.wuyx.opentts.engine

import dev.wuyx.opentts.data.NoiseLevel
import java.io.File

/**
 * Turns an imported/recording file into the 24 kHz mono WAV the local engine consumes:
 * decode → trim range → noise reduction → silence trim → resample → normalize → `ref.wav`.
 */
class ReferenceProcessor(private val decoder: AudioDecoder) {
    class Result(val pcm: Pcm, val sourceRate: Int, val durationSec: Float) {
        /** "native" when the source was already 24 kHz, else "resampled". */
        val mode: String get() = if (sourceRate == TARGET_RATE) "native" else "resampled"
    }

    fun process(file: File, trimStart: Float, trimEnd: Float, noise: NoiseLevel, silenceTrim: Boolean, out: File): Result {
        val bytes = file.readBytes()
        val decoded = Wav.decode(bytes) ?: decoder.decodeCompressed(bytes, guessMime(file.name))
            ?: throw TtsException("不支持或已损坏的音频文件", 400)
        val rate = decoded.sampleRate
        val total = decoded.samples.size.toFloat() / rate
        val end = if (trimEnd > trimStart) trimEnd else total
        var s = PcmMath.slice(PcmMath.toFloat(decoded.samples), rate, trimStart, end)
        s = NoiseReducer.process(s, rate, noise)
        if (silenceTrim) {
            val b = SilenceTrimmer.bounds(s, rate)
            if (b[1] - b[0] >= 0.3f) s = PcmMath.slice(s, rate, b[0], b[1])
        }
        if (rate != TARGET_RATE) s = Resampler.resample(s, rate, TARGET_RATE)
        s = PcmMath.normalize(s)
        val pcm = Pcm(PcmMath.toShort(s), TARGET_RATE)
        out.parentFile?.mkdirs()
        out.writeBytes(Wav.encode(pcm))
        return Result(pcm, rate, pcm.samples.size.toFloat() / TARGET_RATE)
    }

    fun load(file: File): Pcm? = Wav.decode(file.readBytes())

    /** Decodes a file to mono float samples (for waveform display and preview playback). */
    fun decode(file: File): Pcm? {
        val bytes = file.readBytes()
        return Wav.decode(bytes) ?: decoder.decodeCompressed(bytes, guessMime(file.name))
    }

    private fun guessMime(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "mp3" -> "audio/mpeg"; "m4a", "aac" -> "audio/mp4"; "flac" -> "audio/flac"
            "ogg", "opus" -> "audio/ogg"; "amr" -> "audio/amr"; else -> "audio/*"
        }
    }

    companion object {
        const val TARGET_RATE = 24000
        const val MAX_SECONDS = 10f
        const val MIN_RECOMMENDED = 3f
        const val MAX_RECOMMENDED = 6f
    }
}
