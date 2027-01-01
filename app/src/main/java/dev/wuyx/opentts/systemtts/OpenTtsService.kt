package dev.wuyx.opentts.systemtts

import android.media.AudioFormat
import android.speech.tts.SynthesisCallback
import android.speech.tts.SynthesisRequest
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeechService
import android.speech.tts.Voice
import dev.wuyx.opentts.App
import dev.wuyx.opentts.engine.Wav
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.Locale

/**
 * Registers OpenTTS as an Android system TTS engine. Voice names seen by other apps are the
 * profile keys (voice name); `speechRate` 100 = 1.0x.
 */
class OpenTtsService : TextToSpeechService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var current: Job? = null
    private var locale = arrayOf("zho", "CHN", "")
    private lateinit var app: App

    override fun onCreate() {
        super.onCreate()
        app = App.get(this)
    }

    override fun onIsLanguageAvailable(language: String?, country: String?, variant: String?): Int =
        if (country.isNullOrEmpty()) TextToSpeech.LANG_AVAILABLE else TextToSpeech.LANG_COUNTRY_AVAILABLE

    override fun onLoadLanguage(language: String?, country: String?, variant: String?): Int {
        locale = arrayOf(language ?: "zho", country ?: "", variant ?: "")
        return TextToSpeech.LANG_AVAILABLE
    }

    override fun onGetLanguage(): Array<String> = locale

    override fun onStop() {
        android.util.Log.i("OpenTtsService", "onStop")
        current?.cancel()
        current = null
    }

    /**
     * The framework treats a return from this call as the end of the request (and calls `done()` itself right
     * after any `start()`), so the synthesis thread must wait here. The work runs on [scope]; [onStop] cancels it.
     */
    override fun onSynthesizeText(request: SynthesisRequest?, callback: SynthesisCallback?) {
        val req = request ?: return
        val cb = callback ?: return
        current?.cancel()
        val text = req.charSequenceText?.toString().orEmpty()
        val rate = if (app.settings.lockAppRate) 1f else req.speechRate / 100f
        val t0 = System.currentTimeMillis()
        var chunks = 0
        val job = scope.launch {
            try {
                var opened = false
                app.synth.synthesizeStream(text, req.voiceName, rate, sampleRate = { hz ->
                    if (!opened) {
                        opened = true
                        // The last argument is a channel count (1 = mono), not a channel mask.
                        val r = cb.start(hz, AudioFormat.ENCODING_PCM_16BIT, 1)
                        if (r != TextToSpeech.SUCCESS) {
                            android.util.Log.w("OpenTtsService", "cb.start($hz Hz) → $r after ${System.currentTimeMillis() - t0} ms")
                            throw CancellationException("client rejected start")
                        }
                    }
                }) { chunk ->
                    if (!opened) throw CancellationException("engine produced no audio")
                    chunks++
                    val bytes = Wav.toBytes(chunk)
                    var offset = 0
                    var clientAlive = true
                    while (offset < bytes.size && clientAlive) {
                        ensureActive()
                        val n = minOf(4096, bytes.size - offset)
                        clientAlive = cb.audioAvailable(bytes, offset, n) == TextToSpeech.SUCCESS
                        offset += n
                    }
                    clientAlive
                }
                if (opened) cb.done() else cb.error()
                android.util.Log.i("OpenTtsService", "streamed ${text.length} chars → $chunks chunk(s) in ${System.currentTimeMillis() - t0} ms")
            } catch (e: CancellationException) {
                android.util.Log.i("OpenTtsService", "synthesis cancelled after ${System.currentTimeMillis() - t0} ms ($chunks chunks)")
                throw e
            } catch (e: Exception) {
                android.util.Log.w("OpenTtsService", "synthesis failed after ${System.currentTimeMillis() - t0} ms", e)
                cb.error()
            }
        }
        current = job
        runBlocking { job.join() }
    }

    /** Voices other apps can pick. `features` must be a real set: null fails to marshal and crashes the client (e.g. Settings' TTS page). */
    override fun onGetVoices(): List<Voice> = app.store.voices.value
        .filter { it.key.isNotBlank() }
        .map { v ->
            Voice(
                v.key,
                Locale.forLanguageTag(v.language.replace('_', '-')),
                Voice.QUALITY_NORMAL,
                Voice.LATENCY_NORMAL,
                false,
                emptySet(),
            )
        }

    override fun onGetDefaultVoiceNameFor(text: String?, locale: String?, variant: String?): String? =
        app.store.resolveVoice(null, app.settings.defaultVoiceId)?.key

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
