package com.litetavern.app.data.bridge

import android.content.Context
import android.webkit.JavascriptInterface
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.litetavern.app.data.db.AppDatabase
import com.litetavern.app.data.db.entity.MessageEntity
import java.io.File

/**
 * 酒馆助手兼容桥（第一批 API，按 V1.7 实测面 clean-room 复刻语义）。
 *
 * 运行在 WebView 的 JavaBridge 线程（非主线程），Room 同步查询合法；
 * JS 侧由 host.html 的 shim 包装成 Promise 风格的 TavernHelper API。
 *
 * 数据通道（真实实现）：变量 / 消息 / 世界书 / 脚本启停；
 * 生成通道（generate 等）M3 为占位，返回空串并在日志面板说明。
 */
class ThNativeBridge(
    private val context: Context,
    private val chatId: Long,
    private val cardId: Long,
) {

    private val gson = Gson()
    private val db = AppDatabase.get(context)

    // ---------- 变量（MVU 双轨共享存储：chat_variables 根指针一行整树） ----------

    /** 读整棵变量树（含 stat_data 等根键） */
    @JavascriptInterface
    fun getVariables(): String = runCatching {
        db.variableDao().variablesForChat(chatId)
            .firstOrNull { it.path == VariablesStore.ROOT_PATH }
            ?.value
            ?: "{}"
    }.getOrDefault("{}")

    /** insertOrAssignVariables：对象键递归合并，标量整体替换 */
    @JavascriptInterface
    fun insertOrAssignVariables(json: String): String = runCatching {
        val src = VariablesStore.parseOrNull(json) ?: return@runCatching err("变量 JSON 非对象")
        val root = VariablesStore.parseOrNull(getVariables()) ?: JsonObject()
        VariablesStore.mergeDeep(root, src)
        saveRoot(root)
        OK
    }.getOrDefault(err("变量写入失败"))

    /** replaceVariables：整树替换 */
    @JavascriptInterface
    fun replaceVariables(json: String): String = runCatching {
        val src = VariablesStore.parseOrNull(json) ?: return@runCatching err("变量 JSON 非对象")
        saveRoot(src)
        OK
    }.getOrDefault(err("变量替换失败"))

    /** deleteVariable：按指针摘除节点 */
    @JavascriptInterface
    fun deleteVariable(pointer: String): String = runCatching {
        val root = VariablesStore.parseOrNull(getVariables()) ?: JsonObject()
        VariablesStore.removeAtPointer(root, pointer)
        saveRoot(root)
        OK
    }.getOrDefault(err("变量删除失败"))

    /** 变量树写回根指针行；变更事件由 JS 侧 shim 发出 */
    private fun saveRoot(root: JsonObject) {
        val dao = db.variableDao()
        dao.variablesForChat(chatId).firstOrNull { it.path == VariablesStore.ROOT_PATH }?.let {
            dao.upsert(it.copy(value = root.toString(), updatedAt = System.currentTimeMillis()))
        } ?: dao.upsert(
            com.litetavern.app.data.db.entity.ChatVariableEntity(
                chatId = chatId,
                path = VariablesStore.ROOT_PATH,
                value = root.toString(),
                updatedAt = System.currentTimeMillis(),
            )
        )
    }

    // ---------- 消息 ----------

    /** getChatMessages：返回 [{messageId, role, content, reasoning, is_user}] */
    @JavascriptInterface
    fun getChatMessages(): String = runCatching {
        val rows = runBlockingSupport { db.chatDao().messagesOnce(chatId) }
        val arr = JsonArray()
        rows.forEach { row -> arr.add(messageJson(row)) }
        arr.toString()
    }.getOrDefault("[]")

    /** setChatMessages：[{messageId, content}] 批量改正文 */
    @JavascriptInterface
    fun setChatMessages(json: String): String = runCatching {
        val list = gson.fromJson(json, Array<MsgPatch>::class.java) ?: return@runCatching err("参数解析失败")
        var hit = 0
        for (patch in list) {
            val targetId = patch.messageId ?: continue
            val row = db.chatDao().messageById(targetId) ?: continue
            if (row.chatId != chatId) continue
            db.chatDao().updateMessageContent(targetId, patch.content ?: continue)
            hit++
        }
        OK
    }.getOrDefault(err("消息更新失败"))

    /** createChatMessages：[{role, content}] 追加落库，返回新 messageId 数组 */
    @JavascriptInterface
    fun createChatMessages(json: String): String = runCatching {
        val list = gson.fromJson(json, Array<MsgCreate>::class.java) ?: return@runCatching err("参数解析失败")
        val ids = JsonArray()
        for (m in list) {
            val role = when (m.role) {
                0, "user" -> "user"
                else -> "assistant"
            }
            val id = db.chatDao().insertMessageSync(
                MessageEntity(
                    chatId = chatId,
                    role = role,
                    content = m.content ?: "",
                    createdAt = System.currentTimeMillis(),
                )
            )
            ids.add(id)
        }
        ids.toString()
    }.getOrDefault("[]")

    /** getCurrentMessageId：最新一条消息 id，无消息返回 -1 */
    @JavascriptInterface
    fun getCurrentMessageId(): Long = db.chatDao().lastMessage(chatId)?.id ?: -1L

    // ---------- 世界书 ----------

    /** getWorldbook：本卡全部条目 [{uid, comment, content, keys, constant, enabled, position, depth}] */
    @JavascriptInterface
    fun getWorldbook(): String = runCatching {
        val arr = JsonArray()
        db.cardDao().entriesForCard(cardId).forEach { e ->
            arr.add(
                JsonObject().apply {
                    addProperty("uid", e.id)
                    addProperty("comment", e.comment)
                    addProperty("content", e.content)
                    addProperty("keys", e.keys)
                    addProperty("secondary_keys", e.secondaryKeys)
                    addProperty("constant", e.constant)
                    addProperty("disable", !e.enabled)
                    addProperty("position", e.position)
                    addProperty("depth", e.depth)
                    addProperty("order", e.sortKey)
                }
            )
        }
        arr.toString()
    }.getOrDefault("[]")

    /** updateWorldbookWith：按 uid 更新 content 与 enable（启用位落库） */
    @JavascriptInterface
    fun updateWorldbookWith(json: String): String = runCatching {
        val list = gson.fromJson(json, Array<WorldPatch>::class.java) ?: return@runCatching err("参数解析失败")
        var hit = 0
        for (p in list) {
            val e = db.cardDao().entryById(p.uid ?: continue) ?: continue
            if (e.cardId != cardId) continue
            db.cardDao().updateEntryContentAndEnabled(
                p.uid,
                p.content ?: e.content,
                p.disable?.not() ?: e.enabled,
            )
            hit++
        }
        OK
    }.getOrDefault(err("世界书更新失败"))

    // ---------- 宏 / 设置 / 生成占位 ----------

    /** substitudeMacros：{{user}}/{{char}} + JS 侧注册宏由 shim 先行处理，这里兜底替换用户/角色名 */
    @JavascriptInterface
    fun substitudeMacros(text: String): String {
        val card = db.cardDao().cardById(cardId) ?: return text
        return text.replace("{{user}}", "User").replace("{{char}}", card.name)
    }

    /** saveSettings：脚本私有设置落盘（filesDir/cards/{id}/scripts/settings.json） */
    @JavascriptInterface
    fun saveSettings(json: String): String = runCatching {
        File(scriptDir(), "settings.json").writeText(json)
        OK
    }.getOrDefault(err("设置保存失败"))

    /** 读脚本设置，无则返回传入默认值 */
    @JavascriptInterface
    fun loadSettings(defaultJson: String): String {
        val f = File(scriptDir(), "settings.json")
        return if (f.exists()) f.readText() else defaultJson
    }

    /** generate / generateRaw / triggerSlash：M3 占位（不接主路生成，防递归生成风暴） */
    @JavascriptInterface
    fun generateStub(api: String): String = err("$api 尚未接入宿主生成通道（M3 占位）")

    /** getScriptButtons：M3 返回空数组（按钮注入 M4） */
    @JavascriptInterface
    fun getScriptButtons(): String = "[]"

    private fun scriptDir(): File = File(context.filesDir, "cards/$cardId/scripts")

    private fun messageJson(row: MessageEntity): JsonObject = JsonObject().apply {
        addProperty("messageId", row.id)
        addProperty("role", if (row.role == "user") 0 else 1)
        addProperty("is_user", row.role == "user")
        addProperty("content", row.content)
        addProperty("reasoning", row.reasoning)
        addProperty("timestamp", row.createdAt)
    }

    private fun err(message: String): String = gson.toJson(mapOf("error" to message))
    private val OK: String get() = gson.toJson(mapOf("ok" to true))

    /** 桥线程阻塞执行 suspend 查询（runBlocking 只在此后台线程使用，绝不进主线程） */
    private fun <T> runBlockingSupport(block: suspend () -> T): T =
        kotlinx.coroutines.runBlocking { block() }

    /** setChatMessages 参数 */
    private data class MsgPatch(val messageId: Long? = null, val content: String? = null)

    /** createChatMessages 参数 */
    private data class MsgCreate(val role: Any? = null, val content: String? = null)

    /** updateWorldbookWith 参数 */
    private data class WorldPatch(
        val uid: Long? = null,
        val content: String? = null,
        val disable: Boolean? = null,
    )
}
