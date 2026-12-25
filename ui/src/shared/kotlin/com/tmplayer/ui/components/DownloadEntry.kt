package com.tmplayer.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember

/**
 * What [pick] finds in the download queue [active]. The map changes with every download's progress
 * (every second), so reading it whole composes the reader again whichever video is coming down;
 * this composes it again only when what [pick] found changes. [keys]: whatever [pick] looks up by.
 */
@Composable
fun <T, R> rememberFromDownloads(active: State<Map<Int, T>>, vararg keys: Any?, pick: (Map<Int, T>) -> R): State<R> =
    remember(active, *keys) { derivedStateOf { pick(active.value) } }
