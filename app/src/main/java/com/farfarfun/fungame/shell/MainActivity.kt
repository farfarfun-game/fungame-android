package com.farfarfun.fungame.shell

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.AssetManager
import android.net.Uri
import android.os.Bundle
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.webkit.WebViewAssetLoader
import com.farfarfun.fungame.BuildConfig
import com.farfarfun.fungame.core.NavDecision
import com.farfarfun.fungame.core.NavigationPolicy
import com.farfarfun.fungame.core.ServerAddress
import java.io.IOException
import java.util.Locale

/** 单 Activity:全屏 WebView；在线版加载远端服务，离线版通过 WebViewAssetLoader 零延迟加载本地打包前端 + Rust/Wasm 内核。 */
class MainActivity : AppCompatActivity() {
    private lateinit var webView: WebView
    private lateinit var server: ServerAddress
    private lateinit var policy: NavigationPolicy
    private var assetLoader: WebViewAssetLoader? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 构建期已校验过,这里解析失败只可能是代码被改坏,直接报错比白屏好
        server = requireNotNull(ServerAddress.parse(BuildConfig.SERVER_ADDRESS)) {
            "Invalid fungameServer: ${BuildConfig.SERVER_ADDRESS}"
        }
        val offlineMode = BuildConfig.OFFLINE_MODE
        policy = NavigationPolicy(server, offlineMode = offlineMode)
        if (offlineMode) {
            assetLoader = WebViewAssetLoader.Builder()
                .setDomain(NavigationPolicy.OFFLINE_HOST)
                .addPathHandler("/", OfflineWebAssetPathHandler(assets))
                .build()
        }

        webView = WebView(this)
        setContentView(webView)
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            // 安全基线:不读本地文件/content(离线包统一走 HTTPS 虚拟域 WebViewAssetLoader)
            allowFileAccess = false
            allowContentAccess = false
            @Suppress("DEPRECATION")
            allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            allowUniversalAccessFromFileURLs = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest,
            ): WebResourceResponse? {
                val loader = assetLoader ?: return super.shouldInterceptRequest(view, request)
                return loader.shouldInterceptRequest(request.url)
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                when (policy.decide(request.url.toString())) {
                    NavDecision.ALLOW -> false
                    NavDecision.EXTERNAL -> { openExternal(request.url); true }
                    NavDecision.BLOCK -> true
                }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                // 渲染进程崩溃:重建 Activity,避免整个应用被带走
                recreate()
                return true
            }
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) webView.goBack() else finish()
            }
        })
        val startUrl = if (offlineMode) {
            "https://${NavigationPolicy.OFFLINE_HOST}/offline"
        } else {
            server.startUrl
        }
        if (savedInstanceState == null) webView.loadUrl(startUrl) else webView.restoreState(savedInstanceState)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    override fun onDestroy() {
        webView.destroy()
        super.onDestroy()
    }

    private fun openExternal(uri: Uri) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE))
        } catch (_: ActivityNotFoundException) {
            // 没有可处理的应用:忽略
        }
    }
}

/**
 * Serves bundled SPA + Wasm + offline JSON assets from `assets/web/` under
 * `https://appassets.androidplatform.net/`, with explicit `application/wasm`
 * MIME type and SPA fallback to `index.html`.
 */
private class OfflineWebAssetPathHandler(
    private val assets: AssetManager,
) : WebViewAssetLoader.PathHandler {
    override fun handle(path: String): WebResourceResponse? {
        val cleaned = path.trimStart('/').ifEmpty { "index.html" }
        // Guard against directory traversal
        if (cleaned.contains("..")) return null
        val candidate = "web/$cleaned"
        val stream = try {
            assets.open(candidate)
        } catch (_: IOException) {
            // SPA route fallback (e.g. /offline, /play-level) when request has no file extension
            val lastSegment = cleaned.substringAfterLast('/')
            if (!lastSegment.contains('.')) {
                try {
                    return WebResourceResponse("text/html", "utf-8", assets.open("web/index.html"))
                } catch (_: IOException) {
                    return null
                }
            }
            return null
        }
        val mime = guessMimeType(cleaned)
        val encoding = if (mime.startsWith("text/") || mime == "application/javascript" || mime == "application/json" || mime == "image/svg+xml") {
            "utf-8"
        } else {
            null
        }
        return WebResourceResponse(mime, encoding, stream)
    }

    private fun guessMimeType(path: String): String {
        val ext = path.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return when (ext) {
            "html", "htm" -> "text/html"
            "js", "mjs" -> "application/javascript"
            "css" -> "text/css"
            "json" -> "application/json"
            "wasm" -> "application/wasm"
            "svg" -> "image/svg+xml"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "webp" -> "image/webp"
            "ico" -> "image/x-icon"
            "woff2" -> "font/woff2"
            "woff" -> "font/woff"
            "mp3" -> "audio/mpeg"
            "ogg" -> "audio/ogg"
            "wav" -> "audio/wav"
            else -> "application/octet-stream"
        }
    }
}
