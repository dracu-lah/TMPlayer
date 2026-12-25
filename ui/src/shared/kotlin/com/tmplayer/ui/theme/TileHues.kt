package com.tmplayer.ui.theme

import androidx.compose.ui.graphics.Color
import com.tmplayer.data.SettingsGroup

/**
 * The twelve fills of the settings tiles, the storage parts, the tick circles and the intro art
 * (UI refresh, UR-D0). One [fill] in the light and the dark theme (D15), always under a white
 * glyph: each holds white at 4.5:1 or more and the page's surface at 3:1 or more in light, dark
 * and pure black (`TileHuesContrastTest`), so a tile, a tick ring and a donut slice read on any
 * card. [Red] is for destructive rows only.
 */
enum class TileHue(val fill: Color) {
    Blue(Color(0xFF1A72E8)),
    Sky(Color(0xFF1D7EAD)),
    Cyan(Color(0xFF1E8192)),
    Teal(Color(0xFF1E847A)),
    Green(Color(0xFF23891A)),
    Amber(Color(0xFFA26A1B)),
    Orange(Color(0xFFBD5A1B)),
    Red(Color(0xFFE42628)),
    Pink(Color(0xFFD33490)),
    Violet(Color(0xFF9550EC)),
    Indigo(Color(0xFF6566EC)),
    Slate(Color(0xFF6A7888)),
    ;

    /** The glyph drawn on every tile. */
    val glyph: Color get() = Color.White
}

/** Which [TileHue] each page, row and part of the refreshed screens takes. */
object SettingsHues {
    /** A page of Settings (and the tile of its row in the category list). */
    fun of(group: SettingsGroup): TileHue = when (group) {
        SettingsGroup.Accounts -> TileHue.Blue
        SettingsGroup.Playback -> TileHue.Pink
        SettingsGroup.Subtitles -> TileHue.Violet
        SettingsGroup.Storage -> TileHue.Green
        SettingsGroup.Appearance -> TileHue.Amber
        SettingsGroup.Library -> TileHue.Teal
        SettingsGroup.Privacy -> TileHue.Indigo
        SettingsGroup.Notifications -> TileHue.Orange
        SettingsGroup.Help -> TileHue.Cyan
        SettingsGroup.Troubleshooting -> TileHue.Slate
        SettingsGroup.SetupChoices -> TileHue.Sky
        SettingsGroup.OwnKeys -> TileHue.Violet
        SettingsGroup.About -> TileHue.Slate
    }

    /**
     * Rows that open a page of their own take that page's hue, not their group's (U-D3): the two
     * sub-pages of Help and Own keys and services. Every other row opens nothing, or takes its group's hue.
     */
    val pageRows: Map<String, TileHue> = mapOf(
        "setup_choices" to of(SettingsGroup.SetupChoices),
        "troubleshooting" to of(SettingsGroup.Troubleshooting),
        "own_keys" to of(SettingsGroup.OwnKeys),
        "own_keys_subtitles" to of(SettingsGroup.OwnKeys),
    )

    /** Rows that end something (sign out, remove): a red tile and a red title. */
    val destructiveRows: Set<String> = setOf("sign_out", "remove_all_accounts")

    /** The tile of the row [rowId] on [group]'s page. */
    fun ofRow(rowId: String, group: SettingsGroup): TileHue =
        if (rowId in destructiveRows) TileHue.Red else pageRows[rowId] ?: of(group)

    /** The parts of the storage donut and its tick circles (D5). */
    object Storage {
        val RecentlyPlayed = TileHue.Blue
        val Unfinished = TileHue.Amber
        val Pictures = TileHue.Teal
        val Unmatched = TileHue.Pink
        val Downloads = TileHue.Violet
    }

    /** The intro's four pages, in order. */
    val intro: List<TileHue> = listOf(TileHue.Sky, TileHue.Orange, TileHue.Violet, TileHue.Indigo)
}

/**
 * The colour of a section header's words: the [accent] where it reads on the [background] at AA
 * (4.5:1), else the page's [text] colour. Not every accent does in every theme (Red in dark is
 * 4.03:1), and a header must always be legible.
 */
fun headerTextColor(accent: Color, background: Color, text: Color): Color =
    if (contrastRatio(accent, background) >= 4.5f) accent else text
