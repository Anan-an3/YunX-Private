/*
 * YunX (云析) - A network drive share-link parser and high-speed downloader for Android.
 * Copyright (C) 2026 CYQawa
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.yunx.app.util

import android.content.Context
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 运行日志（设置 → 运行日志），对齐 Flutter 重构版 `AppLog`：
 * 常开、写应用私有目录 `files/logs/yunx.log`，单文件上限 1MB，
 * 超了只保留后一半；级别 INFO / WARN / ERROR。
 *
 * 与 [DiagnosticLog] 的区别：那边是隐藏诊断模式（默认关、按模块分文件、
 * 供导出 zip 排查疑难问题），这边是用户能直接打开看的运行/崩溃记录。
 *
 * 所有写入都先过 [LogRedactor.line] 脱敏（URL 只留 scheme://host，
 * cookie/token/sign 等打码），日志失败绝不影响业务。
 */
object AppLog {

    private const val MAX_BYTES = 1024 * 1024

    /** readAll 展示封顶：最多拼这么多字符，避免崩溃报告堆积时打开日志页卡顿/OOM */
    private const val READ_MAX_CHARS = 1024 * 1024

    /** readAll 最多带最近几个崩溃报告文件 */
    private const val READ_MAX_CRASH_FILES = 5
    private const val FILE_NAME = "yunx.log"
    private const val DIR_NAME = "logs"
    private const val CRASH_DIR_NAME = "crash"

    @Volatile
    private var dir: File? = null

