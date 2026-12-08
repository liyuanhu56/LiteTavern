package com.litetavern.app.core

import android.app.Service
import android.content.Intent
import android.os.IBinder

/**
 * :core 服务进程入口。
 *
 * - 清单中以 android:process=":core" 声明，独立堆内存；
 * - 大卡导入（14MB PNG → 10.7MB JSON 流式解析）与向量批处理都在本进程执行，
 *   内存峰值不会波及主进程；本进程 OOM 只损失单次导入任务。
 */
class CoreService : Service() {

    private val binder = object : ICoreBridge.Stub() {
        override fun version(): String = "LiteTavern core v0.1（:core 进程运行中）"

        override fun importCard(path: String?): String =
            "importCard 尚未实现（M2 大卡导入管线接入）"
    }

    override fun onBind(intent: Intent?): IBinder = binder
}
