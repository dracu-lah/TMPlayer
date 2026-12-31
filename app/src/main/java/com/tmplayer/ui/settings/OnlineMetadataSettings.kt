package com.tmplayer.ui.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.tmplayer.i18n.Translator
import com.tmplayer.online.MetaWords
import com.tmplayer.online.OmdbState
import com.tmplayer.online.OnlineMetadata
import com.tmplayer.online.SpanishTitles
import com.tmplayer.online.TmdbState
import com.tmplayer.ui.auth.PaneField
import com.tmplayer.ui.components.ChoiceLine
import com.tmplayer.ui.components.ChoiceList
import com.tmplayer.ui.components.ChoiceSheet
import com.tmplayer.ui.components.FocusOnOpen
import com.tmplayer.ui.components.TvConfirm
import com.tmplayer.ui.components.rememberToast
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.i18n.spanishTitlesName
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.TileHue
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings, Posters and details: the switch (off until the viewer turns it on), the TMDB key with
 * the viewer's own as an override, the OMDb key the same way, and the cache with its purge. Drawn in every build that set the
 * feature up; without a TMDB key of the build's own, the key row says to add one.
 */
internal fun LazyListScope.onlineMetadataSection(
    toggleModifier: Modifier = Modifier,
    /** Whether the app is in Spanish, which alone offers the choice of Spanish. */
    spanish: Boolean = false,
    /** The row that opens Own keys and services, where the two keys are ([onlineMetadataKeys]). */
    ownKeys: @Composable () -> Unit = {},
) {
    if (OnlineMetadata.current == null) return
    sectionTitle { LocalStrings.current.metadataTitle }
    // Keyed, so a row above that removes itself (Library's Clear history, WP-06) does not dispose
    // these with their positions and drop the remote it has just handed to the posters switch.
    switchItem(key = "metadata_toggle") { MetadataToggleRow(toggleModifier) }
    if (spanish) item(key = "metadata_spanish_titles") { SpanishTitlesRow() }
    switchItem(key = "metadata_trailers") { TrailersInAppToggleRow() }
    switchItem(key = "metadata_skip_times") { SkipTimesToggleRow() }
    switchItem(key = "metadata_search_only_mine") { SearchOnlyMineToggleRow() }
    // The four kinds of skip are one Skip buttons row in Playback now (WP-08); this switch and its
    // privacy line stay with the lookups they ride on.
    item(key = "own_keys") { ownKeys() }
    item(key = "metadata_cache") { MetadataCacheRow() }
}

/** The viewer's own TMDB and OMDb keys, on Own keys and services. */
internal fun LazyListScope.onlineMetadataKeys(onEditKey: () -> Unit, onEditOmdbKey: () -> Unit, first: Modifier = Modifier) {
    if (OnlineMetadata.current == null) return
    item(key = "metadata_tmdb_key") { MetadataKeyRow(onEditKey, first) }
    item(key = "metadata_omdb_key") { OmdbKeyRow(onEditOmdbKey) }
}

@Composable
private fun MetadataToggleRow(modifier: Modifier) {
    val s = LocalStrings.current
    val online = OnlineMetadata.current ?: return
    val settings by online.settings.collectAsState()
    ToggleRow(
        title = s.metadataToggle,
        modifier = modifier,
        subtitle = if (settings.enabled) s.metadataToggleOn else s.metadataToggleOff,
        icon = TmIcons.Image,
        checked = settings.enabled,
        onToggle = { online.setEnabled(!settings.enabled) },
    )
}

