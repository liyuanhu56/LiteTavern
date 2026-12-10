package com.litetavern.app

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.widget.Toast
import android.os.Bundle
import android.os.IBinder
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.litetavern.app.core.CoreService
import com.litetavern.app.core.ICoreBridge
import com.litetavern.app.data.settings.ProviderSettings
import com.litetavern.app.ui.cards.CardsScreen
import com.litetavern.app.ui.cards.CardsViewModel
import com.litetavern.app.ui.cards.CardsViewModelFactory
import com.litetavern.app.ui.chat.ChatScreen
import com.litetavern.app.ui.chat.ChatViewModel
import com.litetavern.app.ui.chat.ChatViewModelFactory
import com.litetavern.app.ui.host.HostLogScreen
import com.litetavern.app.ui.host.HostTerminalScreen
import com.litetavern.app.ui.settings.SettingsScreen
import com.litetavern.app.ui.theme.LiteTavernTheme

/**
 * 根界面：底部四页导航（架构 / 聊天 / 卡片 / 设置）。
 *
 * - :core 进程绑定贯穿整个生命周期，导入经 AIDL 落到独立堆进程执行；
 * - 聊天与卡片页各持 Activity 级 ViewModel，切页不丢状态。
 */
class MainActivity : ComponentActivity() {

    /** :core 进程 AIDL 桥，连接成功后可用 */
    private var coreBridge: ICoreBridge? = null

    /** 连接与 ping 状态，驱动架构页文案 */
    private val coreStatus = mutableStateOf("正在连接 :core 进程…")

    /** 提供方配置：设置页与聊天 ViewModel 共享同一实例 */
    private val providerSettings by lazy { ProviderSettings(applicationContext) }

    private val chatViewModel: ChatViewModel by viewModels {
        ChatViewModelFactory(application, providerSettings)
    }

    private val cardsViewModel: CardsViewModel by viewModels {
        CardsViewModelFactory(application)
    }

    /** 当前底部导航页 */
    private val currentScreen = mutableStateOf(AppScreen.CHAT)

    /** M3：终端模式打开的卡 id，非空时整页切 WebView 宿主 */
    private val hostCardId = mutableStateOf<Long?>(null)

    /** 宿主日志查看页开关（架构页入口） */
    private val showLogs = mutableStateOf(false)

    /** M4：等待导入插件的目标卡 id（文件选择器回调时使用） */
    private var pendingScriptCardId: Long = -1L

    /** M4k5：等待确认删除的卡 id（弹窗确认后级联清终端数据） */
    private val pendingDeleteCardId = mutableStateOf<Long?>(null)

