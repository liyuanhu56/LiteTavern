package com.litetavern.app.data.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 会话表：一张卡可开多个会话。
 */
@Entity(tableName = "chats", indices = [Index("cardId")])
data class ChatEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val cardId: Long = 0,
    val title: String = "",
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
)

/**
 * 消息表：思考与正文分列存储，渲染层 append-only 不回写。
 *
 * 流式期间 reasoning 与 content 分别累计，落库后不再二次解析——
 * 这是"正文回退思考"类问题的结构性防线。
 */
@Entity(tableName = "messages", indices = [Index("chatId")])
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val chatId: Long = 0,
    /** user / assistant / system */
    val role: String = "",
    val content: String = "",
    /** 思考原文独立列，永不与正文混存 */
    val reasoning: String = "",
    /** stop / length / content_filter 等，缺失为空串 */
    val finishReason: String = "",
    /** 上报用量 JSON（cached_tokens 等），缓存命中率统计依赖 */
    val usageJson: String = "",
    /**
     * 本轮完整提示词快照（JSON 数组）：续写缓存保护的核心。
     *
     * 续写时不重跑世界书/RAG/变量注入，直接回放该字节串（动态注入块字节冻结），
     * 末尾拼半截 assistant 消息——前缀与主路完全一致，缓存命中不打折。
     */
    val promptTail: String = "",
    val createdAt: Long = 0,
)

/**
 * 会话级变量表（MVU stat_data）：按 JSON Pointer 路径存值。
 */
@Entity(
    tableName = "chat_variables",
    indices = [Index(value = ["chatId", "path"], unique = true)],
)
data class ChatVariableEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val chatId: Long = 0,
    /** JSON Pointer 路径，如 /stat_data/主角/好感度 */
    val path: String = "",
    /** JSON 编码值 */
    val value: String = "",
    val updatedAt: Long = 0,
)
