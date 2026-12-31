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

package com.yunx.app.ui.screens

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Article
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Power
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.SwitchAccount
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.annotation.StringRes
import com.yunx.app.R
import com.yunx.app.data.backup.AuthBackupManager
import com.yunx.app.data.backup.AuthCrypto
import com.yunx.app.data.download.DownloadDebugLog
import com.yunx.app.data.download.DownloadPlatform
import com.yunx.app.data.download.DownloadSaver
import com.yunx.app.data.gopeed.GopeedEngine
import com.yunx.app.data.network.HttpClients
import com.yunx.app.data.prefs.SettingsRepository
import com.yunx.app.data.update.UpdateChecker
import com.yunx.app.ui.SnackbarController
import com.yunx.app.ui.components.YunXLoading
import com.yunx.app.ui.theme.ListGroupGap
import com.yunx.app.ui.theme.ListGroupPos
import com.yunx.app.ui.theme.ThemeController
import com.yunx.app.ui.theme.listGroupShape
import com.yunx.app.util.AppStrings
import com.yunx.app.util.DiagnosticLog
import com.yunx.app.util.LogExporter
import com.yunx.app.util.StorageDirs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 跳转系统「应用通知」设置页（Android 8+ 通用入口；失败时退回应用详情页）。跨文件复用（下载设置页） */
internal fun openNotificationSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        )
    }.onFailure {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    .setData(Uri.parse("package:${context.packageName}"))
            )
        }
    }
}

