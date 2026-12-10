package com.litetavern.app.ui.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp

/**
 * 聊天界面：消息流 + 流式气泡 + 思考折叠卡 + 缓存命中行 + 输入行。
 *
 * [fontSp] 为正文字号（sp），思考与辅助文字按 0.85 倍跟随，由设置页实时驱动。
 */
@Composable
fun ChatScreen(
    viewModel: ChatViewModel,
    fontSp: Float,
    onOpenTerminal: (Long) -> Unit = {},
) {
    val state = viewModel.uiState
    val listState = rememberLazyListState()
    val input = remember { mutableStateOf("") }

    // 新内容到达时滚到底部：流式期间以气泡内容变化为信号
    LaunchedEffect(state.messages.size, state.streamingBody, state.streamingReasoning, state.error) {
        if (state.messages.isNotEmpty() || state.streaming) {
            val target = if (state.streaming) state.messages.size else (state.messages.size - 1).coerceAtLeast(0)
            listState.scrollToItem(target)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(state.messages, key = { it.id }) { bubble -> MessageRow(bubble, fontSp) }
            // 流式气泡独立渲染，不进消息流，落库后由 items 接管
            if (state.streaming) {
                item(key = "streaming") {
                    AssistantBubble(
                        body = state.streamingBody,
                        reasoning = state.streamingReasoning,
                        fontSp = fontSp,
                    )
                }
            }
            state.error?.let { err ->
                item(key = "error") {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = err,
                            modifier = Modifier.padding(10.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }
        }
        // 卡绑定终端：当前会话属于某张卡时才出现，点开即同一会话的终端宿主
        if (viewModel.activeCardId > 0 && viewModel.activeChatId > 0) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
            ) {
                TextButton(onClick = { onOpenTerminal(viewModel.activeCardId) }) {
                    Text(text = "终端", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        InputRow(
            input = input,
            streaming = state.streaming,
            onSend = {
                viewModel.send(input.value)
                input.value = ""
            },
            onStop = { viewModel.stop() },
            onContinue = { viewModel.continueLast() },
        )
    }
}

/** 单条消息：用户右对齐主色气泡，助手走左侧思考+正文+用量结构 */
@Composable
private fun MessageRow(bubble: ChatBubble, fontSp: Float) {
    if (bubble.isUser) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primary,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.widthIn(max = 320.dp),
            ) {
                Text(
                    text = bubble.body,
                    modifier = Modifier.padding(10.dp),
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = fontSp.sp),
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
    } else {
        AssistantBubble(body = bubble.body, reasoning = bubble.reasoning, fontSp = fontSp, usageLine = bubble.usageLine)
    }
}

/** 助手气泡：思考可折叠（默认收起），正文整宽展示，底部一行缓存命中摘要 */
@Composable
private fun AssistantBubble(body: String, reasoning: String, fontSp: Float, usageLine: String = "") {
    Column(
        modifier = Modifier.fillMaxWidth(0.94f),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // 思考卡：收起时只留一行开关，展开后按跟随字号显示
        if (reasoning.isNotBlank()) {
            var expanded by remember { mutableStateOf(false) }
            Text(
                text = if (expanded) "思考 ▲" else "思考 ▼",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable { expanded = !expanded },
            )
            if (expanded) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = reasoning,
                        modifier = Modifier.padding(8.dp),
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = (fontSp * 0.85f).sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (body.isNotBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = body,
                    modifier = Modifier.padding(10.dp),
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = fontSp.sp),
                )
            }
        }
        // 缓存命中摘要：来自 usage 的 cached_tokens，观察前缀缓存效果的窗口
        if (usageLine.isNotBlank()) {
            Text(
                text = usageLine,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                color = MaterialTheme.colorScheme.outline,
            )
        }
    }
}

/** 输入行：生成中切换为停止按钮 */
@Composable
private fun InputRow(
    input: MutableState<String>,
    streaming: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onContinue: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = input.value,
            onValueChange = { input.value = it },
            modifier = Modifier.weight(1f),
            placeholder = { Text(text = "输入消息…") },
            maxLines = 4,
        )
        if (streaming) {
            Button(onClick = onStop) {
                Text(text = "停止")
            }
        } else {
            // 续写：回放上一轮快照前缀，缓存命中不打折（5.8）
            TextButton(onClick = onContinue) {
                Text(text = "续写")
            }
            Button(onClick = onSend, enabled = input.value.isNotBlank()) {
                Text(text = "发送")
            }
        }
    }
}
