package com.litetavern.app

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.IBinder
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Scaffold
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.litetavern.app.core.CoreService
import com.litetavern.app.core.ICoreBridge
import com.litetavern.app.data.settings.ProviderSettings
import com.litetavern.app.ui.chat.ChatScreen
import com.litetavern.app.ui.chat.ChatViewModel
import com.litetavern.app.ui.chat.ChatViewModelFactory
import com.litetavern.app.ui.settings.SettingsScreen
import com.litetavern.app.ui.theme.LiteTavernTheme

/**
 * 根界面：底部三页导航（架构自证 / 聊天 / 设置）。
 *
 * - :core 进程绑定贯穿整个生命周期，架构页可随时自证双进程连通；
 * - 聊天页由 Activity 级 ViewModel 承载，切页不丢流式状态。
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
        var current by remember { mutableStateOf(AppScreen.CHAT) }
        Scaffold(
            bottomBar = {
                NavigationBar {
                    for (screen in AppScreen.entries) {
                        NavigationBarItem(
                            selected = current == screen,
                            onClick = { current = screen },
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
                when (current) {
                    AppScreen.HOME -> HomeScreen()
                    AppScreen.CHAT -> ChatScreen(chatViewModel, providerSettings.fontSp.value)
                    AppScreen.SETTINGS -> SettingsScreen(providerSettings)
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
            Text(text = "M1 · 直连 API 流式聊天 + 思考分离", style = MaterialTheme.typography.bodyMedium)
            // 点击后经 Binder 跨进程调用 core 进程，验证 AIDL 桥与独立进程存活
            Button(onClick = { pingCore() }) {
                Text(text = "ping :core 进程")
            }
            Text(text = coreStatus.value, style = MaterialTheme.typography.bodySmall)
        }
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
        SETTINGS("⚙️", "设置"),
    }
}
