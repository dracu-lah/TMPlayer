package com.tmplayer.ui.browse

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.tmplayer.data.Accounts

/**
 * Starts the search fresh by calling [onExpired] when the old one is stale: restored into a new
 * process, or the app was away for more than two minutes ([SearchLifetime]), or another profile is
 * open. All are checked in composition, so the old words never draw.
 *
 * Away is what [ChatPageVisit] counts, across activities: watching a video, in TMPlayer's player or
 * in an outside one it opened, is not being away. A rotation or a quick switch keeps the search.
 *
 * Call it right after the saved search state is declared, before anything reads that state.
 */
@Composable
internal fun SearchFreshness(
    visit: ChatPageVisit = ChatPageVisit.app,
    processId: String = SearchLifetime.processId,
    account: String = openProfileId(),
    onExpired: () -> Unit,
) {
    val expire by rememberUpdatedState(onExpired)
    // Saved with the state: after a restore these are what the state was typed under.
    var savedProcess by rememberSaveable { mutableStateOf(processId) }
    var savedAccount by rememberSaveable { mutableStateOf(account) }
    var seenExpiries by rememberSaveable { mutableIntStateOf(visit.expiries) }
    remember(visit.expiries, account) {
        // A new process counts its expiries from zero again.
        val stale = savedProcess != processId || savedAccount != account || visit.expiries > seenExpiries
        if (stale) expire()
        savedProcess = processId
        savedAccount = account
        seenExpiries = visit.expiries
    }
}

/** The open profile's id, empty before the profile list is open. */
@Composable
private fun openProfileId(): String = Accounts.book?.list?.collectAsState()?.value?.activeId.orEmpty()
