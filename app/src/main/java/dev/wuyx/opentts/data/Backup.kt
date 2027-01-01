package dev.wuyx.opentts.data

import kotlinx.serialization.json.Json
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** Voice packs: one JSON bundle (voices + their groups) plus the voice audio folders, zipped. */
object Backup {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }
    const val BUNDLE = "bundle.json"
    private const val AUDIO_DIR = "audio/"

    fun exportVoicePack(store: Store, out: File) {
        val voices = store.voices.value
        // User groups travel only with their voices; the built-in group always does, so a replace-import keeps the "all" tab.
        val bundle = BackupBundle(voices = voices, groups = store.groups.value.filter { g -> g.builtIn || voices.any { it.groupId == g.id } })
        writeZip(out, bundle, store, voices.map { it.id })
    }

    private fun writeZip(out: File, bundle: BackupBundle, store: Store, voiceIds: Collection<String>) {
        out.parentFile?.mkdirs()
        ZipOutputStream(out.outputStream().buffered()).use { zip ->
            zip.putNextEntry(ZipEntry(BUNDLE))
            zip.write(json.encodeToString(bundle).toByteArray())
            zip.closeEntry()
            for (id in voiceIds) {
                val dir = File(store.voicesRoot(), id)
                dir.listFiles().orEmpty().filter { it.isFile }.forEach { f ->
                    zip.putNextEntry(ZipEntry("$AUDIO_DIR$id/${f.name}"))
                    f.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
    }

    /** Imports a voice pack, merging or replacing the current library. Returns the number of voices brought in. */
    fun restore(store: Store, zipFile: File, merge: Boolean): Int {
        ZipFile(zipFile).use { zip ->
            val entry = zip.getEntry(BUNDLE) ?: throw IllegalArgumentException("这不是 OpenTTS 音色包")
            val bundle = json.decodeFromString<BackupBundle>(zip.getInputStream(entry).readBytes().decodeToString())
            val root = store.voicesRoot()
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val e = entries.nextElement()
                if (e.isDirectory || !e.name.startsWith(AUDIO_DIR)) continue
                val target = File(root, e.name.removePrefix(AUDIO_DIR))
                if (!target.canonicalPath.startsWith(root.canonicalPath)) continue
                target.parentFile?.mkdirs()
                zip.getInputStream(e).use { input -> target.outputStream().use { input.copyTo(it) } }
            }
            val n = store.restoreBundle(bundle, merge)
            // Fix up absolute paths: audio paths recorded by another install point elsewhere.
            val fixed = store.voices.value.map { v ->
                val prefix = root.absolutePath + "/" + v.id + "/"
                v.copy(
                    originalAudioPath = v.originalAudioPath.substringAfterLast('/', "").let { if (it.isBlank()) "" else prefix + it },
                    refAudioPath = v.refAudioPath.substringAfterLast('/', "").let { if (it.isBlank()) "" else prefix + it },
                )
            }
            store.saveAll(fixed)
            return n
        }
    }

    /** Rules as the user-editable text format: `# comment`, `匹配规则=替换文本`, applied top to bottom. */
    fun rulesToText(rules: List<Rule>): String =
        (listOf("# OpenTTS 发音规则 —— 每行一条 `正则=替换`，从上到下依次应用", "") +
            rules.map { if (it.enabled) "${it.pattern}=${it.replacement}" else "# disabled: ${it.pattern}=${it.replacement}" })
            .joinToString("\n") + "\n"

    fun rulesFromText(text: String): List<Rule> = text.lines().mapNotNull { line ->
        val l = line.trim()
        if (l.isEmpty() || (l.startsWith("#") && !l.startsWith("# disabled:"))) return@mapNotNull null
        val disabled = l.startsWith("# disabled:")
        val body = if (disabled) l.removePrefix("# disabled:").trim() else l
        val eq = body.indexOf('=')
        if (eq <= 0) return@mapNotNull null
        val pattern = body.substring(0, eq).trim()
        if (Pronunciation.validate(pattern) != null) return@mapNotNull null
        Rule(pattern, body.substring(eq + 1), enabled = !disabled)
    }

    private object Pronunciation {
        fun validate(pattern: String): String? = runCatching { Regex(pattern); null }.getOrElse { it.message ?: "invalid" }
    }
}
