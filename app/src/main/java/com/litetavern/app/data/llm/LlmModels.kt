package com.litetavern.app.data.llm

/**
 * 流式聊天事件：思考通道与正文通道完全分离。
 *
 * 设计动机：ST 的"正文回退思考"源于两路内容混在一条流里互相覆盖；
 * 本应用从事件类型上强制分离，正文槽只接受 [BodyDelta]。
 */
sealed class LlmEvent {

    /** 正文增量 */
    data class BodyDelta(val text: String) : LlmEvent()

    /** 推理增量 */
    data class ReasoningDelta(val text: String) : LlmEvent()

    /** 正常结束：finish_reason 与用量一并上报 */
    data class Finished(val finishReason: String, val usageJson: String) : LlmEvent()

    /** 请求或流中断失败 */
    data class Failed(val message: String) : LlmEvent()
}

/** 一条消息的线上形态 */
data class MessageWire(
    val role: String,
    val content: String,
)

/** 一次流式聊天请求的参数集 */
data class ChatRequest(
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    val messages: List<MessageWire>,
)
