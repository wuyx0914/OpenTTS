package dev.wuyx.opentts.engine

import dev.wuyx.opentts.data.PauseCadence
import dev.wuyx.opentts.data.Settings
import dev.wuyx.opentts.data.Store
import dev.wuyx.opentts.data.VoiceProfile
import dev.wuyx.opentts.systemtts.KeepAlive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Resolves the voice (role overrides included), applies pronunciation rules and runs the on-device
 * ZipVoice engine, then applies gain. Also hosts the multi-role reader path and ambience mixing.
 */
enum class EngineMode { STANDARD, POKKA, POCKET }

class Synthesizer(context: android.content.Context, private val store: Store, private val settings: Settings) {
    val rules = PronunciationRules(store)
    val models = ModelManager(context, store, ModelSpec.ZIPVOICE)
    val pocketModel = ModelManager(context, store, ModelSpec.POCKET)
    val pokkaModel = ModelManager(context, store, ModelSpec.POKKA)
    val refProcessor = ReferenceProcessor(AudioDecoder())
    val local = ZipVoiceEngine(models, { settings.numThreads }, refProcessor)
    val pocket = PocketEngine(pocketModel, { settings.numThreads }, refProcessor)
    val pokka = PokkaEngine(pokkaModel) { settings.pokkaGpu }
    val ambience = AmbienceMixer(context, store)

    /** Explicit setting wins; otherwise Pokka Mini when installed, else the standard engine. */
    val engineMode: EngineMode
        get() = when (settings.engineMode) {
            "POCKET" -> EngineMode.POCKET
            "POKKA" -> EngineMode.POKKA
            "STANDARD" -> EngineMode.STANDARD
            else -> if (pokka.isAvailable) EngineMode.POKKA else EngineMode.STANDARD
        }

    /** True when at least one engine is usable (Pokka needs no sherpa runtime). */
    val anyEngineAvailable: Boolean get() = local.isAvailable || pocket.isAvailable || pokka.isAvailable

    fun isInstalled(mode: EngineMode): Boolean = when (mode) {
        EngineMode.STANDARD -> models.isInstalled()
        EngineMode.POCKET -> pocketModel.isInstalled()
        EngineMode.POKKA -> pokkaModel.isInstalled()
    }

    fun setEngineMode(mode: EngineMode) {
        settings.engineMode = mode.name
        releaseIdle()
    }

    /** role → voice key, set by reader clients for the lifetime of the process. */
    val sessionRoles = ConcurrentHashMap<String, String>()
    val dialogueLocks: DialogueLocks = DialogueLocks()

    init {
        applyCadence()
    }

    fun applyCadence() {
        val scale = when (settings.pauseCadence) {
            PauseCadence.COMPACT -> 0.1f
            PauseCadence.RELAXED -> 0.4f
            else -> 0.2f
        }
        local.silenceScale = scale
        pocket.silenceScale = scale
    }

    /** Sentence-end pause and comma pause in ms, by cadence setting (the reference app inserts ~0.7 s at commas on Standard). */
    fun pausesMs(): Pair<Int, Int> = when (settings.pauseCadence) {
        PauseCadence.COMPACT -> 250 to 100
        PauseCadence.RELAXED -> 900 to 450
        else -> 550 to 250
    }

    /** Per-request tuning knobs (HTTP `steps` / `guidance` / `tshift` / `featscale` / `rms`), applied to the standard engine. */
    class Tuning(val numSteps: Int? = null, val extra: Map<String, String> = emptyMap())

