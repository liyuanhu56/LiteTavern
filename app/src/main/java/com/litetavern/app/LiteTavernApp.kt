package com.litetavern.app

import android.app.Application

/**
 * 应用入口。
 *
 * - largeHeap 在清单中开启，主进程仍保持轻量；
 * - 重内存工作一律交给 :core 进程（见 [com.litetavern.app.core.CoreService]）。
 */
class LiteTavernApp : Application()
