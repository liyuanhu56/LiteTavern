package com.litetavern.app.data.llm

import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * OpenAI 兼容接口的 SSE 流式客户端（OkHttp）。
 *
 * - reasoning_content 增量映射为 [LlmEvent.ReasoningDelta]，正文映射为 [LlmEvent.BodyDelta]；
 * - 读超时关闭：流式分块间可能长时间停顿；
 * - usage 块随 stream_options.include_usage 请求并透传。
 */
class SseChatClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build(),
) {

    /** 发起一次流式请求，事件经 Flow 发出，取消收集即断连 */
    fun stream(request: ChatRequest): Flow<LlmEvent> = callbackFlow {
        val call = buildCall(request)
        call.enqueue(object : Callback {
            override fun onResponse(call: Call, response: Response) {
                // 先处理非 2xx：把错误体前 300 字带回给上层展示
                if (!response.isSuccessful) {
                    val err = runCatching { response.body?.string()?.take(300) }.getOrNull()
                    trySend(LlmEvent.Failed("HTTP ${response.code} ${err ?: ""}".trim()))
                    response.close()
                    close()
                    return
                }
                val source = response.body?.source()
                if (source == null) {
                    trySend(LlmEvent.Failed("响应体为空"))
                    response.close()
                    close()
                    return
                }
                // 逐行消费 SSE：data: 行解析增量，[DONE] 结束
                var finishReason = ""
                var usageJson = ""
                try {
                    while (true) {
                        val line = source.readUtf8Line() ?: break
                        if (line.startsWith(":")) continue
                        if (!line.startsWith("data:")) continue
                        val payload = line.substring(5).trim()
                        if (payload == "[DONE]") break
                        val obj = runCatching { JSONObject(payload) }.getOrNull() ?: continue
                        obj.optJSONObject("usage")?.let { usageJson = it.toString() }
                        val choices = obj.optJSONArray("choices") ?: continue
                        if (choices.length() == 0) continue
                        val choice = choices.getJSONObject(0)
                        choice.optString("finish_reason", "").takeIf { it.isNotEmpty() }?.let { finishReason = it }
                        val delta = choice.optJSONObject("delta") ?: continue
                        val reasoning = delta.optString("reasoning_content", "")
                        val content = delta.optString("content", "")
                        if (reasoning.isNotEmpty()) trySend(LlmEvent.ReasoningDelta(reasoning))
                        if (content.isNotEmpty()) trySend(LlmEvent.BodyDelta(content))
                    }
                    trySend(LlmEvent.Finished(finishReason.ifBlank { "stop" }, usageJson))
                } catch (e: Exception) {
                    trySend(LlmEvent.Failed(e.message ?: "流读取中断"))
                } finally {
                    response.close()
                    close()
                }
            }

            override fun onFailure(call: Call, e: IOException) {
                trySend(LlmEvent.Failed(e.message ?: "网络请求失败"))
                close()
            }
        })
        awaitClose { call.cancel() }
    }

    /**
     * 拉取 /models 模型清单（OpenAI 兼容接口）。
     *
     * 同步调用，调用方自行切到 IO 线程；失败抛 [IOException] 由上层提示。
     */
    fun listModels(baseUrl: String, apiKey: String): List<String> {
        val req = Request.Builder()
            .url("$baseUrl/models")
            .header("Authorization", "Bearer $apiKey")
            .get()
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val body = resp.body?.string() ?: throw IOException("空响应")
            val arr = JSONObject(body).optJSONArray("data") ?: return emptyList()
            val ids = (0 until arr.length()).mapNotNull { index ->
                arr.optJSONObject(index)?.optString("id")?.takeIf { it.isNotEmpty() }
            }
            return ids.sorted()
        }
    }

    /** 组装 POST /chat/completions（stream=true）请求 */
    private fun buildCall(request: ChatRequest): Call {
        val messages = JSONArray()
        for (m in request.messages) {
            messages.put(JSONObject().put("role", m.role).put("content", m.content))
        }
        val payload = JSONObject()
            .put("model", request.model)
            .put("messages", messages)
            .put("stream", true)
            .put("stream_options", JSONObject().put("include_usage", true))
        val body = payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        return http.newCall(
            Request.Builder()
                .url("${request.baseUrl}/chat/completions")
                .header("Authorization", "Bearer ${request.apiKey}")
                .post(body)
                .build()
        )
    }
}
