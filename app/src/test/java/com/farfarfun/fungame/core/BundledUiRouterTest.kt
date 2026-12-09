package com.farfarfun.fungame.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BundledUiRouterTest {
    private val server = ServerAddress.parse("https://fungame.farfarfun.com")!!

    @Test fun cloudFlavorAlwaysPassesThrough() {
        val urls = listOf(
            "https://fungame.farfarfun.com/",
            "https://fungame.farfarfun.com/home",
            "https://fungame.farfarfun.com/assets/app.js",
            "https://fungame.farfarfun.com/wasm/fungame_core.wasm",
            "https://fungame.farfarfun.com/api/auth/session",
            "https://fungame.farfarfun.com/sw.js",
            "https://fungame.farfarfun.com/../secret",
        )
        for (url in urls) {
            assertEquals(url, BundledRoute.PassThrough, BundledUiRouter.decide(url, "GET", server, bundledUi = false))
        }
    }

    @Test fun sameOriginUiAndStaticAssetsServedLocally() {
        assertEquals(
            BundledRoute.ServeAsset("web/index.html", fallbackToIndex = false),
            BundledUiRouter.decide("https://fungame.farfarfun.com/", "GET", server, bundledUi = true),
        )
        assertEquals(
            BundledRoute.ServeAsset("web/index.html", fallbackToIndex = false),
            BundledUiRouter.decide("https://fungame.farfarfun.com", "GET", server, bundledUi = true),
        )
        assertEquals(
            BundledRoute.ServeAsset("web/home", fallbackToIndex = true),
            BundledUiRouter.decide("https://fungame.farfarfun.com/home", "GET", server, bundledUi = true),
        )
        assertEquals(
            BundledRoute.ServeAsset("web/offline", fallbackToIndex = true),
            BundledUiRouter.decide("https://fungame.farfarfun.com/offline", "GET", server, bundledUi = true),
        )
        assertEquals(
            BundledRoute.ServeAsset("web/assets/app.js", fallbackToIndex = false),
            BundledUiRouter.decide("https://fungame.farfarfun.com/assets/app.js", "GET", server, bundledUi = true),
        )
        assertEquals(
            BundledRoute.ServeAsset("web/assets/app.js", fallbackToIndex = false),
            BundledUiRouter.decide("https://fungame.farfarfun.com/assets/app.js?v=123", "head", server, bundledUi = true),
        )
        assertEquals(
            BundledRoute.ServeAsset("web/wasm/fungame_core.wasm", fallbackToIndex = false),
            BundledUiRouter.decide("https://fungame.farfarfun.com/wasm/fungame_core.wasm", "GET", server, bundledUi = true),
        )
        assertEquals(
            BundledRoute.ServeAsset("web/offline/steam-experience.json", fallbackToIndex = false),
            BundledUiRouter.decide("https://fungame.farfarfun.com/offline/steam-experience.json", "GET", server, bundledUi = true),
        )
        assertEquals(
            BundledRoute.ServeAsset("web/home", fallbackToIndex = true),
            BundledUiRouter.decide("https://FUNGAME.FARFARFUN.COM:443/home#top", "GET", server, bundledUi = true),
        )
    }

    @Test fun apiRequestsPassThroughToCloud() {
        val urls = listOf(
            "https://fungame.farfarfun.com/api",
            "https://fungame.farfarfun.com/API/health",
            "https://fungame.farfarfun.com/api/auth/session",
            "https://fungame.farfarfun.com/api/auth/oidc/login?client=web",
            "https://fungame.farfarfun.com/api/auth/oidc/callback?code=test&state=xyz",
        )
        for (url in urls) {
            assertEquals(url, BundledRoute.PassThrough, BundledUiRouter.decide(url, "GET", server, bundledUi = true))
        }
    }

    @Test fun nonGetHeadMethodsPassThrough() {
        for (method in listOf("POST", "PUT", "PATCH", "DELETE", "OPTIONS")) {
            assertEquals(
                method,
                BundledRoute.PassThrough,
                BundledUiRouter.decide("https://fungame.farfarfun.com/home", method, server, bundledUi = true),
            )
            assertEquals(
                method,
                BundledRoute.PassThrough,
                BundledUiRouter.decide("https://fungame.farfarfun.com/assets/app.js", method, server, bundledUi = true),
            )
        }
    }

    @Test fun crossOriginAndUserInfoPassThrough() {
        val urls = listOf(
            "https://id.farfarfun.com/login/oauth/authorize?client_id=fungame",
            "http://fungame.farfarfun.com/home",
            "https://fungame.farfarfun.com:8443/home",
            "https://other.farfarfun.com/assets/app.js",
            "https://fungame.farfarfun.com@evil.test/home",
            "https://user@fungame.farfarfun.com/home",
        )
        for (url in urls) {
            assertEquals(url, BundledRoute.PassThrough, BundledUiRouter.decide(url, "GET", server, bundledUi = true))
        }
    }

    @Test fun serviceWorkerReturnsNotFound() {
        assertEquals(
            BundledRoute.NotFound,
            BundledUiRouter.decide("https://fungame.farfarfun.com/sw.js", "GET", server, bundledUi = true),
        )
        assertEquals(
            BundledRoute.NotFound,
            BundledUiRouter.decide("https://fungame.farfarfun.com/SW.JS?v=2", "GET", server, bundledUi = true),
        )
    }

    @Test fun pathTraversalReturnsNotFound() {
        val urls = listOf(
            "https://fungame.farfarfun.com/../secret",
            "https://fungame.farfarfun.com/assets/%2e%2e/secret",
            "https://fungame.farfarfun.com/assets/%2E%2E/secret",
            "https://fungame.farfarfun.com/a/../../etc/passwd",
        )
        for (url in urls) {
            assertEquals(url, BundledRoute.NotFound, BundledUiRouter.decide(url, "GET", server, bundledUi = true))
        }
    }

    @Test fun mimeTypeAndTextClassification() {
        assertEquals("application/wasm", BundledUiRouter.guessMimeType("web/wasm/fungame_core.wasm"))
        assertEquals("application/javascript", BundledUiRouter.guessMimeType("web/assets/app.js"))
        assertEquals("application/javascript", BundledUiRouter.guessMimeType("web/assets/mod.mjs"))
        assertEquals("text/css", BundledUiRouter.guessMimeType("web/assets/app.css"))
        assertEquals("text/html", BundledUiRouter.guessMimeType("web/index.html"))
        assertEquals("application/json", BundledUiRouter.guessMimeType("web/offline/steam-experience.json"))
        assertEquals("image/svg+xml", BundledUiRouter.guessMimeType("web/icon.svg"))
        assertEquals("image/png", BundledUiRouter.guessMimeType("web/icon.png"))
        assertEquals("image/jpeg", BundledUiRouter.guessMimeType("web/bg.jpg"))
        assertEquals("image/webp", BundledUiRouter.guessMimeType("web/bg.webp"))
        assertEquals("image/x-icon", BundledUiRouter.guessMimeType("web/favicon.ico"))
        assertEquals("font/woff2", BundledUiRouter.guessMimeType("web/font.woff2"))
        assertEquals("font/woff", BundledUiRouter.guessMimeType("web/font.woff"))
        assertEquals("audio/mpeg", BundledUiRouter.guessMimeType("web/bgm.mp3"))
        assertEquals("audio/ogg", BundledUiRouter.guessMimeType("web/sfx.ogg"))
        assertEquals("audio/wav", BundledUiRouter.guessMimeType("web/click.wav"))
        assertEquals("application/octet-stream", BundledUiRouter.guessMimeType("web/data.bin"))

        assertTrue(BundledUiRouter.isTextMime("text/html"))
        assertTrue(BundledUiRouter.isTextMime("text/css"))
        assertTrue(BundledUiRouter.isTextMime("application/javascript"))
        assertTrue(BundledUiRouter.isTextMime("application/json"))
        assertTrue(BundledUiRouter.isTextMime("image/svg+xml"))
        assertFalse(BundledUiRouter.isTextMime("application/wasm"))
        assertFalse(BundledUiRouter.isTextMime("image/png"))
        assertFalse(BundledUiRouter.isTextMime("font/woff2"))
        assertFalse(BundledUiRouter.isTextMime("application/octet-stream"))
    }

    @Test fun offlineOnlyBlocksApiAndCrossOriginAndNonGetHead() {
        val blockedCases = listOf(
            "https://fungame.farfarfun.com/api" to "GET",
            "https://fungame.farfarfun.com/API/health" to "GET",
            "https://fungame.farfarfun.com/api/auth/session" to "GET",
            "https://fungame.farfarfun.com/api/runs/start" to "POST",
            "https://id.farfarfun.com/login/oauth/authorize?client_id=fungame" to "GET",
            "https://other.farfarfun.com/assets/app.js" to "GET",
            "http://fungame.farfarfun.com/offline" to "GET",
            "https://fungame.farfarfun.com:8443/offline" to "GET",
            "https://user@fungame.farfarfun.com/offline" to "GET",
            "https://fungame.farfarfun.com/home" to "POST",
        )
        for ((url, method) in blockedCases) {
            assertEquals(
                "$method $url",
                BundledRoute.OfflineBlocked,
                BundledUiRouter.decide(url, method, server, bundledUi = true, offlineOnly = true),
            )
        }
    }

    @Test fun offlineOnlyServesSameOriginAssetsAndBlocksSwAndTraversal() {
        assertEquals(
            BundledRoute.ServeAsset("web/offline", fallbackToIndex = true),
            BundledUiRouter.decide("https://fungame.farfarfun.com/offline", "GET", server, bundledUi = true, offlineOnly = true),
        )
        assertEquals(
            BundledRoute.ServeAsset("web/wasm/fungame_core.wasm", fallbackToIndex = false),
            BundledUiRouter.decide("https://fungame.farfarfun.com/wasm/fungame_core.wasm", "GET", server, bundledUi = true, offlineOnly = true),
        )
        assertEquals(
            BundledRoute.ServeAsset("web/offline/steam-experience.json", fallbackToIndex = false),
            BundledUiRouter.decide("https://fungame.farfarfun.com/offline/steam-experience.json", "GET", server, bundledUi = true, offlineOnly = true),
        )
        assertEquals(
            BundledRoute.NotFound,
            BundledUiRouter.decide("https://fungame.farfarfun.com/sw.js", "GET", server, bundledUi = true, offlineOnly = true),
        )
        assertEquals(
            BundledRoute.NotFound,
            BundledUiRouter.decide("https://fungame.farfarfun.com/assets/%2e%2e/secret", "GET", server, bundledUi = true, offlineOnly = true),
        )
    }

    @Test fun injectOfflineFlagHandlesHeadCloseAndFallback() {
        assertEquals(
            "<!doctype html><html><head><script>window.__FUNGAME_OFFLINE__=true;</script><meta charset=\"utf-8\"></head><body></body></html>",
            BundledUiRouter.injectOfflineFlag("<!doctype html><html><head><meta charset=\"utf-8\"></head><body></body></html>"),
        )
        assertEquals(
            "<html><HEAD lang=\"zh\"><script>window.__FUNGAME_OFFLINE__=true;</script><title>FunGame</title></HEAD></html>",
            BundledUiRouter.injectOfflineFlag("<html><HEAD lang=\"zh\"><title>FunGame</title></HEAD></html>"),
        )
        assertEquals(
            "<html><title>FunGame</title><script>window.__FUNGAME_OFFLINE__=true;</script></head><body></body></html>",
            BundledUiRouter.injectOfflineFlag("<html><title>FunGame</title></head><body></body></html>"),
        )
        assertEquals(
            "<script>window.__FUNGAME_OFFLINE__=true;</script><body><h1>Hi</h1></body>",
            BundledUiRouter.injectOfflineFlag("<body><h1>Hi</h1></body>"),
        )
        val already = "<head><script>window.__FUNGAME_OFFLINE__=true;</script></head>"
        assertEquals(already, BundledUiRouter.injectOfflineFlag(already))
    }
}
