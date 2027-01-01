package dev.wuyx.opentts.engine

import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsPocketModelConfig
import dev.wuyx.opentts.data.VoiceProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Kyutai Pocket TTS through sherpa-onnx: the "zero reference text" engine. The reference clip is
 * encoded with the Mimi codec into a voice embedding (no transcript needed), so cloning works from
 * audio alone. This is the engine Pokka Mini is built on.
 */
class PocketEngine(
    private val models: ModelManager,
    private val numThreads: () -> Int,
    private val refProcessor: ReferenceProcessor,
) {
    @Volatile
    private var tts: OfflineTts? = null
    private val mutex = Mutex()

    @Volatile
    var silenceScale: Float = 0.2f

    val isLoaded: Boolean get() = tts != null
    val threads: Int get() = numThreads()
    val isAvailable: Boolean get() = RuntimeLoader.isInstalled() && models.isInstalled()

    suspend fun ensureLoaded(): OfflineTts {
        tts?.let { return it }
        return mutex.withLock {
            tts ?: withContext(Dispatchers.IO) {
                if (!models.isInstalled()) throw TtsException("Pocket TTS 模型未安装", 400)
                RuntimeLoader.ensure()
                val t0 = System.currentTimeMillis()
                fun req(vararg names: String) = models.find(*names)?.absolutePath ?: throw TtsException("模型文件缺失：${names[0]}", 400)
                val pocket = OfflineTtsPocketModelConfig(
                    lmFlow = req("lm_flow.int8.onnx", "lm_flow.onnx"),
                    lmMain = req("lm_main.int8.onnx", "lm_main.onnx"),
                    encoder = req("encoder.onnx"),
                    decoder = req("decoder.int8.onnx", "decoder.onnx"),
                    textConditioner = req("text_conditioner.onnx"),
                    vocabJson = req("vocab.json"),
                    tokenScoresJson = req("token_scores.json"),
                )
                val model = OfflineTtsModelConfig(pocket = pocket, numThreads = numThreads(), debug = false, provider = "cpu")
                val created = OfflineTts(null, OfflineTtsConfig(model = model, maxNumSentences = 2, silenceScale = silenceScale))
                tts = created
                Logs.add("Pocket TTS loaded in ${System.currentTimeMillis() - t0} ms · ${created.sampleRate()} Hz · threads=${numThreads()}")
                created
            }
        }
    }

    suspend fun synthesize(text: String, profile: VoiceProfile, speed: Float): Audio {
        val engine = ensureLoaded()
        if (profile.refAudioPath.isBlank()) throw TtsException("音色「${profile.name}」没有参考音频", 400)
        val ref = withContext(Dispatchers.IO) { refProcessor.load(File(profile.refAudioPath)) }
            ?: throw TtsException("音色「${profile.name}」的参考音频缺失或无法读取", 400)
        val config = GenerationConfig(
            silenceScale = silenceScale,
            speed = speed.coerceIn(0.5f, 2f),
            referenceAudio = PcmMath.toFloat(ref.samples),
            referenceSampleRate = ref.sampleRate,
            numSteps = profile.numSteps.coerceIn(1, 20),
        )
        val t0 = System.currentTimeMillis()
        val out = withContext(Dispatchers.Default) { engine.generateWithConfig(text, config) }
        val genMs = System.currentTimeMillis() - t0
        if (out.samples.isEmpty()) throw TtsException("Pocket TTS 没有生成音频", 502)
        val seconds = out.samples.size.toFloat() / out.sampleRate
        val elapsed = (System.currentTimeMillis() - t0) / 1000f
        val pcm = Pcm(PcmMath.toShort(out.samples), out.sampleRate)
        Logs.add("pocket synth: ${text.length} chars → ${"%.2f".format(seconds)} s audio in ${"%.2f".format(elapsed)} s (RTF ${"%.2f".format(elapsed / maxOf(seconds, 0.01f))}, steps=${profile.numSteps})")
        return Audio(pcm, Wav.encode(pcm), "audio/wav", genMs)
    }

    fun release() {
        tts?.release()
        tts = null
        Logs.add("Pocket TTS released")
    }
}