    @Volatile
    private var crashDir: File? = null

    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "yunx-app-log").apply { isDaemon = true }
    }
    private val lock = Any()
    private val timeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    private val _revision = MutableStateFlow(0)

    /** 日志有新写入时自增，日志页据此自动刷新（对齐重构版 revision） */
    val revision: StateFlow<Int> = _revision.asStateFlow()

    /** 冷启动装配（`YunXApp.onCreate` 调）：定目录、裁剪旧日志、记一条启动 */
    fun init(context: Context) {
        if (dir != null) return
        runCatching {
            val appContext = context.applicationContext
            dir = File(appContext.filesDir, DIR_NAME).apply { mkdirs() }
            crashDir = File(appContext.filesDir, CRASH_DIR_NAME)
            trimIfNeeded()
            val version = runCatching {
                appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName
            }.getOrNull() ?: "?"
            info("应用启动 v$version")
        }.onFailure { dir = null }
    }

    /** 崩溃等早期场景下目录还没装配时补装配（不记启动行） */
    fun ensureDir(context: Context) {
        if (dir != null) return
        runCatching {
            val appContext = context.applicationContext
            dir = File(appContext.filesDir, DIR_NAME).apply { mkdirs() }
            crashDir = File(appContext.filesDir, CRASH_DIR_NAME)
        }.onFailure { dir = null }
    }

    fun info(message: String) = writeAsync("INFO", message)

    fun warning(message: String) = writeAsync("WARN", message)

    /** 错误/崩溃日志同步写入，尽量保证进程退出前落盘（对齐重构版 error） */
    fun error(message: String, throwable: Throwable? = null) {
        val text = format("ERROR", message, throwable)
        synchronized(lock) {
            runCatching {
                val file = logFile() ?: return
                file.appendText(text, Charsets.UTF_8)
                _revision.value++
            }
        }
    }

    private fun writeAsync(level: String, message: String) {
        if (dir == null) return
        val text = format(level, message, null)
        runCatching {
            executor.execute {
                synchronized(lock) {
                    runCatching {
                        val file = logFile() ?: return@execute
                        file.appendText(text, Charsets.UTF_8)
                        trimIfNeeded()
                        _revision.value++
                    }
                }
            }
        }
    }

    private fun format(level: String, message: String, throwable: Throwable?): String {
        val time = synchronized(timeFormat) { timeFormat.format(Date()) }
        val sb = StringBuilder()
        sb.append('[').append(time).append("] [").append(level).append("] ")
            .append(LogRedactor.line(message)).append('\n')
        if (throwable != null) {
            val sw = StringWriter()
            throwable.printStackTrace(PrintWriter(sw))
            sw.toString().lineSequence().forEach { line ->
                if (line.isNotEmpty()) sb.append(LogRedactor.line(line)).append('\n')
            }
        }
        return sb.toString()
    }

    private fun logFile(): File? {
        val target = dir ?: return null
        if (!target.isDirectory && !target.mkdirs()) return null
        return File(target, FILE_NAME)
    }

    /** 超过 1MB 只保留后一半，并对齐到行首，避免半行乱码 */
    private fun trimIfNeeded() {
        runCatching {
            val file = logFile() ?: return
            if (!file.isFile || file.length() <= MAX_BYTES) return
            val bytes = file.readBytes()
            var start = bytes.size - MAX_BYTES / 2
            while (start < bytes.size && bytes[start] != '\n'.code.toByte()) start++
            if (start < bytes.size) start++
            file.writeBytes(bytes.copyOfRange(start, bytes.size))
        }
    }

    /**
     * 读取全部日志：logs 目录下的 .log 文件 + 崩溃报告 crash 目录下的 .txt 文件，
     * 按文件名倒序拼接（对齐重构版 readAll 的 `===== 文件名 =====` 分隔）。
     * 无日志返回空串，目录不可用返回 null。
     */
    fun readAll(): String? {
        val target = dir ?: return null
        val logFiles = target.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".log") }
            .orEmpty()
        // 崩溃报告只带最近几个（按修改时间），旧的留给清空时一并删，避免无限堆积全量加载
        val crashFiles = crashDir?.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".txt") }
            ?.sortedByDescending { it.lastModified() }
            ?.take(READ_MAX_CRASH_FILES)
            .orEmpty()
        val files = (logFiles + crashFiles).sortedByDescending { it.name }
        if (files.isEmpty()) return ""
        val sb = StringBuilder()
        var truncated = false
        for (file in files) {
            if (sb.length >= READ_MAX_CHARS) {
                truncated = true
                break
            }
            runCatching {
                sb.append("===== ").append(file.name).append(" =====\n")
                // 单文件也封顶：只读尾部，避免某个超大文件整份进内存
                val content = readTail(file, READ_MAX_CHARS)
                if (content.length < file.length()) truncated = true
                sb.append(LogRedactor.line(content))
                if (!sb.endsWith("\n")) sb.append('\n')
            }
        }
        if (sb.length > READ_MAX_CHARS) {
            sb.setLength(READ_MAX_CHARS)
            truncated = true
        }
        if (truncated) sb.append("\n……（日志过长，仅显示部分内容）\n")
        return sb.toString()
    }

    /** 读文件尾部最多 maxChars 个字符（按字节粗切后解码，行首对齐避免半行） */
    private fun readTail(file: File, maxChars: Int): String {
        val length = file.length()
        if (length <= maxChars) return file.readText(Charsets.UTF_8)
        val bytes = ByteArray(maxChars)
        file.inputStream().use { input ->
            input.skip(length - maxChars)
            var offset = 0
            while (offset < maxChars) {
                val read = input.read(bytes, offset, maxChars - offset)
                if (read < 0) break
                offset += read
            }
        }
        val text = String(bytes, Charsets.UTF_8)
        val firstNewline = text.indexOf('\n')
        return if (firstNewline in 0 until text.length - 1) {
            text.substring(firstNewline + 1)
        } else {
            text
        }
    }

    /**
     * 清空日志与崩溃报告，随后记一条「日志已清空」（对齐重构版 clear）。
     * 删除动作排进写入队列执行：队列里先排队的旧写入先落盘再被删，
     * 不会清空后旧日志又「复活」；「日志已清空」在删除之后同队列写入。
     * 调用方（日志页）在 IO 线程调，这里等队列任务完成再返回，页面刷新能看到结果。
     */
    fun clear() {
        val done = java.util.concurrent.CountDownLatch(1)
        val queued = runCatching {
            executor.execute {
                synchronized(lock) {
                    runCatching {
                        dir?.listFiles()?.forEach {
                            if (it.isFile && it.name.endsWith(".log")) it.delete()
                        }
                        crashDir?.listFiles()?.forEach {
                            if (it.isFile && it.name.endsWith(".txt")) it.delete()
                        }
                        val file = logFile()
                        if (file != null) {
                            file.appendText(format("INFO", "日志已清空", null), Charsets.UTF_8)
                        }
                        _revision.value++
                    }
                }
                done.countDown()
            }
        }.isSuccess
        if (queued) {
            // 最多等 3 秒，队列异常时不卡住页面
            runCatching { done.await(3, java.util.concurrent.TimeUnit.SECONDS) }
        } else {
            _revision.value++
        }
    }
}
