package com.litetavern.app.ui.cards

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.litetavern.app.data.db.entity.CardEntryEntity
import com.litetavern.app.data.db.entity.CardEntity

/**
 * 卡片页（M2）：大卡导入入口 + 卡列表 + 世界书图鉴浏览（启停 + 内容查看）。
 */
@Composable
fun CardsScreen(
    viewModel: CardsViewModel,
    onPickImport: () -> Unit,
    onStartChat: (Long) -> Unit,
    onOpenHost: (Long) -> Unit,
) {
    val cards by viewModel.cards.collectAsState()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "import") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text = "角色卡", style = MaterialTheme.typography.headlineSmall)
                Button(onClick = onPickImport) {
                    Text(text = "导入角色卡 PNG（支持十几 MB 大卡）")
                }
                Text(
                    text = viewModel.importState,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        for (card in cards) {
            item(key = card.id) {
                CardItem(
                    card = card,
                    expanded = viewModel.selectedCardId == card.id,
                    entries = viewModel.entries,
                    onToggleExpand = { viewModel.select(card.id) },
                    onToggleEntry = { id, enabled -> viewModel.toggleEntry(id, enabled) },
                    onEditEntry = { id, content, keys -> viewModel.updateEntry(id, content, keys) },
                    onOverrideEntry = { id, override -> viewModel.overrideEntry(id, override) },
                    onStartChat = { onStartChat(card.id) },
                    onOpenHost = { onOpenHost(card.id) },
                )
            }
        }
        if (cards.isEmpty()) {
            item(key = "empty") {
                Text(
                    text = "还没有卡片。导入堕天特区 V1.7.png 试试大卡管线。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 卡片卡片：名称 + 展开世界书 + 用卡开聊 + 酒馆助手终端 */
@Composable
private fun CardItem(
    card: CardEntity,
    expanded: Boolean,
    entries: List<CardEntryEntity>,
    onToggleExpand: () -> Unit,
    onToggleEntry: (Long, Boolean) -> Unit,
    onEditEntry: (Long, String, String) -> Unit,
    onOverrideEntry: (Long, Int) -> Unit,
    onStartChat: () -> Unit,
    onOpenHost: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(text = card.name, style = MaterialTheme.typography.titleMedium)
            Text(
                text = "${card.spec} ${card.specVersion} · 世界书 ${if (expanded) entries.size else "点开查看"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onToggleExpand) {
                    Text(text = if (expanded) "收起世界书" else "世界书图鉴")
                }
                TextButton(onClick = onStartChat) {
                    Text(text = "用这张卡聊天")
                }
                // M3：酒馆助手宿主（卡内脚本跑在 WebView 沙箱）
                TextButton(onClick = onOpenHost) {
                    Text(text = "终端")
                }
            }
            // 世界书条目：启停开关 + 点开看正文
            if (expanded) {
                for (entry in entries.take(200)) {
                    EntryRow(
                        entry = entry,
                        onToggle = onToggleEntry,
                        onEdit = onEditEntry,
                        onOverride = onOverrideEntry,
                    )
                }
                if (entries.size > 200) {
                    Text(
                        text = "共 ${entries.size} 条，仅展示前 200 条",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** 条目行：灯色标记 + 名称 + 启停开关；点击弹出正文 */
@Composable
private fun EntryRow(
    entry: CardEntryEntity,
    onToggle: (Long, Boolean) -> Unit,
    onEdit: (Long, String, String) -> Unit,
    onOverride: (Long, Int) -> Unit,
) {
    var showContent by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = if (entry.constant) "蓝" else "绿",
            style = MaterialTheme.typography.labelSmall,
            color = if (entry.constant) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
        )
        Text(
            text = entry.comment.ifBlank { "(未命名)" },
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .clickable { showContent = true },
        )
        Switch(
            checked = entry.enabled,
            onCheckedChange = { checked -> onToggle(entry.id, checked) },
        )
    }
    if (showContent) {
        EntryDialog(entry = entry, onDismiss = { showContent = false }, onEdit = onEdit, onOverride = onOverride)
    }
}

/** 条目编辑弹窗：三态（全局/强制开/强制关）+ 关键词（换行分隔）+ 正文 */
@Composable
private fun EntryDialog(
    entry: CardEntryEntity,
    onDismiss: () -> Unit,
    onEdit: (Long, String, String) -> Unit,
    onOverride: (Long, Int) -> Unit,
) {
    var content by remember(entry.id) { mutableStateOf(entry.content) }
    var keys by remember(entry.id) { mutableStateOf(entry.keys) }
    var override by remember(entry.id) { mutableStateOf(entry.overrideState) }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                onOverride(entry.id, override)
                onEdit(entry.id, content, keys)
                onDismiss()
            }) { Text(text = "保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(text = "取消") }
        },
        title = {
            Text(
                text = (if (entry.constant) "蓝灯 · " else "绿灯 · ") + entry.comment.ifBlank { "(未命名)" },
                style = MaterialTheme.typography.titleSmall,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // 三态覆盖：全局默认（受设置页总开关与开关位）/ 强制开 / 强制关
                Text(text = "启用状态", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        0 to "全局默认",
                        1 to "强制开",
                        2 to "强制关",
                    ).forEach { (state, label) ->
                        FilterChip(
                            selected = override == state,
                            onClick = { override = state },
                            label = { Text(text = label) },
                        )
                    }
                }
                Text(
                    text = when (override) {
                        1 -> "无条件进提示词" + if (entry.constant) "（蓝灯常驻前缀）" else "（绿灯按关键词激活）"
                        2 -> "完全不进提示词"
                        else -> "跟随全局设置（详情页总开关与条目开关）"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!entry.constant) {
                    // 绿灯关键词：一行一个，命中任一即激活（大小写不敏感）
                    OutlinedTextField(
                        value = keys,
                        onValueChange = { keys = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(text = "关键词（每行一个）") },
                        textStyle = MaterialTheme.typography.bodySmall,
                        minLines = 1,
                        maxLines = 4,
                    )
                } else {
                    Text(
                        text = "常驻条目：无条件进前缀，不走关键词",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 240.dp),
                    label = { Text(text = "正文") },
                    textStyle = MaterialTheme.typography.bodySmall,
                )
            }
        },
    )
}
