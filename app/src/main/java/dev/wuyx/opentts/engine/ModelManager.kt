package dev.wuyx.opentts.engine

import android.content.Context
import android.net.Uri
import android.util.Log
import dev.wuyx.opentts.data.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * Describes one downloadable model: where it comes from, how big it is, and which files must be
 * present afterwards (each slot accepts any of the listed names).
 */
/**
 * A model that lives as a directory on Hugging Face (no single archive): the file list comes from the
 * `<base>/api/models/<repo>/tree/main/<subdir>?recursive=true` API at download time.
 */
class RemoteDir(val repo: String, val subdir: String, val bases: List<String>) {
    fun apiUrl(base: String) = "$base/api/models/$repo/tree/main/$subdir?recursive=true"
    fun fileUrl(base: String, path: String) = "$base/$repo/resolve/main/$path"
}

class ModelSpec(
    val dirName: String,
    val fileName: String,
    val size: Long,
    val sha256: String,
    val urls: List<String>,
    val slots: List<List<String>>,
    val remoteDir: RemoteDir? = null,
    val downloadLabel: String = "$fileName",
) {
    companion object {
        val ZIPVOICE = ModelSpec(
            dirName = "zipvoice", fileName = "zv-int8.zip", size = 186115221L,
            sha256 = "fc24e202c2d2cda84dcb86d307ebf88853a86a2560c0a38e7b486de1aac5558a",
            urls = listOf(
                "https://hf-mirror.com/zuimengqm/zipvoice-distill-zh-en-emilia/resolve/main/zv-int8.zip",
                "https://huggingface.co/zuimengqm/zipvoice-distill-zh-en-emilia/resolve/main/zv-int8.zip",
            ),
            slots = listOf(
                listOf("decoder.onnx", "decoder.int8.onnx", "fm_decoder_int8.onnx", "fm_decoder.onnx"),
                listOf("encoder.onnx", "encoder.int8.onnx", "text_encoder.onnx", "text_encoder_int8.onnx"),
                listOf("vocos_24khz.onnx", "vocoder.onnx", "vocoder.int8.onnx"),
                listOf("tokens.txt"),
                listOf("lexicon.txt"),
            ),
        )
        /** bgub/pokka Pokka Mini 1.1 Q8 bundle: 91M backbone + Vocos vocoder, 15 languages incl. zh/ja/ko, ~162 MB. */
        val POKKA = ModelSpec(
            dirName = "pokka-mini", fileName = "pokka-mini-q8", size = 0, sha256 = "",
            urls = emptyList(),
            slots = listOf(listOf("config.json"), listOf("model.safetensors"), listOf("tokenizer-v5.json"), listOf("assets/zh_phrases.json.gz"), listOf("voices/voices.json")),
            remoteDir = RemoteDir(
                repo = "bgub/pokka", subdir = "pokka-mini-q8",
                bases = listOf("https://hf-mirror.com", "https://huggingface.co"),
            ),
            downloadLabel = "pokka-mini-q8 (bgub/pokka)",
        )
        val POCKET = ModelSpec(
            dirName = "pocket", fileName = "sherpa-onnx-pocket-tts-int8-2026-01-26.tar.bz2", size = 98337865L,
            sha256 = "f4da7c7bd465f7b91e89191487fe90504396a51d6f0bcf94d0787633e2657293",
            urls = listOf(
                "https://gh-proxy.org/https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/sherpa-onnx-pocket-tts-int8-2026-01-26.tar.bz2",
                "https://gh-proxy.com/https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/sherpa-onnx-pocket-tts-int8-2026-01-26.tar.bz2",
                "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/sherpa-onnx-pocket-tts-int8-2026-01-26.tar.bz2",
            ),
            slots = listOf(
                listOf("lm_flow.int8.onnx", "lm_flow.onnx"),
                listOf("lm_main.int8.onnx", "lm_main.onnx"),
                listOf("encoder.onnx"),
                listOf("decoder.int8.onnx", "decoder.onnx"),
                listOf("text_conditioner.onnx"),
                listOf("vocab.json"),
                listOf("token_scores.json"),
            ),
        )
    }
}