/** Latin American or Spanish titles and posters ([SpanishTitles]); the row opens the three choices. */
@Composable
private fun SpanishTitlesRow() {
    val s = LocalStrings.current
    val online = OnlineMetadata.current ?: return
    val settings by online.settings.collectAsState()
    var open by remember { mutableStateOf(false) }
    ActionRow(
        title = s.metadataSpanishTitles,
        subtitle = s.spanishTitlesName(settings.spanishTitles),
        icon = TmIcons.Language,
        onClick = { open = true },
    )
    if (!open) return
    val landing = remember { FocusRequester() }
    ChoiceSheet(title = s.metadataSpanishTitles, onDismiss = { open = false }, onClose = { open = false }) {
        ChoiceList {
            SpanishTitles.entries.forEach { choice ->
                val selected = choice == settings.spanishTitles
                ChoiceLine(
                    title = s.spanishTitlesName(choice),
                    selected = selected,
                    modifier = if (selected) Modifier.focusRequester(landing) else Modifier,
                ) {
                    online.setSpanishTitles(choice)
                    open = false
                }
            }
        }
        FocusOnOpen(landing)
    }
}

/**
 * Trailers in TMPlayer's own player (YouTube's embed, loaded only once a trailer is chosen), or
 * in the YouTube app and the browser. A trailer needs lookups on, but the switch stays there with
 * them off, as the skip buttons' does, so the choice is not lost while lookups are off.
 */
@Composable
private fun TrailersInAppToggleRow() {
    val s = LocalStrings.current
    val online = OnlineMetadata.current ?: return
    val settings by online.settings.collectAsState()
    ToggleRow(
        title = s.metadataTrailersInApp,
        subtitle = s.metadataTrailersInAppDetail,
        icon = TmIcons.Trailer,
        service = com.tmplayer.ui.components.Service.YouTube,
        checked = settings.trailersInApp,
        onToggle = { online.setTrailersInApp(!settings.trailersInApp) },
    )
}

/**
 * The player's skip buttons. The online lists ride on lookups (the title they are asked about is the
 * one the lookup matched), but chapters in the file and the viewer's own marks need no lookup, so
 * the switch is there with lookups off too; the one line under it says what is sent.
 */
@Composable
private fun SkipTimesToggleRow() {
    val s = LocalStrings.current
    val online = OnlineMetadata.current ?: return
    val settings by online.settings.collectAsState()
    ToggleRow(
        title = s.metadataSkipTimes,
        subtitle = s.metadataSkipTimesPrivacy,
        icon = TmIcons.Episodes,
        checked = settings.skipTimes,
        onToggle = { online.setSkipTimes(!settings.skipTimes) },
    )
}

/**
 * "Search only my chats" (issue 44): search lists the videos of the viewer's chats alone, with no
 * online titles above them and no Where to watch. Off by default; it needs no lookups itself, so
 * the switch is there with lookups off too.
 */
@Composable
private fun SearchOnlyMineToggleRow() {
    val s = LocalStrings.current
    val online = OnlineMetadata.current ?: return
    val settings by online.settings.collectAsState()
    ToggleRow(
        title = s.metadataSearchOnlyMine,
        subtitle = if (settings.searchOnlyMine) s.metadataSearchOnlyMineOn else s.metadataSearchOnlyMineOff,
        icon = TmIcons.Search,
        checked = settings.searchOnlyMine,
        onToggle = { online.setSearchOnlyMine(!settings.searchOnlyMine) },
    )
}

@Composable
private fun MetadataKeyRow(onEditKey: () -> Unit, modifier: Modifier = Modifier) {
    val s = LocalStrings.current
    val online = OnlineMetadata.current ?: return
    val settings by online.settings.collectAsState()
    val state = online.tmdbState(settings)
    val trouble = state == TmdbState.NoKey || state == TmdbState.AppKeyRefused || state == TmdbState.OwnKeyRefused
    ActionRow(
        title = s.metadataKey,
        subtitle = MetaWords.key(state),
        icon = TmIcons.Lock,
        tint = if (trouble) Tone.caution else Color.Unspecified,
        // The caution tint is the signal while the key is in trouble, so the logo waits.
        service = if (trouble) null else com.tmplayer.ui.components.Service.Tmdb,
        modifier = modifier,
        onClick = onEditKey,
    )
}