    /** 插件导入选择器：JSON 为主，兼容所有文件（部分文件管理器给不出 json mime） */
    private val scriptPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && pendingScriptCardId > 0) {
            cardsViewModel.importScriptFrom(uri, pendingScriptCardId)
        }
        pendingScriptCardId = -1L
    }

    /** 导入状态由 CardsViewModel 持有；这里只负责文件选择与桥接 */
    private val filePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) cardsViewModel.importFrom(uri) { path ->
            coreBridge?.importCard(path) ?: "core 进程未连接"
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            coreBridge = ICoreBridge.Stub.asInterface(service)
            coreStatus.value = ":core 进程已连接（独立堆）"
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            coreBridge = null
            coreStatus.value = ":core 进程断开"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        bindService(Intent(this, CoreService::class.java), connection, Context.BIND_AUTO_CREATE)
        setContent {
            LiteTavernTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    AppRoot()
                }
            }
        }
    }

    override fun onDestroy() {
        unbindService(connection)
        super.onDestroy()
    }

    /** 根骨架：底部导航 + 页面切换 */
    @Composable
    private fun AppRoot() {
        val current = currentScreen.value
        val scope = rememberCoroutineScope()
        // remember 包一层 MutableState，切页状态在重组间保持
        Scaffold(
            bottomBar = {
                NavigationBar {
                    for (screen in AppScreen.entries) {
                        NavigationBarItem(
                            selected = current == screen,
                            onClick = { currentScreen.value = screen },
                            icon = { Text(text = screen.icon) },
                            label = { Text(text = screen.label) },
                        )
                    }
                }
            }
        ) { padding ->
            Box(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize(),
            ) {
                if (showLogs.value) {
                    HostLogScreen(
                        text = cardsViewModel.hostLog,
                        onRefresh = { cardsViewModel.loadHostLog() },
                        onClear = { cardsViewModel.clearHostLog() },
                        onExport = { exportLog() },
                        onBack = { showLogs.value = false },
                    )
                    return@Box
                }
                val hostCard = hostCardId.value
                // 终端页参数（chatId/脚本）异步解析：composition 里禁止主线程查库，
                // 否则上一次终端的桥线程/ :core 写锁会让主线程无限等待（载入卡死根因）
                var hostParams by remember(hostCard) { mutableStateOf<Pair<Long, Pair<Long, List<Pair<String, String>>>>?>(null) }
                LaunchedEffect(hostCard) {
                    hostParams = hostCard?.let { card ->
                        val chatId = cardsViewModel.chatIdForCardSuspend(card)
                        val scripts = cardsViewModel.scriptSourcesSuspend(card)
                        card to (chatId to scripts)
                    }
                }
                if (hostCard != null && hostParams != null) {
                    val (chatId, scripts) = hostParams!!.second
                    HostTerminalScreen(
                        cardId = hostCard,
                        chatId = chatId,
                        scriptSources = scripts,
                        onBack = { hostCardId.value = null },
                        // 桥就绪后交给聊天页：终端注入按聊天落库，发请求时从这里读
                        onBridgeReady = { chatViewModel.attachInjectionBridge(it) },
                    )
                } else if (hostCard != null) {
                    // 参数解析中：占位空页，避免旧 WebView 残留
                } else {
                    when (current) {
                        AppScreen.HOME -> HomeScreen()
                        AppScreen.CHAT -> ChatScreen(
                            chatViewModel,
                            providerSettings.fontSp.value,
                            // 卡绑定终端入口：与聊天同卡同会话，注入/变量直接互通
                            onOpenTerminal = { cardId ->
                                hostCardId.value = cardId
                            },
                        )
                        AppScreen.CARDS -> CardsScreen(
                            viewModel = cardsViewModel,
                            onPickImport = { filePicker.launch(arrayOf("image/png", "image/jpeg")) },
                            onStartChat = { cardId ->
                                chatViewModel.startChatWithCard(cardId) { currentScreen.value = AppScreen.CHAT }
                            },
                            onImportScript = { cardId ->
                                pendingScriptCardId = cardId
                                scriptPicker.launch(arrayOf("application/json", "text/plain", "*/*"))
                            },
                            onDeleteCard = { cardId ->
                                pendingDeleteCardId.value = cardId
                            },
                        )
                        AppScreen.SETTINGS -> SettingsScreen(providerSettings)
                    }
                }

                // 删卡确认：级联清卡/世界书/脚本/会话/消息/变量与终端本地数据
                pendingDeleteCardId.value?.let { cardId ->
                    AlertDialog(
                        onDismissRequest = { pendingDeleteCardId.value = null },
                        title = { Text(text = "删除这张卡？") },
                        text = {
                            Text(
                                text = "会一并删除该卡的世界书、脚本、聊天记录、" +
                                    "会话变量与终端本地数据，不可恢复。",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                pendingDeleteCardId.value = null
                                scope.launch {
                                    cardsViewModel.deleteCardCascade(cardId)
                                }
                            }) {
                                Text(text = "删除", color = MaterialTheme.colorScheme.error)
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { pendingDeleteCardId.value = null }) {
                                Text(text = "取消")
                            }
                        },
                    )
                }
            }
        }
    }

    /** 架构页：双进程连通性自证 */
    @Composable
    private fun HomeScreen() {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(text = "LiteTavern", style = MaterialTheme.typography.headlineMedium)
            Text(text = "M4 · 酒馆助手宿主 + 脚本日志", style = MaterialTheme.typography.bodyMedium)
            // 点击后经 Binder 跨进程调用 core 进程，验证 AIDL 桥与独立进程存活
            Button(onClick = { pingCore() }) {
                Text(text = "ping :core 进程")
            }
            Text(text = coreStatus.value, style = MaterialTheme.typography.bodySmall)
            // 宿主日志：WebView 内脚本的日志/报错/API 调用都落盘在这里
            OutlinedButton(onClick = {
                cardsViewModel.loadHostLog()
                showLogs.value = true
            }) {
                Text(text = "宿主日志")
            }
        }
    }

    /** 导出宿主日志：走系统分享，可存到文件管理器或发给自己 */
    private fun exportLog() {
        val file = cardsViewModel.exportHostLog()
        if (file == null) {
            Toast.makeText(this, "暂无可导出的日志", Toast.LENGTH_SHORT).show()
            return
        }
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "LiteTavern 宿主日志")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, "导出日志"))
    }

    /** 跨进程 ping，结果写回 [coreStatus] */
    private fun pingCore() {
        val bridge = coreBridge
        coreStatus.value = if (bridge == null) {
            "core 未绑定"
        } else {
            runCatching { bridge.version() }.getOrElse { "ping 失败：${it.message}" }
        }
    }

    /** 底部导航目标 */
    private enum class AppScreen(val icon: String, val label: String) {
        HOME("🏗", "架构"),
        CHAT("💬", "聊天"),
        CARDS("🗂", "卡片"),
        SETTINGS("⚙️", "设置"),
    }
}
