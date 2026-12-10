package com.litetavern.app.data.bridge

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 终端提示词注入的单条形态（对齐酒馆助手 injectPrompts 的入参）。
 *
 * position=in_chat 时 depth 从聊天末尾起算，0 表示贴着最新消息；
 * role 决定以什么身份进请求（system / user）。
 */
data class TerminalInjection(
    val id: String,
    val position: String = "in_chat",
    val depth: Int = 0,
    val role: String = "system",
    val shouldScan: Boolean = false,
    val content: String = "",
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("position", position)
        put("depth", depth)
        put("role", role)
        put("should_scan", shouldScan)
        put("content", content)
    }

    companion object {
        fun fromJson(o: JSONObject): TerminalInjection? {
            val id = o.optString("id").takeIf { it.isNotBlank() } ?: return null
            val content = o.optString("content")
            return TerminalInjection(
                id = id,
                position = o.optString("position", "in_chat"),
                depth = o.optInt("depth", 0),
                role = o.optString("role", "system"),
                shouldScan = o.optBoolean("should_scan", false),
                content = content,
            )
        }
    }
}

/**
 * 终端提示词注入存储：按聊天隔离，串不了台。
 *
 * - 键为 chat_{chatId}，每张卡每个会话各一份；
 * - 由终端宿主的 injectPrompts/uninjectPrompts 写入，聊天发请求时读取拼装；
 * - 与 Room 解耦：注入是易变的运行期状态，SharedPreferences 足够且避免迁移。
 */
class TerminalInjectionStore(context: Context) {

    private val prefs = context.getSharedPreferences("th_inject", Context.MODE_PRIVATE)

    /** 当前聊天的全部注入，按写入顺序 */
    fun list(chatId: Long): List<TerminalInjection> {
        val raw = prefs.getString(key(chatId), null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { TerminalInjection.fromJson(arr.getJSONObject(it)) }
        }.getOrDefault(emptyList())
    }

    /** 合并写入：同 id 覆盖，新 id 追加到末尾 */
    fun upsert(chatId: Long, items: List<TerminalInjection>) {
        if (items.isEmpty()) return
        val current = list(chatId).associateByTo(LinkedHashMap()) { it.id }
        items.forEach { current[it.id] = it }
        save(chatId, current.values.toList())
    }

    /** 按 id 移除；ids 为空表示清空当前聊天的全部注入 */
    fun remove(chatId: Long, ids: List<String>) {
        if (ids.isEmpty()) {
            prefs.edit().remove(key(chatId)).apply()
            return
        }
        val kept = list(chatId).filterNot { it.id in ids }
        save(chatId, kept)
    }

    private fun save(chatId: Long, items: List<TerminalInjection>) {
        val arr = JSONArray()
        items.forEach { arr.put(it.toJson()) }
        prefs.edit().putString(key(chatId), arr.toString()).apply()
    }

    private fun key(chatId: Long): String = "chat_$chatId"
}