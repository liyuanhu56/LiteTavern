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
    onImportScript: (Long) -> Unit,
    onDeleteCard: (Long) -> Unit,
) {
    val cards by viewModel.cards.collectAsState()
    val cardScripts by viewModel.scripts.collectAsState()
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
                if (viewModel.scriptImportState.isNotBlank()) {
                    Text(
                        text = viewModel.scriptImportState,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
            }
        }
        for (card in cards) {
            item(key = card.id) {
                CardItem(
                    card = card,
                    expanded = viewModel.selectedCardId == card.id,
                    entries = viewModel.entries,
                    onToggleExpand = { viewModel.select(card.id) },
                    onEditEntry = { id, content, keys -> viewModel.updateEntry(id, content, keys) },
                    onOverrideEntry = { id, override -> viewModel.overrideEntry(id, override) },
                    onStartChat = { onStartChat(card.id) },
                    onImportScript = { onImportScript(card.id) },
                    onDeleteCard = { onDeleteCard(card.id) },
                    onOpenScripts = { viewModel.loadScripts(card.id) },
                    scripts = cardScripts,
                    onToggleScript = { id, on -> viewModel.toggleScript(id, on) },
                    onDeleteScript = { id, path -> viewModel.deleteScript(id, path) },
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
    onEditEntry: (Long, String, String) -> Unit,
    onOverrideEntry: (Long, Int) -> Unit,
    onStartChat: () -> Unit,
    onImportScript: () -> Unit,
    onDeleteCard: () -> Unit,
    onOpenScripts: () -> Unit,
    scripts: List<com.litetavern.app.data.db.entity.CardScriptEntity>,
    onToggleScript: (Long, Boolean) -> Unit,
    onDeleteScript: (Long, String) -> Unit,
) {
    var scriptsShown by remember { mutableStateOf(false) }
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
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // M4：导入酒馆助手脚本（.json 插件，如桃mini 自动开关世界书）
                TextButton(onClick = onImportScript) {
                    Text(text = "导入插件")
                }
                TextButton(onClick = {
                    scriptsShown = !scriptsShown
                    if (scriptsShown) onOpenScripts()
                }) {
                    Text(text = if (scriptsShown) "收起脚本" else "脚本管理${if (scripts.isNotEmpty()) " (${scripts.size})" else ""}")
                }
                // 删卡级联：卡/世界书/脚本/会话/消息/变量/终端本地数据一起清
                TextButton(onClick = onDeleteCard) {
                    Text(text = "删除卡片", color = MaterialTheme.colorScheme.error)
                }
            }
            // 脚本管理：启用位 + 删除
            if (scriptsShown) {
                if (scripts.isEmpty()) {
                    Text(
                        text = "这张卡还没有插件。点「导入插件」选酒馆助手 .json 脚本。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                for (script in scripts) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = script.name,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "${script.codeChars / 1024}KB",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Switch(
                            checked = script.enabled,
                            onCheckedChange = { onToggleScript(script.id, it) },
                        )
                        TextButton(onClick = { onDeleteScript(script.id, script.codePath) }) {
                            Text(text = "删", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
            // 世界书条目：三态徽章 + 点开编辑
            if (expanded) {
                for (entry in entries.take(200)) {
                    EntryRow(
                        entry = entry,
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
/** 列表徽章文案：把三态（含自动推导）折成开/关键词/关 */
private fun CardEntryEntity.modeLabel(): String = when {
    overrideState == 1 -> "开"
    overrideState == 2 -> "关键词"
    overrideState == 3 -> "关"
    !enabled -> "关"
    constant -> "开"
    else -> "关键词"
}

@Composable
private fun EntryRow(
    entry: CardEntryEntity,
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
        // 状态徽章：三态显示（点条目进详情切换，避免两态开关歧义）
        Text(
            text = entry.modeLabel(),
            style = MaterialTheme.typography.labelMedium,
            color = when (entry.modeLabel()) {
                "关" -> MaterialTheme.colorScheme.onSurfaceVariant
                "开" -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.tertiary
            },
            modifier = Modifier.clickable { showContent = true },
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
    // 0=自动（旧数据）：按灯色推导展示，蓝灯=开、绿灯=关键词
    var override by remember(entry.id) {
        mutableStateOf(
            when {
                entry.overrideState in 1..3 -> entry.overrideState
                !entry.enabled -> 3
                entry.constant -> 1
                else -> 2
            }
        )
    }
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
                // 三态：开（无条件注入）/ 关键词（命中才注入）/ 关（不发）
                Text(text = "生效方式", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        1 to "开",
                        2 to "关键词",
                        3 to "关",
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
                        1 -> "无条件注入提示词（进固定前缀，缓存稳定）"
                        2 -> "命中关键词才注入（沉到提示词尾段）"
                        else -> "完全不进提示词"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // 灯色默认：蓝灯=开、绿灯=关键词，不改就不用动
                Text(
                    text = if (entry.constant) {
                        "蓝灯默认就是「开」：无条件进前缀，不用设置"
                    } else {
                        "绿灯默认就是「关键词」：聊天里提到关键词才注入，不用设置"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                // 关键词：任何条目都可编辑（「关键词」模式靠它触发）
                OutlinedTextField(
                    value = keys,
                    onValueChange = { keys = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(text = "关键词（每行一个）") },
                    placeholder = { Text(text = "留空则永不激活") },
                    textStyle = MaterialTheme.typography.bodySmall,
                    minLines = 1,
                    maxLines = 4,
                )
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
