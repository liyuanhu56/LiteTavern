package com.litetavern.app.ui.host

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.platform.LocalContext
import androidx.webkit.WebViewAssetLoader
import com.litetavern.app.data.bridge.ThNativeBridge
import java.io.File

/**
 * 酒馆助手宿主 WebView：每卡一个实例，th_host.html 经 WebViewAssetLoader 从 assets 加载。
 *
 * - JS（V8）跑在 WebView 渲染进程沙箱，17MB SPA 不占主进程内存；
 * - [ThNativeBridge] 挂 __THNative：变量/消息/世界书读写；
 * - 卡内脚本不走 evaluateJavascript（有体量上限），而是拦截
 *   /card_scripts/{序号}.js 从 filesDir 流式供给，注入的只有元数据。
 */
@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
fun ThHostWebView(
    cardId: Long,
    chatId: Long,
    scriptSources: List<Pair<String, String>>, // name -> code（仅用于元数据展示）
    modifier: Modifier = Modifier,
    onBridgeReady: (ThNativeBridge) -> Unit = {},
) {
    val context = LocalContext.current
    val bridge = remember(cardId, chatId) {
        ThNativeBridge(context.applicationContext, chatId, cardId)
    }
    // 回传桥实例：迁移/重组时也通知一次，聊天页据此读取本聊天的终端注入
    LaunchedEffect(bridge) { onBridgeReady(bridge) }
    val assetLoader = remember {
        WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
            .build()
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    allowFileAccess = false
                    cacheMode = WebSettings.LOAD_DEFAULT
                }
                // 注入元数据：脚本名 + 拦截 URL（内容经 shouldInterceptRequest 从 filesDir 流式供给）
                // scriptSources 为 (name, codePath)；codePath 形如 cards/{id}/scripts/{i}.js
                val scriptMeta = scriptSources.map { (name, codePath) ->
                    "{name:${com.google.gson.Gson().toJson(name)},url:'/script/$codePath'}"
                }
                val bootstrap = "window.__LTScripts=[" + scriptMeta.joinToString(",") + "];"
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView,
                        request: WebResourceRequest,
                    ): WebResourceResponse? {
                        val path = request.url.path ?: return null
                        // 卡脚本：/script + codePath → filesDir 流式供给，无 evaluateJavascript 体量上限
                        if (path.startsWith("/script/") || path.startsWith("/scriptcards/")) {
                            // 兼容历史拼接（/scriptcards/...）与正确形式（/script/cards/...）
                            val rel = path.removePrefix("/script/").removePrefix("/scriptcards/")
                            val file = File(context.filesDir, rel)
                            if (file.exists()) {
                                return WebResourceResponse(
                                    "application/javascript", "utf-8", file.inputStream(),
                                )
                            }
                            return WebResourceResponse(
                                "text/plain", "utf-8", 404, "Not Found",
                                java.util.Collections.emptyMap<String, String>(),
                                java.io.ByteArrayInputStream(ByteArray(0)),
                            )
                        }
                        return assetLoader.shouldInterceptRequest(request.url)
                    }

                    override fun onPageFinished(view: WebView, url: String) {
                        // 元数据先行，页面轮询到 __LTScripts 后按 url 动态加载脚本
                        view.evaluateJavascript(bootstrap, null)
                    }
                }
                addJavascriptInterface(bridge, "__THNative")
                loadUrl("https://appassets.androidplatform.net/assets/th_host.html")
            }
        },
        // 离开终端页必须彻底销毁：17MB SPA 的 V8 堆与 Chromium 视图不销毁会随
        // 反复开关不断累积，主进程内存吃满直接被系统杀（M4k6 之前"开几次后崩没了"根因）
        onRelease = { web ->
            web.stopLoading()
            web.loadUrl("about:blank")
            (web.parent as? ViewGroup)?.removeView(web)
            web.destroy()
        },
    )
}
