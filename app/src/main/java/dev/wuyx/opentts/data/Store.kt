package dev.wuyx.opentts.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * Persists voices, groups, rules and the reader configs as JSON files under the app's files dir
 * and mirrors them as flows. Reference audio lives in `voices/<id>/`.
 */
class Store(private val root: File) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }
    private val voicesFile = File(root, "voices.json")
    private val groupsFile = File(root, "groups.json")
    private val rulesFile = File(root, "rules.json")
    private val fixedRolesFile = File(root, "fixed_roles.json")
    private val multiRoleFile = File(root, "multirole_config.json")
    private val ambienceFile = File(root, "ambience_config.json")

    private val _voices = MutableStateFlow(load(voicesFile, emptyList<VoiceProfile>()))
    val voices: StateFlow<List<VoiceProfile>> = _voices
    private val _groups = MutableStateFlow(withBuiltIn(load(groupsFile, emptyList<VoiceGroup>())))
    val groups: StateFlow<List<VoiceGroup>> = _groups
    private val _rules = MutableStateFlow(load(rulesFile, emptyList<Rule>()))
    val rules: StateFlow<List<Rule>> = _rules
    private val _fixedRoles = MutableStateFlow(load(fixedRolesFile, FixedRoles()))
    val fixedRoles: StateFlow<FixedRoles> = _fixedRoles
    private val _multiRole = MutableStateFlow(load(multiRoleFile, MultiRoleConfig()))
    val multiRole: StateFlow<MultiRoleConfig> = _multiRole
    private val _ambience = MutableStateFlow(load(ambienceFile, AmbienceConfig()))
    val ambience: StateFlow<AmbienceConfig> = _ambience

    fun newId(): String = UUID.randomUUID().toString().take(8)

    // ---- directories ---------------------------------------------------------------------------------------

    fun voiceDir(id: String): File = File(root, "voices/$id").apply { mkdirs() }
    fun voicesRoot(): File = File(root, "voices").apply { mkdirs() }
    fun bgmDir(): File = File(root, "ambience/bgm").apply { mkdirs() }
    fun sfxDir(): File = File(root, "ambience/sfx").apply { mkdirs() }
    fun ambienceDir(): File = File(root, "ambience/ambient").apply { mkdirs() }
    fun modelsDir(): File = File(root, "models").apply { mkdirs() }

    // ---- voices --------------------------------------------------------------------------------------------

    fun saveVoice(voice: VoiceProfile) {
        _voices.value = _voices.value.filter { it.id != voice.id } + voice
        persist(_voices.value, voicesFile)
    }

    fun saveAll(list: List<VoiceProfile>) {
        val ids = list.map { it.id }.toSet()
        _voices.value = _voices.value.filter { it.id !in ids } + list
        persist(_voices.value, voicesFile)
    }

    fun deleteVoices(ids: Collection<String>) {
        _voices.value = _voices.value.filter { it.id !in ids }
        ids.forEach { File(root, "voices/$it").deleteRecursively() }
        persist(_voices.value, voicesFile)
    }

    /** id → name. A null/blank key resolves to the default voice, else the first voice. */
    fun resolveVoice(key: String?, defaultId: String): VoiceProfile? {
        val list = _voices.value
        val k = key?.trim().orEmpty()
        if (k.isNotEmpty()) {
            return list.firstOrNull { it.id == k } ?: list.firstOrNull { it.name.equals(k, ignoreCase = true) }
        }
        return list.firstOrNull { it.id == defaultId } ?: list.firstOrNull()
    }

    // ---- groups --------------------------------------------------------------------------------------------

    fun saveGroup(group: VoiceGroup) {
        if (group.id == VoiceProfile.DEFAULT_GROUP) return
        _groups.value = _groups.value.filter { it.id != group.id } + group
        persist(_groups.value, groupsFile)
    }

    fun deleteGroup(id: String) {
        if (id == VoiceProfile.DEFAULT_GROUP) return
        _groups.value = _groups.value.filter { it.id != id }
        _voices.value = _voices.value.map { if (it.groupId == id) it.copy(groupId = VoiceProfile.DEFAULT_GROUP) else it }
        persist(_groups.value, groupsFile)
        persist(_voices.value, voicesFile)
    }

    // ---- rules / roles / configs ----------------------------------------------------------------------------

    fun saveRules(rules: List<Rule>) {
        _rules.value = rules
        persist(rules, rulesFile)
    }

    fun saveFixedRoles(roles: FixedRoles) {
        _fixedRoles.value = FixedRoles(roles.roles)
        persist(_fixedRoles.value, fixedRolesFile)
    }

    fun saveMultiRole(config: MultiRoleConfig) {
        _multiRole.value = config
        persist(config, multiRoleFile)
    }

    fun saveAmbience(config: AmbienceConfig) {
        _ambience.value = config
        persist(config, ambienceFile)
    }

    /** Replaces (or merges) the voice library from a voice pack. Rules and API configs are left alone. Returns the number of imported voices. */
    fun restoreBundle(bundle: BackupBundle, merge: Boolean): Int {
        if (merge) {
            saveAll(bundle.voices)
            bundle.groups.forEach { saveGroup(it) }
        } else {
            val keep = bundle.voices.map { it.id }.toSet()
            _voices.value.filter { it.id !in keep }.forEach { File(root, "voices/${it.id}").deleteRecursively() }
            _voices.value = bundle.voices
            _groups.value = withBuiltIn(bundle.groups)
            persist(_voices.value, voicesFile); persist(_groups.value, groupsFile)
        }
        return bundle.voices.size
    }

    // ---- helpers -------------------------------------------------------------------------------------------

    private fun defaultGroup() = VoiceGroup(VoiceProfile.DEFAULT_GROUP, VoiceProfile.DEFAULT_GROUP_NAME, builtIn = true)

    /** The built-in group is code-owned: always present and first, whatever groups.json or a voice pack says. */
    private fun withBuiltIn(groups: List<VoiceGroup>) = listOf(defaultGroup()) + groups.filter { it.id != VoiceProfile.DEFAULT_GROUP }

    private inline fun <reified T> load(file: File, default: T): T =
        try {
            if (file.exists()) json.decodeFromString<T>(file.readText()) else default
        } catch (_: Exception) {
            default
        }

    private inline fun <reified T> persist(value: T, file: File) {
        try {
            file.writeText(json.encodeToString(value))
        } catch (_: Exception) {
            // Keep the in-memory state; the next successful write recovers.
        }
    }
}
