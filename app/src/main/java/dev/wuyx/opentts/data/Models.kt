package dev.wuyx.opentts.data

import kotlinx.serialization.Serializable

/** Spectral noise-reduction strength applied to reference audio. */
@Serializable
enum class NoiseLevel { OFF, LIGHT, STANDARD, STRONG }

@Serializable
enum class ThemeMode { SYSTEM, LIGHT, DARK }

@Serializable
enum class PauseCadence { COMPACT, STANDARD, RELAXED }

@Serializable
data class VoiceGroup(
    val id: String,
    val name: String,
    val builtIn: Boolean = false,
) {
    /** Tab title on the home screen: the built-in group is the "everything" tab, not a folder. */
    val displayName: String get() = if (builtIn) VoiceProfile.DEFAULT_GROUP_NAME else name
    /** What membership means: the built-in group holds the voices that belong to no user group. */
    val membershipName: String get() = if (builtIn) VoiceProfile.UNGROUPED_NAME else name
}

/** One cloned voice: a trimmed reference clip plus the text said in it, rendered by the on-device engine. */
@Serializable
data class VoiceProfile(
    val id: String,
    val name: String,
    /** BCP-47 ("zh-CN") or "auto". */
    val language: String = "auto",
    /** Untouched imported/recording file. */
    val originalAudioPath: String = "",
    /** Processed 24 kHz mono WAV fed to the engine. */
    val refAudioPath: String = "",
    /** What is said in the clip; required for voice cloning. */
    val promptText: String = "",
    val numSteps: Int = 4,
    /** Per-voice speed multiplier, 0.7–1.4, applied on top of the global speed. */
    val speed: Float = 1f,
    /** Per-voice gain, 0.5–1.5. */
    val gain: Float = 1f,
    val groupId: String = DEFAULT_GROUP,
    val trimStart: Float = 0f,
    val trimEnd: Float = 0f,
    val noiseReduction: NoiseLevel = NoiseLevel.OFF,
    val silenceTrim: Boolean = true,
) {
    /** Name used by `/api/tts?voice=` and as the system TTS voice name. */
    val key: String get() = name

    companion object {
        const val DEFAULT_GROUP = "imported"
        /** Tab title of the built-in group, which lists every voice. */
        const val DEFAULT_GROUP_NAME = "所有"
        /** The same group as a voice's membership: in no user group. */
        const val UNGROUPED_NAME = "未分组"
    }
}

/** One pronunciation rule: `pattern` is a Java regex applied to the text before synthesis, in list order. */
@Serializable
data class Rule(
    val pattern: String,
    val replacement: String,
    val enabled: Boolean = true,
)

/** role name → voice key, persisted; overrides the voice named in `<<role（voice）>>` tags. */
@Serializable
data class FixedRoles(val roles: Map<String, String> = emptyMap())

@Serializable
data class MultiRoleConfig(
    val enabled: Boolean = true,
    val tagRegex: String = "<<([^（(]+)[（(]([^）)]+)[）)]>>",
    val roleGroup: Int = 1,
    val voiceGroup: Int = 2,
    /** Voice used for narration outside tags; empty = request's default voice. */
    val narratorVoice: String = "",
    val rawRule: String = "",
)

@Serializable
data class AmbienceConfig(
    val enabled: Boolean = false,
    /** File name under files/ambience/bgm (or absolute path) looped under narration. */
    val bgmFile: String = "",
    val volume: Float = 0.25f,
)

/** What a voice pack carries: the voices plus the groups they belong to. */
@Serializable
data class BackupBundle(
    val schemaVersion: Int = 1,
    val app: String = "OpenTTS",
    val voices: List<VoiceProfile> = emptyList(),
    val groups: List<VoiceGroup> = emptyList(),
)
