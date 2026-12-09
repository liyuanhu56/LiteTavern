package com.litetavern.app.ui.cards

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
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
                    EntryRow(entry = entry, onToggle = onToggleEntry)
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
private fun EntryRow(entry: CardEntryEntity, onToggle: (Long, Boolean) -> Unit) {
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
        AlertDialog(
            onDismissRequest = { showContent = false },
            confirmButton = {
                TextButton(onClick = { showContent = false }) { Text(text = "关闭") }
            },
            title = { Text(text = entry.comment.ifBlank { "(未命名)" }) },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = entry.content,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                    )
                }
            },
        )
    }
}
