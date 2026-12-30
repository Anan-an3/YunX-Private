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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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

    private val drafts = mutableSetOf<Int>()

    fun markDraft(id: Int, present: Boolean) {
        if (present && id in ids) drafts.add(id) else drafts.remove(id)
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

@Composable
internal fun ResolveWindowBar(
    windows: ResolveWindows,
    factory: ViewModelProvider.Factory,
    onClose: (Int) -> Unit
) {
    val list = rememberLazyListState()
    val selected = windows.active
    var confirmClose by remember(selected) { mutableStateOf(false) }
    LaunchedEffect(selected) {
        list.scrollToItem(windows.ids.indexOf(selected))
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LazyRow(
            state = list,
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(windows.ids, key = { it }) { id ->
                val state = windows.model(id, factory).uiState
                val label = when (state) {
                    ResolveUiState.Idle -> "窗口 $id"
                    ResolveUiState.Loading -> "$id · 解析中"
                    is ResolveUiState.Error -> "$id · 解析失败"
                    is ResolveUiState.Detail -> "$id · " + state.session.title.ifBlank { "网盘" }
                    is ResolveUiState.Video -> "$id · " + state.result.title.ifBlank { "视频" }
                }
                FilterChip(
                    selected = id == selected,
                    onClick = { windows.select(id) },
                    label = {
                        Text(label, Modifier.widthIn(max = 136.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    leadingIcon = if (state == ResolveUiState.Loading) {
                        { CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp) }
                    } else null
                )
            }
        }
        IconButton(onClick = windows::add) {
            Icon(Icons.Outlined.Add, contentDescription = "新建解析窗口")
        }
        if (windows.ids.size > 1) {
            IconButton(onClick = { confirmClose = true }) {
                Icon(Icons.Outlined.Close, contentDescription = "关闭当前解析窗口")
            }
        }
    }
    if (confirmClose) {
        AlertDialog(
            onDismissRequest = { confirmClose = false },
            title = { Text("关闭窗口 $selected？") },
            text = { Text("此窗口的输入和结果将被清除，正在进行的解析将停止。其他窗口不受影响。") },
            confirmButton = {
                TextButton(onClick = { confirmClose = false; onClose(selected) }) { Text("关闭") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClose = false }) { Text("取消") }
            }
        )
    }
}
