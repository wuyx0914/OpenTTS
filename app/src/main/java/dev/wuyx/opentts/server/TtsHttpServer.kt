package dev.wuyx.opentts.server

import dev.wuyx.opentts.data.AmbienceConfig
import dev.wuyx.opentts.data.FixedRoles
import dev.wuyx.opentts.data.MultiRoleConfig
import dev.wuyx.opentts.data.Settings
import dev.wuyx.opentts.data.Store
import dev.wuyx.opentts.data.VoiceProfile
import dev.wuyx.opentts.engine.Audio
import dev.wuyx.opentts.engine.Synthesizer
import dev.wuyx.opentts.engine.TtsException
import dev.wuyx.opentts.engine.Wav
import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoHTTPD.Response.Status
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

/**
 * LAN HTTP API (OpenAI-compatible plus Legado import routes, so existing clients keep working):
 * OpenAI-compatible `POST /v1/audio/speech`, `GET /v1/models`, reader endpoint `/api/tts`,
 * voice listing, Legado import configs, roles / multi-role config and ambience sessions.
 */
class TtsHttpServer(port: Int, private val synth: Synthesizer, private val store: Store, private val settings: Settings) : NanoHTTPD(port) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val active = AtomicInteger()

    override fun serve(session: IHTTPSession): Response {
        active.incrementAndGet()
        val response = try {
            runBlocking { route(session) }
        } catch (e: TtsException) {
            error(e.status, e.message ?: "error")
        } catch (e: Throwable) {
            android.util.Log.e("TtsHttpServer", "request failed", e)
            error(500, e.message ?: e.toString())
        } finally {
            active.decrementAndGet()
        }
        response.addHeader("Access-Control-Allow-Origin", "*")
        response.addHeader("Access-Control-Allow-Headers", "*")
        response.addHeader("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
        return response
    }

    private suspend fun route(s: IHTTPSession): Response {
        if (s.method == Method.OPTIONS) return NanoHTTPD.newFixedLengthResponse(Status.OK, MIME_PLAINTEXT, "")
        val path = s.uri.trimEnd('/')
        if (settings.httpToken.isNotBlank() && s.headers["authorization"] != "Bearer ${settings.httpToken}") {
            return error(401, "Missing or invalid Authorization: Bearer token")
        }
        if (path.isEmpty()) {
            return okJson(json.encodeToString(buildJsonArray {
                ENDPOINTS.forEach { add(buildJsonObject { put("path", it.first); put("method", it.second); put("note", it.third) }) }
            }))
        }
        val get = s.method == Method.GET
        val write = s.method == Method.POST || s.method == Method.GET
        return when {
            path == "/v1/audio/speech" && s.method == Method.POST -> openAi(s)
            path == "/v1/models" && get -> okJson("""{"object":"list","data":[{"id":"opentts","object":"model","owned_by":"opentts"}]}""")
            path == "/api/tts" && (get || s.method == Method.POST) -> legadoTts(s)
            path == "/api/voices" && get -> okJson(json.encodeToString(store.voices.value.map { it.toDto() }))
            path == "/api/pools" && get -> okJson(buildJsonObject {
                put("threads", synth.local.threads); put("activeRequests", active.get()); put("engineLoaded", synth.local.isLoaded)
                put("modelInstalled", synth.models.isInstalled()); put("pocketInstalled", synth.pocketModel.isInstalled())
                put("runtimeInstalled", dev.wuyx.opentts.engine.RuntimeLoader.isInstalled()); put("engineMode", synth.engineMode.name); put("pokkaBackend", synth.pokka.backendName)
            }.toString())
            path == "/api/legado/default" && get -> okJson(legadoConfig("OpenTTS-默认音色(统一入口)", null))
            path == "/api/legado/all" && get -> okJson(
                "[" + store.voices.value.joinToString(",") { legadoConfig("OpenTTS-${it.key}(${it.name})", it.key) } + "]",
            )
            path == "/api/legado" && get -> {
                val key = param(s, "voice")
                val voice = store.resolveVoice(key, settings.defaultVoiceId)
                    ?: throw TtsException("Voice '${key.orEmpty()}' not found", 400)
                okJson(legadoConfig("OpenTTS-${voice.key}(${voice.name})", voice.key))
            }
            path == "/api/dialogue/lock" && get -> okJson(json.encodeToString(buildJsonObject { synth.dialogueLocks.forEach { (book, v) -> put(book, v.first) } }))
            path == "/api/dialogue/lock/clear" && write -> { synth.dialogueLocks.clear(); okJson("""{"ok":true}""") }
            path == "/api/roles" && get -> okJson(json.encodeToString(buildJsonObject { synth.sessionRoles.forEach { (r, v) -> put(r, v) } }))
            path == "/api/roles/set" && write -> {
                val role = param(s, "role")?.ifBlank { null } ?: throw TtsException("Missing 'role'", 400)
                val voice = param(s, "voice")?.ifBlank { null } ?: throw TtsException("Missing 'voice'", 400)
                synth.sessionRoles[role] = voice
                okJson("""{"ok":true}""")
            }
            path == "/api/roles/clear" && write -> { synth.sessionRoles.clear(); okJson("""{"ok":true}""") }
            path == "/api/roles/fixed" && get -> okJson(json.encodeToString(buildJsonObject { store.fixedRoles.value.roles.forEach { (r, v) -> put(r, v) } }))
            path == "/api/roles/fixed/save" && s.method == Method.POST -> {
                val obj = parse(body(s))
                val roles = obj["roles"]?.takeIf { it is JsonObject }?.let { it as JsonObject }?.mapValues { it.value.jsonPrimitive.content }
                    ?: obj.mapValues { it.value.jsonPrimitive.content }
                store.saveFixedRoles(FixedRoles(roles))
                okJson("""{"ok":true}""")
            }
            path == "/api/legado/multirole" && get -> okJson(json.encodeToString(store.multiRole.value))
            path == "/api/legado/multirole/config" && get -> okJson(json.encodeToString(store.multiRole.value))
            path == "/api/legado/multirole/config/save" && s.method == Method.POST -> {
                val cfg = runCatching { json.decodeFromString<MultiRoleConfig>(body(s)) }.getOrElse { throw TtsException("Invalid config JSON", 400) }
                if (runCatching { Regex(cfg.tagRegex) }.isFailure) throw TtsException("Invalid tag regex", 400)
                store.saveMultiRole(cfg)
                okJson(json.encodeToString(cfg))
            }
            path == "/api/legado/multirole/meta" && get -> okJson(buildJsonObject {
                put("defaultRegex", "<<([^（(]+)[（(]([^）)]+)[）)]>>"); put("roleGroup", 1); put("voiceGroup", 2)
                put("fields", JsonArray(listOf("enabled", "tagRegex", "roleGroup", "voiceGroup", "narratorVoice", "rawRule").map { kotlinx.serialization.json.JsonPrimitive(it) }))
            }.toString())
            path == "/api/legado/multirole/raw" && get -> NanoHTTPD.newFixedLengthResponse(Status.OK, "text/plain; charset=utf-8", store.multiRole.value.rawRule)
            path == "/api/legado/multirole/save" && s.method == Method.POST -> {
                store.saveMultiRole(store.multiRole.value.copy(rawRule = body(s)))
                okJson("""{"ok":true}""")
            }
            path == "/api/ambience/config" && get -> okJson(json.encodeToString(store.ambience.value))
            path == "/api/ambience/config/save" && s.method == Method.POST -> {
                val cfg = runCatching { json.decodeFromString<AmbienceConfig>(body(s)) }.getOrElse { throw TtsException("Invalid config JSON", 400) }
                store.saveAmbience(cfg)
                okJson(json.encodeToString(cfg))
            }
            path == "/api/ambience/library" && get -> okJson(json.encodeToString(buildJsonArray {
                synth.ambience.library().forEach { (kind, name, size) -> add(buildJsonObject { put("kind", kind); put("name", name); put("bytes", size) }) }
            }))
            path == "/api/ambience/session/status" && get -> okJson(synth.ambience.statusJson())
            path == "/api/ambience/session/stop" && write -> { synth.ambience.stop(); okJson("""{"ok":true}""") }
            else -> throw TtsException("Not found: $path", 404)
        }
    }

    /** OpenAI-compatible. `speed` is clamped to 0.25–4.0 like the API, then to the 0.5–2.0 engines support. */
    private suspend fun openAi(s: IHTTPSession): Response {
        val obj = parse(body(s))
        val input = obj.str("input")
        if (input.isBlank()) throw TtsException("Missing required parameter: 'input'", 400)
        checkLength(input)
        val speed = ((obj["speed"]?.jsonPrimitive?.doubleOrNull ?: 1.0).toFloat()).coerceIn(0.25f, 4f).coerceIn(0.5f, 2f)
        val format = obj.str("response_format").ifBlank { "wav" }.lowercase()
        if (format !in FORMATS) throw TtsException("Unsupported response_format: '$format'. Supported: wav, pcm, mp3", 400)
        val voice = obj.str("voice").ifBlank { null }
        val engine = engineParam(obj.str("engine"))
        return audioResponse(synth.synthesize(input, voice, speed, format, obj.str("role").ifBlank { null }, engine), format)
    }

    /** Reader endpoint: always WAV. `speed` follows Legado's convention (10 = 1.0x). Accepts query params or a JSON body. */
    private suspend fun legadoTts(s: IHTTPSession): Response {
        var text = param(s, "text").orEmpty().trim()
        var voice = param(s, "voice")?.ifBlank { null }
        var book = param(s, "book")?.ifBlank { null }
        var role = param(s, "role")?.ifBlank { null }
        var speedRaw = param(s, "speed")?.toFloatOrNull()
        var engine = engineParam(param(s, "engine"))
        if (s.method == Method.POST) {
            val b = body(s)
            if (b.startsWith("{")) {
                val o = runCatching { parse(b) }.getOrNull()
                if (o != null) {
                    text = o.str("text").ifBlank { text }
                    voice = o.str("voice").ifBlank { voice }
                    book = o.str("book").ifBlank { book }
                    role = o.str("role").ifBlank { role }
                    speedRaw = o["speed"]?.jsonPrimitive?.doubleOrNull?.toFloat() ?: speedRaw
                    engine = engineParam(o.str("engine")) ?: engine
                }
            } else if (text.isEmpty()) {
                s.parms["text"]?.let { text = it.trim() }
            }
        }
        if (text.isEmpty()) throw TtsException("Missing 'text' parameter", 400)
        checkLength(text)
        val speed = if (speedRaw == null || abs(speedRaw / 10f - 1f) <= 0.01f) 1f else (speedRaw / 10f).coerceIn(0.5f, 2f)
        if (param(s, "stream") == "1") {
            // Self-check for the streaming path used by the system TTS service: same audio, assembled server-side.
            val chunks = ArrayList<ShortArray>()
            synth.synthesizeStream(text, voice, speed, role, sampleRate = {}) { chunks += it; true }
            val pcm = Wav.concat(chunks.filter { it.isNotEmpty() }.map { dev.wuyx.opentts.engine.Pcm(it, 24000) })
            return audioResponse(dev.wuyx.opentts.engine.Audio(pcm, Wav.encode(pcm), "audio/wav"), "wav")
        }
        val tuning = dev.wuyx.opentts.engine.Synthesizer.Tuning(
            numSteps = param(s, "steps")?.toIntOrNull(),
            extra = listOf("guidance" to "guidance_scale", "tshift" to "t_shift", "featscale" to "feat_scale", "rms" to "target_rms")
                .mapNotNull { (p, k) -> param(s, p)?.let { k to it } }.toMap(),
        )
        return audioResponse(synth.synthesizeMultiRole(text, voice, speed, book ?: "_default", role, engine, tuning), "wav")
    }

    private fun audioResponse(audio: Audio, format: String): Response {
        val (bytes, mime) = when (format) {
            "pcm" -> {
                val pcm = audio.pcm ?: throw TtsException("pcm format requires decodable audio", 502)
                Wav.toBytes(pcm.samples) to "audio/pcm"
            }
            "mp3" -> if ("mpeg" in audio.mime || "mp3" in audio.mime) audio.encoded to audio.mime else wavOf(audio)
            else -> wavOf(audio)
        }
        return NanoHTTPD.newFixedLengthResponse(Status.OK, mime, ByteArrayInputStream(bytes), bytes.size.toLong())
    }

    private fun wavOf(audio: Audio): Pair<ByteArray, String> {
        val pcm = audio.pcm ?: return audio.encoded to audio.mime.ifBlank { "audio/wav" }
        return Wav.encode(pcm) to "audio/wav"
    }

    private fun legadoConfig(name: String, voiceKey: String?): String {
        val now = System.currentTimeMillis()
        val url = buildString {
            append("http://127.0.0.1:").append(listeningPort).append("/api/tts?")
            if (voiceKey != null) append("voice=").append(voiceKey).append('&')
            append("text={{java.encodeURI(speakText)}}&speed={{speakSpeed}}")
        }
        return buildJsonObject {
            put("id", now + (voiceKey?.hashCode()?.toLong() ?: 0L))
            put("name", name)
            put("url", url)
            put("contentType", "audio/wav")
            put("concurrentRate", "0")
            put("header", "")
            put("lastUpdateTime", now)
        }.toString()
    }

    /** "standard" / "zipvoice", "pocket" or "pokka" (case-insensitive) → mode; anything else → null (use the app setting). */
    private fun engineParam(value: String?): dev.wuyx.opentts.engine.EngineMode? = when (value?.trim()?.lowercase()) {
        "pocket" -> dev.wuyx.opentts.engine.EngineMode.POCKET
        "pokka" -> dev.wuyx.opentts.engine.EngineMode.POKKA
        "standard", "zipvoice" -> dev.wuyx.opentts.engine.EngineMode.STANDARD
        else -> null
    }

    private fun checkLength(text: String) {
        if (text.length > Synthesizer.MAX_TEXT) throw TtsException("Text length ${text.length} exceeds limit of ${Synthesizer.MAX_TEXT} characters", 400)
    }

    private fun parse(text: String): JsonObject =
        runCatching { Json.parseToJsonElement(text).jsonObject }.getOrElse { throw TtsException("Invalid JSON body", 400) }

    /** Reads the request body as UTF-8. NanoHTTPD 2.3.1 defaults to US-ASCII when the Content-Type has no charset, which mangles CJK. */
    private fun body(s: IHTTPSession): String {
        val ct = s.headers["content-type"]
        if (!ct.isNullOrBlank() && !ct.contains("charset", ignoreCase = true)) s.headers["content-type"] = "$ct; charset=utf-8"
        val files = HashMap<String, String>()
        s.parseBody(files)
        if (!files["postData"].isNullOrBlank()) return files["postData"]!!
        // Form-encoded bodies land in parms instead of postData; join their values.
        return s.parms.filterKeys { it != "NanoHttpd.QUERY_STRING" }.entries.joinToString("&") { "${it.key}=${it.value}" }
    }

    @Suppress("DEPRECATION")
    private fun param(s: IHTTPSession, name: String): String? = s.parms[name]?.trim()
    private fun okJson(text: String) = NanoHTTPD.newFixedLengthResponse(Status.OK, "application/json", text)
    private fun error(status: Int, message: String) = NanoHTTPD.newFixedLengthResponse(
        Status.lookup(status) ?: Status.INTERNAL_ERROR,
        "application/json",
        buildJsonObject {
            put("error", buildJsonObject {
                put("type", if (status in 400..499) "invalid_request_error" else "server_error")
                put("message", message)
            })
        }.toString(),
    )

    private fun VoiceProfile.toDto() = buildJsonObject {
        put("id", id); put("name", name); put("alias", name); put("language", language)   // "alias" kept for API compatibility; voices are addressed by name
        put("sourceType", "local"); put("numSteps", numSteps)
        put("tags", ""); put("group", groupId); put("description", "")   // kept for API compatibility; the app no longer has tags or descriptions
    }

    private fun JsonObject.str(key: String): String = this[key]?.jsonPrimitive?.contentOrNull ?: ""

    companion object {
        private val FORMATS = setOf("wav", "pcm", "mp3")
        private val ENDPOINTS = listOf(
            Triple("/v1/audio/speech", "POST", "OpenAI-compatible TTS (JSON: input, voice, speed, response_format, role)"),
            Triple("/v1/models", "GET", "OpenAI-compatible model list"),
            Triple("/api/tts", "GET|POST", "text, voice, speed(10=1.0x), book, role — returns audio/wav; supports <<角色（音色）>> tags"),
            Triple("/api/voices", "GET", "voice list"),
            Triple("/api/pools", "GET", "engine status"),
            Triple("/api/legado/default", "GET", "Legado import config (default voice)"),
            Triple("/api/legado/all", "GET", "Legado import configs, one per voice"),
            Triple("/api/legado?voice=", "GET", "Legado import config for one voice"),
            Triple("/api/roles[/set|/clear|/fixed|/fixed/save]", "GET|POST", "role → voice mapping (session and persisted)"),
            Triple("/api/dialogue/lock[/clear]", "GET|POST", "dialogue lock state"),
            Triple("/api/legado/multirole[/config|/config/save|/meta|/raw|/save]", "GET|POST", "multi-role tag config"),
            Triple("/api/ambience/config[/save], /library, /session/status, /session/stop", "GET|POST", "ambient sound sessions"),
        )
    }
}
