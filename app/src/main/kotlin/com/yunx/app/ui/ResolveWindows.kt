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

package com.yunx.app.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.yunx.app.ui.viewmodel.ResolveUiState
import com.yunx.app.ui.viewmodel.ResolveViewModel

/** 窗口切换只替换界面。关闭时单独清理对应的协程和会话。 */
internal class ResolveWindows(private val saved: SavedStateHandle) : ViewModel() {
    var ids by mutableStateOf(saved.get<IntArray>("ids")?.toList() ?: listOf(1))
        private set
    var active by mutableStateOf(saved.get<Int>("active") ?: ids.first())
        private set
    private val stores = mutableMapOf<Int, ViewModelStore>()

    fun model(id: Int, factory: ViewModelProvider.Factory): ResolveViewModel {
        val store = stores.getOrPut(id) { ViewModelStore() }
        return ViewModelProvider(store, factory)[ResolveViewModel::class.java]
    }

    private val drafts = mutableStateMapOf<Int, String>()

    fun markDraft(id: Int, link: String, hasPassword: Boolean) {
        if (id !in ids) return
        // 预览只显示域名，避免暴露提取码或分享口令。
        if (link.isBlank() && !hasPassword) drafts.remove(id)
        else drafts[id] = previewHost(link)
    }

    fun draftHost(id: Int) = drafts[id]

    fun clearAll() {
        val old = ids
        add()
        ids = listOf(active)
        saved["ids"] = ids.toIntArray()
        pending.clear()
        drafts.clear()
        old.forEach { stores.remove(it)?.clear() }
    }

    val pending = mutableStateMapOf<Int, Pair<String, String?>>()

    // 外部分享、历史和收藏不能覆盖其他窗口的任务或结果。
    fun openLink(link: String, pwd: String?, factory: ViewModelProvider.Factory) {
        if (active in drafts || pending.containsKey(active) || model(active, factory).uiState != ResolveUiState.Idle) add()
        pending[active] = link to pwd
    }

    fun select(id: Int) {
        if (id !in ids) return
        active = id
        saved["active"] = id
    }

    fun add() {
        val id = (saved.get<Int>("last") ?: ids.last()) + 1
        saved["last"] = id
        ids = ids + id
        saved["ids"] = ids.toIntArray()
        select(id)
    }

    fun close(id: Int) {
        val index = ids.indexOf(id)
        if (index < 0 || ids.size == 1) return
        ids = ids - id
        saved["ids"] = ids.toIntArray()
        if (active == id) select(ids[index.coerceAtMost(ids.lastIndex)])
        pending.remove(id)
        drafts.remove(id)
        stores.remove(id)?.clear()
    }

    override fun onCleared() {
        stores.values.forEach { it.clear() }
        stores.clear()
    }
}

private val webHost = Regex("""https?://([a-z0-9.-]+)(?=[:/?#\s]|$)""", RegexOption.IGNORE_CASE)
internal fun previewHost(text: String): String =
    webHost.find(text)?.groupValues?.get(1)?.take(60).orEmpty()

@Composable
internal fun WindowCounter(count: Int, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.semantics { contentDescription = "管理解析窗口，共 $count 个" }) {
        Surface(
            shape = RoundedCornerShape(7.dp),
            border = BorderStroke(1.8.dp, LocalContentColor.current),
            color = androidx.compose.ui.graphics.Color.Transparent
        ) {
            Box(Modifier.sizeIn(minWidth = 25.dp, minHeight = 25.dp).padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center) {
                Text(count.toString(), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
internal fun ResolveOverview(
    windows: ResolveWindows,
    factory: ViewModelProvider.Factory,
    discard: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    var confirmClear by remember { mutableStateOf(false) }
    val visible = remember { MutableTransitionState(false).apply { targetState = true } }
    fun dismiss() { visible.targetState = false }
    LaunchedEffect(visible.isIdle, visible.currentState, visible.targetState) {
        if (visible.isIdle && !visible.currentState && !visible.targetState) onDismiss()
    }
    fun close(id: Int) {
        if (id !in windows.ids) return
        if (windows.ids.size == 1) windows.add()
        discard(id)
        windows.close(id)
    }
    Dialog(onDismissRequest = ::dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        AnimatedVisibility(
            visibleState = visible,
            enter = fadeIn(tween(155)) + scaleIn(tween(205), initialScale = .92f),
            exit = fadeOut(tween(125)) + scaleOut(tween(150), targetScale = .95f)
        ) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Column(Modifier.safeDrawingPadding().padding(horizontal = 14.dp)) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = ::dismiss) { Icon(Icons.Outlined.Close, "返回解析页") }
                        Text("解析窗口 · ${windows.ids.size}", Modifier.weight(1f),
                            style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = { confirmClear = true }) { Text("全部关闭") }
                    }
                    val grid = rememberLazyGridState(initialFirstVisibleItemIndex =
                        windows.ids.indexOf(windows.active).coerceAtLeast(0))
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        state = grid,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        contentPadding = PaddingValues(vertical = 12.dp)
                    ) {
                        items(windows.ids, key = { it }) { id ->
                            val model = remember(id) { windows.model(id, factory) }
                            WindowCard(id, windows.active == id, model.uiState, windows.draftHost(id),
                                onSelect = { windows.select(id); dismiss() },
                                onClose = { close(id) },
                                modifier = Modifier.animateItem(
                                    fadeInSpec = tween(130), placementSpec = tween(195), fadeOutSpec = tween(120)
                                ))
                        }
                    }
                    Button(
                        onClick = { if (visible.targetState) { windows.add(); dismiss() } },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp).heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Outlined.Add, null)
                        Spacer(Modifier.width(6.dp))
                        Text("新建窗口")
                    }
                }
            }
        }
        if (confirmClear) {
            AlertDialog(
                onDismissRequest = { confirmClear = false },
                title = { Text("关闭全部解析窗口？") },
                text = { Text("未完成的解析会停止，已保存的历史记录和下载任务会保留。") },
                confirmButton = {
                    TextButton(onClick = {
                        confirmClear = false
                        windows.ids.forEach(discard)
                        windows.clearAll()
                        dismiss()
                    }) { Text("全部关闭") }
                },
                dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("取消") } }
            )
        }
    }
}

