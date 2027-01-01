package dev.wuyx.opentts.engine

import android.content.Context
import android.net.Uri
import android.os.Build
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipFile

/**
 * The sherpa-onnx JNI library (26 MB) is not shipped inside the APK. It is downloaded once as the
 * official AAR, the library for this device's ABI is extracted into app storage and loaded with
 * [System.load] before any sherpa-onnx class is initialised.
 */
object RuntimeLoader {
    sealed class Status {
        data object NotInstalled : Status()
        data class Downloading(val received: Long, val total: Long, val indeterminate: Boolean = false, val label: String = "") : Status()
        data object Ready : Status()
        data class Failed(val message: String) : Status()
    }

    private const val TAG = "RuntimeLoader"
    const val FILE_NAME = "sherpa-onnx-static-link-onnxruntime-2.0.4.aar"
    const val AAR_SIZE = 42076452L
    const val AAR_SHA256 = "0a8a733aeec4da28f0a22375606ee1c7d8b9c7125babd707a9a0d4e3a3975087"
    val ABIS = setOf("arm64-v8a", "x86_64", "armeabi-v7a", "x86")
    val URLS = listOf(
        "https://gh-proxy.org/https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/$FILE_NAME",
        "https://gh-proxy.com/https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/$FILE_NAME",
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/$FILE_NAME",
    )

    private val _status = MutableStateFlow<Status>(Status.NotInstalled)
    val status: StateFlow<Status> = _status
    private lateinit var dir: File
    private val part: File get() = File(dir, "sherpa-onnx.aar.part")

    @Volatile
    private var loaded = false

    /** The ABI this device will actually run (first supported one that the AAR ships). */
    val abi: String = Build.SUPPORTED_ABIS.firstOrNull { it in ABIS } ?: "arm64-v8a"
    val libFile: File get() = File(dir, "libsherpa-onnx-jni.so")
    private val marker: File get() = File(dir, "installed")

    fun init(context: Context) {
        dir = File(context.filesDir, "runtime").apply { mkdirs() }
        if (isInstalled()) _status.value = Status.Ready
    }

    fun isInstalled(): Boolean = ::dir.isInitialized && marker.isFile && libFile.isFile
    val isLoaded: Boolean get() = loaded

    /** Loads the library if present; call before constructing any sherpa-onnx object. */
    @Synchronized
    fun ensure() {
        if (loaded) return
        if (!isInstalled()) throw TtsException("引擎运行库未安装，请到「模型管理」下载。", 400)
        val t0 = System.currentTimeMillis()
        System.load(libFile.absolutePath)
        loaded = true
        Logs.add("engine runtime loaded (${(libFile.length() / 1e6).toInt()} MB, $abi) in ${System.currentTimeMillis() - t0} ms")
    }

    suspend fun download(onProgress: (Long, Long) -> Unit = { _, _ -> }) = withContext(Dispatchers.IO) {
        try {
            Downloader.downloadAny(URLS, part, AAR_SIZE) { p ->
                _status.value = Status.Downloading(p.received, p.total, label = p.label)
                onProgress(p.received, p.total)
            }
            val hash = Downloader.sha256(part)
            if (!hash.equals(AAR_SHA256, ignoreCase = true)) {
                part.delete()
                throw TtsException("SHA-256 校验不匹配（得到 ${hash.take(12)}…）", 502)
            }
            installFromAar(part)
            part.delete()
            _status.value = Status.Ready
            Logs.add("engine runtime installed (${Uri.parse(URLS[0]).host})")
        } catch (e: Exception) {
            Log.w(TAG, "runtime download failed", e)
            _status.value = if (isInstalled()) Status.Ready else Status.Failed(e.message ?: "下载失败")
            throw e
        }
    }

    /** Imports a sherpa-onnx `.aar` (or a zip containing jni/<abi>/libsherpa-onnx-jni.so) chosen by the user. */
    suspend fun importFrom(uri: Uri, context: Context) = withContext(Dispatchers.IO) {
        _status.value = Status.Downloading(0, 0, indeterminate = true, label = "导入中")
        val tmp = File(context.cacheDir, "runtime-import-${System.currentTimeMillis()}")
        try {
            context.contentResolver.openInputStream(uri)?.use { input -> tmp.outputStream().use { input.copyTo(it) } }
                ?: throw TtsException("无法读取所选文件", 400)
            installFromAar(tmp)
            _status.value = Status.Ready
            Logs.add("engine runtime imported")
        } catch (e: Exception) {
            _status.value = if (isInstalled()) Status.Ready else Status.Failed(e.message ?: "导入失败")
            throw e
        } finally {
            tmp.delete()
        }
    }

    private fun installFromAar(aar: File) {
        ZipFile(aar).use { zip ->
            val entry = zip.getEntry("jni/$abi/libsherpa-onnx-jni.so")
                ?: throw TtsException("压缩包里没有 jni/$abi/libsherpa-onnx-jni.so", 400)
            dir.mkdirs()
            val tmp = File(dir, "libsherpa-onnx-jni.so.tmp")
            zip.getInputStream(entry).use { input -> tmp.outputStream().use { input.copyTo(it) } }
            libFile.delete()
            if (!tmp.renameTo(libFile)) throw TtsException("无法写入运行库文件", 500)
            marker.writeText("$abi\n${aar.length()}\n")
        }
    }

    fun delete() {
        if (loaded) throw TtsException("运行库正在使用中，请先关闭应用再删除。", 409)
        libFile.delete(); marker.delete(); part.delete()
        _status.value = Status.NotInstalled
    }

    fun sizeBytes(): Long = if (libFile.isFile) libFile.length() else 0L
}
