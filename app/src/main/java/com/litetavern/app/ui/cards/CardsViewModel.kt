package com.litetavern.app.ui.cards

import android.app.Application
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

    /** 读某卡全部启用脚本（name -> codePath），供终端页按路径经 URL 拦截流式加载 */
    fun scriptSourcesOf(cardId: Long): List<Pair<String, String>> = runCatching {
        db.cardDao().scriptsForCard(cardId)
            .filter { it.enabled }
            .map { script -> script.name to script.codePath }
    }.getOrDefault(emptyList())

    /** 该卡最新会话 id；无会话就地开一个（终端脚本需要楼层上下文）。本地快查询，允许阻塞 */
    fun chatIdForCard(cardId: Long): Long = kotlinx.coroutines.runBlocking {
        val existing = db.chatDao().chatByCard(cardId)
        if (existing != null) return@runBlocking existing.id
        db.chatDao().insertChat(
            com.litetavern.app.data.db.entity.ChatEntity(
                cardId = cardId,
                title = "终端会话",
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis(),
            )
        )
    }
}

/** Compose 工厂 */
class CardsViewModelFactory(private val app: Application) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = CardsViewModel(app) as T
}
