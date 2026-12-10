package com.litetavern.app.ui.host

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * 酒馆助手终端页：全屏 WebView 宿主 + 顶部返回。
 *
 * 脚本源码从 filesDir 读取（CardScriptEntity.codePath），
 * 加载失败/无脚本时仍打开宿主页（console 面板可见 API 挂载情况）。
 * onBridgeReady 回传本页桥实例：聊天页据此读取终端注入（按聊天隔离）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HostTerminalScreen(
    cardId: Long,
    chatId: Long,
    scriptSources: List<Pair<String, String>>,
    onBack: () -> Unit,
    onBridgeReady: (com.litetavern.app.data.bridge.ThNativeBridge) -> Unit = {},
) {
    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(text = "酒馆助手终端 · 卡 $cardId") },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                }
            },
        )
        ThHostWebView(
            cardId = cardId,
            chatId = chatId,
            scriptSources = scriptSources,
            modifier = Modifier.fillMaxWidth().weight(1f),
            onBridgeReady = onBridgeReady,
        )
    }
}
