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

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.yunx.app.R
import com.yunx.app.data.download.DownloadPlatform
import com.yunx.app.data.prefs.SettingsRepository
import com.yunx.app.ui.items.drivePlatformLogoRes

private val threadOptions = listOf(1, 2, 4, 8, 16, 32, 64, 128, 256, 512)

/** 按平台下载线程数设置项 */
private data class ThreadPlatform(val platform: String, @StringRes val label: Int)

/** 下载线程「通用」总开关入口：未单独设置的平台跟随它（与重构版一致） */
private val genericThreadPlatform =
    ThreadPlatform(DownloadPlatform.GENERIC, R.string.dialog_threads_generic)

private val threadPlatforms = listOf(
    ThreadPlatform(DownloadPlatform.QUARK, R.string.platform_quark),
    ThreadPlatform(DownloadPlatform.UC, R.string.platform_uc),
    ThreadPlatform(DownloadPlatform.XUNLEI, R.string.platform_xunlei),
    ThreadPlatform(DownloadPlatform.BAIDU, R.string.platform_baidu),
    ThreadPlatform(DownloadPlatform.C139, R.string.platform_c139),
    ThreadPlatform(DownloadPlatform.PAN123, R.string.platform_pan123),
    ThreadPlatform(DownloadPlatform.PAN115, R.string.platform_pan115),
    ThreadPlatform(DownloadPlatform.GUANGYA, R.string.platform_guangya),
    ThreadPlatform(DownloadPlatform.ILANZOU, R.string.platform_ilanzou),
    ThreadPlatform(DownloadPlatform.LANZOU, R.string.platform_lanzou),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadThreadsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val settings = remember(context) { SettingsRepository(context) }
    var editing by remember { mutableStateOf<ThreadPlatform?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    val counts = remember(revision) {
        (threadPlatforms + genericThreadPlatform).associate {
            it.platform to settings.downloadThreadsFor(it.platform)
        }
    }
    BackHandler(enabled = editing == null, onBack = onBack)
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.settings_download_threads)) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.thread_back))
                }
            }
        )
    }) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                    ThreadRow(genericThreadPlatform, counts.getValue(DownloadPlatform.GENERIC),
                        stringResource(R.string.dialog_threads_generic_desc)) { editing = genericThreadPlatform }
                }
            }
            item { SectionLabel(stringResource(R.string.thread_platforms)) }
            item {
                Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column {
                        threadPlatforms.forEachIndexed { index, entry ->
                            if (index > 0) HorizontalDivider(Modifier.padding(start = 56.dp))
                            val hint = when {
                                entry.platform == DownloadPlatform.XUNLEI -> R.string.dialog_threads_xunlei_hint
                                settings.hasCustomDownloadThreads(entry.platform) -> R.string.dialog_threads_custom
                                else -> R.string.dialog_threads_following
                            }
                            ThreadRow(entry, counts.getValue(entry.platform), stringResource(hint)) { editing = entry }
                        }
                    }
                }
            }
            item { Text(stringResource(R.string.dialog_threads_hint), style = MaterialTheme.typography.bodySmall) }
        }
    }
    editing?.let { entry ->
        val platform = entry.platform
        val custom = settings.hasCustomDownloadThreads(platform)
        val current = counts.getValue(platform)
        val generic = platform == DownloadPlatform.GENERIC
        fun choose(value: Int?) {
            if (value == null) settings.clearCustomDownloadThreads(platform)
            else settings.setDownloadThreads(platform, value)
            revision++
            editing = null
        }
        ModalBottomSheet(
            onDismissRequest = { editing = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            Text(stringResource(entry.label), modifier = Modifier.padding(horizontal = 24.dp),
                style = MaterialTheme.typography.titleLarge)
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
                if (!generic) item {
                    ThreadChoice(stringResource(R.string.dialog_threads_follow_generic, settings.downloadThreads), !custom) {
                        choose(null)
                    }
                }
                items(threadOptions) { value ->
                    ThreadChoice(stringResource(R.string.dialog_threads_count, value), (generic || custom) && current == value) {
                        choose(value)
                    }
                }
            }
        }
    }
}

@Composable
private fun ThreadRow(entry: ThreadPlatform, count: Int, hint: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val logo = drivePlatformLogoRes(entry.platform)
        if (logo != null) Image(painterResource(logo), null, Modifier.size(26.dp))
        else Icon(Icons.Outlined.Tune, null, Modifier.size(26.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(entry.label), style = MaterialTheme.typography.titleMedium)
            Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(stringResource(R.string.dialog_threads_count, count), color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun ThreadChoice(label: String, chosen: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        if (chosen) Icon(Icons.Outlined.Check, stringResource(R.string.thread_selected),
            tint = MaterialTheme.colorScheme.primary)
    }
}
