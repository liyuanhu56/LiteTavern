package com.litetavern.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.litetavern.app.data.settings.ProviderSettings

/**
 * API 设置页（M1 最简）：地址 / 密钥 / 模型三项，保存即生效。
 */
@Composable
fun SettingsScreen(settings: ProviderSettings) {
    val baseUrl = remember { mutableStateOf(settings.baseUrl) }
    val apiKey = remember { mutableStateOf(settings.apiKey) }
    val model = remember { mutableStateOf(settings.model) }
    val saved = remember { mutableStateOf(false) }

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
        OutlinedTextField(
            value = model.value,
            onValueChange = { model.value = it; saved.value = false },
            label = { Text(text = "模型（如 deepseek-chat）") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = {
                settings.baseUrl = baseUrl.value
                settings.apiKey = apiKey.value
                settings.model = model.value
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
