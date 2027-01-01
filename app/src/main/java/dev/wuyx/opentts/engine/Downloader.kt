package dev.wuyx.opentts.engine

import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Resumable HTTP download with SHA-256 verification; shared by the runtime and model installers. */
object Downloader {
    private val client = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(120, TimeUnit.SECONDS).build()

    class Progress(val received: Long, val total: Long, val label: String)

    /**
     * Streams [url] into [part], resuming a previous partial when the server allows it.
     * [expectedSize] is used for the total until the server reports a length.
     */
    fun download(url: String, part: File, expectedSize: Long, onProgress: (Progress) -> Unit = {}) {
        val host = android.net.Uri.parse(url).host ?: ""
        val have = if (part.exists()) part.length() else 0L
        if (have >= expectedSize && expectedSize > 0) return
        val builder = Request.Builder().url(url)
        if (have in 1 until expectedSize) builder.header("Range", "bytes=$have-")
        client.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) throw TtsException("服务器返回 HTTP ${resp.code}（$host）", 502)
            val append = have in 1 until expectedSize && resp.code == 206
            val body = resp.body
            val total = if (append) have + body.contentLength() else body.contentLength().takeIf { it > 0 } ?: expectedSize
            var received = if (append) have else 0L
            onProgress(Progress(received, total, host))
            part.parentFile?.mkdirs()
            FileOutputStream(part, append).use { out ->
                val src = body.byteStream()
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = src.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    received += n
                    onProgress(Progress(received, total, host))
                }
                out.flush()
            }
        }
    }

    fun getText(url: String): String =
        client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
            if (!resp.isSuccessful) throw TtsException("服务器返回 HTTP ${resp.code}", 502)
            resp.body.string()
        }

    fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** Runs [download] for each URL in order until one succeeds; throws the last error otherwise. */
    fun downloadAny(urls: List<String>, part: File, expectedSize: Long, onProgress: (Progress) -> Unit = {}) {
        var last: Exception? = null
        for (url in urls) {
            try {
                download(url, part, expectedSize, onProgress)
                return
            } catch (e: Exception) {
                last = e
                android.util.Log.w("Downloader", "download failed: $url", e)
            }
        }
        throw last ?: TtsException("下载失败")
    }
}
