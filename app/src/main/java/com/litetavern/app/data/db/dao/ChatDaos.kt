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

    /** 删卡级联：查该卡全部会话 id（先查后逐表删，messages/chat_variables 按会话清） */
    @Query("SELECT id FROM chats WHERE cardId = :cardId")
    suspend fun chatIdsByCard(cardId: Long): List<Long>

    @Query("DELETE FROM chats WHERE cardId = :cardId")
    suspend fun deleteChatsByCard(cardId: Long)

    @Query("DELETE FROM messages WHERE chatId IN (:chatIds)")
    suspend fun deleteMessagesByChats(chatIds: List<Long>)

    @Query("DELETE FROM chat_variables WHERE chatId IN (:chatIds)")
    suspend fun deleteVariablesByChats(chatIds: List<Long>)

    @Insert
    fun insertMessage(message: MessageEntity): Long

    @Query("SELECT * FROM messages WHERE chatId = :chatId ORDER BY createdAt")
    fun observeMessages(chatId: Long): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE chatId = :chatId ORDER BY createdAt")
    suspend fun messagesOnce(chatId: Long): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE chatId = :chatId ORDER BY createdAt DESC LIMIT 1")
    fun lastMessage(chatId: Long): MessageEntity?

    @Query("SELECT * FROM messages WHERE id = :id")
    fun messageById(id: Long): MessageEntity?

    @Query("UPDATE messages SET content = :content WHERE id = :id")
    fun updateMessageContent(id: Long, content: String)

    @Query("UPDATE messages SET promptTail = :tail WHERE id = :id")
    fun updatePromptTail(id: Long, tail: String)

    @Query("UPDATE messages SET usageJson = :usage WHERE id = :id")
    fun updateUsageJson(id: Long, usage: String)

    @Insert
    fun insertMessageSync(message: MessageEntity): Long

    @Query("SELECT COUNT(*) FROM messages WHERE chatId = :chatId")
    fun countMessages(chatId: Long): Int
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
