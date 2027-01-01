package dev.wuyx.opentts.engine

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Minimal RIFF/WAVE support: encode mono PCM16, decode any 16-bit PCM WAV (downmixed to mono). */
object Wav {
    fun encode(pcm: Pcm): ByteArray {
        val dataLen = pcm.samples.size * 2
        val out = ByteBuffer.allocate(44 + dataLen).order(ByteOrder.LITTLE_ENDIAN)
        out.put("RIFF".toByteArray(Charsets.US_ASCII)); out.putInt(36 + dataLen); out.put("WAVE".toByteArray(Charsets.US_ASCII))
        out.put("fmt ".toByteArray(Charsets.US_ASCII)); out.putInt(16); out.putShort(1); out.putShort(1)
        out.putInt(pcm.sampleRate); out.putInt(pcm.sampleRate * 2); out.putShort(2); out.putShort(16)
        out.put("data".toByteArray(Charsets.US_ASCII)); out.putInt(dataLen)
        for (s in pcm.samples) out.putShort(s)
        return out.array()
    }

    /** RIFF/WAVE signature check on the leading bytes, so a video-sized file need not be read whole to be told apart. */
    fun isWav(bytes: ByteArray): Boolean = bytes.size >= 12 && tag(bytes, 0) == "RIFF" && tag(bytes, 8) == "WAVE"

    fun decode(bytes: ByteArray): Pcm? {
        if (bytes.size < 44 || !isWav(bytes)) return null
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 12
        var channels = 1
        var sampleRate = 0
        var bits = 16
        while (pos + 8 <= bytes.size) {
            val id = tag(bytes, pos)
            val len = bb.getInt(pos + 4)
            when (id) {
                "fmt " -> {
                    channels = bb.getShort(pos + 10).toInt().coerceAtLeast(1)
                    sampleRate = bb.getInt(pos + 12)
                    bits = bb.getShort(pos + 22).toInt()
                }
                "data" -> {
                    if (bits != 16) return null
                    val start = pos + 8
                    val avail = minOf(len, bytes.size - start)
                    val frames = avail / 2 / channels
                    val out = ShortArray(frames)
                    for (i in 0 until frames) {
                        var acc = 0
                        for (c in 0 until channels) acc += bb.getShort(start + (i * channels + c) * 2).toInt()
                        out[i] = (acc / channels).toShort()
                    }
                    return Pcm(out, if (sampleRate > 0) sampleRate else 24000)
                }
            }
            pos += 8 + len + (len and 1)
        }
        return null
    }

    fun toBytes(samples: ShortArray): ByteArray {
        val b = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (s in samples) b.putShort(s)
        return b.array()
    }

    fun concat(parts: List<Pcm>): Pcm {
        val rate = parts.firstOrNull()?.sampleRate ?: 24000
        val out = ShortArray(parts.sumOf { it.samples.size })
        var p = 0
        for (part in parts) {
            // shortcut: no resampling; engines are expected to return their native rate and we keep the first one
            System.arraycopy(part.samples, 0, out, p, part.samples.size)
            p += part.samples.size
        }
        return Pcm(out, rate)
    }

    private fun tag(bytes: ByteArray, at: Int): String = String(bytes, at, 4, Charsets.US_ASCII)
}
