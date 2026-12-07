package com.tmplayer.ui.browse

import com.tmplayer.data.NetworkFacts
import com.tmplayer.data.NetworkStatus
import com.tmplayer.data.Td
import com.tmplayer.data.TelegramLink
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow

/**
 * How long an empty Home waits for its first rows before it says there is nothing to show
 * ([HomeEmptyCard]). Telegram being slow is never a reason to stop: the placeholders stay, and
 * after 3 s they turn into "Still loading" with Retry (docs/agents/motion.md). Only a device with no
 * network at all gives up after [NO_NETWORK_MS], so a first run offline still says what to do.
 *
 * The wait used to end once Telegram was not connected after 10 s. That flag is false from the
 * start until TDLib's line is up, so on the Mi TV stick, still Connecting at 19 s, Home said
 * "Nothing to show from your chosen chats yet" until its rows came at 35 s (2026-12-07).
 */
object HomeWait {
    /** How long an empty Home waits before a device with no network gives up on its rows. */
    const val NO_NETWORK_MS = 10_000L

    /**
     * How long Home's placeholders wait before "Still loading" and Retry when last session's saved
     * Home was read: the rows are being built from it, which took up to 7 s on a 1 GB TV (TV pass 2,
     * 2026-12-08), and Retry there only asked Telegram again for rows already in hand.
     */
    const val SAVED_STALL_MS = 15_000L

    /**
     * Whether there is no network at all: the device says so ([NetworkStatus.Offline]), or TDLib is
     * waiting for one. Starting, connecting (however long it takes) and updating are not this.
     */
    fun noNetwork(network: NetworkFacts, link: TelegramLink): Boolean =
        network.status == NetworkStatus.Offline || link == TelegramLink.WaitingForNetwork

    /** [noNetwork] as the process sees it; one flow, so a screen that keys on it keeps its key. */
    val noNetwork: Flow<Boolean> by lazy { combine(Td.network, Td.link, ::noNetwork).distinctUntilChanged() }

    /**
     * True once an empty Home may stop waiting for its rows: [NO_NETWORK_MS] after it began, and
     * only while [noNetwork] says so. False again when the network comes back.
     */
    fun givenUp(noNetwork: Flow<Boolean>): Flow<Boolean> = flow {
        emit(false)
        delay(NO_NETWORK_MS)
        emitAll(noNetwork)
    }.distinctUntilChanged()
}
