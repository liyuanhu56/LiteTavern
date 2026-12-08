package com.litetavern.app.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.litetavern.app.data.db.entity.ChatEntity
import com.litetavern.app.data.db.entity.ChatVariableEntity
import com.litetavern.app.data.db.entity.MessageEntity
import kotlinx.coroutines.flow.Flow

/** 会话与消息的读写。 */
@Dao
interface ChatDao {

    @Insert
    fun insertChat(chat: ChatEntity): Long

    @Query("SELECT * FROM chats ORDER BY updatedAt DESC LIMIT 1")
    suspend fun latestChat(): ChatEntity?

    @Query("SELECT * FROM chats WHERE id = :chatId")
    suspend fun chatById(chatId: Long): ChatEntity?

    @Query("SELECT * FROM chats WHERE cardId = :cardId ORDER BY updatedAt DESC LIMIT 1")
    suspend fun chatByCard(cardId: Long): ChatEntity?

    @Insert
    fun insertMessage(message: MessageEntity): Long

    @Query("SELECT * FROM messages WHERE chatId = :chatId ORDER BY createdAt")
    fun observeMessages(chatId: Long): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE chatId = :chatId ORDER BY createdAt")
    suspend fun messagesOnce(chatId: Long): List<MessageEntity>
}

/** 会话级 MVU 变量读写。 */
@Dao
interface VariableDao {

    @Query("SELECT * FROM chat_variables WHERE chatId = :chatId")
    fun variablesForChat(chatId: Long): List<ChatVariableEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsert(variable: ChatVariableEntity)

    @Query("DELETE FROM chat_variables WHERE chatId = :chatId")
    fun clearForChat(chatId: Long)
}
