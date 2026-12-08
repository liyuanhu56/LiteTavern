package com.litetavern.app.data.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 世界书条目向量表：端侧 bge 嵌入，向量以 BLOB 存储。
 *
 * 基准规模 707 条 × 512 维 float32 ≈ 1.4MB，全量常驻内存可行。
 */
@Entity(
    tableName = "entry_embeddings",
    indices = [Index(value = ["entryId"], unique = true), Index("cardId")],
)
data class EntryEmbeddingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val entryId: Long = 0,
    val cardId: Long = 0,
    /** 嵌入模型标识，如 bge-small-zh-v1.5-int8 */
    val model: String = "",
    /** 向量维度（512） */
    val dim: Int = 0,
    /** float32 小端字节序列 */
    val vector: ByteArray = ByteArray(0),
)
