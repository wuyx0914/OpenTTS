package dev.wuyx.opentts.data

import android.content.Context
import android.content.SharedPreferences

/** Tiny key/value settings on SharedPreferences; exposed as plain properties. */
class Settings(context: Context) {
    private val p: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var httpPort: Int
        get() = p.getInt("port", DEFAULT_PORT)
        set(value) = p.edit().putInt("port", value).apply()

    var httpEnabled: Boolean
        get() = p.getBoolean("http_enabled", false)
        set(value) = p.edit().putBoolean("http_enabled", value).apply()

    /** Optional bearer token clients must send as `Authorization: Bearer <token>`. Empty = open. */
    var httpToken: String
        get() = p.getString("token", "") ?: ""
        set(value) = p.edit().putString("token", value).apply()

    var defaultVoiceId: String
        get() = p.getString("default_voice", "") ?: ""
        set(value) = p.edit().putString("default_voice", value).apply()

    /** Global speed multiplier, 0.5–2.0. */
    var globalSpeed: Float
        get() = p.getFloat("global_speed", 1f)
        set(value) = p.edit().putFloat("global_speed", value).apply()

    /** Global volume multiplier, 0.5–1.5. */
    var globalVolume: Float
        get() = p.getFloat("global_volume", 1f)
        set(value) = p.edit().putFloat("global_volume", value).apply()

    var themeMode: ThemeMode
        get() = runCatching { ThemeMode.valueOf(p.getString("theme", "SYSTEM")!!) }.getOrDefault(ThemeMode.SYSTEM)
        set(value) = p.edit().putString("theme", value.name).apply()

    var pauseCadence: PauseCadence
        get() = runCatching { PauseCadence.valueOf(p.getString("pause_cadence", "STANDARD")!!) }.getOrDefault(PauseCadence.STANDARD)
        set(value) = p.edit().putString("pause_cadence", value.name).apply()

    /** Ignore reader sliders and always use the in-app speed for system TTS. */
    var lockAppRate: Boolean
        get() = p.getBoolean("lock_app_rate", false)
        set(value) = p.edit().putBoolean("lock_app_rate", value).apply()

    /** Keep a media-playback foreground service alive during synthesis so screen-off synthesis is not throttled. */
    var keepAlive: Boolean
        get() = p.getBoolean("keep_alive", true)
        set(value) = p.edit().putBoolean("keep_alive", value).apply()

    var numThreads: Int
        get() = p.getInt("num_threads", DEFAULT_THREADS)
        set(value) = p.edit().putInt("num_threads", value).apply()

    /** "STANDARD" (ZipVoice, needs reference text) or "POCKET" (Pocket TTS, audio only). */
    var engineMode: String
        get() = p.getString("engine_mode", "") ?: ""   // "" = auto: Pokka Mini when installed, else standard
        set(value) = p.edit().putString("engine_mode", value).apply()

    /** Run Pokka Mini on the GPU through Vulkan/wgpu (experimental); falls back to CPU on failure. */
    var pokkaGpu: Boolean
        get() = p.getBoolean("pokka_gpu", false)
        set(value) = p.edit().putBoolean("pokka_gpu", value).apply()

    var legalAccepted: Boolean
        get() = p.getBoolean("legal_accepted", false)
        set(value) = p.edit().putBoolean("legal_accepted", value).apply()

    /** Last benchmark result (real-time factor), or -1. */
    var lastRtf: Float
        get() = p.getFloat("last_rtf", -1f)
        set(value) = p.edit().putFloat("last_rtf", value).apply()

    /** Bearer token for the HTTP API as shown to the user (same as httpToken); kept for backup export redaction. */
    fun snapshot(): Map<String, Any?> = p.all

    companion object {
        const val DEFAULT_PORT = 9880
        // Measured on the emulator: 2 → 4 threads is ~27% faster; oversubscribing does not hurt.
        val DEFAULT_THREADS: Int = Runtime.getRuntime().availableProcessors().coerceIn(2, 6)
    }
}
