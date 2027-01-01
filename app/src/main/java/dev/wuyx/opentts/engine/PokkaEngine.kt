package dev.wuyx.opentts.engine

import android.util.Log
import dev.wuyx.opentts.data.VoiceProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Pokka Mini engine (bgub/pokka, Apache-2.0). The reference clip is encoded once per voice into Mimi
 * latents (cached in memory); no transcript is needed. Speed has no native control, so it is applied
 * with a WSOLA time-stretch after synthesis.
 */
class PokkaEngine(private val models: ModelManager, private val useGpu: () -> Boolean = { false }) {
    private val TAG = "PokkaEngine"
    private var handle: PokkaNative.Handle? = null
    private val mutex = Mutex()
    private val latents = HashMap<String, Pair<String, FloatArray>>()   // voiceId -> (cacheKey, latents)

    val isAvailable: Boolean get() = PokkaNative.available && models.isInstalled()
    val isLoaded: Boolean get() = handle?.isValid == true
    @Volatile var backendName: String = ""
        private set
    val threads: Int get() = Runtime.getRuntime().availableProcessors()

    suspend fun ensureLoaded(): PokkaNative.Handle {
        handle?.takeIf { it.isValid }?.let { return it }
        return mutex.withLock {
            handle?.takeIf { it.isValid } ?: withContext(Dispatchers.IO) {
                if (!PokkaNative.available) throw TtsException("本设备不支持 Pokka 运行库", 500)
                if (!models.isInstalled()) throw TtsException("Pokka Mini 模型未安装", 400)
                val t0 = System.currentTimeMillis()
                val h = try {
                    if (useGpu()) PokkaNative.create(models.dir, "wgpu").also { backendName = "wgpu"; Log.i(TAG, "Pokka Mini on GPU (wgpu/Vulkan)") }
                    else PokkaNative.create(models.dir, "cpu").also { backendName = "cpu" }
                } catch (e: Exception) {
                    Log.w(TAG, "wgpu backend failed, falling back to CPU", e)
                    backendName = "cpu"
                    PokkaNative.create(models.dir, "cpu")
                }
                handle = h
                Logs.add("Pokka Mini loaded in ${System.currentTimeMillis() - t0} ms · ${h.listVoices().size} preset voices")
                h
            }
        }
    }

    private fun latentsFor(h: PokkaNative.Handle, profile: VoiceProfile): FloatArray {
        val f = File(profile.refAudioPath)
        val key = "${f.absolutePath}:${f.length()}:${f.lastModified()}"
        latents[profile.id]?.takeIf { it.first == key }?.let { return it.second }
        val pcm = ReferenceProcessor(AudioDecoder()).load(f) ?: throw TtsException("音色「${profile.name}」的参考音频缺失或无法读取", 400)
        val t0 = System.currentTimeMillis()
        val v = h.encodeVoice(PcmMath.toFloat(pcm.samples))
        Logs.add("Pokka voice encode '${profile.name}': ${"%.1f".format(pcm.samples.size / 24000f)} s clip in ${System.currentTimeMillis() - t0} ms")
        latents[profile.id] = key to v
        return v
    }

    suspend fun synthesize(text: String, profile: VoiceProfile, speed: Float): Audio {
        val h = ensureLoaded()
        val voice = latentsFor(h, profile)
        val lang = profile.language.takeIf { it != "auto" }?.substringBefore('-') ?: "auto"
        // Engine time only — model load and voice encoding are excluded so the RTF toast is honest.
        var genMs = 0L
        val pcm = withContext(Dispatchers.Default) {
            val t0 = System.currentTimeMillis()
            val out = h.synthesize(text, lang, voice, null, System.nanoTime())
            genMs = System.currentTimeMillis() - t0
            val st = h.lastStats()
            Log.i(TAG, "pokka: ${text.length} chars → ${st.samples / 24000f}s audio, ${st.totalMs} ms, ttfa ${st.ttfaMs} ms, ${st.steps} steps")
            val scaled = if (speed != 1f) TimeScale.process(out, speed) else out
            Pcm(PcmMath.toShort(scaled), 24000)
        }
        if (pcm.samples.isEmpty()) throw TtsException("Pokka Mini 没有生成音频", 502)
        val sec = pcm.samples.size / 24000f
        Logs.add("pokka synth: ${text.length} chars → ${"%.2f".format(sec)} s in ${"%.2f".format(genMs / 1000f)} s (RTF ${"%.2f".format(genMs / 1000f / maxOf(sec, 0.01f))})")
        return Audio(pcm, Wav.encode(pcm), "audio/wav", genMs)
    }

    fun release() {
        handle?.close()
        handle = null
        Logs.add("Pokka Mini released")
    }
}