/**
 * 设置页：下载线程数设置 + 检查更新 + 日志与认证信息。
 * （「外观」「关于」两个分区已删除：主题/语言按已保存值或系统默认继续工作，只是不能再改。）
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun SettingsScreen(
    scrollBehavior: TopAppBarScrollBehavior,
    /**
     * 容器变换（Container Transform）源侧修饰符：由 MainScreen 在 SharedTransitionLayout 作用域内构造
     * （设置页自己拿不到那个作用域），分别挂到「下载引擎 / 链接唤起」等能进入独立页面的行上。
     */
    engineRowModifier: Modifier = Modifier,
    /** 「链接唤起」行的容器变换源侧修饰符（同上，由 MainScreen 构造） */
    linkOpenRowModifier: Modifier = Modifier,
    /** 「下载设置」行的容器变换源侧修饰符（同上，由 MainScreen 构造） */
    downloadSettingsRowModifier: Modifier = Modifier,
    /** 「下载线程」行的容器变换源侧修饰符（同上，由 MainScreen 构造） */
    downloadThreadsRowModifier: Modifier = Modifier,
    /** 打开下载引擎页（两套下载器切换、导入内核、引擎启停与状态） */
    onGopeedClick: () -> Unit,
    /** 打开「链接唤起」页（深链接注册项的逐个开关） */
    onLinkOpenClick: () -> Unit,
    /** 打开「下载设置」页（并发 / 限速 / 重试 / 后台下载） */
    onDownloadSettingsClick: () -> Unit,
    /** 打开「下载线程」页（通用与各平台） */
    onDownloadThreadsClick: () -> Unit,
    /** 打开「网络与更新」页（预发布版 / GitHub 下载镜像 / 网络代理） */
    onNetworkUpdateClick: () -> Unit = {},
    /** 打开「运行日志」页（崩溃记录与应用运行日志） */
    onLogClick: () -> Unit = {},
    backupManager: AuthBackupManager,
    modifier: Modifier = Modifier
) {
    // 认证信息导出弹窗（AES 加密 + 导出范围）
    var showExportAuthDialog by remember { mutableStateOf(false) }
    // 认证信息导入：加密文件内容（非空时弹解密密码框）
    var pendingImportContent by remember { mutableStateOf<String?>(null) }
    var showImportAuthDialog by remember { mutableStateOf(false) }
    // 导出/导入处理中（PBKDF2 21万次迭代派生密钥，偶发 1~3s，期间显示加载弹窗）
    var isExporting by remember { mutableStateOf(false) }
    var isImporting by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 下载保存目录：内置下载器存 SAF tree Uri；Gopeed 引擎只能按真实路径写，所以另存一份路径字符串
    val settingsRepo = remember { SettingsRepository(context) }
    var downloadDirUri by remember { mutableStateOf(settingsRepo.downloadDirUri) }
    var engineDirPath by remember { mutableStateOf(settingsRepo.engineDownloadDir) }
    var showEngineDirDialog by remember { mutableStateOf(false) }
    var engineDirInput by remember { mutableStateOf("") }
    // 下载引擎（内置分片下载器 / Gopeed 引擎）：本身在独立页面里改，这里只读来渲染副标题
    val currentThreads by androidx.compose.runtime.produceState(settingsRepo.downloadThreads, settingsRepo) {
        val prefs = context.getSharedPreferences("yunx_settings", Context.MODE_PRIVATE)
        val observer = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "download_threads") value = settingsRepo.downloadThreads
        }
        prefs.registerOnSharedPreferenceChangeListener(observer)
        awaitDispose { prefs.unregisterOnSharedPreferenceChangeListener(observer) }
    }
    var engineChoice by remember { mutableStateOf(settingsRepo.downloadEngine) }
    // 引擎模式下「下载保存目录」这一行的语义/副标题不同，而且会隐藏若干「只对内置分片下载器有意义」的设置项，
    // 所以这个判断要早于下面几个回调（目录选择器的回调里就要用），声明在这里
    val engineOn = engineChoice == SettingsRepository.ENGINE_GOPEED
    // 下载策略 / 取链方式 / 系统适配等重项已移到「下载设置」二级页，本页只保留常用入口
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                // 下载引擎在独立页面里切换，返回设置页时同步副标题
                engineChoice = settingsRepo.downloadEngine
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val dirLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            if (engineOn) {
                // Gopeed 引擎要的是**真实路径**：本机存储（外部存储 provider）能反解出来，
                // 第三方 provider（网盘/Drive 之类）反解不了 → 退到手输弹窗，绝不把 content:// 当路径用
                val path = GopeedEngine.realPathFromTreeUri(uri)
                val dir = path?.let {
                    runCatching { GopeedEngine.prepareDownloadDir(it.absolutePath) }.getOrNull()
                }
                if (dir != null) {
                    settingsRepo.engineDownloadDir = dir.absolutePath
                    engineDirPath = dir.absolutePath
                    SnackbarController.show(AppStrings.get(R.string.snack_gopeed_dir_updated, dir.absolutePath))
                } else {
                    val fallback = engineDirPath.ifBlank { StorageDirs.defaultDownloadPath() }
                    engineDirInput = path?.absolutePath ?: fallback
                    showEngineDirDialog = true
                    SnackbarController.show(
                        if (path == null) {
                            AppStrings.get(R.string.snack_engine_dir_no_real_path)
                        } else {
                            AppStrings.get(R.string.snack_dir_not_writable_hint)
                        }
                    )
                }
            } else {
                // 持久授权：应用重启后仍可写（API19+；Android 10/11+ 分区存储必需）
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }
                settingsRepo.downloadDirUri = uri.toString()
                downloadDirUri = uri.toString()
                SnackbarController.show(AppStrings.get(R.string.snack_download_dir_updated))
            }
        }
    }
    // 导入认证信息文件选择器：选择后先判断是否加密备份，加密则弹密码框
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                isImporting = true
                try {
                    val text = runCatching {
                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    }.getOrNull()
                    if (text == null) {
                        SnackbarController.show(AppStrings.get(R.string.snack_read_file_failed))
                        return@launch
                    }
                    if (AuthCrypto.isEncrypted(text)) {
                        // 加密备份：关闭加载弹窗，弹解密密码框（解密在确认后执行）
                        pendingImportContent = text
                        showImportAuthDialog = true
                    } else {
                        // 明文备份：直接导入
                        val count = runCatching {
                            withContext(Dispatchers.IO) { backupManager.importJson(text, context) }
                        }.getOrElse { e ->
                            SnackbarController.show(AppStrings.get(R.string.snack_import_failed, e.message ?: ""))
                            return@launch
                        }
                        SnackbarController.show(AppStrings.get(R.string.snack_auth_imported, count))
                    }
                } finally {
                    isImporting = false
                }
            }
        }
    }

    // 列表组：同一分组内的行首尾相接（只留 1dp 发丝缝，圆角由 listGroupShape 按首/中/末分段给），
    // 分组之间仍用 24dp 间距隔开。
    Column(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection)
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        SectionLabel(stringResource(R.string.section_download))
        // 引擎切换在独立页面里做（那里上下两段各一个按钮），这里只显示当前用的是哪个
        SettingsItem(
            icon = Icons.Outlined.SwapHoriz,
            shape = listGroupShape(ListGroupPos.FIRST),
            title = stringResource(R.string.settings_download_engine),
            description = if (engineChoice == SettingsRepository.ENGINE_ARIA2) "Aria2" else stringResource(
                if (engineOn) R.string.settings_download_engine_desc_gopeed
                else R.string.settings_download_engine_desc_builtin
            ),
            modifier = engineRowModifier,
            onClick = onGopeedClick
        )

        Spacer(modifier = Modifier.height(ListGroupGap))
        SettingsItem(
            icon = Icons.Outlined.Layers,
            shape = listGroupShape(ListGroupPos.MIDDLE),
            title = stringResource(R.string.settings_download_threads),
            description = stringResource(R.string.dialog_threads_count, currentThreads),
            modifier = downloadThreadsRowModifier,
            onClick = onDownloadThreadsClick
        )

        Spacer(modifier = Modifier.height(ListGroupGap))

        // 下载保存目录（两种下载器共用这一行，但存的东西不一样）：
        // - 内置分片下载器：SAF tree Uri（写 content://，走 MediaStore/SAF，Android 10+ 免存储权限）；
        // - Gopeed 引擎：**真实文件路径**（原生核心写不了 content://），所以从 SAF 选的目录里反解路径，
        //   反解不到（第三方 provider）或选择器不可用时退到手输弹窗（见 Agent.md §3.33）。
        // 系统选择器被卸载或禁用时 launch 抛 ActivityNotFoundException（#90）：
        // 内置下载器只能提示恢复选择器；引擎模式则直接给手输兜底。
        val dirCustomized = if (engineOn) engineDirPath.isNotBlank() else downloadDirUri != null
        SettingsItem(
            icon = Icons.Outlined.FolderOpen,
            shape = listGroupShape(ListGroupPos.MIDDLE),
            title = stringResource(R.string.settings_download_dir),
            description = when {
                engineOn && engineDirPath.isNotBlank() ->
                    stringResource(R.string.settings_download_dir_desc_engine, engineDirPath)
                engineOn -> stringResource(
                    R.string.settings_download_dir_desc_engine_default,
                    StorageDirs.defaultDownloadPath()
                )
                downloadDirUri != null -> stringResource(
                    R.string.settings_download_dir_desc_custom,
                    DownloadSaver.safDirDisplay(downloadDirUri!!)
                )
                else -> stringResource(
                    R.string.settings_download_dir_desc_default,
                    StorageDirs.defaultDownloadPath()
                )
            },
            onClick = {
                try {
                    dirLauncher.launch(null)
                } catch (_: ActivityNotFoundException) {
                    if (engineOn) {
                        // SAF 不可用：引擎模式退到手输路径
                        engineDirInput = engineDirPath.ifBlank { StorageDirs.defaultDownloadPath() }
                        showEngineDirDialog = true
                    } else {
                        SnackbarController.show(AppStrings.get(R.string.snack_folder_picker_unavailable))
                    }
                }
            },
            trailing = if (dirCustomized) {
                {
                    TextButton(
                        onClick = {
                            if (engineOn) {
                                engineDirPath = ""
                                settingsRepo.engineDownloadDir = ""
                            } else {
                                downloadDirUri = null
                                settingsRepo.downloadDirUri = null
                            }
                            SnackbarController.show(AppStrings.get(R.string.snack_download_dir_reset))
                        },
                        modifier = Modifier.padding(start = 8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.action_restore_default),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            } else {
                null
            }
        )

        Spacer(modifier = Modifier.height(ListGroupGap))

        // 并发 / 限速 / 失败重试 / 免转存取链 / 锁屏保持 / 通知进度 / 多账号下载等重项
        // 都收进了「下载设置」二级页，本页「下载」组只保留最常用的三行 + 这一个入口。
        SettingsItem(
            icon = Icons.Outlined.Tune,
            shape = listGroupShape(ListGroupPos.LAST),
            title = stringResource(R.string.settings_download_settings),
            description = stringResource(R.string.settings_download_settings_desc),
            modifier = downloadSettingsRowModifier,
            onClick = onDownloadSettingsClick
        )

        Spacer(modifier = Modifier.height(24.dp))

        SectionLabel(stringResource(R.string.section_auth_backup))
        SettingsItem(
            icon = Icons.Outlined.Backup,
            shape = listGroupShape(ListGroupPos.FIRST),
            title = stringResource(R.string.settings_export_auth),
            description = stringResource(R.string.settings_export_auth_desc),
            onClick = { showExportAuthDialog = true }
        )

        Spacer(modifier = Modifier.height(ListGroupGap))
        SettingsItem(
            icon = Icons.Outlined.Restore,
            shape = listGroupShape(ListGroupPos.LAST),
            title = stringResource(R.string.settings_import_auth),
            description = stringResource(R.string.settings_import_auth_desc),
            onClick = { importLauncher.launch(arrayOf("application/json", "application/octet-stream", "*/*")) }
        )

        Spacer(modifier = Modifier.height(24.dp))

        SectionLabel(stringResource(R.string.section_link_open))
        SettingsItem(
            icon = Icons.Outlined.Link,
            shape = listGroupShape(ListGroupPos.SINGLE),
            title = stringResource(R.string.settings_link_open),
            description = stringResource(R.string.settings_link_open_desc),
            modifier = linkOpenRowModifier,
            onClick = onLinkOpenClick
        )

        Spacer(modifier = Modifier.height(24.dp))

        SectionLabel(stringResource(R.string.section_network))
        // 网络与更新：预发布版、GitHub 下载镜像、网络代理都收进这个二级页
        SettingsItem(
            icon = Icons.Outlined.Cloud,
            shape = listGroupShape(ListGroupPos.SINGLE),
            title = stringResource(R.string.settings_network_update),
            description = stringResource(R.string.settings_network_update_desc),
            onClick = onNetworkUpdateClick
        )

        Spacer(modifier = Modifier.height(24.dp))

        SectionLabel(stringResource(R.string.section_log))
        SettingsItem(
            icon = Icons.Outlined.Article,
            shape = listGroupShape(ListGroupPos.SINGLE),
            title = stringResource(R.string.settings_run_log),
            description = stringResource(R.string.settings_run_log_desc),
            onClick = onLogClick
        )

    }

    // Gopeed 下载目录手输弹窗：SAF 反解不到真实路径（第三方 provider / 选择器不可用）时的兜底。
    // 校验（建目录 + 试写探针）统一交给 GopeedEngine.prepareDownloadDir，失败原文直接提示、不关弹窗。
    if (showEngineDirDialog) {
        AlertDialog(
            onDismissRequest = { showEngineDirDialog = false },
            title = { Text(stringResource(R.string.dialog_engine_dir_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = stringResource(
                            R.string.dialog_engine_dir_message,
                            StorageDirs.defaultDownloadPath()
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = engineDirInput,
                        onValueChange = { engineDirInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.dialog_engine_dir_label)) },
                        placeholder = { Text(StorageDirs.defaultDownloadPath()) },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val dir = runCatching { GopeedEngine.prepareDownloadDir(engineDirInput) }
                        .getOrElse { e ->
                            SnackbarController.show(e.message ?: AppStrings.get(R.string.snack_dir_not_writable))
                            return@TextButton
                        }
                    settingsRepo.engineDownloadDir = dir.absolutePath
                    engineDirPath = dir.absolutePath
                    showEngineDirDialog = false
                    SnackbarController.show(AppStrings.get(R.string.snack_gopeed_dir_set, dir.absolutePath))
                }) {
                    Text(stringResource(R.string.action_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showEngineDirDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    // 导出认证信息弹窗（AES 加密密码 + 导出范围）
    if (showExportAuthDialog) {
        ExportAuthDialog(
            onDismiss = { showExportAuthDialog = false },
            onConfirm = { password, onlyLoggedIn ->
                showExportAuthDialog = false
                isExporting = true
                scope.launch {
                    try {
                        val content = runCatching {
                            withContext(Dispatchers.IO) { backupManager.export(password, onlyLoggedIn, context) }
                        }.getOrNull()
                        if (content == null) {
                            SnackbarController.show(AppStrings.get(R.string.snack_export_failed))
                            return@launch
                        }
                        val encrypted = true
                        val saved = withContext(Dispatchers.IO) {
                            backupManager.saveToDownloads(context, content, encrypted)
                        }
                        SnackbarController.show(
                            if (saved) {
                                if (encrypted) AppStrings.get(R.string.snack_auth_exported_encrypted)
                                else AppStrings.get(R.string.snack_auth_exported)
                            } else {
                                AppStrings.get(R.string.snack_export_failed)
                            }
                        )
                    } finally {
                        isExporting = false
                    }
                }
            }
        )
    }

    // 导入加密备份弹窗（解密密码）
    if (showImportAuthDialog) {
        ImportAuthDialog(
            onDismiss = {
                showImportAuthDialog = false
                pendingImportContent = null
            },
            onConfirm = { password ->
                showImportAuthDialog = false
                val content = pendingImportContent
                pendingImportContent = null
                if (content != null) {
                    isImporting = true
                    scope.launch {
                        try {
                            val count = try {
                                withContext(Dispatchers.IO) { backupManager.import(content, password, context) }
                            } catch (e: javax.crypto.AEADBadTagException) {
                                SnackbarController.show(AppStrings.get(R.string.snack_decrypt_failed))
                                return@launch
                            } catch (e: Exception) {
                                SnackbarController.show(AppStrings.get(R.string.snack_import_failed, e.message ?: ""))
                                return@launch
                            }
                            SnackbarController.show(AppStrings.get(R.string.snack_auth_imported, count))
                        } finally {
                            isImporting = false
                        }
                    }
                }
            }
        )
    }

    // 导出/导入处理中：转圈加载弹窗（PBKDF2 派生密钥耗时较长，避免用户以为界面卡死）
    if (isExporting) OperationLoadingDialog(stringResource(R.string.loading_exporting_auth))
    if (isImporting) OperationLoadingDialog(stringResource(R.string.loading_importing_auth))
}

/** 导出认证弹窗：AES 加密密码 + 导出范围（仅已登录 / 全部绑定） */
@Composable
private fun ExportAuthDialog(
    onDismiss: () -> Unit,
    onConfirm: (password: String, onlyLoggedIn: Boolean) -> Unit
) {
    var password by remember { mutableStateOf("") }
    var onlyLoggedIn by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.dialog_export_auth_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(R.string.dialog_export_auth_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.dialog_export_auth_password)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true
                )
                Text(
                    text = stringResource(R.string.dialog_export_scope),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = onlyLoggedIn,
                        onClick = { onlyLoggedIn = true }
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.dialog_export_scope_logged_in), style = MaterialTheme.typography.bodyMedium)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = !onlyLoggedIn,
                        onClick = { onlyLoggedIn = false }
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.dialog_export_scope_all), style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(password, onlyLoggedIn) },
                enabled = password.length >= 8
            ) { Text(stringResource(R.string.action_export)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

/** 导入加密备份弹窗：输入解密密码 */
@Composable
private fun ImportAuthDialog(
    onDismiss: () -> Unit,
    onConfirm: (password: String) -> Unit
) {
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.dialog_import_auth_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(R.string.dialog_import_auth_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.dialog_import_auth_password)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(password) },
                enabled = password.isNotBlank()
            ) { Text(stringResource(R.string.action_decrypt_import)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

/** 操作处理中弹窗：转圈加载 + 提示文案，禁止关闭（防止中途取消导致导入/导出状态不一致） */
@Composable
private fun OperationLoadingDialog(message: String) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text(message) },
        text = {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                YunXLoading()
            }
        },
        confirmButton = {},
        dismissButton = {}
    )
}