    /**
     * Core call. Text is split at sentence ends and commas; each piece is synthesized separately with a
     * cadence pause between pieces (like the reference app). [speed] is the request multiplier.
     */
    suspend fun synthesize(text: String, voiceKey: String?, speed: Float = 1f, format: String = "wav", role: String? = null, engine: EngineMode? = null, tuning: Tuning = Tuning()): Audio {
        KeepAlive.touch(settings.keepAlive)
        val voice = resolveVoice(voiceKey, role)
            ?: throw TtsException(
                "找不到音色「${voiceKey.orEmpty()}」。可用：" +
                    store.voices.value.joinToString(", ") { it.key },
                400,
            )
        val cleaned = rules.apply(text).trim()
        if (cleaned.isEmpty()) return silence()
        val effectiveSpeed = (settings.globalSpeed * speed * voice.speed).coerceIn(0.25f, 4f)
        var mode = engine ?: engineMode
        // Pocket TTS speaks European languages only; CJK text would turn into long babble, so route it
        // to the standard (zh-en) engine whenever that is available.
        if (mode == EngineMode.POCKET && containsCjk(cleaned) && local.isAvailable) {
            Logs.add("pocket → standard engine for CJK text")
            mode = EngineMode.STANDARD
        }
        if (mode == EngineMode.STANDARD && voice.promptText.isBlank()) throw TtsException("音色「${voice.name}」没有参考文本，请补充或切换到 Pokka Mini。", 400)
        if (mode != EngineMode.STANDARD && voice.refAudioPath.isBlank()) throw TtsException("音色「${voice.name}」没有参考音频。", 400)
        val t0 = System.currentTimeMillis()
        // Pokka does its own sentence chunking and pausing; the sherpa engines get our pause splitting.
        val pieces = if (mode == EngineMode.POKKA) listOf(cleaned to 0) else {
            val (sentencePause, commaPause) = pausesMs()
            splitForPauses(cleaned, sentencePause, commaPause)
        }
        val parts = ArrayList<Pcm>()
        var genMs = 0L
        for ((piece, pauseMs) in pieces) {
            val (pcm, ms) = runEngine(mode, voice, piece, effectiveSpeed, tuning)
            genMs += ms
            parts += pcm
            if (pauseMs > 0) parts += silence(pcm.sampleRate, pauseMs)
        }
        val pcm = Wav.concat(parts)
        Logs.add("synth engine=$mode voice=${voice.key} chars=${cleaned.length} → ${"%.2f".format(pcm.samples.size / 24000f)} s in ${System.currentTimeMillis() - t0} ms (engine ${genMs} ms)")
        return Audio(pcm, Wav.encode(pcm), "audio/wav", genMs).withGain(settings.globalVolume * voice.gain)
    }

    private suspend fun runEngine(mode: EngineMode, voice: VoiceProfile, text: String, speed: Float, tuning: Tuning): Pair<Pcm, Long> = when (mode) {
        EngineMode.STANDARD -> local.synthesize(text, voice, speed, tuning.numSteps, tuning.extra).let { it.pcm to it.genMs }
        EngineMode.POCKET -> pocket.synthesize(text, voice, speed).let { it.pcm to it.genMs }
        EngineMode.POKKA -> pokka.synthesize(text, voice, speed).let { it.pcm to it.genMs }
    }

    // ---- pause splitting -------------------------------------------------------------------------------------

    private val sentenceEnd = Regex("(?<=[。！？!?；;\\n])")
    private val commaBreak = Regex("(?<=[，,、：:])")

    /** Returns (piece, pause-after-ms) pairs; the last piece has no pause. */
    fun splitForPauses(text: String, sentencePause: Int, commaPause: Int): List<Pair<String, Int>> {
        val out = ArrayList<Pair<String, Int>>()
        for (sentence in sentenceEnd.split(text).map { it.trim() }.filter { it.isNotEmpty() }) {
            val clauses = commaBreak.split(sentence).map { it.trim() }.filter { it.isNotEmpty() }
            clauses.forEachIndexed { i, clause ->
                val last = i == clauses.lastIndex
                out += clause to if (last) sentencePause else commaPause
            }
        }
        if (out.isNotEmpty()) out[out.lastIndex] = out.last().copy(second = 0)
        return out
    }

    private fun silence(rate: Int, ms: Int): Pcm = Pcm(ShortArray(rate * ms / 1000), rate)

