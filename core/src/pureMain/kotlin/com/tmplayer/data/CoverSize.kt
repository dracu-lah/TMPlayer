package com.tmplayer.data

import com.tmplayer.i18n.L

/**
 * How large the cover art is drawn on a television (user, 2026-12-06): "Bigger cover art on Android
 * TV" and "reduce layout size on TV" were two asks for one choice. It sets the width of a poster in
 * Home's rows, in a chat's grid and on a video's page; the number of columns and the height of a
 * row follow from it, and the text, the focus ring and the focus scale stay as they are. A
 * television's own setting: the phone and the tablet have their own grid and their own interface
 * size. Stored by name, per device; a name this build does not know (a newer version's, a damaged
 * file or backup) reads as [Normal].
 */
enum class CoverSize(
    /** What a poster's width, and the least a grid tile may be, is multiplied by. */
    val factor: Float,
    private val labelText: () -> String,
) {
    Compact(0.85f, { L.interfaceCoverSizeCompact }),
    Normal(1f, { L.interfaceCoverSizeNormal }),
    Large(1.3f, { L.interfaceCoverSizeLarge }),
    ;

    /** The word shown on the Settings row, in the UI language. */
    val label: String get() = labelText()

    /** The next size in [direction], or this one at either end. */
    fun step(direction: Int): CoverSize = entries.getOrNull(ordinal + direction) ?: this

    companion object {
        val DEFAULT = Normal

        fun decode(stored: String?): CoverSize = entries.firstOrNull { it.name == stored } ?: DEFAULT
    }
}