@Composable
internal fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SettingsItem(
    icon: ImageVector,
    title: String,
    description: String,
    onClick: () -> Unit,
    checked: Boolean? = null,
    /** 长按回调（隐藏菜单等）；null 时不启用长按 */
    onLongClick: (() -> Unit)? = null,
    /** 自定义尾部内容（如「恢复默认」操作）；null 时显示默认 ChevronRight */
    trailing: @Composable (() -> Unit)? = null,
    /** 列表组分段圆角：同一分组内的行传 listGroupShape(...)；默认四角整圆（单行分组） */
    shape: Shape = MaterialTheme.shapes.large,
    /** 容器变换源侧修饰符（sharedBounds）；普通行不传 */
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    Card(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .then(
                if (checked != null) Modifier.toggleable(
                    value = checked,
                    role = Role.Switch,
                    interactionSource = interactionSource,
                    indication = ripple(bounded = true),
                    onValueChange = { onClick() }
                ) else Modifier.combinedClickable(
                    interactionSource = interactionSource,
                    indication = ripple(bounded = true),
                    onClick = onClick,
                    onLongClick = onLongClick
                )
            ),
        shape = shape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (trailing != null) {
                trailing()
            } else {
                Icon(
                    imageVector = Icons.Outlined.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.outline
                )
            }
        }
    }
}
