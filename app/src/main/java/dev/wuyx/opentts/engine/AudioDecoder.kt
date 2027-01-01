package dev.wuyx.opentts.engine

import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import android.util.Log
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Decodes compressed audio (mp3, aac, ogg, flac…) to mono PCM16 with MediaExtractor + MediaCodec.
 * Blocking; call off the main thread. Returns null when this device can't decode the format.
 */
class AudioDecoder {
    private class BytesDataSource(private val data: ByteArray) : MediaDataSource() {
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position >= data.size) return -1
            val n = minOf(size, (data.size - position).toInt())
            System.arraycopy(data, position.toInt(), buffer, offset, n)
            return n
        }

        override fun getSize(): Long = data.size.toLong()
        override fun close() = Unit
    }

    fun decodeCompressed(bytes: ByteArray, hint: String): Pcm? {
        if (bytes.isEmpty()) return null
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(BytesDataSource(bytes))
            if (extractor.trackCount == 0) return null
            val format = extractor.getTrackFormat(0)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            extractor.selectTrack(0)
            codec = MediaCodec.createDecoderByType(mime).also { it.configure(format, null, null, 0); it.start() }
            val info = MediaCodec.BufferInfo()
            val out = ByteArrayOutputStream()
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var inputDone = false
            var outputDone = false
            while (!outputDone) {
                if (!inputDone) {
                    val idx = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (idx >= 0) {
                        val buf = codec.getInputBuffer(idx) ?: error("no input buffer $idx")
                        val size = extractor.readSampleData(buf, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(idx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(idx, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val oIdx = codec.dequeueOutputBuffer(info, TIMEOUT_US)
                when {
                    oIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val f = codec.outputFormat
                        channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        sampleRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    }
                    oIdx >= 0 -> {
                        val buf = codec.getOutputBuffer(oIdx) ?: error("no output buffer $oIdx")
                        if (info.size > 0) {
                            val chunk = ByteArray(info.size)
                            buf.position(info.offset)
                            buf.get(chunk)
                            out.write(chunk)
                        }
                        codec.releaseOutputBuffer(oIdx, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }
            val raw = out.toByteArray()
            val bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
            val frames = raw.size / 2 / channels
            val samples = ShortArray(frames)
            for (i in 0 until frames) {
                var acc = 0
                for (c in 0 until channels) acc += bb.getShort((i * channels + c) * 2).toInt()
                samples[i] = (acc / channels).toShort()
            }
            return Pcm(samples, sampleRate)
        } catch (e: Exception) {
            Log.w(TAG, "decode failed ($hint, ${bytes.size} bytes)", e)
            return null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    companion object {
        private const val TAG = "AudioDecoder"
        private const val TIMEOUT_US = 50_000L
    }
}
