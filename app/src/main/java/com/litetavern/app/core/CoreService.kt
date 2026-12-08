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
        override fun version(): String = "LiteTavern core v0.2（:core 进程运行中）"

        override fun importCard(path: String?): String {
            val target = path ?: return "路径为空"
            // Binder 线程同步执行；大卡十几秒属正常，调用方在 IO 线程等待
            return runCatching { CardImporter.import(applicationContext, target) }
                .getOrElse { "导入失败：${it.message}" }
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder
}
