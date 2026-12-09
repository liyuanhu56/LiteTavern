package com.litetavern.app.data.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateOf

/**
 * 提供方配置（M1 最简形态）：SharedPreferences 持久化，M5 升级为多供应商管理。
 */
class ProviderSettings(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("provider", Context.MODE_PRIVATE)

    /** API 根地址，不带尾斜杠 */
    var baseUrl: String
        get() = prefs.getString(KEY_BASE_URL, "https://api.deepseek.com") ?: ""
        set(value) = prefs.edit().putString(KEY_BASE_URL, value.trim().trimEnd('/')).apply()

    var apiKey: String
        get() = prefs.getString(KEY_API_KEY, "") ?: ""
        set(value) = prefs.edit().putString(KEY_API_KEY, value.trim()).apply()

    var model: String
        get() = prefs.getString(KEY_MODEL, "deepseek-chat") ?: ""
        set(value) = prefs.edit().putString(KEY_MODEL, value.trim()).apply()

    /** 固定系统提示词：整条消息序列的固定前缀，缓存友好设计的锚点 */
    var systemPrompt: String
        get() = prefs.getString(KEY_SYSTEM_PROMPT, "") ?: ""
        set(value) = prefs.edit().putString(KEY_SYSTEM_PROMPT, value.trim()).apply()

    /** 正文字号（sp），思考与辅助文字按 0.85 倍跟随 */
    val fontSp = mutableStateOf(prefs.getFloat(KEY_FONT_SP, 16f))

    /** 世界书绿灯关键词激活总开关：关 = 所有绿灯条目一律不进提示词（蓝灯常驻不受影响） */
    val greenActivationEnabled = mutableStateOf(prefs.getBoolean(KEY_GREEN_ACTIVATION, true))

    fun setGreenActivationEnabled(value: Boolean) {
        greenActivationEnabled.value = value
        prefs.edit().putBoolean(KEY_GREEN_ACTIVATION, value).apply()
    }

    fun setFontSp(value: Float) {
        fontSp.value = value
        prefs.edit().putFloat(KEY_FONT_SP, value).apply()
    }

    /** 三项齐备才允许发起聊天 */
    fun isConfigured(): Boolean = baseUrl.isNotBlank() && apiKey.isNotBlank() && model.isNotBlank()

    private companion object {
        const val KEY_BASE_URL = "base_url"
        const val KEY_API_KEY = "api_key"
        const val KEY_MODEL = "model"
        const val KEY_SYSTEM_PROMPT = "system_prompt"
        const val KEY_FONT_SP = "font_sp"
        const val KEY_GREEN_ACTIVATION = "green_activation"
    }
}
