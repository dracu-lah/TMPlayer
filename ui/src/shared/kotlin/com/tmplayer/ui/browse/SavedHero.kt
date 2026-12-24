package com.tmplayer.ui.browse

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.tmplayer.data.FeaturedPick
import com.tmplayer.data.HomeFeatured
import com.tmplayer.data.HomeRow
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SettingsStore

/**
 * Whether this visit to Home stays without a carousel because the last decision was "nothing to
 * feature" ([HomeViewModel.savedHero] empty as Home opened): pages found while it is up wait for
 * the next visit, rather than push the rows down. Lifted for good once the saved answer is
 * forgotten, by a refresh the viewer asks for.
 */
@Composable
fun noHeroHeld(savedHero: List<String>?): Boolean {
    val held = remember { booleanArrayOf(savedHero?.isEmpty() == true) }
    if (savedHero == null) held[0] = false
    return held[0]
}

/**
 * The carousel pages [savedHero] names, to stand until this run's are decided, so the first frame
 * has the carousel where it stays. Found only in [rows], which are already filtered, and in [art]
 * by way of their Continue watching cards ([HomeFeatured.saved]).
 */
@Composable
fun rememberSavedPages(savedHero: List<String>?, rows: List<HomeRow>, art: Map<String, MediaItem>): List<FeaturedPick>? =
    remember(savedHero, rows, art) {
        HomeFeatured.saved(
            keys = savedHero,
            entries = rows.firstNotNullOfOrNull { it as? HomeRow.Recent }?.entries.orEmpty(),
            watching = rows.firstNotNullOfOrNull { it as? HomeRow.Continue }?.records.orEmpty()
                .mapNotNull { art[SettingsStore.progressKey(it.chatId, it.messageId)] },
        )
    }
