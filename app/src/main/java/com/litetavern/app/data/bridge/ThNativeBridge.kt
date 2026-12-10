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

    /** 终端提示词注入：按聊天隔离，聊天页发请求时读取 */
    private val injections = TerminalInjectionStore(context)

    /** 页面 localStorage：按卡隔离，避免多卡终端共用一套主题/状态缓存串台 */
    private val pageStorage get() = context.getSharedPreferences("th_ls_$cardId", Context.MODE_PRIVATE)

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

    /** getWorldbook：本卡全部条目（带 name，终端按 name 查图鉴条目） */
    @JavascriptInterface
    fun getWorldbook(): String = runCatching {
        val bookName = db.cardDao().cardById(cardId)?.name ?: "世界书"
        val arr = JsonArray()
        db.cardDao().entriesForCard(cardId).forEach { e ->
            arr.add(
                JsonObject().apply {
                    addProperty("uid", e.id)
                    addProperty("name", e.comment)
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
        JsonObject().apply {
            addProperty("name", bookName)
            add("entries", arr)
        }.toString()
    }.getOrDefault("{\"name\":\"\",\"entries\":[]}")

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

    // ---- getLorebookEntries / setLorebookEntries（桃mini 绿灯插件依赖） ----

    /** 本卡世界书名（单书模型：卡名即书名） */
    @JavascriptInterface
    fun getWorldbookNames(): String = runCatching {
        val name = db.cardDao().cardById(cardId)?.name ?: "世界书"
        JsonArray().apply { add(name) }.toString()
    }.getOrDefault("[]")

    /** 角色绑定世界书：primary=本卡世界书，additional 空 */
    @JavascriptInterface
    fun getCharWorldbookNames(): String = runCatching {
        val name = db.cardDao().cardById(cardId)?.name ?: "世界书"
        JsonObject().apply {
            addProperty("primary", name)
            add("additional", JsonArray())
        }.toString()
    }.getOrDefault("{}")

    /**
     * getLorebookEntries：按 JSR 的 LorebookEntry 形态返回全量条目。
     * 名字不匹配也返回本卡条目（单书模型，插件传任何名字都能工作）。
     */
    @JavascriptInterface
    fun getLorebookEntries(name: String?): String = runCatching {
        val arr = JsonArray()
        db.cardDao().entriesForCard(cardId).forEachIndexed { index, e ->
            arr.add(
                JsonObject().apply {
                    addProperty("uid", e.id)
                    addProperty("display_index", index)
                    addProperty("comment", e.comment)
                    addProperty("name", e.comment)
                    addProperty("enabled", entryModeOn(e))
                    addProperty("type", if (e.constant) "constant" else "selective")
                    addProperty("position", positionName(e.position))
                    addProperty("depth", e.depth)
                    addProperty("order", e.sortKey)
                    addProperty("probability", 100)
                    addProperty("content", e.content)
                    add("keys", keysArray(e.keys))
                    add("key", keysArray(e.keys))
                    add("keysecondary", keysArray(e.secondaryKeys))
                    add("keys_secondary", keysArray(e.secondaryKeys))
                    addProperty("logic", "and_any")
                    add("filter", JsonArray())
                    add("filters", JsonArray())
                    addProperty("scan_depth", "same_as_global")
                    addProperty("case_sensitive", "same_as_global")
                    addProperty("match_whole_words", "same_as_global")
                    addProperty("use_group_scoring", "same_as_global")
                    addProperty("exclude_recursion", false)
                    addProperty("prevent_recursion", false)
                    addProperty("delay_until_recursion", false)
                    addProperty("group", "")
                    addProperty("group_prioritized", false)
                    addProperty("group_weight", 100)
                    addProperty("sticky", 0)
                    addProperty("cooldown", 0)
                    addProperty("delay", 0)
                }
            )
        }
        arr.toString()
    }.getOrDefault("[]")

    /**
     * setLorebookEntries：按 uid 局部更新（_.merge 语义——只写传了的字段）。
     * 支持 enabled / comment / content / keys / type / position / depth / order。
     */
    @JavascriptInterface
    fun setLorebookEntries(name: String?, json: String): String = runCatching {
        val list = gson.fromJson(json, Array<EntryPatch>::class.java) ?: return@runCatching err("参数解析失败")
        var hit = 0
        for (patch in list) {
            val uid = patch.uid ?: continue
            val e = db.cardDao().entryById(uid) ?: continue
            if (e.cardId != cardId) continue
            val enabled = patch.enabled ?: entryModeOn(e)
            val keys = patch.keys?.joinToString("\n") ?: e.keys
            val content = patch.content ?: e.content
            val constant = when (patch.type) {
                "constant" -> true
                "selective", "vectorized" -> false
                else -> e.constant
            }
            val position = patch.position?.let { positionCode(it) } ?: e.position
            db.cardDao().updateEntryFull(
                entryId = uid,
                comment = patch.comment ?: e.comment,
                content = content,
                keys = keys,
                constant = constant,
                enabled = enabled,
                position = position,
                depth = patch.depth ?: e.depth,
                sortKey = patch.order ?: e.sortKey,
            )
            hit++
        }
        // 按 JSR 语义回传更新后的全量条目
        getLorebookEntries(name)
    }.getOrDefault(err("世界书更新失败"))

    /** 条目当前是否生效（三态 3=关；自动态看 enabled） */
    private fun entryModeOn(e: com.litetavern.app.data.db.entity.CardEntryEntity): Boolean = when (e.overrideState) {
        1, 2 -> true
        3 -> false
        else -> e.enabled
    }

    /** ST 数值位置 → JSR 字符串位置 */
    private fun positionName(position: Int): String = when (position) {
        0 -> "before_character_definition"
        1 -> "after_character_definition"
        2 -> "before_example_messages"
        3 -> "after_example_messages"
        else -> "at_depth_as_system"
    }

    /** JSR 字符串位置 → ST 数值位置 */
    private fun positionCode(name: String): Int = when (name) {
        "before_character_definition" -> 0
        "after_character_definition" -> 1
        "before_example_messages" -> 2
        "after_example_messages" -> 3
        else -> 4
    }

    /** 换行分隔关键词 → JSON 数组 */
    private fun keysArray(keys: String): JsonArray = JsonArray().apply {
        keys.split("\n").map { it.trim() }.filter { it.isNotEmpty() }.forEach { add(it) }
    }

    // ---------- ST 上下文适配（堕天终端按 SillyTavern 页面写，需要 getContext()） ----------

    /** 本卡世界书名列表（单书模型：卡名即书名） */
    private fun worldNamesJson(): JsonArray = runCatching {
        val name = db.cardDao().cardById(cardId)?.name ?: "世界书"
        JsonArray().apply { add(name) }
    }.getOrDefault(JsonArray())

    /**
     * ST 事件常量（event_types.js 全量名）。
     * 堕天终端启动时读 eventTypes.MESSAGE_SENT / MESSAGE_RECEIVED / MESSAGE_SWIPED 等，
     * 缺键会让事件监听逐个变成 undefined，界面静默不联动。
     */
    private fun eventTypesJson(): JsonObject = JsonObject().apply {
        addProperty("GENERATION_STARTED", "generation_started")
        addProperty("GENERATION_STOPPED", "generation_stopped")
        addProperty("GENERATION_ENDED", "generation_ended")
        addProperty("GENERATION_AFTER_COMMANDS", "generation_after_commands")
        addProperty("MESSAGE_SENT", "message_sent")
        addProperty("MESSAGE_RECEIVED", "message_received")
        addProperty("MESSAGE_UPDATED", "message_updated")
        addProperty("MESSAGE_DELETED", "message_deleted")
        addProperty("MESSAGE_SWIPED", "message_swiped")
        addProperty("MESSAGE_SWIPE_DELETED", "message_swipe_deleted")
        addProperty("CHARACTER_MESSAGE_RENDERED", "character_message_rendered")
        addProperty("CHAT_CHANGED", "chat_id_changed")
        addProperty("CHAT_COMPLETION_SETTINGS_READY", "chat_completion_settings_ready")
        addProperty("WORLDINFO_UPDATED", "world_info_updated")
    }

    /**
     * SillyTavern.getContext() 的数据源：会话 id、消息楼层、角色卡与用户名。
     * 只提供终端实际读取的字段，其余给安全默认值。
     */
    @JavascriptInterface
    fun getTavernContext(): String = runCatching {
        val card = db.cardDao().cardById(cardId)
        val messages = runBlockingSupport { db.chatDao().messagesOnce(chatId) }
        val chatArr = JsonArray()
        messages.forEach { m ->
            chatArr.add(
                JsonObject().apply {
                    addProperty("name", if (m.role == "user") "User" else (card?.name ?: "Char"))
                    addProperty("is_user", m.role == "user")
                    addProperty("is_system", m.role == "system")
                    addProperty("mes", m.content)
                    addProperty("send_date", m.createdAt)
                    add("extra", JsonObject())
                    add("variables", JsonArray().apply { add(JsonObject()) })
                    addProperty("swipe_id", 0)
                    add("swipes", JsonArray().apply { add(m.content) })
                }
            )
        }
        // ST 的 characters 是数组（下标即 characterId）；终端 n2() 里 for..of 直接遍历，
        // 做成对象会抛 "object is not iterable"，必须保持数组形态
        val chars = JsonArray()
        if (card != null) {
            chars.add(
                JsonObject().apply {
                    addProperty("name", card.name)
                    addProperty("avatar", "none")
                    addProperty("description", card.description)
                    addProperty("personality", card.personality)
                    addProperty("scenario", card.scenario)
                    addProperty("first_mes", card.firstMes)
                    addProperty("mes_example", "")
                    add("data", JsonObject().apply {
                        addProperty("name", card.name)
                        addProperty("description", card.description)
                        addProperty("personality", card.personality)
                        addProperty("scenario", card.scenario)
                        addProperty("first_mes", card.firstMes)
                        addProperty("mes_example", "")
                        addProperty("world", "")
                        add("extensions", JsonObject())
                    })
                }
            )
        }
        JsonObject().apply {
            addProperty("chatId", chatId.toString())
            add("chat", chatArr)
            add("characters", chars)
            addProperty("characterId", 0)
            addProperty("name1", "User")
            addProperty("name2", card?.name ?: "Char")
            addProperty("chatMetadata", "{}")
            addProperty("extensionSettings", "{}")
            add("accountStorage", JsonObject())
            add("world_names", worldNamesJson())
            addProperty("maxContext", 64000)
            // 事件常量：终端启动即读 eventTypes.MESSAGE_SENT 等，缺失会在引导处抛 TypeError
            add("eventTypes", eventTypesJson())
        }.toString()
    }.getOrDefault("{}")

    // ---------- 全局日志（宿主脚本日志落盘，App 内可查） ----------

    /** 日志文件上限：超出后只保留尾部，避免长跑无限增长 */
    private val logFile: File get() = File(context.filesDir, "logs/th_host.log")

    /**
     * 脚本日志落盘：一行一条（带时间戳），供「宿主日志」页查看。
     * 由 th_host.html 的 log() 统一调用，JS 侧异常也会经此进来。
     */
    @JavascriptInterface
    fun log(entry: String) {
        runCatching {
            val dir = logFile.parentFile ?: return@runCatching
            if (!dir.exists()) dir.mkdirs()
            val line = java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.US)
                .format(java.util.Date()) + "  " + entry + "\n"
            logFile.appendText(line)
            // 超过 256KB 截掉前半，保留最近内容
            if (logFile.length() > 256 * 1024) {
                val text = logFile.readText()
                logFile.writeText(text.substring(text.length - 200 * 1024))
            }
        }
    }

    /** 读取日志尾部（最多 400 行），供 App 内展示 */
    @JavascriptInterface
    fun readLog(): String = runCatching {
        if (!logFile.exists()) return@runCatching ""
        logFile.readLines().takeLast(400).joinToString("\n")
    }.getOrDefault("")

    /** 清空日志文件 */
    @JavascriptInterface
    fun clearLog(): String = runCatching {
        logFile.writeText("")
        OK
    }.getOrDefault(err("清空失败"))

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

    // ---------- 终端提示词注入（injectPrompts：按聊天落库，聊天页发请求时读取） ----------

    /**
     * 注入提示词：同 id 覆盖、新 id 追加（对齐酒馆助手聚合语义）。
     * 入参单条或数组；返回当前注入总数。
     */
    @JavascriptInterface
    fun injectPrompts(json: String): String = runCatching {
        val items = mutableListOf<TerminalInjection>()
        val trimmed = json.trim()
        if (trimmed.startsWith("[")) {
            val arr = org.json.JSONArray(trimmed)
            for (i in 0 until arr.length()) TerminalInjection.fromJson(arr.getJSONObject(i))?.let(items::add)
        } else {
            TerminalInjection.fromJson(org.json.JSONObject(trimmed))?.let(items::add)
        }
        if (items.isNotEmpty()) injections.upsert(chatId, items)
        injections.list(chatId).size.toString()
    }.getOrDefault("0")

    /** 按 id 移除注入；入参单 id、数组或空（清空） */
    @JavascriptInterface
    fun uninjectPrompts(idsJson: String): String = runCatching {
        val ids = mutableListOf<String>()
        val trimmed = idsJson.trim()
        when {
            trimmed.isEmpty() -> injections.remove(chatId, emptyList())
            trimmed.startsWith("[") -> {
                val arr = org.json.JSONArray(trimmed)
                for (i in 0 until arr.length()) {
                    val el = arr.get(i)
                    when (el) {
                        is String -> ids.add(el)
                        is org.json.JSONObject -> el.optString("id").takeIf { it.isNotBlank() }?.let(ids::add)
                    }
                }
            }
            trimmed.startsWith("{") -> {
                org.json.JSONObject(trimmed).optString("id").takeIf { it.isNotBlank() }?.let(ids::add)
            }
            else -> ids.add(trimmed)
        }
        injections.remove(chatId, ids)
        injections.list(chatId).size.toString()
    }.getOrDefault("0")

    /** 聊天页读取当前会话的注入（Kotlin 侧调用，不进 JS 桥面） */
    fun injectionsForChat(): List<TerminalInjection> = injections.list(chatId)

    // ---------- 页面 localStorage（按卡隔离：th_ls_{cardId}，杜绝多卡终端串台） ----------

    @JavascriptInterface
    fun lsGetItem(key: String): String = runCatching { pageStorage.getString(key, "") ?: "" }.getOrDefault("")

    @JavascriptInterface
    fun lsSetItem(key: String, value: String): String = runCatching {
        pageStorage.edit().putString(key, value).apply()
        OK
    }.getOrDefault(err("localStorage 写入失败"))

    @JavascriptInterface
    fun lsRemoveItem(key: String): String = runCatching {
        pageStorage.edit().remove(key).apply()
        OK
    }.getOrDefault(err("localStorage 删除失败"))

    /** 页面启动时按前缀回填（对齐 localStorage 的持久语义） */
    @JavascriptInterface
    fun lsDump(): String = runCatching {
        val o = JsonObject()
        pageStorage.all?.forEach { (k, v) -> if (v is String) o.addProperty(k, v) }
        o.toString()
    }.getOrDefault("{}")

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

    /** setLorebookEntries 参数（局部更新，字段可空） */
    private data class EntryPatch(
        val uid: Long? = null,
        val enabled: Boolean? = null,
        val comment: String? = null,
        val content: String? = null,
        val keys: List<String>? = null,
        val type: String? = null,
        val position: String? = null,
        val depth: Int? = null,
        val order: Int? = null,
    )

    /** updateWorldbookWith 参数 */
    private data class WorldPatch(
        val uid: Long? = null,
        val content: String? = null,
        val disable: Boolean? = null,
    )
}
