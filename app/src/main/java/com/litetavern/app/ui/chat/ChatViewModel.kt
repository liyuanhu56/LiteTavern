package com.litetavern.app.ui.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.litetavern.app.data.db.AppDatabase
import com.litetavern.app.data.db.entity.ChatEntity
import com.litetavern.app.data.db.entity.MessageEntity
import com.litetavern.app.data.llm.ChatRequest
import com.litetavern.app.data.llm.LlmEvent
import com.litetavern.app.data.llm.MessageWire
import com.litetavern.app.data.llm.SseChatClient
import com.litetavern.app.data.settings.ProviderSettings
import android.app.Application
import org.json.JSONObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 一条气泡的 UI 形态：思考与正文分列，附缓存命中摘要 */
data class ChatBubble(
    val id: Long,
    val isUser: Boolean,
    val body: String,
    val reasoning: String,
    val usageLine: String = "",
)

/** 聊天页整体状态：流式气泡不入库，落库后由消息流接管 */
data class ChatUiState(
    val messages: List<ChatBubble> = emptyList(),
    val streaming: Boolean = false,
    val streamingBody: String = "",
    val streamingReasoning: String = "",
    val error: String? = null,
)

/**
 * 聊天页 ViewModel（M1）。
 *
 * - 流式期间内容只驻留内存，结束时一次性落库（避免高频写库）；
 * - 网关把推理混进正文时按内联思考标签拆分，正文槽保持纯净；
 * - 失败与中止都保留已生成的部分内容。
 */
