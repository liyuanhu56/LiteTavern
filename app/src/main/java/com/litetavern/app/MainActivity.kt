package com.litetavern.app

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.IBinder
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.litetavern.app.core.CoreService
import com.litetavern.app.core.ICoreBridge
import com.litetavern.app.ui.theme.LiteTavernTheme

/**
 * M0 主界面：验证双进程骨架。
 *
 * - 绑定 :core 进程的 [CoreService]，通过 AIDL 往返一次调用；
 * - 聊天、导入等业务在后续里程碑接入，本页只承担架构自证。
 */
class MainActivity : ComponentActivity() {

    /** :core 进程 AIDL 桥，连接成功后可用 */
    private var coreBridge: ICoreBridge? = null

    /** 连接与 ping 状态，直接驱动界面重绘 */
    private val coreStatus = mutableStateOf("正在连接 :core 进程…")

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
                    M0Screen()
                }
            }
        }
    }

    override fun onDestroy() {
        unbindService(connection)
        super.onDestroy()
    }

    /** M0 状态页：架构说明 + core 进程 ping 按钮 */
    @Composable
    private fun M0Screen() {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(text = "LiteTavern", style = MaterialTheme.typography.headlineMedium)
            Text(text = "M0 双进程骨架 · 点按钮验证 :core 进程连通性", style = MaterialTheme.typography.bodyMedium)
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
}
