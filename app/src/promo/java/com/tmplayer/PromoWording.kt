package com.tmplayer

import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.tmplayer.i18n.Languages
import com.tmplayer.i18n.Translator
import kotlinx.coroutines.launch

/**
 * The promo build's wording for public pictures: where the real app says "Film" or "Movies" (a
 * choice the app keeps), a picture on the site or in a store listing must say "video" (the public
 * copy rule), so English in this build reads from a tiny overlay catalog over the real one. It
 * is a promo-only language tag whose own text is these four entries and whose every other key
 * falls back to the real English; the real app, its catalogs and the other languages are untouched.
 *
 * The app picks its language again whenever the saved choice changes, which would drop the overlay,
 * so [install] keeps putting it back while the language in force is English.
 */
internal object PromoWording {
    /** An English locale with a private-use subtag, so numbers and dates still read English. */
    private const val TAG = "en-x-promo"

    private const val CATALOG = """{
      "home": {"featured_film": "Video", "row_chat_movies": "Videos in {chat}", "row_movies": "Videos"},
      "poster": {"film": "Video"}
    }"""

    fun install(activity: ComponentActivity) {
        Translator.provide(TAG, CATALOG)
        activity.lifecycleScope.launch {
            Translator.active.collect { if (it.tag == Languages.ENGLISH) Translator.use(TAG) }
        }
    }
}
