package com.tmplayer.demo

import android.content.Context
import com.tmplayer.BuildConfig
import com.tmplayer.online.HttpTransport
import com.tmplayer.online.MetadataCache
import com.tmplayer.online.MetadataStore
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.promo.PromoCatalog
import java.io.File

/**
 * Metadata for the demo (CP35): [OnlineMetadata] over [PromoCatalog.Canned], which answers from
 * the fixture and never touches the network, so an invented title can not come back with a real
 * title's poster. Its files live in `cacheDir/demo/metadata`, which `DemoSession` deletes. The
 * lookups [OnlineMetadata.current] had before are put back by [restore].
 */
object DemoMetadata {

    private var before: OnlineMetadata? = null
    private var installed = false

    /** The answers the demo's lookups get: the fixture's, in memory. Never a real host. */
    internal fun transport(pictures: PromoCatalog.Pictures): HttpTransport = PromoCatalog.Canned(pictures)

    /** Puts the demo's lookups in place of [OnlineMetadata.current], remembering the old ones. */
    fun install(context: Context) = install(context, transport(DemoPictures.reader(context)))

    internal fun install(context: Context, http: HttpTransport) {
        if (installed) return
        val dir = File(DemoSession.dir(context), "metadata").apply { deleteRecursively() }
        val store = MetadataStore(File(dir, "metadata.properties"))
        store.update { it.copy(enabled = true) }
        before = OnlineMetadata.current
        OnlineMetadata.current = OnlineMetadata(
            buildKey = "demo-key",
            store = store,
            cache = MetadataCache(File(dir, "cache")),
            appVersion = BuildConfig.VERSION_NAME,
            http = http,
            demo = true,
        )
        installed = true
    }

    /** Puts back the lookups [install] replaced. Safe to call twice, or without [install]. */
    fun restore() {
        if (!installed) return
        OnlineMetadata.current = before
        before = null
        installed = false
    }
}
