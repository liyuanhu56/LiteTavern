package com.litetavern.app.ui.host

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * 宿主日志页：显示 WebView 内脚本的日志与报错（落盘文件尾部）。
 *
 * 用途是排障：脚本渲染不出界面时，这里能看到它调了哪些 TavernHelper API、
 * 抛了什么异常。支持刷新、清空、导出（走系统分享，可存到文件管理器或发给自己）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HostLogScreen(
    text: String,
    onRefresh: () -> Unit,
    onClear: () -> Unit,
    onExport: () -> Unit,
    onBack: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(text = "宿主日志") },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                }
            },
            actions = {
                TextButton(onClick = onRefresh) { Text(text = "刷新") }
                TextButton(onClick = onExport) { Text(text = "导出") }
                TextButton(onClick = onClear) { Text(text = "清空") }
            },
        )
        Text(
            text = if (text.isBlank()) "暂无日志。打开一次「终端」后再回来看。" else text,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
                .verticalScroll(rememberScrollState()),
        )
    }
}
