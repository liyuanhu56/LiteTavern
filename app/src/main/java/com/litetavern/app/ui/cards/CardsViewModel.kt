package com.litetavern.app.ui.cards

import android.app.Application
import android.content.Context
import android.net.Uri
import java.io.File
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.litetavern.app.data.db.AppDatabase
import com.litetavern.app.data.db.entity.CardEntryEntity
import com.litetavern.app.data.db.entity.CardEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 卡片页 ViewModel：卡列表观察、大卡导入（经 :core）、条目启停。
 */
class CardsViewModel(private val app: Application) : ViewModel() {

    private val db = AppDatabase.get(app)

    /** 全部卡片，界面自动刷新 */
    val cards = db.cardDao().observeCards()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** 导入状态行 */
    var importState by mutableStateOf("待导入")
        private set

    /** 当前展开世界书的卡 */
    var selectedCardId by mutableStateOf(-1L)
        private set

    /** 展开卡的世界书条目 */
    var entries by mutableStateOf<List<CardEntryEntity>>(emptyList())
        private set

    /** 展开/收起某张卡的世界书 */
    fun select(cardId: Long) {
        if (selectedCardId == cardId) {
            selectedCardId = -1L
            entries = emptyList()
            return
        }
        selectedCardId = cardId
        viewModelScope.launch(Dispatchers.IO) {
            entries = db.cardDao().entriesForCard(cardId)
        }
    }

