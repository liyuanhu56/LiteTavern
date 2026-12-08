package com.litetavern.app.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.litetavern.app.data.db.entity.EntryEmbeddingEntity

/** 向量检索投影：只取条目 id 与向量本体，避免整实体回填。 */
data class EntryVector(
    val entryId: Long = 0,
    val vector: ByteArray = ByteArray(0),
)

/** 条目向量读写：写入走 :core 批处理，检索走主进程。 */
@Dao
interface EmbeddingDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertAll(items: List<EntryEmbeddingEntity>)

    @Query("SELECT vector FROM entry_embeddings WHERE entryId = :entryId LIMIT 1")
    fun vectorForEntry(entryId: Long): ByteArray?

    @Query("SELECT entryId, vector FROM entry_embeddings WHERE cardId = :cardId")
    fun vectorsForCard(cardId: Long): List<EntryVector>

    @Query("SELECT COUNT(*) FROM entry_embeddings WHERE cardId = :cardId")
    fun countForCard(cardId: Long): Int
}
