package com.tmplayer.data

import kotlin.concurrent.Volatile

/**
 * What the Google Play build leaves out, so its listing stays inside Play's IP and metadata rules.
 * One switch, set by the app from the existing Play gate (`BuildConfig.STORE_UPDATES`, the
 * `-PtmPlay=true` build). Every other build, and the desktop, web and iOS apps, keep it off and
 * behave as before.
 */
object PlayPolicy {
    /** True only in the Google Play build. */
    @Volatile
    var storeBuild: Boolean = false
        set(value) {
            field = value
            LibraryIndex.genresAllowed = !value
        }
}
