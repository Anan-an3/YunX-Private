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
        val files = mutableListOf<File>()
        target.listFiles()?.filterTo(files) { it.isFile && it.name.endsWith(".log") }
        crashDir?.listFiles()?.filterTo(files) { it.isFile && it.name.endsWith(".txt") }
        if (files.isEmpty()) return ""
        files.sortByDescending { it.name }
        val sb = StringBuilder()
        files.forEach { file ->
            runCatching {
                sb.append("===== ").append(file.name).append(" =====\n")
                sb.append(LogRedactor.line(file.readText(Charsets.UTF_8)))
                if (!sb.endsWith("\n")) sb.append('\n')
            }
        }
        return sb.toString()
    }

    /** 清空日志与崩溃报告，随后记一条「日志已清空」（对齐重构版 clear） */
    fun clear() {
        synchronized(lock) {
            runCatching {
                dir?.listFiles()?.forEach {
                    if (it.isFile && it.name.endsWith(".log")) it.delete()
                }
                crashDir?.listFiles()?.forEach {
                    if (it.isFile && it.name.endsWith(".txt")) it.delete()
                }
            }
        }
        info("日志已清空")
        _revision.value++
    }
}
