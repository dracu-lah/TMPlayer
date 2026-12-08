package com.tmplayer

/**
 * The debug tools' words ("No poster only"): the debug and preview (com.tmplayer.test) builds alone
 * compile `com.tmplayer.dev.NoPosterDebug` (src/dev), found by name, so a release has no trace of the
 * switch or its English words (R8 keeps the class in preview: proguard-rules.pro). Reflection is
 * Android's, so iOS leaves this file out and has a no-op of the same name (src/iosMain).
 */
internal object NoPosterDebugHook {
    fun install() {
        if (BuildConfig.DEBUG || BuildConfig.APPLICATION_ID.endsWith(".test")) {
            runCatching { Class.forName("com.tmplayer.dev.NoPosterDebug").getMethod("install").invoke(null) }
        }
    }
}