    /**
     * Streaming variant for the system TTS path. The stream is opened up front: the framework drops a request
     * whose start() arrives more than ~2 s after the request, which a cold model load easily exceeds.
     */
    suspend fun synthesizeStream(text: String, voiceKey: String?, speed: Float = 1f, role: String? = null, sampleRate: (Int) -> Unit, onChunk: (ShortArray) -> Boolean) {
        KeepAlive.touch(settings.keepAlive)
        val voice = resolveVoice(voiceKey, role)
            ?: throw TtsException("找不到音色「${voiceKey.orEmpty()}」。可用：" + store.voices.value.joinToString(", ") { it.key }, 400)
        val cleaned = rules.apply(text).trim()
        if (cleaned.isEmpty()) return
        val effectiveSpeed = (settings.globalSpeed * speed * voice.speed).coerceIn(0.25f, 4f)
        val gain = settings.globalVolume * voice.gain
        var mode = engineMode
        if (mode == EngineMode.POCKET && containsCjk(cleaned) && local.isAvailable) mode = EngineMode.STANDARD
        if (mode == EngineMode.STANDARD && voice.promptText.isBlank()) throw TtsException("音色「${voice.name}」没有参考文本，请补充或切换到 Pokka Mini。", 400)
        if (mode != EngineMode.STANDARD && voice.refAudioPath.isBlank()) throw TtsException("音色「${voice.name}」没有参考音频。", 400)
        fun scaled(s: ShortArray) = if (gain == 1f) s else PcmMath.toShort(FloatArray(s.size) { (s[it] * gain).coerceIn(-1f, 1f) })
        // Every engine renders 24 kHz mono.
        sampleRate(24000)
        if (mode == EngineMode.STANDARD) {
            local.synthesizeStream(cleaned, voice, effectiveSpeed, sampleRate) { chunk -> onChunk(scaled(PcmMath.toShort(chunk))) }
            return
        }
        // One sentence at a time so audio starts flowing while the rest is still generating; splitting loses the
        // engine's own pausing, so the cadence pause goes in explicitly.
        val (sentencePause, _) = pausesMs()
        val pieces = sentenceEnd.split(cleaned).map { it.trim() }.filter { it.isNotEmpty() }
        pieces.forEachIndexed { i, piece ->
            val audio = if (mode == EngineMode.POKKA) pokka.synthesize(piece, voice, effectiveSpeed) else pocket.synthesize(piece, voice, effectiveSpeed)
            if (!onChunk(scaled(audio.pcm.samples))) return
            if (i < pieces.lastIndex && sentencePause > 0 && !onChunk(silence(24000, sentencePause).samples)) return
        }
    }

    /** Loads the active engine in the background so the first synthesis does not pay the model-load cost. */
    fun prewarm() {
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch {
            runCatching {
                when (engineMode) {
                    EngineMode.POCKET -> if (pocket.isAvailable) pocket.ensureLoaded()
                    EngineMode.POKKA -> if (pokka.isAvailable) pokka.ensureLoaded()
                    EngineMode.STANDARD -> if (local.isAvailable) local.ensureLoaded()
                }
            }
        }
    }