/**
 * Downloads / imports one model archive (mirror first, resuming a partial), verifies SHA-256 and
 * extracts it under `files/models/<dirName>/`; a single wrapping folder is flattened.
 */
class ModelManager(private val context: Context, private val store: Store, val spec: ModelSpec) {
    sealed class Status {
        data object NotInstalled : Status()
        data class Downloading(val received: Long, val total: Long, val indeterminate: Boolean = false, val label: String = "") : Status()
        data object Ready : Status()
        data class Failed(val message: String) : Status()
    }

    private val _status = MutableStateFlow<Status>(if (isInstalled()) Status.Ready else Status.NotInstalled)
    val status: StateFlow<Status> = _status

    val dir: File get() = File(store.modelsDir(), spec.dirName)
    private val part: File get() = File(store.modelsDir(), spec.fileName + ".part")

    /** First existing file among [names] inside the model dir, or null. */
    fun find(vararg names: String): File? = names.asSequence().map { File(dir, it) }.firstOrNull { it.isFile }

    fun isInstalled(): Boolean = spec.slots.all { slot -> slot.any { File(dir, it).isFile } }

    fun sizeBytes(): Long = dir.takeIf { it.exists() }?.walkTopDown()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L

    suspend fun download(onProgress: (received: Long, total: Long) -> Unit = { _, _ -> }) = withContext(Dispatchers.IO) {
        if (spec.remoteDir != null) {
            downloadDir(onProgress)
            return@withContext
        }
        try {
            Downloader.downloadAny(spec.urls, part, spec.size) { p ->
                _status.value = Status.Downloading(p.received, p.total, label = p.label)
                onProgress(p.received, p.total)
            }
            val hash = Downloader.sha256(part)
            if (!hash.equals(spec.sha256, ignoreCase = true)) {
                part.delete()
                throw TtsException("SHA-256 校验不匹配（得到 ${hash.take(12)}…）", 502)
            }
            _status.value = Status.Downloading(0, 0, indeterminate = true, label = "解压中")
            extractArchive(part, dir)
            part.delete()
            _status.value = Status.Ready
            Logs.add("model '${spec.dirName}' installed (${Uri.parse(spec.urls[0]).host})")
        } catch (e: Exception) {
            Log.w(TAG, "model download failed", e)
            _status.value = Status.Failed(e.message ?: "下载失败")
            throw e
        }
    }

    /** Downloads every file of a Hugging Face directory (file list from the tree API), verifying sizes. */
    private suspend fun downloadDir(onProgress: (Long, Long) -> Unit) {
        val rd = spec.remoteDir!!
        try {
            val listing = rd.bases.firstNotNullOfOrNull { base ->
                runCatching {
                    Downloader.getText(rd.apiUrl(base)).let { json -> parseTree(json) }
                }.getOrNull()
            } ?: throw TtsException("无法获取 ${rd.repo}/${rd.subdir} 的文件列表", 502)
            val blobs = listing.filter { it.path.startsWith(rd.subdir + "/") }
            val total = blobs.sumOf { it.size }
            dir.deleteRecursively(); dir.mkdirs()
            var done = 0L
            for (f in blobs) {
                val rel = f.path.removePrefix(rd.subdir + "/")
                if (rel.contains("..")) continue
                val target = File(dir, rel)
                target.parentFile?.mkdirs()
                val partFile = File(dir, "$rel.part")
                Downloader.downloadAny(rd.bases.map { rd.fileUrl(it, f.path) }, partFile, f.size) { p ->
                    _status.value = Status.Downloading(done + p.received, total, label = rel)
                    onProgress(done + p.received, total)
                }
                if (partFile.length() != f.size) {
                    partFile.delete()
                    throw TtsException("$rel 大小不符", 502)
                }
                partFile.renameTo(target)
                done += f.size
            }
            if (!isInstalled()) throw TtsException("下载的模型文件不完整", 502)
            _status.value = Status.Ready
            Logs.add("model '${spec.dirName}' installed (${rd.bases[0]})")
        } catch (e: Exception) {
            Log.w(TAG, "model download failed", e)
            _status.value = Status.Failed(e.message ?: "下载失败")
            throw e
        }
    }

