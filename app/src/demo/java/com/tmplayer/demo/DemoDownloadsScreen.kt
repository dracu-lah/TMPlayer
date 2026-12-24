package com.tmplayer.demo

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.OfflineDownloads
import com.tmplayer.data.ResumeRecord
import com.tmplayer.i18n.L
import com.tmplayer.ui.components.BigEmpty
import com.tmplayer.ui.components.PageHeader
import com.tmplayer.ui.downloads.ActiveDownloadCard
import com.tmplayer.ui.downloads.DownloadCard
import com.tmplayer.ui.downloads.DownloadRow
import com.tmplayer.ui.icons.TmIcons

/**
 * The demo's Downloads page (CP35): the sample videos waiting, coming down, failed or saved, as
 * the real page's cards, with Play, Cancel (Dismiss when failed, Try again) and Remove. It reads
 * [DemoDownloads] only, never the real downloads or the store. The remote starts on the first card.
 */
@Composable
fun DemoDownloadsScreen(onPlay: (DemoClip) -> Unit, onBack: () -> Unit, onBrowse: () -> Unit = onBack) {
    val context = LocalContext.current
    val states by DemoDownloads.state.collectAsStateWithLifecycle()
    BackHandler(onBack = onBack)
    val clips = DemoClips.all.filter { it.slug in states }
    // Coming down first (in the order asked), then the saved.
    val coming = clips.filter { states[it.slug] !is DemoDownload.Done }
    val saved = clips.filter { states[it.slug] is DemoDownload.Done }
    val top = (coming + saved).firstOrNull()
    val first = remember { FocusRequester() }
    // Only the first card entering takes the focus; a list that empties and refills starts there again.
    LaunchedEffect(clips.isEmpty()) {
        if (clips.isNotEmpty()) runCatching { first.requestFocus() }
    }

    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        PageHeader(
            // No own style: the header sets the title style and its colour, a bare style falls back to black.
            title = { Text(L.downloadsTitle) },
            backIcon = TmIcons.ArrowBack,
            backLabel = L.commonBack,
            onBack = onBack,
        )
        if (clips.isEmpty()) {
            // A television needs something under the remote: the real page's way on, to the chats.
            val tv = com.tmplayer.data.FormFactor.isTv(context)
            BigEmpty(
                L.demoDownloadsEmpty,
                icon = TmIcons.Download,
                actionLabel = if (tv) L.browseGoToChats else null,
                onAction = if (tv) onBrowse else null,
            )
            return@Column
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(coming, key = { it.slug }) { clip ->
                val now = states[clip.slug]
                Box(if (clip == top) Modifier.focusRequester(first).focusGroup() else Modifier) {
                    ActiveDownloadCard(
                        progress = progressOf(clip, now),
                        place = coming.indexOf(clip),
                        onPause = {},
                        onResume = { DemoDownloads.start(context, clip) },
                        onCancel = { DemoDownloads.cancel(context, clip.slug) },
                    )
                }
            }
            items(saved, key = { it.slug }) { clip ->
                val file = (states[clip.slug] as DemoDownload.Done).file
                Box(if (clip == top) Modifier.focusRequester(first).focusGroup() else Modifier) {
                    DownloadCard(
                        row = rowOf(clip, file.path),
                        picking = false,
                        checked = false,
                        onPlay = { onPlay(clip) },
                        // A sample is not shared out of the demo.
                        onShare = null,
                        onDelete = { DemoDownloads.cancel(context, clip.slug) },
                        onToggle = {},
                        onHold = null,
                    )
                }
            }
        }
    }
}

private fun requestOf(clip: DemoClip) = DownloadRequest(
    fileId = clip.messageId.toInt(),
    title = clip.title,
    sizeBytes = clip.sizeBytes,
    chatId = clip.chatId,
    messageId = clip.messageId,
    chatTitle = L.demoChatSamples,
    durationSec = clip.durationSec,
    mimeType = "video/mp4",
    fileName = clip.title + ".mp4",
)

private fun progressOf(clip: DemoClip, now: DemoDownload?): OfflineDownloads.Progress {
    val request = requestOf(clip)
    return when (now) {
        is DemoDownload.Running -> OfflineDownloads.Progress(request, now.done, now.total, OfflineDownloads.Stage.Running)
        is DemoDownload.Failed -> OfflineDownloads.Progress(request, 0, clip.sizeBytes, OfflineDownloads.Stage.Failed, failure = now.reason)
        else -> OfflineDownloads.Progress(request, 0, clip.sizeBytes, OfflineDownloads.Stage.Queued)
    }
}

private fun rowOf(clip: DemoClip, path: String) = DownloadRow(
    key = clip.slug,
    title = clip.title,
    bytes = clip.sizeBytes,
    totalBytes = clip.sizeBytes,
    complete = true,
    record = ResumeRecord(
        chatId = clip.chatId,
        messageId = clip.messageId,
        fileId = clip.messageId.toInt(),
        title = clip.title,
        chatTitle = L.demoChatSamples,
        sizeBytes = clip.sizeBytes,
        durationSec = clip.durationSec,
        positionMs = 0,
        durationMs = 0,
        updatedAt = 0,
        localPath = path,
    ),
    chatTitle = L.demoChatSamples,
    durationSec = clip.durationSec,
)
