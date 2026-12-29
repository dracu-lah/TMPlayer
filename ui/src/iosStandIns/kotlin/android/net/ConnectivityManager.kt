package android.net

/**
 * Android's ConnectivityManager as far as the player reads it: whether the line costs by the byte.
 * iOS's path monitor knows (cellular, a hotspot, Low Data Mode); it is :ios's NetworkMonitor, which
 * sets [meteredNow] when it starts. Until it does, a line is not metered, as Android's unknown reads.
 */
class ConnectivityManager internal constructor() {
    val isActiveNetworkMetered: Boolean get() = meteredNow()

    /** iOS has no Data Saver of this kind; Low Data Mode already counts as metered. */
    val restrictBackgroundStatus: Int get() = RESTRICT_BACKGROUND_STATUS_DISABLED

    companion object {
        const val RESTRICT_BACKGROUND_STATUS_DISABLED = 1
        const val RESTRICT_BACKGROUND_STATUS_ENABLED = 3

        /** Set by the network monitor; the answer to [isActiveNetworkMetered]. */
        var meteredNow: () -> Boolean = { false }

        internal val Shared = ConnectivityManager()
    }
}
