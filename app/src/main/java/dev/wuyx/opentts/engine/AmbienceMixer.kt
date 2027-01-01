package dev.wuyx.opentts.engine

import android.content.Context
import dev.wuyx.opentts.data.Store
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

/**
 * Loops an ambient/BGM track under narration for one reading session ([book]). The track list is
 * whatever the user drops into files/ambience/{bgm,sfx,ambient}.
 */
class AmbienceMixer(context: Context, private val store: Store) {
    private val decoder = AudioDecoder()
    private val cache = HashMap<String, FloatArray>()

    data class Session(val book: String, val bgm: String, val startedAt: Long) {
        @Volatile var lastRequest: Long = startedAt
    }

    @Volatile
    private var session: Session? = null

    @Synchronized
    fun statusJson(): String {
        val s = session
        return buildJsonObject {
            put("active", s != null)
            if (s != null) {
                put("book", s.book); put("bgm", s.bgm); put("startedAt", s.startedAt)
                put("idleMs", System.currentTimeMillis() - s.lastRequest)
            }
        }.toString()
    }

    @Synchronized
    fun stop() {
        session = null
        Logs.add("ambience session stopped")
    }

    /** Returns [pcm] unchanged when ambience is off or the track is missing; otherwise pads and mixes. */
    suspend fun mixUnder(pcm: Pcm, book: String): Pcm {
        val cfg = store.ambience.value
        if (!cfg.enabled || cfg.bgmFile.isBlank()) return pcm
        val file = resolve(cfg.bgmFile) ?: return pcm
        val now = System.currentTimeMillis()
        val s = session
        if (s == null || now - s.lastRequest > IDLE_STOP_MS) {
            session = Session(book, cfg.bgmFile, now)
            Logs.add("ambience session started for book=$book")
        } else {
            s.lastRequest = now
        }
        val bgm = load(file, pcm.sampleRate) ?: return pcm
        val rate = pcm.sampleRate
        val total = pcm.samples.size + 2 * rate
        val out = FloatArray(total)
        val speech = PcmMath.toFloat(pcm.samples)
        System.arraycopy(speech, 0, out, 0, speech.size)
        val fadeIn = rate / 2
        val fadeOut = 2 * rate
        for (i in 0 until total) {
            var g = cfg.volume
            if (i < fadeIn) g *= i.toFloat() / fadeIn
            if (i > total - fadeOut) g *= (total - i).toFloat() / fadeOut
            out[i] += bgm[i % bgm.size] * g
        }
        return Pcm(PcmMath.toShort(out), rate)
    }

    fun library(): List<Triple<String, String, Long>> {
        val exts = setOf("wav", "mp3", "m4a", "flac", "ogg", "opus", "aac")
        fun scan(dir: File, kind: String) = dir.listFiles().orEmpty()
            .filter { it.isFile && it.extension.lowercase() in exts }
            .map { Triple(kind, it.name, it.length()) }
        return scan(store.bgmDir(), "bgm") + scan(store.sfxDir(), "sfx") + scan(store.ambienceDir(), "ambient")
    }

    private fun resolve(name: String): File? {
        File(name).takeIf { it.isFile }?.let { return it }
        return listOf(store.bgmDir(), store.sfxDir(), store.ambienceDir()).map { File(it, name) }.firstOrNull { it.isFile }
    }

    private fun load(file: File, rate: Int): FloatArray? {
        val key = "${file.absolutePath}:${file.length()}:$rate"
        cache[key]?.let { return it }
        val bytes = file.readBytes()
        val pcm = Wav.decode(bytes) ?: decoder.decodeCompressed(bytes, "audio/*") ?: return null
        val f = PcmMath.toFloat(pcm.samples)
        val resampled = if (pcm.sampleRate != rate) Resampler.resample(f, pcm.sampleRate, rate) else f
        cache[key] = resampled
        return resampled
    }

    companion object {
        private const val IDLE_STOP_MS = 5 * 60 * 1000L
    }
}