    class TreeEntry(val path: String, val size: Long)

    private fun parseTree(text: String): List<TreeEntry> {
        val root = kotlinx.serialization.json.Json.parseToJsonElement(text) as kotlinx.serialization.json.JsonArray
        return root.mapNotNull { e ->
            val o = e as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
            if (o["type"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content } == "directory") return@mapNotNull null
            TreeEntry(
                (o["path"] as kotlinx.serialization.json.JsonPrimitive).content,
                (o["size"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toLongOrNull() ?: 0L,
            )
        }
    }

    /** Imports a `.tar.bz2` or `.zip` chosen by the user. */
    suspend fun importFrom(uri: Uri) = withContext(Dispatchers.IO) {
        _status.value = Status.Downloading(0, 0, indeterminate = true, label = "导入中")
        val tmp = File(context.cacheDir, "import-${spec.dirName}-${System.currentTimeMillis()}")
        try {
            context.contentResolver.openInputStream(uri)?.use { input -> tmp.outputStream().use { input.copyTo(it) } }
                ?: throw TtsException("无法读取所选文件", 400)
            extractArchive(tmp, dir)
            if (!isInstalled()) {
                dir.deleteRecursively()
                throw TtsException("压缩包里没有 ${spec.dirName} 模型（缺少 ${spec.slots.first().first()}…）", 400)
            }
            _status.value = Status.Ready
            Logs.add("model '${spec.dirName}' imported")
        } catch (e: Exception) {
            _status.value = if (isInstalled()) Status.Ready else Status.Failed(e.message ?: "导入失败")
            throw e
        } finally {
            tmp.delete()
        }
    }

    fun delete() {
        dir.deleteRecursively()
        part.delete()
        _status.value = Status.NotInstalled
    }

    private fun extractArchive(archive: File, dest: File) {
        dest.deleteRecursively()
        val staging = File(dest.parentFile, "staging-${System.nanoTime()}").apply { mkdirs() }
        try {
            FileInputStream(archive).use { raw ->
                val head = ByteArray(2)
                raw.read(head)
                raw.channel.position(0)
                val isZip = head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()
                if (isZip) {
                    ZipInputStream(raw).use { zip ->
                        var e = zip.nextEntry
                        while (e != null) {
                            if (!e.isDirectory) copyEntry(zip, e.name, staging)
                            e = zip.nextEntry
                        }
                    }
                } else {
                    TarArchiveInputStream(BZip2CompressorInputStream(raw)).use { tar ->
                        var e = tar.nextEntry
                        while (e != null) {
                            if (!e.isDirectory) copyEntry(tar, e.name, staging)
                            e = tar.nextEntry
                        }
                    }
                }
            }
            val top = staging.listFiles().orEmpty()
            val root = if (top.size == 1 && top[0].isDirectory) top[0] else staging
            dest.mkdirs()
            root.listFiles().orEmpty().forEach { if (!it.renameTo(File(dest, it.name))) it.copyRecursively(File(dest, it.name), overwrite = true) }
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun copyEntry(src: InputStream, name: String, root: File) {
        val rel = name.replace('\\', '/')
        if (rel.contains("..") || rel.endsWith("/")) return
        val target = File(root, rel)
        target.parentFile?.mkdirs()
        target.outputStream().use { src.copyTo(it) }
    }

    companion object {
        private const val TAG = "ModelManager"
        const val SIZE_MB_ZIPVOICE: Long = 178
        const val SIZE_MB_POKKA: Long = 162
        const val SIZE_MB_POCKET: Long = 94
    }
}
