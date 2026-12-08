package com.litetavern.app.data.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 酒馆预设表：导入 ST preset JSON 后的结构化存储。
 */
@Entity(tableName = "presets")
data class PresetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String = "",
    /** prompt_order 等整体配置原文 */
    val promptOrderJson: String = "",
    val createdAt: Long = 0,
)

/**
 * 预设条目表：逐条 prompt，启用位与注入深度对齐 ST 语义。
 */
@Entity(tableName = "preset_entries", indices = [Index("presetId")])
data class PresetEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val presetId: Long = 0,
    /** ST 条目 identifier */
    val identifier: String = "",
    val enabled: Boolean = true,
    /** system / user / assistant，空为跟随角色 */
    val role: String = "",
    val content: String = "",
    /** 注入位置：0 相对 1 绝对（深度注入） */
    val injectionPosition: Int = 0,
    val injectionDepth: Int = 4,
    val sortKey: Int = 0,
)
