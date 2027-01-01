package dev.wuyx.opentts.engine

import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsZipVoiceModelConfig
import dev.wuyx.opentts.data.VoiceProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * On-device ZipVoice voice cloning through sherpa-onnx. The model is lazy-loaded on first use and
 * kept in memory; `release()` frees it when the app goes idle.
 */
class ZipVoiceEngine(
    private val models: ModelManager,
    private val numThreads: () -> Int,
    private val refProcessor: ReferenceProcessor,
) {
    @Volatile
    private var tts: OfflineTts? = null
    private val mutex = Mutex()

    /** Pause length between sentences; Compact ≈ 0.1, Standard ≈ 0.2, Relaxed ≈ 0.4. */
    @Volatile
    var silenceScale: Float = 0.2f

    val isLoaded: Boolean get() = tts != null
    val threads: Int get() = numThreads()
    /** Both downloads the on-device engine needs are present (runtime library + voice model). */
    val isAvailable: Boolean get() = RuntimeLoader.isInstalled() && models.isInstalled()

    suspend fun ensureLoaded(): OfflineTts {
        tts?.let { return it }
        return mutex.withLock {
            tts ?: withContext(Dispatchers.IO) {
                if (!models.isInstalled()) throw TtsException("标准引擎模型未安装", 400)
                // Loads libsherpa-onnx-jni.so from app storage; must precede any sherpa-onnx class init.
                RuntimeLoader.ensure()
                val t0 = System.currentTimeMillis()
                val m = models
                fun req(vararg names: String) = m.find(*names)?.absolutePath ?: throw TtsException("模型文件缺失：${names[0]}", 400)
                val zip = OfflineTtsZipVoiceModelConfig(
                    tokens = req("tokens.txt"),
                    encoder = req("encoder.onnx", "encoder.int8.onnx", "text_encoder.onnx", "text_encoder_int8.onnx"),
                    decoder = req("decoder.onnx", "decoder.int8.onnx", "fm_decoder_int8.onnx", "fm_decoder.onnx"),
                    vocoder = req("vocos_24khz.onnx", "vocoder.onnx", "vocoder.int8.onnx"),
                    lexicon = m.find("lexicon.txt")?.absolutePath.orEmpty(),
                )
                val model = OfflineTtsModelConfig(zipvoice = zip, numThreads = numThreads(), debug = false, provider = "cpu")
                val created = OfflineTts(null, OfflineTtsConfig(model = model, maxNumSentences = 2, silenceScale = silenceScale))
                tts = created
                Logs.add("engine loaded in ${System.currentTimeMillis() - t0} ms · ${created.sampleRate()} Hz · threads=${numThreads()}")
                created
            }
        }
    }

    /** [speed] already includes the global and per-voice multipliers. */
    suspend fun synthesize(text: String, profile: VoiceProfile, speed: Float, numStepsOverride: Int? = null, extra: Map<String, String> = emptyMap()): Audio {
        val engine = ensureLoaded()
        if (profile.refAudioPath.isBlank()) throw TtsException("音色「${profile.name}」没有参考音频", 400)
        val ref = withContext(Dispatchers.IO) { refProcessor.load(File(profile.refAudioPath)) }
            ?: throw TtsException("音色「${profile.name}」的参考音频缺失或无法读取", 400)
        val config = GenerationConfig(
            silenceScale = silenceScale,
            speed = speed.coerceIn(0.5f, 2f),
            referenceAudio = PcmMath.toFloat(ref.samples),
            referenceSampleRate = ref.sampleRate,
            referenceText = profile.promptText.ifBlank { null },
            numSteps = (numStepsOverride ?: profile.numSteps).coerceIn(1, 20),
            extra = extra.ifEmpty { null },
        )
        val t0 = System.currentTimeMillis()
        val out = withContext(Dispatchers.Default) { engine.generateWithConfig(text, config) }
        val genMs = System.currentTimeMillis() - t0
        if (out.samples.isEmpty()) {
            android.util.Log.w("OpenTTS", "empty output: text='${text.take(40)}' ref=${ref.samples.size}@${ref.sampleRate} steps=${profile.numSteps} speed=$speed prompt='${profile.promptText.take(30)}'")
            throw TtsException("引擎没有生成音频，请检查参考文本是否与参考音频一致。", 502)
        }
        val seconds = out.samples.size.toFloat() / out.sampleRate
        val elapsed = (System.currentTimeMillis() - t0) / 1000f
        val pcm = Pcm(PcmMath.toShort(out.samples), out.sampleRate)
        Logs.add("local synth: ${text.length} chars → ${"%.2f".format(seconds)} s audio in ${"%.2f".format(elapsed)} s (RTF ${"%.2f".format(elapsed / maxOf(seconds, 0.01f))}, steps=${profile.numSteps})")
        return Audio(pcm, Wav.encode(pcm), "audio/wav", genMs)
    }

    /** Streams sentence chunks as they are generated; [onChunk] returns false to stop early. */
    suspend fun synthesizeStream(text: String, profile: VoiceProfile, speed: Float, sampleRate: (Int) -> Unit, onChunk: (FloatArray) -> Boolean) {
        val engine = ensureLoaded()
        if (profile.refAudioPath.isBlank()) throw TtsException("音色「${profile.name}」没有参考音频", 400)
        val ref = withContext(Dispatchers.IO) { refProcessor.load(File(profile.refAudioPath)) }
            ?: throw TtsException("音色「${profile.name}」的参考音频缺失或无法读取", 400)
        val config = GenerationConfig(
            silenceScale = silenceScale,
            speed = speed.coerceIn(0.5f, 2f),
            referenceAudio = PcmMath.toFloat(ref.samples),
            referenceSampleRate = ref.sampleRate,
            referenceText = profile.promptText.ifBlank { null },
            numSteps = profile.numSteps.coerceIn(1, 20),
        )
        sampleRate(engine.sampleRate())
        var any = false
        val t0 = System.currentTimeMillis()
        withContext(Dispatchers.Default) {
            engine.generateWithConfigAndCallback(text, config) { chunk ->
                any = true
                if (onChunk(chunk)) 1 else 0
            }
        }
        if (!any) throw TtsException("引擎没有生成音频，请检查参考文本是否与参考音频一致。", 502)
        Logs.add("local stream synth: ${text.length} chars in ${"%.2f".format((System.currentTimeMillis() - t0) / 1000f)} s, steps=${profile.numSteps}")
    }

    fun release() {
        tts?.release()
        tts = null
        Logs.add("engine released")
    }
}