    /**
     * Novel-style reading. Text may contain `<<角色名（音色名）>>` tags (regex configurable): the part
     * before the tag is narration (default voice), the rest is the character. When a segment leaves `“`
     * open, the character stays locked for [book] until a `”` arrives, so the next paragraphs keep its voice.
     * Fixed roles (settings → reader) override the tag's voice; ambience is mixed under the result when enabled.
     */
    suspend fun synthesizeMultiRole(text: String, voiceKey: String?, speed: Float, book: String, role: String? = null, engine: EngineMode? = null, tuning: Tuning = Tuning()): Audio {
        KeepAlive.touch(settings.keepAlive)
        val cleaned = rules.apply(text).trim()
        if (cleaned.isEmpty()) return silence()
        val narrator = resolveVoice(voiceKey, role) ?: throw TtsException("找不到音色「${voiceKey.orEmpty()}」", 400)
        val cfg = store.multiRole.value
        val tag = if (cfg.enabled) RoleTags.find(cleaned, cfg.tagRegex, cfg.roleGroup, cfg.voiceGroup) else null
        val pieces = ArrayList<Pair<String, String>>(2)
        if (tag != null) {
            val (tagName, voiceName, range) = tag
            val target = resolveVoice(voiceName, tagName)?.key ?: narrator.key
            cleaned.substring(0, range.first).trim().takeIf { it.isNotEmpty() }?.let { pieces += narrator.key to it }
            cleaned.substring(range.last + 1).trim().takeIf { it.isNotEmpty() }?.let { pieces += target to it }
            val body = cleaned.replaceRange(range, "")
            if (RoleTags.quoteBalance(body) > 0 && tagName.isNotBlank()) dialogueLocks[book] = tagName to target
            else dialogueLocks.remove(book)
        } else {
            val locked = if (voiceKey.isNullOrBlank() && role.isNullOrBlank()) dialogueLocks[book] else null
            if (locked != null && cleaned.contains('”')) dialogueLocks.remove(book)
            pieces += (locked?.second ?: narrator.key) to cleaned
        }
        val parts = ArrayList<Pcm>(pieces.size)
        for ((key, piece) in pieces) {
            val audio = synthesize(piece, key, speed, "wav", engine = engine, tuning = tuning)
            parts += audio.pcm
        }
        val pcm = if (store.ambience.value.enabled) ambience.mixUnder(Wav.concat(parts), book) else Wav.concat(parts)
        return Audio(pcm, Wav.encode(pcm), "audio/wav")
    }

    /** voiceKey → fixed role → session role → default. */
    fun resolveVoice(voiceKey: String?, role: String?): VoiceProfile? {
        val defaultId = settings.defaultVoiceId
        val r = role?.trim().orEmpty()
        if (r.isNotEmpty()) {
            store.fixedRoles.value.roles[r]?.let { fixed -> store.resolveVoice(fixed, defaultId)?.let { return it } }
            sessionRoles[r]?.let { s -> store.resolveVoice(s, defaultId)?.let { return it } }
        }
        return store.resolveVoice(voiceKey, defaultId)
    }

    fun releaseIdle() { local.release(); pocket.release(); pokka.release() }

    private fun silence() = Audio(Pcm(ShortArray(0), 24000), Wav.encode(Pcm(ShortArray(0), 24000)), "audio/wav")

    companion object {
        const val MAX_TEXT = 8000
        private val CJK = Regex("[\\u3000-\\u30ff\\u3400-\\u9fff\\uff00-\\uffef]")
        fun containsCjk(text: String): Boolean = CJK.containsMatchIn(text)
    }
}

/** book → (role, voiceKey) */
typealias DialogueLocks = ConcurrentHashMap<String, Pair<String, String>>

object RoleTags {
    private val defaultRegex = """<<\s*([^（(]+?)\s*[（(]\s*([^）)]+?)\s*[）)]\s*>>"""
    private val anyTag = Regex("""<<[^>]*>>""")
    private var cachedFor: String? = null
    private var cached: Regex? = null

    /** role, voice name, matched range — or null. */
    fun find(text: String, pattern: String = defaultRegex, roleGroup: Int = 1, voiceGroup: Int = 2): Triple<String, String, IntRange>? {
        if (cachedFor != pattern) {
            cached = runCatching { Regex(pattern) }.getOrNull()
            cachedFor = pattern
        }
        val m = cached?.find(text) ?: return null
        val g = m.groups
        val role = g.get(roleGroup)?.value ?: return null
        val voice = g.get(voiceGroup)?.value ?: return null
        return Triple(role, voice, m.range)
    }

    fun stripTags(text: String): String = anyTag.replace(text, "")

    /** >0 when the text opens more `“` than it closes `”`. */
    fun quoteBalance(text: String): Int = text.count { it == '“' } - text.count { it == '”' }
}
