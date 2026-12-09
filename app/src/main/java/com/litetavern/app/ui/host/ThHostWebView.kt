package com.litetavern.app.ui.host

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.platform.LocalContext
import androidx.webkit.WebViewAssetLoader
import com.google.gson.Gson
import com.litetavern.app.data.bridge.ThNativeBridge

/**
 * 酒馆助手宿主 WebView：每卡一个实例，th_host.html 经 WebViewAssetLoader 从 assets 加载。
 *
 * - JS（V8）跑在 WebView 渲染进程沙箱，17MB SPA 不占主进程内存；
 * - [ThNativeBridge] 挂 __THNative：变量/消息/世界书读写；
 * - domStorage 开启，localStorage 由 WebView 持久化（脚本私有数据不丢）。
 */
@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
fun ThHostWebView(
    cardId: Long,
    chatId: Long,
    scriptSources: List<Pair<String, String>>, // name -> code
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val bridge = remember(cardId, chatId) { ThNativeBridge(context.applicationContext, chatId, cardId) }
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
                val bootstrap = "window.__LTScripts=[" +
                    scriptSources.joinToString(",") { (name, code) ->
                        "{name:${Gson().toJson(name)},code:${Gson().toJson(code)}}"
                    } + "];"
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView,
                        request: WebResourceRequest,
                    ): WebResourceResponse? =
                        assetLoader.shouldInterceptRequest(request.url)

                    override fun onPageFinished(view: WebView, url: String) {
                        // 卡脚本源码以全局数组预注入，shim 加载时消费
                        view.evaluateJavascript(bootstrap, null)
                    }
                }
                addJavascriptJavascriptInterfaceSafe(bridge)
                // WebViewAssetLoader 默认域：https://appassets.androidplatform.net/assets/
                loadUrl("https://appassets.androidplatform.net/assets/th_host.html")
            }
        },
    )
}

/** @JavascriptInterface 挂载，统一入口便于审计 */
private fun WebView.addJavascriptJavascriptInterfaceSafe(bridge: ThNativeBridge) {
    addJavascriptInterface(bridge, "__THNative")
}
