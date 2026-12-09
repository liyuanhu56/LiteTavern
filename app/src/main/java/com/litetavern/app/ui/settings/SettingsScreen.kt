package com.litetavern.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.litetavern.app.data.llm.SseChatClient
import com.litetavern.app.data.settings.ProviderSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * API 设置页：地址 / 密钥 / 模型（可在线获取）/ 系统提示词 / 字号，保存即生效。
 */
@Composable
fun SettingsScreen(settings: ProviderSettings) {
    val baseUrl = remember { mutableStateOf(settings.baseUrl) }
    val apiKey = remember { mutableStateOf(settings.apiKey) }
    val model = remember { mutableStateOf(settings.model) }
    val systemPrompt = remember { mutableStateOf(settings.systemPrompt) }
    val saved = remember { mutableStateOf(false) }

    // 模型在线获取：结果挂在下拉菜单上，点击即回填
    val client = remember { SseChatClient() }
    val scope = rememberCoroutineScope()
    val modelList = remember { mutableStateOf<List<String>>(emptyList()) }
    val menuOpen = remember { mutableStateOf(false) }
    val fetchMsg = remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(text = "API 设置", style = MaterialTheme.typography.headlineSmall)
        OutlinedTextField(
            value = baseUrl.value,
            onValueChange = { baseUrl.value = it; saved.value = false },
            label = { Text(text = "API 地址（如 https://api.deepseek.com）") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = apiKey.value,
            onValueChange = { apiKey.value = it; saved.value = false },
            label = { Text(text = "API 密钥") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        // 模型输入 + 在线获取下拉：菜单展开时点选即回填
        Box {
            OutlinedTextField(
                value = model.value,
                onValueChange = { model.value = it; saved.value = false },
                label = { Text(text = "模型") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            DropdownMenu(
                expanded = menuOpen.value,
                onDismissRequest = { menuOpen.value = false },
            ) {
                for (m in modelList.value) {
                    DropdownMenuItem(
                        text = { Text(text = m) },
                        onClick = {
                            model.value = m
                            menuOpen.value = false
                        },
                    )
                }
            }
        }
        TextButton(
            onClick = {
                scope.launch(Dispatchers.IO) {
                    val result = runCatching { client.listModels(baseUrl.value, apiKey.value) }
                    withContext(Dispatchers.Main) {
                        result.onSuccess { models ->
                            modelList.value = models
                            menuOpen.value = models.isNotEmpty()
                            fetchMsg.value = if (models.isEmpty()) "接口未返回模型" else "获取到 ${models.size} 个模型，点击输入框选择"
                        }.onFailure { e ->
                            fetchMsg.value = "获取失败：${e.message}"
                        }
                    }
                }
            },
        ) {
            Text(text = "获取模型列表")
        }
        if (fetchMsg.value.isNotEmpty()) {
            Text(
                text = fetchMsg.value,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        OutlinedTextField(
            value = systemPrompt.value,
            onValueChange = { systemPrompt.value = it; saved.value = false },
            label = { Text(text = "系统提示词（固定前缀，缓存友好）") },
            minLines = 2,
            maxLines = 6,
            modifier = Modifier.fillMaxWidth(),
        )
        // 字号：连续滑杆，实时生效并持久化
        Text(
            text = "正文字号 ${settings.fontSp.value.roundToInt()}sp",
            style = MaterialTheme.typography.labelMedium,
        )
        Slider(
            value = settings.fontSp.value,
            onValueChange = { settings.setFontSp(it) },
            valueRange = 12f..28f,
        )
        // 世界书绿灯总开关：关掉后所有关键词条目一律不进提示词（蓝灯常驻不受影响）
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = "世界书关键词激活", style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = "总开关：关掉后绿灯条目一律不发（蓝灯常驻照发）",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = settings.greenActivationEnabled.value,
                onCheckedChange = { settings.setGreenActivationEnabled(it) },
            )
        }
        Button(
            onClick = {
                settings.baseUrl = baseUrl.value
                settings.apiKey = apiKey.value
                settings.model = model.value
                settings.systemPrompt = systemPrompt.value
                saved.value = true
            },
        ) {
            Text(text = "保存")
        }
        if (saved.value) {
            Text(
                text = "已保存",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
