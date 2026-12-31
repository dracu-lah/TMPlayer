package com.tmplayer.ui.i18n

import com.tmplayer.i18n.Strings
import com.tmplayer.online.SpanishTitles

/** The words for a [choice] of Spanish titles and posters, in Settings on every device. */
fun Strings.spanishTitlesName(choice: SpanishTitles): String = when (choice) {
    SpanishTitles.Automatic -> settingsLanguageAutomatic
    SpanishTitles.LatinAmerica -> metadataSpanishLatin
    SpanishTitles.Spain -> metadataSpanishSpain
}
