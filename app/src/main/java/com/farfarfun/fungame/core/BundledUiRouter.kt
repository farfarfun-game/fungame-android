package com.farfarfun.fungame.core

import java.net.URI
import java.util.Locale

sealed class BundledRoute {
    object PassThrough : BundledRoute()
    object NotFound : BundledRoute()
    data object OfflineBlocked : BundledRoute()
    data class ServeAsset(val assetPath: String, val fallbackToIndex: Boolean) : BundledRoute()
}

/**
 * Pure-JVM request router for Android WebView `shouldInterceptRequest`.
 *
 * - `cloud` flavor (`bundledUi = false, offlineOnly = false`): always returns [BundledRoute.PassThrough].
 * - `bundled` flavor (`bundledUi = true, offlineOnly = false`): serves same-origin `GET`/`HEAD`
 *   UI/JS/CSS/Wasm/JSON requests from APK `assets/web/`, while letting `/api/...`, non-GET/HEAD
 *   methods, and cross-origin requests (such as Casdoor OIDC) pass straight through over native HTTPS.
 * - `offline` flavor (`bundledUi = true, offlineOnly = true`): serves same-origin `GET`/`HEAD`
 *   bundled assets locally while blocking all `/api/...`, non-GET/HEAD, and cross-origin requests
 *   with [BundledRoute.OfflineBlocked] (zero cloud dependency).
 */
object BundledUiRouter {
    private const val OFFLINE_FLAG_SCRIPT = "<script>window.__FUNGAME_OFFLINE__=true;</script>"
    private val HEAD_OPEN_REGEX = Regex("<head\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val HEAD_CLOSE_REGEX = Regex("</head>", RegexOption.IGNORE_CASE)

    fun decide(
        url: String,
        method: String,
        server: ServerAddress,
        bundledUi: Boolean,
        offlineOnly: Boolean = false,
    ): BundledRoute {
        if (!bundledUi && !offlineOnly) return BundledRoute.PassThrough

        val uri = try { URI(url.trim()) } catch (_: Exception) {
            return if (offlineOnly) BundledRoute.OfflineBlocked else BundledRoute.PassThrough
        }
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return BundledRoute.PassThrough
        if (scheme != "http" && scheme != "https") return BundledRoute.PassThrough
        val host = uri.host?.lowercase(Locale.ROOT)
            ?: return if (offlineOnly) BundledRoute.OfflineBlocked else BundledRoute.PassThrough
        if (uri.userInfo != null) {
            return if (offlineOnly) BundledRoute.OfflineBlocked else BundledRoute.PassThrough
        }
        val port = if (uri.port != -1) uri.port else if (scheme == "https") 443 else 80
        if (scheme != server.scheme || host != server.host || port != server.effectivePort) {
            return if (offlineOnly) BundledRoute.OfflineBlocked else BundledRoute.PassThrough
        }

        val rawPath = uri.rawPath.orEmpty().trimStart('/')
        val decodedPath = uri.path.orEmpty().trimStart('/')
        val lowerRaw = rawPath.lowercase(Locale.ROOT)
        val lowerDecoded = decodedPath.lowercase(Locale.ROOT)
        if (lowerRaw == "api" || lowerRaw.startsWith("api/") ||
            lowerDecoded == "api" || lowerDecoded.startsWith("api/")
        ) {
            return if (offlineOnly) BundledRoute.OfflineBlocked else BundledRoute.PassThrough
        }

        val normalizedMethod = method.trim().uppercase(Locale.ROOT)
        if (normalizedMethod != "GET" && normalizedMethod != "HEAD") {
            return if (offlineOnly) BundledRoute.OfflineBlocked else BundledRoute.PassThrough
        }

        if (rawPath.contains("..") || decodedPath.contains("..") ||
            rawPath.contains('\\') || decodedPath.contains('\\')
        ) {
            return BundledRoute.NotFound
        }

        if (lowerRaw == "sw.js" || lowerDecoded == "sw.js") {
            return BundledRoute.NotFound
        }

        val cleaned = decodedPath.ifEmpty { "index.html" }
        val lastSegment = cleaned.substringAfterLast('/')
        return BundledRoute.ServeAsset(
            assetPath = "web/$cleaned",
            fallbackToIndex = !lastSegment.contains('.'),
        )
    }

    /**
     * Injects `<script>window.__FUNGAME_OFFLINE__=true;</script>` synchronously into `index.html`
     * right after `<head>` (or before `</head>`, or prepended if neither exists) for offline builds.
     */
    fun injectOfflineFlag(html: String): String {
        if (html.contains("__FUNGAME_OFFLINE__")) return html
        val headOpen = HEAD_OPEN_REGEX.find(html)
        if (headOpen != null) {
            val insertAt = headOpen.range.last + 1
            return html.substring(0, insertAt) + OFFLINE_FLAG_SCRIPT + html.substring(insertAt)
        }
        val headClose = HEAD_CLOSE_REGEX.find(html)
        if (headClose != null) {
            val insertAt = headClose.range.first
            return html.substring(0, insertAt) + OFFLINE_FLAG_SCRIPT + html.substring(insertAt)
        }
        return OFFLINE_FLAG_SCRIPT + html
    }

    fun guessMimeType(path: String): String {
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

    fun isTextMime(mime: String): Boolean {
        val lower = mime.lowercase(Locale.ROOT)
        return lower.startsWith("text/") ||
            lower == "application/javascript" ||
            lower == "application/json" ||
            lower == "image/svg+xml"
    }
}
