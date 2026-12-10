package com.litetavern.app.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.litetavern.app.data.db.entity.CardEntryEntity
import com.litetavern.app.data.db.entity.CardEntity
import com.litetavern.app.data.db.entity.CardRegexEntity
import com.litetavern.app.data.db.entity.CardScriptEntity
import kotlinx.coroutines.flow.Flow

/** 卡片与其附属资产的读写。 */
@Dao
interface CardDao {

    @Insert
    fun insertCard(card: CardEntity): Long

    @Query("UPDATE cards SET updatedAt = :time, avatarPath = :avatarPath WHERE id = :cardId")
    fun updateCardAssets(cardId: Long, avatarPath: String, time: Long)

    @Query("SELECT * FROM cards ORDER BY updatedAt DESC")
    fun observeCards(): Flow<List<CardEntity>>

    @Query("SELECT * FROM cards WHERE id = :cardId")
    fun cardById(cardId: Long): CardEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertEntries(entries: List<CardEntryEntity>)

    @Query("SELECT * FROM card_entries WHERE cardId = :cardId ORDER BY sortKey")
    fun entriesForCard(cardId: Long): List<CardEntryEntity>

    @Query("UPDATE card_entries SET enabled = :enabled WHERE id = :entryId")
    fun updateEntryEnabled(entryId: Long, enabled: Boolean)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertRegexes(items: List<CardRegexEntity>)

    @Query("SELECT * FROM card_regex WHERE cardId = :cardId ORDER BY sortKey")
    fun regexesForCard(cardId: Long): List<CardRegexEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertScripts(items: List<CardScriptEntity>)

    @Query("SELECT * FROM card_scripts WHERE cardId = :cardId ORDER BY sortKey")
    fun scriptsForCard(cardId: Long): List<CardScriptEntity>

    /** 脚本列表观察版：导入/开关/删除后界面自动刷新，重启后也能立刻读到库里的数据 */
    @Query("SELECT * FROM card_scripts WHERE cardId = :cardId ORDER BY sortKey")
    fun observeScripts(cardId: Long): kotlinx.coroutines.flow.Flow<List<CardScriptEntity>>

    // ---- M3：酒馆助手桥（WebView JavaBridge 线程同步调用） ----

    @Query("UPDATE card_entries SET content = :content, keys = :keys WHERE id = :entryId")
    fun updateEntryContentAndKeys(entryId: Long, content: String, keys: String)

    /** 三态覆盖位更新：0=跟随全局、1=强制开、2=强制关 */
    @Query("UPDATE card_entries SET overrideState = :override WHERE id = :entryId")
    fun updateEntryOverride(entryId: Long, override: Int)

    @Query("SELECT * FROM card_entries WHERE id = :entryId")
    fun entryById(entryId: Long): CardEntryEntity?

    @Query("UPDATE card_entries SET content = :content, enabled = :enabled WHERE id = :entryId")
    fun updateEntryContentAndEnabled(entryId: Long, content: String, enabled: Boolean)
    /** setLorebookEntries：一次写回条目全字段（插件按 uid 局部更新） */
    @Query(
        "UPDATE card_entries SET comment = :comment, content = :content, keys = :keys, " +
            "constant = :constant, enabled = :enabled, position = :position, depth = :depth, " +
            "sortKey = :sortKey WHERE id = :entryId"
    )
    fun updateEntryFull(
        entryId: Long,
        comment: String,
        content: String,
        keys: String,
        constant: Boolean,
        enabled: Boolean,
        position: Int,
        depth: Int,
        sortKey: Int,
    )

    /** 脚本启用位切换（终端只加载 enabled 的脚本） */
    @Query("UPDATE card_scripts SET enabled = :enabled WHERE id = :scriptId")
    fun updateScriptEnabled(scriptId: Long, enabled: Boolean)

    /** 删除脚本（连同落盘文件由调用方清理） */
    @Query("DELETE FROM card_scripts WHERE id = :scriptId")
    fun deleteScript(scriptId: Long)

    /** 删卡级联：卡行与其世界书/正则/脚本一并清（脚本文件由调用方删） */
    @Query("DELETE FROM cards WHERE id = :cardId")
    suspend fun deleteCard(cardId: Long)

    @Query("DELETE FROM card_entries WHERE cardId = :cardId")
    suspend fun deleteEntriesByCard(cardId: Long)

    @Query("DELETE FROM card_regex WHERE cardId = :cardId")
    suspend fun deleteRegexesByCard(cardId: Long)

    @Query("DELETE FROM card_scripts WHERE cardId = :cardId")
    suspend fun deleteScriptsByCard(cardId: Long)
}
