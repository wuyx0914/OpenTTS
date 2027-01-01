package dev.wuyx.opentts.ui

import android.app.Application
import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings as SystemSettings
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.wuyx.opentts.App
import dev.wuyx.opentts.R
import dev.wuyx.opentts.data.Backup
import dev.wuyx.opentts.data.NoiseLevel
import dev.wuyx.opentts.data.PauseCadence
import dev.wuyx.opentts.data.Rule
import dev.wuyx.opentts.data.ThemeMode
import dev.wuyx.opentts.data.VoiceGroup
import dev.wuyx.opentts.data.VoiceProfile
import dev.wuyx.opentts.engine.ModelManager
import dev.wuyx.opentts.engine.Pcm
import dev.wuyx.opentts.engine.PcmMath
import dev.wuyx.opentts.engine.ReferenceProcessor
import dev.wuyx.opentts.engine.SilenceTrimmer
import dev.wuyx.opentts.engine.Wav
import dev.wuyx.opentts.server.HttpServerService
import dev.wuyx.opentts.server.Network
import dev.wuyx.opentts.systemtts.KeepAlive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val a: App = App.get(app)
    val store = a.store
    val synth = a.synth
    val settings = a.settings

    val voices = store.voices
    val groups = store.groups
    val rules = store.rules
    val modelStatus = synth.models.status
    val pocketStatus = synth.pocketModel.status
    val pokkaStatus = synth.pokkaModel.status
    val engineMode = pref { synth.engineMode }
    val runtimeStatus = dev.wuyx.opentts.engine.RuntimeLoader.status
    val logs = dev.wuyx.opentts.engine.Logs.lines
    val serverRunning = HttpServerService.running
    val serverError = HttpServerService.lastError
    val keepAliveRunning = KeepAlive.running

    private fun <T> pref(get: () -> T) = MutableStateFlow(get())
    val themeMode = pref { settings.themeMode }
    val pauseCadence = pref { settings.pauseCadence }
    val lockAppRate = pref { settings.lockAppRate }
    val keepAlive = pref { settings.keepAlive }
    val globalSpeed = pref { settings.globalSpeed }
    val globalVolume = pref { settings.globalVolume }
    val numThreads = pref { settings.numThreads }
    val pokkaGpu = pref { settings.pokkaGpu }
    val defaultVoiceId = pref { settings.defaultVoiceId }
    val legalAccepted = pref { settings.legalAccepted }
    val lastRtf = pref { settings.lastRtf }
    val httpPort = pref { settings.httpPort }
    val httpToken = pref { settings.httpToken }
    val lan = pref { Network.lanUrl(settings.httpPort) }
    val isDefaultEngine = pref { isDefaultEngine() }

    /** The chip must flip the moment the system writes the setting, even while this app stays resumed under the Settings window. */
    private val engineObserver = object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) { isDefaultEngine.value = isDefaultEngine() }
    }
    fun watchDefaultEngine() {
        getApplication<Application>().contentResolver.registerContentObserver(SystemSettings.Secure.getUriFor(SystemSettings.Secure.TTS_DEFAULT_SYNTH), false, engineObserver)
    }
    fun unwatchDefaultEngine() { getApplication<Application>().contentResolver.unregisterContentObserver(engineObserver) }

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message
    val audition = Audition()
    val playingKey = MutableStateFlow<String?>(null)
    private val _recording = MutableStateFlow<File?>(null)
    val recording: StateFlow<File?> = _recording
    private var recorder: AudioRecord? = null

    val versionName: String = runCatching { getApplication<Application>().packageManager.getPackageInfo(getApplication<Application>().packageName, 0).versionName ?: "?" }.getOrDefault("?")

    // ---- settings ------------------------------------------------------------------------------------------

    fun setThemeMode(v: ThemeMode) { settings.themeMode = v; themeMode.value = v }
    fun setPauseCadence(v: PauseCadence) { settings.pauseCadence = v; pauseCadence.value = v; synth.applyCadence() }
    fun setLockAppRate(v: Boolean) { settings.lockAppRate = v; lockAppRate.value = v }
    fun setKeepAlive(v: Boolean) { settings.keepAlive = v; keepAlive.value = v; if (!v) KeepAlive.touch(false) }
    fun setGlobalSpeed(v: Float) { settings.globalSpeed = v; globalSpeed.value = v }
    fun setGlobalVolume(v: Float) { settings.globalVolume = v; globalVolume.value = v }
    fun setPokkaGpu(v: Boolean) { settings.pokkaGpu = v; pokkaGpu.value = v; synth.pokka.release(); synth.prewarm() }
    fun setNumThreads(v: Int) { settings.numThreads = v; numThreads.value = v; synth.releaseIdle() }
    fun setDefaultVoice(id: String) { settings.defaultVoiceId = id; defaultVoiceId.value = id }
    fun acceptLegal() { settings.legalAccepted = true; legalAccepted.value = true }
    fun setHttpPort(p: Int) {
        settings.httpPort = p; httpPort.value = p; lan.value = Network.lanUrl(p)
        if (serverRunning.value) viewModelScope.launch { HttpServerService.stop(getApplication()); delay(300); HttpServerService.start(getApplication()) }
    }
    fun setHttpToken(t: String) { settings.httpToken = t.trim(); httpToken.value = settings.httpToken }
    fun toggleServer(on: Boolean) { if (on) HttpServerService.start(getApplication()) else HttpServerService.stop(getApplication()) }
    fun refreshEngineStatus() { isDefaultEngine.value = isDefaultEngine() }
    /** The system stores the default engine under TTS_DEFAULT_SYNTH ("tts_default_synth"); some ROMs record "package/class". */
    private fun isDefaultEngine(): Boolean = runCatching {
        SystemSettings.Secure.getString(getApplication<Application>().contentResolver, SystemSettings.Secure.TTS_DEFAULT_SYNTH)?.substringBefore('/') == getApplication<Application>().packageName
    }.getOrDefault(false)

    // ---- voices --------------------------------------------------------------------------------------------

    fun newId() = store.newId()
    fun saveVoice(v: VoiceProfile) = store.saveVoice(v)
    fun saveVoices(list: List<VoiceProfile>) = store.saveAll(list)
    fun deleteVoice(id: String) = store.deleteVoices(listOf(id))
    fun deleteVoices(ids: Collection<String>) = store.deleteVoices(ids)
    fun voice(id: String): VoiceProfile? = voices.value.firstOrNull { it.id == id }
    fun group(id: String): VoiceGroup? = groups.value.firstOrNull { it.id == id }

    /** Preview toasts: "synthesizing…" → "Playing <name>", "Stopped preview" on stop, "Preview failed · …" on error. */
    fun audition(profile: VoiceProfile) {
        if (playingKey.value == profile.id) {
            audition.stop(); playingKey.value = null
            toast(getMessage(R.string.toast_preview_stopped, profile.name)); return
        }
        viewModelScope.launch {
            playingKey.value = profile.id
            val engineLabel = getMessage(
                when (synth.engineMode) {
                    dev.wuyx.opentts.engine.EngineMode.POCKET -> R.string.home_engine_chip_pocket
                    dev.wuyx.opentts.engine.EngineMode.POKKA -> R.string.home_engine_chip_pokka
                    else -> R.string.home_engine_chip_local
                },
            )
            toast(getMessage(R.string.toast_synthesizing, profile.name, engineLabel))
            try {
                val text = getApplication<Application>().getString(R.string.home_audition_text, profile.name)
                val audio = synth.synthesize(text, profile.key, 1f)
                val speechSec = audio.pcm.samples.size / 24000f
                val rtf = audio.genMs / 1000f / maxOf(speechSec, 0.01f)
                toast(getMessage(R.string.toast_previewing, profile.name, audio.genMs / 1000f, rtf))
                audio.pcm.let { audition.play(it) }
            } catch (e: Exception) {
                toast(getMessage(R.string.toast_preview_failed, e.message ?: "?"))
            } finally {
                playingKey.value = null
            }
        }
    }

    private fun toast(text: String) {
        android.widget.Toast.makeText(getApplication<Application>(), text, android.widget.Toast.LENGTH_SHORT).show()
    }

    fun previewClip(file: File, startSec: Float, endSec: Float) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val pcm = synth.refProcessor.decode(file) ?: return@launch
                val s = PcmMath.slice(PcmMath.toFloat(pcm.samples), pcm.sampleRate, startSec, endSec)
                audition.play(Pcm(PcmMath.toShort(s), pcm.sampleRate))
            }
        }
    }

    /** Copies a picked clip (audio or video) to cache, then keeps only its audio as the profile's `original.wav`. */
    suspend fun importAudio(profileId: String, uri: Uri): Pair<File, Pcm>? = withContext(Dispatchers.IO) {
        val tmp = File(getApplication<Application>().cacheDir, "import")
        try {
            runCatching {
                getApplication<Application>().contentResolver.openInputStream(uri)?.use { input -> tmp.outputStream().use { input.copyTo(it) } }
                synth.refProcessor.import(tmp, store.voiceDir(profileId))
            }.getOrNull()
        } finally { tmp.delete() }
    }

    class Processed(val mode: String, val sourceRate: Int, val durationSec: Float)

    /** Applies trim → noise reduction → silence trim → resample and writes `ref.wav` for the profile. */
    suspend fun processReference(profileId: String, original: File, start: Float, end: Float, noise: NoiseLevel, silenceTrim: Boolean): Processed = withContext(Dispatchers.IO) {
        val out = File(store.voiceDir(profileId), "ref.wav")
        val r = synth.refProcessor.process(original, start, end, noise, silenceTrim, out)
        Processed(r.mode, r.sourceRate, r.durationSec)
    }

    fun suggestClip(original: File, onDone: (FloatArray) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val pcm = synth.refProcessor.decode(original) ?: return@launch onDone(FloatArray(0))
            val f = PcmMath.toFloat(pcm.samples)
            val b = SilenceTrimmer.bounds(f, pcm.sampleRate)
            val rate = pcm.sampleRate
            val energy = FloatArray(f.size / (rate / 20)).also { e ->
                for (i in e.indices) { var s = 0.0; for (k in i * rate / 20 until minOf(f.size, (i + 1) * rate / 20)) s += f[k] * f[k]; e[i] = s.toFloat() }
            }
            val win = maxOf(1, (3 * 20)) // 3 s windows of 20 ms
            var bestI = 0; var bestE = -1.0
            for (i in 0..maxOf(0, energy.size - win)) { var s = 0.0; for (k in i until i + win) s += energy[k].toDouble(); if (s > bestE) { bestE = s; bestI = i } }
            val start = maxOf(b[0], bestI / 20f); val end = minOf(b[1], start + 4f)
            onDone(floatArrayOf(start, end))
        }
    }

    // ---- recording -----------------------------------------------------------------------------------------

    fun startRecording(profileId: String) {
        if (_recording.value != null) return
        val rate = 24000
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(MediaRecorder.AudioSource.MIC, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, rate))
        val file = File(store.voiceDir(profileId), "original.wav")
        rec.startRecording()
        _recording.value = file
        recorder = rec
        viewModelScope.launch(Dispatchers.IO) {
            val buf = ByteArray(4096)
            val chunks = ArrayList<ByteArray>()
            while (_recording.value != null) {
                val n = rec.read(buf, 0, buf.size)
                if (n > 0) chunks += buf.copyOf(n)
            }
            rec.stop(); rec.release()
            val pcmBytes = chunks.fold(ByteArray(0)) { acc, c -> acc + c }
            val samples = ShortArray(pcmBytes.size / 2) { i -> ((pcmBytes[2 * i].toInt() and 0xFF) or (pcmBytes[2 * i + 1].toInt() shl 8)).toShort() }
            file.writeBytes(Wav.encode(Pcm(samples, rate)))
        }
    }

    fun stopRecording(): File? {
        val f = _recording.value
        _recording.value = null
        return f
    }

    // ---- groups --------------------------------------------------------------------------------------------

    fun saveGroup(name: String): VoiceGroup {
        val g = VoiceGroup(store.newId(), name.trim())
        store.saveGroup(g)
        return g
    }

    fun deleteGroup(id: String) = store.deleteGroup(id)
    fun moveToGroup(ids: Collection<String>, groupId: String) {
        store.saveAll(voices.value.filter { it.id in ids }.map { it.copy(groupId = groupId) })
    }

    fun setPrecision(ids: Collection<String>, steps: Int) {
        store.saveAll(voices.value.filter { it.id in ids }.map { it.copy(numSteps = steps) })
    }

    // ---- rules ---------------------------------------------------------------------------------------------

    fun saveRules(list: List<Rule>) = store.saveRules(list)

    suspend fun exportRules(target: Uri) = withContext(Dispatchers.IO) {
        getApplication<Application>().contentResolver.openOutputStream(target)?.use { it.write(Backup.rulesToText(rules.value).toByteArray()) }
    }

    suspend fun importRules(uri: Uri): Int = withContext(Dispatchers.IO) {
        val text = getApplication<Application>().contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } ?: ""
        val imported = Backup.rulesFromText(text)
        val merged = rules.value + imported.filter { r -> rules.value.none { it.pattern == r.pattern } }
        store.saveRules(merged)
        imported.size
    }

    // ---- voice packs ---------------------------------------------------------------------------------------

    /** Writes every voice (with its audio) into [target]. Returns false and posts a message on failure. */
    suspend fun exportVoicePack(target: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val tmp = File(getApplication<Application>().cacheDir, "opentts-export.zip")
            Backup.exportVoicePack(store, tmp)
            getApplication<Application>().contentResolver.openOutputStream(target)?.use { out -> tmp.inputStream().use { it.copyTo(out) } }
            tmp.delete()
        }.onFailure { _message.value = it.message }.isSuccess
    }

    suspend fun restoreBackup(uri: Uri, merge: Boolean): Int = withContext(Dispatchers.IO) {
        val tmp = File(getApplication<Application>().cacheDir, "opentts-restore.zip")
        getApplication<Application>().contentResolver.openInputStream(uri)?.use { input -> tmp.outputStream().use { input.copyTo(it) } }
        val n = Backup.restore(store, tmp, merge)
        tmp.delete()
        n
    }

    // ---- model ---------------------------------------------------------------------------------------------

    fun downloadModel() {
        viewModelScope.launch { runCatching { synth.models.download() }.onFailure { _message.value = it.message } }
    }

    fun importModel(uri: Uri) {
        viewModelScope.launch { runCatching { synth.models.importFrom(uri) }.onFailure { _message.value = it.message } }
    }

    fun deleteModel() = synth.models.delete()

    fun downloadPocket() {
        viewModelScope.launch { runCatching { synth.pocketModel.download() }.onFailure { _message.value = it.message } }
    }

    fun importPocket(uri: Uri) {
        viewModelScope.launch { runCatching { synth.pocketModel.importFrom(uri) }.onFailure { _message.value = it.message } }
    }

    fun downloadPokka() {
        viewModelScope.launch { runCatching { synth.pokkaModel.download() }.onFailure { _message.value = it.message } }
    }

    fun importPokka(uri: Uri) {
        viewModelScope.launch { runCatching { synth.pokkaModel.importFrom(uri) }.onFailure { _message.value = it.message } }
    }

    fun deletePokka() {
        if (engineMode.value == dev.wuyx.opentts.engine.EngineMode.POKKA) switchEngine(dev.wuyx.opentts.engine.EngineMode.STANDARD)
        synth.pokkaModel.delete()
    }

    fun deletePocket() {
        if (engineMode.value == dev.wuyx.opentts.engine.EngineMode.POCKET) switchEngine(dev.wuyx.opentts.engine.EngineMode.STANDARD)
        synth.pocketModel.delete()
    }

    /** Switches the active engine; refuses (with a message) when that engine's model is not installed. */
    fun switchEngine(mode: dev.wuyx.opentts.engine.EngineMode) {
        val installed = synth.isInstalled(mode)
        if (!installed) { _message.value = getMessage(R.string.model_switch_missing); return }
        synth.setEngineMode(mode); engineMode.value = mode
        if (mode == dev.wuyx.opentts.engine.EngineMode.POCKET) _message.value = getMessage(R.string.model_switch_pocket_notice)
        synth.prewarm()
    }

    fun downloadRuntime() {
        viewModelScope.launch { runCatching { synth.local.release(); dev.wuyx.opentts.engine.RuntimeLoader.download() }.onFailure { _message.value = it.message } }
    }

    fun importRuntime(uri: Uri) {
        viewModelScope.launch { runCatching { dev.wuyx.opentts.engine.RuntimeLoader.importFrom(uri, getApplication()) }.onFailure { _message.value = it.message } }
    }

    fun deleteRuntime() {
        runCatching { synth.local.release(); dev.wuyx.opentts.engine.RuntimeLoader.delete() }.onFailure { _message.value = it.message }
    }

    // ---- misc ----------------------------------------------------------------------------------------------

    class BenchResult(val rtf: Float, val audioSec: Float, val elapsedMs: Long, val pcm: Pcm?)

    suspend fun benchmark(text: String, voiceKey: String, play: Boolean): BenchResult {
        // Warm up the on-device engine so the measured time is synthesis only, not model loading.
        val v = store.voices.value.firstOrNull { it.key == voiceKey }
        if (v != null && synth.anyEngineAvailable) runCatching {
            when (synth.engineMode) {
                dev.wuyx.opentts.engine.EngineMode.POCKET -> if (synth.pocket.isAvailable) synth.pocket.ensureLoaded()
                dev.wuyx.opentts.engine.EngineMode.POKKA -> if (synth.pokka.isAvailable) synth.pokka.ensureLoaded()
                else -> if (synth.local.isAvailable) synth.local.ensureLoaded()
            }
        }
        val t0 = System.currentTimeMillis()
        val audio = synth.synthesize(text, voiceKey, 1f)
        val elapsed = System.currentTimeMillis() - t0
        val sec = audio.durationSec
        val rtf = elapsed / 1000f / maxOf(sec, 0.01f)
        settings.lastRtf = rtf; lastRtf.value = rtf
        if (play) audio.pcm.let { audition.play(it) }
        return BenchResult(rtf, sec, elapsed, audio.pcm)
    }

    // ---- audition export -----------------------------------------------------------------------------------

    /** Android 9 and below still gate the public Downloads folder behind a runtime permission. */
    fun needsSavePermission() = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
        ContextCompat.checkSelfPermission(getApplication<Application>(), Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED

    /** Writes an audition to 下载/OpenTTS/<voice>-<time>.wav and returns its path. Throws on failure. */
    suspend fun saveAudition(pcm: Pcm, voice: String): String = withContext(Dispatchers.IO) {
        val app = getApplication<Application>()
        val name = voice.replace(UNSAFE_NAME, "_").ifBlank { "voice" } + "-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".wav"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val row = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "audio/wav")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/OpenTTS")
            }
            val uri = app.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, row) ?: throw IOException("无法在下载目录创建文件")
            app.contentResolver.openOutputStream(uri)?.use { it.write(Wav.encode(pcm)) } ?: throw IOException("无法写入下载目录")
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "OpenTTS")
            dir.mkdirs()
            File(dir, name).writeBytes(Wav.encode(pcm))
        }
        "${Environment.DIRECTORY_DOWNLOADS}/OpenTTS/$name"
    }

    fun clearCache() {
        val dir = getApplication<Application>().cacheDir
        val freed = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        dir.deleteRecursively(); dir.mkdirs()
        _message.value = getApplication<Application>().getString(R.string.home_cache_cleared, formatBytes(freed))
    }

    fun logsDump(): String = dev.wuyx.opentts.engine.Logs.dump()
    fun clearLogs() = dev.wuyx.opentts.engine.Logs.clear()

    fun copy(text: String) {
        val cm = getApplication<Application>().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("OpenTTS", text))
        _message.value = getApplication<Application>().getString(R.string.copied, text)
    }

    fun showMessage(text: String) { _message.value = text }
    fun consumeMessage() { _message.value = null }
    fun getMessage(res: Int, vararg args: Any): String = getApplication<Application>().getString(res, *args)

    override fun onCleared() {
        audition.stop()
        super.onCleared()
    }

    companion object {
        /** Characters a Downloads filename must not carry (the voice name is user-typed). */
        private val UNSAFE_NAME = Regex("[/\\\\:*?\"<>|]")
        fun formatBytes(bytes: Long): String = when {
            bytes >= 1L shl 30 -> String.format(Locale.US, "%.1f GB", bytes / 1e9)
            bytes >= 1L shl 20 -> String.format(Locale.US, "%.0f MB", bytes / 1048576.0)
            bytes >= 1L shl 10 -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
            else -> "$bytes B"
        }

        fun formatSec(ms: Long): String = if (ms < 1000) "$ms ms" else String.format(Locale.US, "%.2f s", ms / 1000.0)
    }
}
