package com.farfarfun.fungame

/**
 * Optional JNI bridge to Rust `libfungame_core.so` (64-bit C-ABI `fg_native_*`).
 *
 * The Android shell loads `@farfarfun/fungame-web` (which already runs `fungame_core.wasm`
 * inside Android System WebView), and can optionally load `libfungame_core.so` natively
 * when offline native execution is preferred.
 */
object RustCoreJni {
    private var loaded: Boolean = false

    fun ensureLoaded(): Boolean {
        if (loaded) return true
        return try {
            System.loadLibrary("fungame_core")
            loaded = true
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        }
    }

    external fun nativeSupportedGames(): String
    external fun nativeSessionCreate(gameId: Int, levelJson: String): String
    external fun nativeSessionDispatch(handle: Int, actionJson: String): String
    external fun nativeSessionSnapshot(handle: Int): String
    external fun nativeSessionFinalize(handle: Int, ctxJson: String): String
    external fun nativeSessionDestroy(handle: Int)
}
