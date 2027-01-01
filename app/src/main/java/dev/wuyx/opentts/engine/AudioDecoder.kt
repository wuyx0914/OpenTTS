package dev.wuyx.opentts.engine

import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Decodes the first audio track of a media container (mp3, aac, ogg, flac… or a video such as mp4 / mkv / webm)
 * to mono PCM16 with MediaExtractor + MediaCodec. Blocking; call off the main thread. Returns null when this
 * device can't decode the format or the file has no audio track. Video containers stop at [VIDEO_MAX_SECONDS].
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

    /** Reads from disk instead of a byte array, so a long video never has to fit on the heap. */
    fun decodeFile(path: String, hint: String): Pcm? = decode(hint) { it.setDataSource(path) }

    fun decodeCompressed(bytes: ByteArray, hint: String): Pcm? =
        if (bytes.isEmpty()) null else decode(hint) { it.setDataSource(BytesDataSource(bytes)) }

    private inline fun decode(hint: String, open: (MediaExtractor) -> Unit): Pcm? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            open(extractor)
            var audioTrack = -1
            var hasVideo = false
            for (i in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
                if (audioTrack < 0 && mime.startsWith("audio/")) audioTrack = i
                if (mime.startsWith("video/")) hasVideo = true
            }
            if (audioTrack < 0) return null
            val format = extractor.getTrackFormat(audioTrack)
            extractor.selectTrack(audioTrack)
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!).also { it.configure(format, null, null, 0); it.start() }
            val info = MediaCodec.BufferInfo()
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val maxFrames = if (hasVideo) (VIDEO_MAX_SECONDS * sampleRate).toInt() else Int.MAX_VALUE
            var samples = ShortArray(1 shl 16)
            var frames = 0
            var carry = ByteArray(0)
            var inputDone = false
            var outputDone = false
            while (!outputDone) {
                if (!inputDone) {
                    val idx = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (idx >= 0) {
                        val buf = codec.getInputBuffer(idx) ?: error("no input buffer $idx")
                        val size = if (frames >= maxFrames) -1 else extractor.readSampleData(buf, 0)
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
                            // Downmix per chunk instead of buffering the interleaved PCM: a whole video's audio would not fit on the heap.
                            val all = carry + chunk
                            val frameBytes = channels * 2
                            val n = minOf(all.size / frameBytes, maxFrames - frames)
                            if (frames + n > samples.size) samples = samples.copyOf(maxOf(frames + n, samples.size * 2))
                            val bb = ByteBuffer.wrap(all).order(ByteOrder.LITTLE_ENDIAN)
                            for (i in 0 until n) {
                                var acc = 0
                                for (c in 0 until channels) acc += bb.getShort((i * channels + c) * 2).toInt()
                                samples[frames + i] = (acc / channels).toShort()
                            }
                            frames += n
                            carry = all.copyOfRange(n * frameBytes, all.size)
                        }
                        codec.releaseOutputBuffer(oIdx, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }
            return Pcm(samples.copyOf(frames), sampleRate, truncated = hasVideo && frames >= maxFrames)
        } catch (e: Exception) {
            Log.w(TAG, "decode failed ($hint)", e)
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
        // shortcut: only the first minutes of a video's audio are kept (the reference clip is ≤ 10 s; the whole track would not fit in memory), add a start offset when a clip from further into a long video is needed
        const val VIDEO_MAX_SECONDS = 300f
    }
}