    /** 切换条目启用位（绿灯沉底引擎只吃 enabled 条目） */
    fun toggleEntry(entryId: Long, enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            db.cardDao().updateEntryEnabled(entryId, enabled)
            if (selectedCardId > 0) entries = db.cardDao().entriesForCard(selectedCardId)
        }
    }

    /** 编辑条目正文与关键词（每行一个），保存后刷新展开列表（激活引擎读同一张表） */
    fun updateEntry(entryId: Long, content: String, keys: String) {
        viewModelScope.launch(Dispatchers.IO) {
            db.cardDao().updateEntryContentAndKeys(entryId, content, keys)
            if (selectedCardId > 0) entries = db.cardDao().entriesForCard(selectedCardId)
        }
    }

    /** 三态覆盖：0=跟随全局、1=强制开、2=强制关 */
    fun overrideEntry(entryId: Long, override: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            db.cardDao().updateEntryOverride(entryId, override)
            if (selectedCardId > 0) entries = db.cardDao().entriesForCard(selectedCardId)
        }
    }

    /**
     * 导入角色卡：复制到缓存 → 经 [bridge] 调 :core 导入 → 刷新列表。
     * [bridge] 由宿主提供（持有 AIDL 桥），整个过程在 IO 线程。
     */
    fun importFrom(uri: Uri, bridge: (String) -> String?) {
        viewModelScope.launch(Dispatchers.IO) {
            importState = "复制文件中…"
            val path = copyUriToCache(uri)
            if (path == null) {
                importState = "读取文件失败"
                return@launch
            }
            importState = "导入中…（大卡约需十几秒）"
            val result = bridge(path) ?: "core 进程未连接"
            importState = result
        }
    }

    /** 把 SAF Uri 拷进 cacheDir，返回文件路径 */
    private fun copyUriToCache(uri: Uri): String? = runCatching {
        val file = File(app.cacheDir, "card_import_${System.currentTimeMillis()}.png")
        app.contentResolver.openInputStream(uri)?.use { input ->
            file.outputStream().use { output -> input.copyTo(output) }
        } ?: return null
        file.absolutePath
    }.getOrNull()

    // ---------- M3：酒馆助手宿主支持 ----------

    /** 读某卡全部启用脚本（name -> codePath）：挂起版，IO 在协程里做（同上，禁主线程阻塞） */
    suspend fun scriptSourcesSuspend(cardId: Long): List<Pair<String, String>> = runCatching {
        withContext(Dispatchers.IO) {
            db.cardDao().scriptsForCard(cardId)
                .filter { it.enabled }
                .map { script -> script.name to script.codePath }
        }
    }.getOrDefault(emptyList())

    /** 脚本面板当前查看的卡 id */
    private val scriptCardId = mutableStateOf(-1L)

    /** 当前查看卡的脚本列表：Room Flow 驱动，导入/开关/删除/重启后自动同步 */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val scripts: kotlinx.coroutines.flow.StateFlow<List<com.litetavern.app.data.db.entity.CardScriptEntity>> =
        androidx.compose.runtime.snapshotFlow { scriptCardId.value }
            .flatMapLatest { id ->
                if (id <= 0) {
                    kotlinx.coroutines.flow.flowOf(emptyList())
                } else {
                    db.cardDao().observeScripts(id)
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** 切换脚本面板查看的卡（点开脚本管理时调用，保证重启后也能读到库） */
    fun loadScripts(cardId: Long) {
        scriptCardId.value = cardId
    }

    /** 切换脚本启用位 */
    fun toggleScript(scriptId: Long, enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            db.cardDao().updateScriptEnabled(scriptId, enabled)
        }
    }

    /** 删除脚本：先删表行，再删落盘文件（失败不阻塞） */
    fun deleteScript(scriptId: Long, codePath: String) {
        viewModelScope.launch(Dispatchers.IO) {
            db.cardDao().deleteScript(scriptId)
            runCatching { File(app.filesDir, codePath).delete() }
        }
    }

    // ---------- 宿主日志 ----------

    /** 宿主日志内容（WebView 脚本日志落盘文件的尾部） */
    var hostLog by mutableStateOf("")
        private set

    /** 重新读取宿主日志（最多 400 行） */
    fun loadHostLog() {
        viewModelScope.launch(Dispatchers.IO) {
            hostLog = runCatching {
                val f = File(app.filesDir, "logs/th_host.log")
                if (f.exists()) f.readLines().takeLast(400).joinToString("\n") else ""
            }.getOrDefault("")
        }
    }

    /** 清空宿主日志文件 */
    fun clearHostLog() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { File(app.filesDir, "logs/th_host.log").writeText("") }
            hostLog = ""
        }
    }

    /** 导出日志：拷到可分享目录并返回 File，供系统分享/保存 */
    fun exportHostLog(): File? = runCatching {
        val src = File(app.filesDir, "logs/th_host.log")
        if (!src.exists()) return@runCatching null
        val dir = File(app.filesDir, "export").apply { mkdirs() }
        val out = File(dir, "litetavern-host-log.txt")
        src.copyTo(out, overwrite = true)
        out
    }.getOrNull()

    /** 插件导入状态（卡片页展示一行结果） */
    var scriptImportState by mutableStateOf("")
        private set

    /**
     * 导入酒馆助手脚本 JSON（ST 的 character_book 插件格式或裸脚本数组）。
     *
     * 支持三种形态：
     * - 单个插件对象 {type, name, content, enabled, ...}（如桃mini 自动开关世界书）；
     * - 插件对象数组；
     * - {scripts:[...]} 包装。
     * 内容写 cards/{id}/scripts/{序号}.js，并登记 CardScriptEntity（终端按序加载）。
     */
    fun importScriptFrom(uri: Uri, cardId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            scriptImportState = "解析插件中…"
            val json = runCatching {
                app.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            }.getOrNull()
            if (json.isNullOrBlank()) {
                scriptImportState = "读取文件失败"
                return@launch
            }
            val items = parseScriptItems(json)
            if (items.isEmpty()) {
                scriptImportState = "不认识的插件格式"
                return@launch
            }
            val dir = File(app.filesDir, "cards/$cardId/scripts").apply { mkdirs() }
            val existing = db.cardDao().scriptsForCard(cardId)
            var next = (existing.maxOfOrNull { it.sortKey } ?: -1) + 1
            var index = existing.size
            val entities = mutableListOf<com.litetavern.app.data.db.entity.CardScriptEntity>()
            // 导入即启用：插件 JSON 里的 enabled 往往是导出时的关闭态（如桃mini 为 false），
            // 直接沿用会让插件静默不加载；是否生效由卡片页的脚本管理开关决定
            for ((name, content, _) in items) {
                if (content.isBlank()) continue
                val file = File(dir, "$index.js")
                file.writeText(content)
                entities += com.litetavern.app.data.db.entity.CardScriptEntity(
                    cardId = cardId,
                    name = name,
                    enabled = true,
                    codePath = file.relativeTo(app.filesDir).path,
                    codeSha256 = "",
                    codeChars = content.length.toLong(),
                    sortKey = next,
                )
                index += 1
                next += 1
            }
            if (entities.isEmpty()) {
                scriptImportState = "插件内容为空"
                return@launch
            }
            db.cardDao().insertScripts(entities)
            scriptImportState = "已导入 ${entities.size} 个插件：" + entities.joinToString("、") { it.name }
            scriptCardId.value = cardId
        }
    }

    /** 兼容多种插件 JSON 形态，抽出 (名字, 源码, 启用) */
    private fun parseScriptItems(json: String): List<Triple<String, String, Boolean>> = runCatching {
        val root = com.google.gson.JsonParser.parseString(json)
        val arr = when {
            root.isJsonArray -> root.asJsonArray
            root.isJsonObject && root.asJsonObject.has("scripts") ->
                root.asJsonObject.getAsJsonArray("scripts")
            root.isJsonObject -> com.google.gson.JsonArray().apply { add(root) }
            else -> com.google.gson.JsonArray()
        }
        arr.mapNotNull { el ->
            val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val raw = o.get("content")?.takeIf { it.isJsonPrimitive }?.asString
                ?: o.get("code")?.takeIf { it.isJsonPrimitive }?.asString
                ?: return@mapNotNull null
            val content = stripCodeFence(raw)
            val name = o.get("name")?.takeIf { it.isJsonPrimitive }?.asString ?: "未命名插件"
            val enabled = o.get("enabled")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: true
            Triple(name, content, enabled)
        }
    }.getOrDefault(emptyList())

    /**
     * 剥掉 Markdown 代码围栏：插件内容常见 ```javascript ... ``` 包裹，
     * 原样当 JS 加载会在围栏行报 Unexpected token '{'。
     */
    private fun stripCodeFence(code: String): String {
        val text = code.trim()
        if (!text.startsWith("```")) return code
        val body = text.substringAfter('\n', "")
        val end = body.lastIndexOf("```")
        return if (end >= 0) body.substring(0, end).trim() else body.trim()
    }

    /**
     * 该卡自己的会话 id（与聊天页共用同一条，不另起「终端会话」）。
     * 挂起版：UI 层必须在协程/LaunchedEffect 里调用，绝不能在 composition 里
     * runBlocking 查库——上一次终端的桥线程或 :core 写锁会让主线程无限等待，
     * 整个界面连同 WebView 一起冻死（M4k5 之前"第二次载入卡死"的根因）。
     */
    suspend fun chatIdForCardSuspend(cardId: Long): Long {
        val existing = db.chatDao().chatByCard(cardId)
        if (existing != null) return existing.id
        return db.chatDao().insertChat(
            com.litetavern.app.data.db.entity.ChatEntity(
                cardId = cardId,
                title = "会话",
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis(),
            )
        )
    }

    /**
     * 删除卡片：卡/世界书/正则/脚本/会话/消息/变量一次清干净，
     * 终端本地数据（th_ls_<cardId> 与各会话注入 th_inject/chat_<id>）同步卸载。
     * 返回被删卡的名称（UI 提示用），卡不存在返回 null。
     */
    suspend fun deleteCardCascade(cardId: Long): String? = withContext(Dispatchers.IO) {
        val card = db.cardDao().cardById(cardId) ?: return@withContext null
        val chatIds = db.chatDao().chatIdsByCard(cardId)
        if (chatIds.isNotEmpty()) {
            db.chatDao().deleteMessagesByChats(chatIds)
            db.chatDao().deleteVariablesByChats(chatIds)
            db.chatDao().deleteChatsByCard(cardId)
        }
        // 脚本正文落 filesDir/cards/<id>/scripts，表清完再删目录
        db.cardDao().deleteEntriesByCard(cardId)
        db.cardDao().deleteRegexesByCard(cardId)
        db.cardDao().deleteScriptsByCard(cardId)
        db.cardDao().deleteCard(cardId)
        runCatching { File(app.filesDir, "cards/$cardId").deleteRecursively() }
        runCatching {
            app.getSharedPreferences("th_ls_$cardId", Context.MODE_PRIVATE).edit().clear().commit()
            val inject = app.getSharedPreferences("th_inject", Context.MODE_PRIVATE)
            val editor = inject.edit()
            chatIds.forEach { editor.remove("chat_$it") }
            editor.apply()
        }
        card.name
    }
}

/** Compose 工厂 */
class CardsViewModelFactory(private val app: Application) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = CardsViewModel(app) as T
}
