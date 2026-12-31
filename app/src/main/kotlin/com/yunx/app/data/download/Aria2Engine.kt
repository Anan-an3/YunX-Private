// SPDX-License-Identifier: AGPL-3.0-or-later
package com.yunx.app.data.download

import android.content.Context
import android.os.Build
import android.util.Base64
import java.io.File
import java.net.URI
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*

/** 只通过进程的标准输入传递直链和请求头，不调用 Shell 或开放 RPC 端口。 */
internal object Aria2Engine {
    private fun binary(context: Context) = File(context.applicationInfo.nativeLibraryDir, "libaria2c.so")
    fun available(context: Context) = binary(context).canExecute()

    private val progress = Regex("""(\d+)B/\d+B""")
    fun transferred(line: String) = progress.find(line)?.groupValues?.get(1)?.toLongOrNull()
    private val rate = Regex("""CN:(\d+) DL:(\d+)B""")
    fun statistics(line: String, total: Long): DownloadStats? {
        val m = rate.find(line) ?: return null
        val bytes = transferred(line) ?: return null
        val speed = m.groupValues[2].toLongOrNull() ?: return null
        val left = (total - bytes).coerceAtLeast(0)
        return DownloadStats(speed, if (speed > 0) left * 1000 / speed else -1,
            m.groupValues[1].toIntOrNull() ?: 1)
    }
    private val allowed = setOf("accept", "user-agent", "referer", "accept-language", "origin")
    fun input(url: String, headers: Map<String, String>): String? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        if (uri.host == null || uri.userInfo != null || uri.scheme !in listOf("https", "http")) return null
        if (headers.any { (k, v) -> k.lowercase() !in allowed || v.any { it.isISOControl() } }) return null
        return buildString {
            appendLine(url)
            appendLine("  out=aria.bin")
            headers.forEach { (k, v) -> appendLine("  header=$k: $v") }
        }
    }

    // 将系统根证书导出为 OpenSSL 能读取的 PEM 格式。
    @Synchronized private fun roots(context: Context): File {
        val file = File(context.cacheDir, "aria2-roots.pem")
        if (file.length() > 0 && System.currentTimeMillis() - file.lastModified() in 0..3600000) return file
        val store = KeyStore.getInstance("AndroidCAStore").apply { load(null, null) }
        val tmp = File.createTempFile("aria-ca", ".tmp", context.cacheDir)
        try {
            tmp.bufferedWriter().use { writer ->
                for (alias in store.aliases()) {
                    if (!alias.startsWith("system:")) continue
                    val cert = store.getCertificate(alias) ?: continue
                    writer.appendLine("-----BEGIN CERTIFICATE-----")
                    writer.append(Base64.encodeToString(cert.encoded, Base64.DEFAULT))
                    writer.appendLine("-----END CERTIFICATE-----")
                }
            }
            check(tmp.length() > 0 && tmp.renameTo(file))
            return file
        } finally { tmp.delete() }
    }

    suspend fun fetch(
        context: Context, dir: File, input: String, size: Long, connections: Int,
        limit: Long, onProgress: suspend (Long, DownloadStats) -> Unit
    ): File? = withContext(Dispatchers.IO) {
        val out = File(dir, "aria.bin")
        val control = File(dir, "aria.bin.aria2")
        if (!control.exists() || !out.exists()) {
            out.delete()
            control.delete()
        }
        val count = connections.coerceIn(1, 16)
        val process = ProcessBuilder(
            binary(context).absolutePath, "--no-conf", "--auto-file-renaming=false", "--no-netrc=true", "--input-file=-",
            "--dir=${dir.absolutePath}", "--continue=true",
            "--allow-overwrite=false", "--file-allocation=none",
            "--auto-save-interval=1", "--max-tries=2", "--retry-wait=1",
            "--connect-timeout=12", "--timeout=25",
            "--max-connection-per-server=$count", "--split=$count", "--min-split-size=1M",
            "--max-download-limit=${limit.coerceAtLeast(0)}", "--check-certificate=true",
            "--ca-certificate=${roots(context).absolutePath}", "--enable-color=false",
            "--console-log-level=error", "--human-readable=false", "--summary-interval=0",
            "--truncate-console-readout=false", "--show-console-readout=true",
            "--stop-with-process=${android.os.Process.myPid()}"
        ).directory(dir).redirectErrorStream(true).start()
        try {
            process.outputStream.bufferedWriter().use { it.write(input) }
            val stream = process.inputStream
            val buf = ByteArray(4096)
            var tail = ""
            while (true) {
                ensureActive()
                while (stream.available() > 0) {
                    ensureActive()
                    val n = stream.read(buf)
                    if (n <= 0) break
                    val s = tail + String(buf, 0, n)
                    val line = s.substringAfterLast("[#")
                    val stats = statistics(line, size)
                    val bytes = transferred(line)
                    if (stats != null && bytes != null) onProgress(bytes.coerceIn(0, size), stats)
                    tail = s.substringAfterLast('\r').substringAfterLast('\n').takeLast(128)
                }
                val code = try { process.exitValue() } catch (_: IllegalThreadStateException) { null }
                if (code != null) {
                    if (code == 0 && out.length() == size && !control.exists()) return@withContext out
                    return@withContext null
                }
                delay(250)
            }
            @Suppress("UNREACHABLE_CODE") null
        } finally {
            process.destroy()
            if (Build.VERSION.SDK_INT >= 26 && !process.waitFor(3, TimeUnit.SECONDS)) process.destroyForcibly()
            process.waitFor()
            process.inputStream.close()
        }
    }
}
