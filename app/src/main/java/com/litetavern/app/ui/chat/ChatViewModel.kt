package com.litetavern.app.ui.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.litetavern.app.data.card.WorldBookAssembler
import com.litetavern.app.data.bridge.ThNativeBridge
import com.litetavern.app.data.bridge.TerminalInjection
import com.litetavern.app.data.db.AppDatabase
import com.litetavern.app.data.db.entity.ChatEntity
import com.litetavern.app.data.db.entity.CardEntryEntity
import com.litetavern.app.data.db.entity.MessageEntity
import com.litetavern.app.data.llm.ChatRequest
import com.litetavern.app.data.llm.LlmEvent
import com.litetavern.app.data.llm.MessageWire
import com.litetavern.app.data.llm.SseChatClient
import com.litetavern.app.data.settings.ProviderSettings
import android.app.Application
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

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
 * 聊天页 ViewModel。
 *
 * - 流式期间内容只驻留内存，结束时一次性落库（避免高频写库）；
 * - 网关把推理混进正文时按内联思考标签拆分，正文槽保持纯净；
 * - 世界书按绿灯沉底规则组装：蓝灯进固定前缀、绿灯命中沉尾段。
 */
class ChatViewModel(
    private val db: AppDatabase,
    private val settings: ProviderSettings,
    private val client: SseChatClient,
) : ViewModel() {

    var uiState by mutableStateOf(ChatUiState())
        private set

    private var chatId: Long = -1L

    /** 当前会话 id（聊天页顶栏的终端入口据此绑定同一会话） */
    var activeChatId by mutableStateOf(-1L)
        private set

    /** 当前会话所属卡 id（终端面板据此绑定同一张卡） */
    var activeCardId by mutableStateOf(-1L)
        private set
    private var cardEntries: List<CardEntryEntity> = emptyList()
    private var messagesJob: Job? = null
    private var streamJob: Job? = null

    /** 终端注入的提示词（按聊天隔离，宿主面板写入、发请求时读取） */
    private var terminalInjections: List<TerminalInjection> = emptyList()
    private var injectionBridge: ThNativeBridge? = null

    /** 装配注入桥（ChatActivity 打开终端面板时传入当前桥实例） */
    fun attachInjectionBridge(bridge: ThNativeBridge) {
        injectionBridge = bridge
        refreshInjections()
    }

    /** 重读当前会话的注入（切会话/终端更新后调用） */
    fun refreshInjections() {
        terminalInjections = injectionBridge?.injectionsForChat() ?: emptyList()
    }

    /**
     * 终端注入进消息流：depth 从聊天末尾起算（0=贴最新消息），
     * 同 depth 按 shouldScan 在后；role=system 进 system、其余按 user。
     */
    private fun applyInjections(history: List<MessageWire>): List<MessageWire> {
        if (terminalInjections.isEmpty()) return history
        val inChat = terminalInjections.filter { it.position == "in_chat" }
        if (inChat.isEmpty()) return history
        val out = history.toMutableList()
        inChat.sortedWith(compareByDescending<TerminalInjection> { it.depth }.thenBy { it.shouldScan })
            .forEach { inj ->
                val wire = MessageWire(if (inj.role == "system") "system" else "user", inj.content)
                val idx = (out.size - inj.depth).coerceIn(0, out.size)
                out.add(idx, wire)
            }
        return out
    }

    init {
        loadLatestChat()
    }

    /** 首次进入：取最近会话，没有就建一个空会话 */
    private fun loadLatestChat() {
        viewModelScope.launch(Dispatchers.IO) {
            val existing = db.chatDao().latestChat()
            val target = existing?.id ?: db.chatDao().insertChat(
                ChatEntity(
                    cardId = 0L,
                    title = "默认会话",
                    createdAt = System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis(),
                )
            )
            switchChat(target)
        }
    }

    /** 「用这张卡聊天」：定位或创建该卡的会话并切换 */
    fun startChatWithCard(cardId: Long, onReady: () -> Unit = {}) {
        viewModelScope.launch(Dispatchers.IO) {
            val existing = db.chatDao().chatByCard(cardId)
            val target = existing?.id ?: db.chatDao().insertChat(
                ChatEntity(
                    cardId = cardId,
                    title = "会话",
                    createdAt = System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis(),
                )
            )
            switchChat(target)
        }
        onReady()
    }

    /** 会话切换：重置消息订阅与卡片条目缓存 */
    private suspend fun switchChat(target: Long) = withContext(Dispatchers.IO) {
        chatId = target
        activeChatId = target
        val chat = db.chatDao().chatById(target)
        activeCardId = chat?.cardId ?: -1L
        cardEntries = if (chat != null && chat.cardId > 0) {
            db.cardDao().entriesForCard(chat.cardId)
        } else {
            emptyList()
        }
        subscribeMessages(target)
    }

    /** 订阅消息流：切会话时先取消旧订阅 */
    private fun subscribeMessages(target: Long) {
        messagesJob?.cancel()
        messagesJob = viewModelScope.launch(Dispatchers.IO) {
            db.chatDao().observeMessages(target).collect { rows ->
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
        streamJob = viewModelScope.launch {
            // 发送前重读终端注入：终端面板可能刚更新过（按聊天隔离）
            refreshInjections()
            // 先落用户消息，历史随后从库里取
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
            // 世界书组装：扫描最近 3 条 + 本条输入；蓝灯进前缀、绿灯沉尾
            val scanText = history.takeLast(3).joinToString("\n") { it.content }
            val segments = WorldBookAssembler.assemble(
                cardEntries,
                scanText,
                greenGlobalOn = settings.greenActivationEnabled.value,
            )
            val wire = buildList {
                val prefix = listOf(settings.systemPrompt, segments.prefixText)
                    .filter { it.isNotBlank() }
                    .joinToString("\n\n")
                if (prefix.isNotBlank()) add(MessageWire("system", prefix))
                addAll(applyInjections(history))
                if (segments.tailText.isNotBlank()) add(MessageWire("system", segments.tailText))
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
                    val messageId = db.chatDao().insertMessage(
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
                    // 5.8 续写缓存保护：落本轮提示词快照，续写时字节级回放
                    db.chatDao().updatePromptTail(messageId, wireToJson(wire))
                }
            }
            uiState = uiState.copy(streaming = false, streamingBody = "", streamingReasoning = "")
        }
    }

    /**
     * 续写：从上一轮 assistant 快照回放提示词前缀（不重跑世界书/注入），
     * 末尾拼半截 assistant 内容，生成结果追加回同一条消息。
     * 前缀字节与上轮完全一致，缓存命中不打折。
     */
    fun continueLast() {
        if (uiState.streaming) return
        if (!settings.isConfigured()) {
            uiState = uiState.copy(error = "请先到「设置」填写 API 地址、密钥与模型")
            return
        }
        streamJob = viewModelScope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                val rows = db.chatDao().messagesOnce(chatId)
                rows.lastOrNull { it.role == "assistant" && it.promptTail.isNotBlank() }
            }
            if (snapshot == null) {
                uiState = uiState.copy(error = "没有可续写的消息")
                return@launch
            }
            // 快照回放：纯前缀 + 半截 assistant（截断到一半，留续写空间）
            val prefix = jsonToWire(snapshot.promptTail).toMutableList()
            prefix.add(MessageWire("assistant", snapshot.content.substring(0, snapshot.content.length / 2)))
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
                    messages = prefix,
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
                uiState = uiState.copy(error = e.message ?: "续写失败")
            }
            // 续写结果拼回原消息：正文取快照前半 + 续写正文
            val (thinkPart, realBody) = if (bodyBuf.startsWith(THINK_OPEN)) splitThink(bodyBuf) else "" to bodyBuf
            val mergedBody = (snapshot.content.substring(0, snapshot.content.length / 2) + realBody.trim()).trim()
            val mergedReason = (snapshot.reasoning + "\n" + reasonBuf + thinkPart).trim()
            withContext(NonCancellable + Dispatchers.IO) {
                if (mergedBody.isNotEmpty()) {
                    db.chatDao().updateMessageContent(snapshot.id, mergedBody)
                }
                // 续写用量并入（简化：覆盖写入最新 usage）
                if (usageJson.isNotBlank()) {
                    db.chatDao().updateUsageJson(snapshot.id, usageJson)
                }
            }
            uiState = uiState.copy(streaming = false, streamingBody = "", streamingReasoning = "")
            _rescan()
        }
    }

    /** 续写后手动重拉消息流（Room Flow 会自动推，此处兜底刷新用量行） */
    private suspend fun _rescan() {
        // observeMessages 的 Flow 落库即推；无需额外动作，占位保持结构清晰
    }

    /** 提示词快照序列化：[{role, content}] */
    private fun wireToJson(wire: List<MessageWire>): String {
        val arr = org.json.JSONArray()
        for (m in wire) {
            val o = JSONObject()
            o.put("role", m.role)
            o.put("content", m.content)
            arr.put(o)
        }
        return arr.toString()
    }

    /** 快照反序列化 */
    private fun jsonToWire(json: String): List<MessageWire> {
        val arr = org.json.JSONArray(json)
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                add(MessageWire(o.getString("role"), o.getString("content")))
            }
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