class ChatViewModel(
    private val db: AppDatabase,
    private val settings: ProviderSettings,
    private val client: SseChatClient,
) : ViewModel() {

    var uiState by mutableStateOf(ChatUiState())
        private set

    private var chatId: Long = -1L
    private var streamJob: Job? = null

    init {
        loadChat()
    }

    /** 确保存在一个会话并订阅其消息流 */
    private fun loadChat() {
        viewModelScope.launch(Dispatchers.IO) {
            val existing = db.chatDao().latestChat()
            chatId = existing?.id ?: db.chatDao().insertChat(
                ChatEntity(
                    title = "默认会话",
                    createdAt = System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis(),
                )
            )
            db.chatDao().observeMessages(chatId).collect { rows ->
                uiState = uiState.copy(
                    messages = rows.map { row ->
                        ChatBubble(
                            id = row.id,
                            isUser = row.role == "user",
                            body = row.content,
                            reasoning = row.reasoning,
                            usageLine = usageLineOf(row.usageJson),
                        )
                    }
                )
            }
        }
    }

    /** 发送一条用户消息并发起流式生成 */
    fun send(text: String) {
        if (text.isBlank() || uiState.streaming) return
        if (!settings.isConfigured()) {
            uiState = uiState.copy(error = "请先到「设置」填写 API 地址、密钥与模型")
            return
        }
        // 生成期间的再次点击被忽略；停止走 stop()
        streamJob = viewModelScope.launch {
            // 先落用户消息，历史随后从库里取，保证与界面一致
            withContext(Dispatchers.IO) {
                db.chatDao().insertMessage(
                    MessageEntity(
                        chatId = chatId,
                        role = "user",
                        content = text,
                        createdAt = System.currentTimeMillis(),
                    )
                )
            }
            val history = withContext(Dispatchers.IO) {
                db.chatDao().messagesOnce(chatId).map { row -> MessageWire(row.role, row.content) }
            }
            // 固定 system 前缀 + append-only 历史：前缀字节稳定才能吃满供应商前缀缓存
            val wire = buildList {
                if (settings.systemPrompt.isNotBlank()) add(MessageWire("system", settings.systemPrompt))
                addAll(history)
            }
            uiState = uiState.copy(streaming = true, streamingBody = "", streamingReasoning = "", error = null)
            var bodyBuf = ""
            var reasonBuf = ""
            var finishReason = ""
            var usageJson = ""
            try {
                val request = ChatRequest(
                    baseUrl = settings.baseUrl,
                    apiKey = settings.apiKey,
                    model = settings.model,
                    messages = wire,
                )
                client.stream(request).collect { event ->
                    when (event) {
                        is LlmEvent.ReasoningDelta -> reasonBuf += event.text
                        is LlmEvent.BodyDelta -> bodyBuf += event.text
                        is LlmEvent.Finished -> {
                            finishReason = event.finishReason
                            usageJson = event.usageJson
                        }
                        is LlmEvent.Failed -> throw IllegalStateException(event.message)
                    }
                    publishSplit(bodyBuf, reasonBuf)
                }
            } catch (e: CancellationException) {
                finishReason = "aborted"
            } catch (e: Exception) {
                finishReason = "error"
                uiState = uiState.copy(error = e.message ?: "生成失败")
            }
            // 结束/失败/中止统一落库：正文、思考、结束原因与用量各归其列
            val (thinkPart, realBody) = if (bodyBuf.startsWith(THINK_OPEN)) splitThink(bodyBuf) else "" to bodyBuf
            val finalBody = realBody.trim()
            val finalReason = (reasonBuf + thinkPart).trim()
            if (finalBody.isNotEmpty() || finalReason.isNotEmpty()) {
                withContext(NonCancellable + Dispatchers.IO) {
                    db.chatDao().insertMessage(
                        MessageEntity(
                            chatId = chatId,
                            role = "assistant",
                            content = finalBody,
                            reasoning = finalReason,
                            finishReason = finishReason,
                            usageJson = usageJson,
                            createdAt = System.currentTimeMillis(),
                        )
                    )
                }
            }
            uiState = uiState.copy(streaming = false, streamingBody = "", streamingReasoning = "")
        }
    }

    /** 用户主动停止：取消流并保留部分内容 */
    fun stop() {
        streamJob?.cancel()
    }

    /** 把缓冲拆成思考与正文并刷新流式气泡 */
    private fun publishSplit(bodyBuf: String, reasonBuf: String) {
        if (bodyBuf.startsWith(THINK_OPEN)) {
            val (thinkPart, realBody) = splitThink(bodyBuf)
            uiState = uiState.copy(streamingReasoning = reasonBuf + thinkPart, streamingBody = realBody)
        } else {
            uiState = uiState.copy(streamingReasoning = reasonBuf, streamingBody = bodyBuf)
        }
    }

    /** 前提：buffer 已以内联思考标签开头 */
    private fun splitThink(buffer: String): Pair<String, String> {
        val close = buffer.indexOf(THINK_CLOSE)
        if (close < 0) return buffer.removePrefix(THINK_OPEN) to ""
        return buffer.substring(THINK_OPEN.length, close) to buffer.substring(close + THINK_CLOSE.length)
    }

    /** 把 usage JSON 摘成一行缓存命中说明：输入 / 命中 / 输出 */
    private fun usageLineOf(json: String): String {
        if (json.isBlank()) return ""
        val obj = runCatching { JSONObject(json) }.getOrNull() ?: return ""
        val prompt = obj.optInt("prompt_tokens", -1)
        val completion = obj.optInt("completion_tokens", -1)
        if (prompt < 0 && completion < 0) return ""
        val cached = obj.optJSONObject("prompt_tokens_details")?.optInt("cached_tokens", 0) ?: 0
        val sb = StringBuilder("token 输入 ")
        if (prompt >= 0) sb.append(prompt)
        if (cached > 0) sb.append(" · 缓存命中 ").append(cached)
        if (completion >= 0) sb.append(" · 输出 ").append(completion)
        return sb.toString()
    }

    private companion object {
        /** 网关内联思考标签：与 reasoning_content 双通道互为补充 */
        const val THINK_OPEN = "<think>"
        const val THINK_CLOSE = "</think>"
    }
}

/** Compose 工厂：手动装配依赖，M5 引入 DI 后替换 */
class ChatViewModelFactory(
    private val app: Application,
    private val settings: ProviderSettings,
) : ViewModelProvider.Factory {

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
        ChatViewModel(AppDatabase.get(app), settings, SseChatClient()) as T
}
