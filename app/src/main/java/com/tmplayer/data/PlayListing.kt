package com.tmplayer.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tmplayer.BuildConfig
import com.tmplayer.ui.openWeb
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * Pointing the GitHub build at TMPlayer on Google Play, a separate app (org.tmplayer) with its own
 * key. Whether the page is live comes from the update feed ([Release.playListed]); the address is
 * only ever [URL], never one out of the feed.
 */
object PlayListing {
    const val PACKAGE = "org.tmplayer"
    const val URL = "https://play.google.com/store/apps/details?id=$PACKAGE"
    private const val MARKET = "market://details?id=$PACKAGE"
    private const val PLAY_STORE = "com.android.vending"

    /** The GitHub build alone: not Google Play's own, not F-Droid's, not the preview. */
    val githubBuild: Boolean get() = BuildConfig.UPDATE_CHECK && !BuildConfig.STORE_UPDATES

    fun offered(githubBuild: Boolean, listed: Boolean, storeHere: Boolean, installed: Boolean, kids: Boolean): Boolean =
        githubBuild && listed && storeHere && !installed && !kids

    /** [offered] for this device. A Fire TV or a phone without Google has no Play Store: nothing shows. */
    fun offeredHere(context: Context, listed: Boolean, kids: Boolean): Boolean =
        listed && offered(githubBuild, listed, has(context, PLAY_STORE), has(context, PACKAGE), kids)

    private fun has(context: Context, name: String): Boolean =
        runCatching { context.packageManager.getApplicationInfo(name, 0).enabled }.getOrDefault(false)

    /** The Play Store's page, or, away from a television, the web one where the store does not answer. */
    fun open(context: Context): Boolean = runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(MARKET)).setPackage(PLAY_STORE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }.isSuccess || (!FormFactor.isTv(context) && openWeb(context, URL, outside = true))
}

/** Whether Settings, About has its Google Play row. */
@Composable
fun rememberPlayOffered(): Boolean {
    val context = LocalContext.current
    val offered = remember(context) {
        val settings = SettingsStore(context.applicationContext)
        combine(settings.playListed, settings.appLock.map { it.kids }) { listed, kids -> PlayListing.offeredHere(context, listed, kids) }
    }
    val shown by offered.collectAsStateWithLifecycle(initialValue = false)
    return shown
}

/**
 * Home's one-time Google Play card. [due] is decided from what is stored at start, so it never shows
 * on a first launch (nothing is learned yet) and never arrives on an open Home; after that it only
 * goes away.
 */
object PlayNotice {
    var due: Boolean by mutableStateOf(false)
}

/** Keeps [PlayNotice.due] for the life of the process. */
suspend fun followPlayNotice(context: Context, settings: SettingsStore) {
    val seen = settings.cardDismissed(CardIds.PLAY_LISTED).first()
    var first = true
    combine(settings.playListed, settings.appLock.map { it.kids }) { listed, kids -> PlayListing.offeredHere(context, listed, kids) }
        .distinctUntilChanged()
        .collect {
            PlayNotice.due = it && (if (first) !seen else PlayNotice.due)
            first = false
        }
}
