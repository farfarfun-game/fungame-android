package com.farfarfun.fungame.shell

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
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
import com.farfarfun.fungame.BuildConfig
import com.farfarfun.fungame.core.BundledRoute
import com.farfarfun.fungame.core.BundledUiRouter
import com.farfarfun.fungame.core.NavDecision
import com.farfarfun.fungame.core.NavigationPolicy
import com.farfarfun.fungame.core.ServerAddress
import java.io.ByteArrayInputStream
import java.io.IOException

/**
 * 单 Activity:全屏 WebView，统一运行在云端同源地址 `server.origin`。
 * - `cloud` 变体（UI 云端 + API 云端）：所有请求直连云端服务。
 * - `bundled` 变体（UI 打包 + API 云端）：同源非 `/api` 的 `GET`/`HEAD` 请求直接从 APK `assets/web/`
 *   零延迟响应，`/api/...` 与 Casdoor OIDC 原生透传 HTTPS。
 * - `offline` 变体（完全离线版）：入口直达 `/offline`，内置完整 UI + Wasm + 离线活动包，
 *   注入 `window.__FUNGAME_OFFLINE__ = true`，所有 `/api/...` 与跨域请求返回本地 503，零云端依赖。
 */
class MainActivity : AppCompatActivity() {
    private lateinit var webView: WebView
    private lateinit var server: ServerAddress
    private lateinit var policy: NavigationPolicy

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 构建期已校验过,这里解析失败只可能是代码被改坏,直接报错比白屏好
        server = requireNotNull(ServerAddress.parse(BuildConfig.SERVER_ADDRESS)) {
            "Invalid fungameServer: ${BuildConfig.SERVER_ADDRESS}"
        }
        policy = NavigationPolicy(server, offlineOnly = BuildConfig.OFFLINE_ONLY)

        webView = WebView(this)
        setContentView(webView)
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            // 安全基线:不读本地文件/content(本地UI包与离线包均通过 shouldInterceptRequest 同源安全映射)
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
                val method = request.method ?: "GET"
                return when (
                    val route = BundledUiRouter.decide(
                        url = request.url.toString(),
                        method = method,
                        server = server,
                        bundledUi = BuildConfig.BUNDLED_UI,
                        offlineOnly = BuildConfig.OFFLINE_ONLY,
                    )
                ) {
                    BundledRoute.PassThrough -> super.shouldInterceptRequest(view, request)
                    BundledRoute.NotFound -> notFoundResponse()
                    BundledRoute.OfflineBlocked -> offlineBlockedResponse()
                    is BundledRoute.ServeAsset -> serveBundledAsset(
                        assetPath = route.assetPath,
                        fallbackToIndex = route.fallbackToIndex,
                        isHead = method.equals("HEAD", ignoreCase = true),
                    )
                }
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
        val initialUrl = if (BuildConfig.OFFLINE_ONLY) {
            "${server.origin}/offline"
        } else {
            server.startUrl
        }
        if (savedInstanceState == null) {
            webView.loadUrl(initialUrl)
        } else {
            webView.restoreState(savedInstanceState)
        }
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

    private fun notFoundResponse(): WebResourceResponse =
        WebResourceResponse(
            "text/plain",
            "utf-8",
            404,
            "Not Found",
            emptyMap(),
            ByteArrayInputStream(ByteArray(0)),
        )

    private fun offlineBlockedResponse(): WebResourceResponse =
        WebResourceResponse(
            "application/json",
            "utf-8",
            503,
            "Service Unavailable",
            mapOf("Cache-Control" to "no-store"),
            ByteArrayInputStream("{\"detail\":\"Offline edition\"}".toByteArray(Charsets.UTF_8)),
        )

    private fun cacheControlFor(assetPath: String): String =
        if (assetPath.startsWith("web/assets/")) {
            "public, max-age=31536000, immutable"
        } else {
            "no-cache"
        }

    private fun serveBundledAsset(
        assetPath: String,
        fallbackToIndex: Boolean,
        isHead: Boolean,
    ): WebResourceResponse {
        val opened = try {
            assetPath to assets.open(assetPath)
        } catch (_: IOException) {
            if (fallbackToIndex) {
                try {
                    "web/index.html" to assets.open("web/index.html")
                } catch (_: IOException) {
                    return notFoundResponse()
                }
            } else {
                return notFoundResponse()
            }
        }
        val (resolvedPath, stream) = opened
        val mime = BundledUiRouter.guessMimeType(resolvedPath)
        val encoding = if (BundledUiRouter.isTextMime(mime)) "utf-8" else null
        val headers = mapOf("Cache-Control" to cacheControlFor(resolvedPath))
        val body = if (isHead) {
            try { stream.close() } catch (_: IOException) {}
            ByteArrayInputStream(ByteArray(0))
        } else if (BuildConfig.OFFLINE_ONLY && resolvedPath == "web/index.html") {
            val html = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val injected = BundledUiRouter.injectOfflineFlag(html)
            ByteArrayInputStream(injected.toByteArray(Charsets.UTF_8))
        } else {
            stream
        }
        return WebResourceResponse(mime, encoding, 200, "OK", headers, body)
    }
}