/** The OMDb key, for IMDb's score: the build's, the viewer's own, or none (Wikidata's scores alone). */
@Composable
private fun OmdbKeyRow(onEdit: () -> Unit) {
    val s = LocalStrings.current
    val online = OnlineMetadata.current ?: return
    val settings by online.settings.collectAsState()
    val state = online.omdbState(settings)
    ActionRow(
        title = s.metadataOmdbKey,
        subtitle = MetaWords.omdbKey(state),
        icon = TmIcons.Lock,
        tint = if (state == OmdbState.OwnKeyRefused) Tone.caution else Color.Unspecified,
        service = if (state == OmdbState.OwnKeyRefused) null else com.tmplayer.ui.components.Service.Omdb,
        onClick = onEdit,
    )
}

@Composable
private fun MetadataCacheRow() {
    val s = LocalStrings.current
    val online = OnlineMetadata.current ?: return
    val scope = rememberCoroutineScope()
    val toast = rememberToast()
    var bytes by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { bytes = withContext(Dispatchers.IO) { online.cacheBytes() } }
    var asking by remember { mutableStateOf(false) }
    val clear: () -> Unit = {
        scope.launch {
            withContext(Dispatchers.IO) { online.purge() }
            bytes = 0
            toast(s.metadataCacheCleared)
        }
    }
    ActionRow(
        title = s.metadataClearCache,
        subtitle = if (bytes > 0) s.metadataCacheDetail(Translator.messages.formatter.size(bytes)) else s.metadataCacheEmpty,
        icon = TmIcons.Delete,
        hue = TileHue.Red,
        onClick = { if (bytes > 0) asking = true else clear() },
    )
    if (asking) {
        TvConfirm(
            title = s.confirmMetadataCacheTitle,
            message = s.confirmMetadataCacheMessage(Translator.messages.formatter.size(bytes)),
            confirmLabel = s.commonClear,
            onConfirm = {
                asking = false
                clear()
            },
            onDismiss = { asking = false },
        )
    }
}

/** The viewer's own TMDB key, over Settings. Empty goes back to the build's. */
@Composable
fun MetadataKeyDialog(onClose: () -> Unit) {
    val s = LocalStrings.current
    val online = OnlineMetadata.current ?: return onClose()
    var key by remember { mutableStateOf(online.store.now.ownKey) }
    val field = remember { FocusRequester() }
    TvConfirm(
        title = s.metadataKeyTitle,
        message = MetaWords.keyMessage(online.buildHasKey),
        detail = MetaWords.key(online.tmdbState()),
        confirmLabel = s.commonOk,
        destructive = false,
        icon = TmIcons.Lock,
        focusField = field,
        onDismiss = onClose,
        onConfirm = {
            online.setOwnKey(key)
            onClose()
        },
        extra = {
            PaneField(
                value = key,
                onValueChange = { key = it },
                placeholder = s.metadataKey,
                modifier = Modifier.fillMaxWidth().focusRequester(field),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done, autoCorrectEnabled = false),
            )
        },
    )
}

/** The viewer's own OMDb key, over Settings. Empty goes back to the build's. */
@Composable
fun OmdbKeyDialog(onClose: () -> Unit) {
    val s = LocalStrings.current
    val online = OnlineMetadata.current ?: return onClose()
    var key by remember { mutableStateOf(online.store.now.omdbKey) }
    val field = remember { FocusRequester() }
    TvConfirm(
        title = s.metadataOmdbKeyTitle,
        message = MetaWords.omdbKeyMessage(online.buildHasOmdbKey),
        detail = MetaWords.omdbKey(online.omdbState()),
        confirmLabel = s.commonOk,
        destructive = false,
        icon = TmIcons.Lock,
        focusField = field,
        onDismiss = onClose,
        onConfirm = {
            online.setOmdbKey(key)
            onClose()
        },
        extra = {
            PaneField(
                value = key,
                onValueChange = { key = it },
                placeholder = s.metadataOmdbKey,
                modifier = Modifier.fillMaxWidth().focusRequester(field),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done, autoCorrectEnabled = false),
            )
        },
    )
}
