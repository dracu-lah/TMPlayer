package com.tmplayer.data

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * Storage sizes as Android's own settings write them (Q2): `Formatter.formatShortFileSize`, in
 * thousands on Android 8 and later, in the app's language rather than the system's. Installed as
 * [com.tmplayer.i18n.SizeText.platform], the one seam every size on screen goes through.
 */
object AndroidSizeText {

    /** The context the last language was formatted in, kept: making one per size is not cheap. */
    @Volatile
    private var last: Pair<Locale, Context>? = null

    fun install(context: Context) {
        val app = context.applicationContext
        com.tmplayer.i18n.SizeText.platform = { bytes, locale -> android.text.format.Formatter.formatShortFileSize(contextFor(app, locale), bytes) }
    }

    private fun contextFor(app: Context, locale: Locale): Context {
        last?.let { (kept, context) -> if (kept == locale) return context }
        val config = Configuration(app.resources.configuration).apply { setLocale(locale) }
        return app.createConfigurationContext(config).also { last = locale to it }
    }
}
