package com.tmplayer.data

/**
 * The TDLib options set once a session is ready ([Td]'s `onReady`), as plain values so a test can
 * check them without TDLib.
 *
 * Every one of them stays on this device: none is sent to Telegram's servers. Some option names
 * look local and are not (`disable_top_chats` turns the account's top peers off on the server,
 * `online` sets the viewer's status), so [LOCAL_ONLY] lists the ones read in TDLib's source to
 * change only its own behaviour, and the test fails on any other name.
 */
object TdStartOptions {

    /** Name to value: a Boolean or an Int, the two kinds set here. */
    val ON_READY: List<Pair<String, Any>> = listOf(
        // Cheap wins on a 1 GB stick: no animated stickers or presence chatter we never render.
        "ignore_inline_thumbnails" to false,
        "disable_animated_emoji" to true,
        "ignore_background_updates" to true,
        "message_unload_delay" to 300,
        // TDLib counts every byte it moves, and with the counts kept (the default) it writes them
        // to its binlog each time about 10 KB more has come in on a network thread
        // (tdnet NetStats.h, NetStatsManager::save_stats): about a hundred small writes a second
        // while a video streams at 1 MB/s, on the slow flash of a TV stick, and a binlog
        // that grows between compactions and is read back whole at the next cold start. Nothing
        // in TMPlayer shows the counts (getNetworkStatistics is never asked), and with this on
        // TDLib still counts in memory, so a later "data used" screen could read this run's.
        "disable_persistent_network_statistics" to true,
    )

    /**
     * Options read in TDLib 1.8.70's source (`td/telegram/OptionManager.cpp` and the managers it
     * calls) to change only this device's TDLib, never a setting on the server.
     */
    val LOCAL_ONLY: Set<String> = setOf(
        "ignore_inline_thumbnails",
        "disable_animated_emoji",
        "ignore_background_updates",
        "message_unload_delay",
        "disable_network_statistics",
        "disable_persistent_network_statistics",
        "use_storage_optimizer",
    )
}