@Composable
private fun WindowCard(
    id: Int, active: Boolean, state: ResolveUiState, host: String?,
    onSelect: () -> Unit, onClose: () -> Unit, modifier: Modifier
) {
    val colors = MaterialTheme.colorScheme
    val accent = if (state is ResolveUiState.Error) colors.error else colors.primary
    var drag by remember(id) { mutableFloatStateOf(0f) }
    var touching by remember(id) { mutableStateOf(false) }
    val offset = animateFloatAsState(drag, if (touching) snap() else tween(165), label = "windowSwipe")
    val close by rememberUpdatedState(onClose)
    val summary = when (state) {
        ResolveUiState.Idle -> if (host == null) "新窗口" else "待解析"
        ResolveUiState.Loading -> "解析中"
        is ResolveUiState.Detail -> "网盘 · ${state.files.size} 项"
        is ResolveUiState.Video -> "媒体 · ${state.result.medias.size} 项"
        is ResolveUiState.Error -> "解析失败"
    }
    val title = when (state) {
        is ResolveUiState.Detail -> state.session.title.ifBlank { "分享文件" }
        is ResolveUiState.Video -> state.result.title.ifBlank { state.result.platform.displayName }
        else -> host?.ifBlank { "分享链接" } ?: "粘贴链接开始解析"
    }
    Surface(
        onClick = onSelect,
        shape = RoundedCornerShape(22.dp),
        color = if (active) colors.primaryContainer else colors.surface,
        border = if (active) BorderStroke(2.dp, colors.primary) else null,
        shadowElevation = 2.dp,
        modifier = modifier.fillMaxWidth().graphicsLayer {
            translationY = offset.value
            alpha = (1f + offset.value / size.height.coerceAtLeast(1f)).coerceIn(.25f, 1f)
        }
    ) {
        Column(Modifier.heightIn(min = 188.dp)) {
            Row(Modifier.padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("窗口 $id", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, "关闭窗口 $id", Modifier.size(18.dp)) }
            }
            Column(Modifier.fillMaxWidth().pointerInput(id) {
                // 卡片内容上滑关闭，顶栏与间隙保留给网格滚动。
                val threshold = 58.dp.toPx()
                detectVerticalDragGestures(
                    onDragStart = { touching = true },
                    onDragCancel = { touching = false; drag = 0f },
                    onDragEnd = {
                        touching = false
                        if (drag <= -threshold) close() else drag = 0f
                    }
                ) { change, dy ->
                    change.consume()
                    drag = (drag + dy).coerceIn(-threshold * 2, 0f)
                }
            }.padding(start = 14.dp, end = 14.dp, bottom = 16.dp)) {
                Text(summary, color = accent, style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(8.dp))
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2,
                    minLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(12.dp))
                when (state) {
                    ResolveUiState.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    is ResolveUiState.Detail -> state.files.take(2).forEach {
                        Text(it.fname, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                    }
                    is ResolveUiState.Video -> Text(state.result.platform.displayName, style = MaterialTheme.typography.bodySmall)
                    else -> Text(if (active) "当前窗口" else "点击进入", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
