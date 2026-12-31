package com.tmplayer.data

/**
 * What the detail panel offers for one video, in the order it offers it.
 *
 * Worked out here, away from any screen, so the phone's sheet, the television's side pane and the
 * desktop's pane agree line for line, and so the rules that matter (a chat that restricts saving
 * content gets no way of keeping a copy) are tested once rather than trusted three times.
 */
enum class DetailAction {
    /** Carries on from the saved position. Offered instead of [Play] when there is one. */
    Resume,
    Play,

    /**
     * Plays in TMPlayer's own player although another app is the default player (PR4): the way
     * back, offered whenever the Default player setting is not TMPlayer. See [DetailContext.externalDefault].
     */
    PlayInTmPlayer,

    /** From the first frame, forgetting the saved position. Only beside [Resume]. */
    StartOver,
    MarkWatched,
    MarkUnwatched,

    /** Puts this one video on Watch later, without starring its chat. See [WatchLaterStore]. */
    AddWatchLater,
    RemoveWatchLater,

    /** Puts the video in one of the viewer's named lists, or makes one ([NamedLists], HX43). */
    AddToList,

    /**
     * Takes the video out of History: its saved place and its watched tick, every copy of it
     * ([HistoryEdits]). Offered while it is part way through.
     */
    RemoveFromHistory,

    /** Fetch the file into Downloads. */
    Download,

    /**
     * Where [Download] would stand, for a video whose chat does not allow saving: drawn greyed out,
     * downloads nothing, and a press says why. [DetailActions.heldMenu] leaves it out.
     */
    DownloadNotAllowed,

    /** The whole file is in the watch cache already: move it into Downloads without fetching. */
    SaveToDownloads,

    /** Already in Downloads; says so, and closes the panel. */
    InDownloads,
    RemoveDownload,

    /** On the download queue but held or failed: puts it back to work. Always beside [CancelDownload]. */
    ResumeDownload,

    /** On the download queue at some stage; takes it off. */
    CancelDownload,

    /** Starts picking several videos at once, which is for downloading them. */
    SelectVideos,
    Share,
    OpenElsewhere,
    CopyLink,

    /** The chat the video was posted in, from a panel opened outside it (Home, search). */
    OpenChat,

    /** "Not the same video": takes this copy out of the tile it was folded into. See [VideoCorrection]. */
    SplitCopy,

    /** Undoes [SplitCopy]. */
    JoinCopies,
    /** "Same video as...": join this card with another of a like name ([HandMerge]). */
    SameVideoAs,

    /**
     * "Fix this video" (2026-12-05): one sheet for the name, the match (automatic, a TMDB title the
     * viewer picks, or none) and an opt in report of the title to the developer ([VideoFix]). In
     * place of the four lines it replaced: Rename, Wrong match (and its undo), Choose the right
     * poster and Wrong title?. Offered wherever the panel takes corrections, also when nothing matched.
     */
    FixVideo,

    /** "Videos in the comments": the videos posted under a channel post (CP81). */
    CommentVideos,

    /** Copies the finished download out: the phone's gallery, or a folder on the desktop (CP82). */
    ExportCopy,

    /** Reports the video's message to Telegram's moderators, with Telegram's own reasons (CP35 DM14). */
    Report,
}

/** Everything [DetailActions.of] needs to know about the video and where the panel was opened. */
data class DetailContext(
    /** False when the chat or the message restricts saving content. See [ContentProtection]. */
    val canBeSaved: Boolean,
    /** The saved position, 0 for none. */
    val resumeMs: Long = 0,
    /** On the Watched list. */
    val finished: Boolean = false,
    /** On Watch later; null where the panel does not offer that list at all. */
    val watchLater: Boolean? = null,
    /** The panel can put the video in a named list ([DetailAction.AddToList]). */
    val lists: Boolean = false,
    /** In the Downloads folder. */
    val inDownloads: Boolean = false,
    /**
     * Not this file but another copy of the same video is in the Downloads folder, so the video is
     * kept already and a second size of it is not what anybody asked for.
     */
    val copyInDownloads: Boolean = false,
    /** Whole in the watch cache. */
    val cached: Boolean = false,
    /** On the download queue, at any stage. */
    val downloading: Boolean = false,
    /** [downloading], and nothing moves it until somebody asks: paused, or failed. */
    val downloadHeld: Boolean = false,
    /** A held menu over a list where several videos can be ticked; never set on the video's page. */
    val canSelect: Boolean = false,
    /** The platform has another app to hand the file to (the phone; not the television). */
    val canHandOff: Boolean = false,
    /** The platform has a clipboard worth a link (the phone and the desktop, not the television). */
    val hasClipboard: Boolean = false,
    /** Opened outside the video's chat, so going to that chat is a step somewhere. */
    val outsideChat: Boolean = false,
    /** The panel can take the viewer's corrections ([VideoCorrection]); off where nothing would redraw. */
    val canCorrect: Boolean = false,
    /** The tile stands for several copies of one video. */
    val grouped: Boolean = false,
    /** The viewer set this file apart already. */
    val separated: Boolean = false,
    /** The viewer kept this card's years apart ([VideoCorrection.unmerged]). */
    val unmerged: Boolean = false,
    /** "Same video as..." makes sense for it ([HandMerge.offered]). */
    val joinable: Boolean = false,
    /** A provider's poster and words are shown for it. */
    val matched: Boolean = false,
    /** The viewer turned the provider's match down already. */
    val wrongMatch: Boolean = false,
    /** How many comments the post has (a channel post with a discussion group), 0 for none. */
    val comments: Int = 0,
    /** The platform can copy a finished download out (the phone's gallery, a desktop folder). */
    val canExport: Boolean = false,
    /** The panel can take the video out of History ([DetailAction.RemoveFromHistory]). */
    val canRemoveFromHistory: Boolean = false,
    /** It stands in Continue watching with no place of its own, as an up next card does. */
    val inContinue: Boolean = false,
    /** The Default player setting names another app or asks (PR4), so TMPlayer's own player is one line away. */
    val externalDefault: Boolean = false,
    /** Another app can be fed a video that is not all here, as a stream (the phone), so Open in another app need not wait for the whole file. */
    val canStreamElsewhere: Boolean = false,
    /** The build has a title inbox and the file has a name worth sending ([TitleReports.canReport]): "Fix this video" offers its report. */
    val canReportTitle: Boolean = false,
    /** The platform can report the video's message to Telegram ([DetailAction.Report]): Android, for a message of a chat. */
    val canReport: Boolean = false,
    /**
     * The reviewer demo (CP35): its videos have no Telegram message, so Share, Open in another app,
     * Save to gallery, Copy link and the comments are left out. Report stays and only says so.
     */
    val demo: Boolean = false,
)

/** A held menu's lines: [main] shown at once, [more] behind the More line. */
data class HeldMenu(val main: List<DetailAction>, val more: List<DetailAction>)

object DetailActions {

    fun of(context: DetailContext): List<DetailAction> = buildList {
        val resuming = context.resumeMs > 0
        if (resuming) {
            add(DetailAction.Resume)
            add(DetailAction.StartOver)
        } else {
            add(DetailAction.Play)
        }
        // Never locked into another app: the way back sits right under Play.
        if (context.externalDefault) add(DetailAction.PlayInTmPlayer)
        // A held menu over a list that ticks: marking works there too, so a restricted chat keeps it.
        if (context.canSelect) add(DetailAction.SelectVideos)
        add(if (context.finished) DetailAction.MarkUnwatched else DetailAction.MarkWatched)
        // Nothing is copied, only remembered, so a chat that restricts saving keeps this too.
        context.watchLater?.let { add(if (it) DetailAction.RemoveWatchLater else DetailAction.AddWatchLater) }
        // A list keeps a name, never a copy: a restricted chat's video may go in one too.
        if (context.lists) add(DetailAction.AddToList)
        when {
            // On the queue already: the one thing left to offer is taking it off again.
            context.downloading -> {
                if (context.downloadHeld) add(DetailAction.ResumeDownload)
                add(DetailAction.CancelDownload)
            }
            // A copy the viewer made before the chat restricted saving is theirs to delete, so
            // these two stay even when saving is now refused.
            context.inDownloads -> {
                add(DetailAction.InDownloads)
                // The demo's saved clips are removed from its Downloads page, which has no index record to delete here.
                if (!context.demo) add(DetailAction.RemoveDownload)
            }
            // Said, not offered again. No Remove here: that copy's own page is where it goes.
            context.copyInDownloads -> add(DetailAction.InDownloads)
            // Restricted: streaming only, no copy of its own for the viewer.
            !context.canBeSaved -> add(DetailAction.DownloadNotAllowed)
            context.cached -> add(DetailAction.SaveToDownloads)
            else -> add(DetailAction.Download)
        }
        // Both pass the file to somebody else's app, which is a copy leaving Telegram's hands. Share
        // only once the whole file is here; Open in another app also for a video still coming down
        // where the platform can stream it to the app (half a file handed over stops after two minutes).
        val whole = context.inDownloads || context.cached
        if (context.canHandOff && context.canBeSaved && !context.demo) {
            if (whole) add(DetailAction.Share)
            if (whole || context.canStreamElsewhere) add(DetailAction.OpenElsewhere)
        }
        if (context.canExport && !context.demo && KeepRules.mayExport(context.canBeSaved, context.inDownloads)) add(DetailAction.ExportCopy)
        if (context.comments > 0 && !context.demo) add(DetailAction.CommentVideos)
        if (context.outsideChat) add(DetailAction.OpenChat)
        // Only for a video part way through: a finished one leaves History by Mark as unwatched,
        // and two buttons doing the same would only ask which to press.
        if (context.canRemoveFromHistory && (resuming || context.inContinue)) add(DetailAction.RemoveFromHistory)
        // Last, being repairs rather than things to do with the video. Each one has its undo.
        if (context.canCorrect) {
            if (context.separated || context.unmerged) add(DetailAction.JoinCopies)
            // Years kept apart can still leave copies of one year together, to be split further.
            if (context.grouped && !context.separated) add(DetailAction.SplitCopy)
            if (context.joinable && !context.demo) add(DetailAction.SameVideoAs)
            // Wrong or missing posters are the common complaint, so it is there even when lookups
            // found nothing: the sheet says plainly when they are off.
            // The demo's clips have no online match, and no title to correct.
            if (!context.demo) add(DetailAction.FixVideo)
        }
        // At the very end: rarely wanted, and never the line a remote lands on by habit.
        if (context.canReport) add(DetailAction.Report)
    }

    /** The most lines a held menu shows before the rest move under More. */
    const val HELD_MENU_LINES = 8

    /**
     * The held menu's order (UX-B), the same on every page: Play or Resume, Select, Watched, Watch later,
     * a list, the download line, then Remove from history, then the rest. Past [HELD_MENU_LINES] lines
     * the rest go under More. [own] counts the lines the menu adds itself (Details, a page's Remove).
     */
    fun heldMenu(actions: List<DetailAction>, own: Int): HeldMenu {
        // A held menu lists what can be done; the greyed out Download belongs to the detail sheet.
        val sorted = actions.filter { it != DetailAction.DownloadNotAllowed }.sortedBy(::heldRank)
        val rest = sorted.filter { heldRank(it) == REST }
        // One line under More would only trade it for the word More.
        if (sorted.size + own <= HELD_MENU_LINES || rest.size < 2) return HeldMenu(sorted, emptyList())
        return HeldMenu(sorted - rest.toSet(), rest)
    }

    /** True for the lines a page's own Remove goes under ([heldMenu]). */
    fun beforePageRemove(action: DetailAction): Boolean = heldRank(action) <= DOWNLOAD_RANK

    /**
     * The group of a held menu's line, for the cards it is drawn in: 0 playing and selecting, 1 what
     * the viewer keeps about the video (watched, Watch later, a list, the download lines), 2 Remove
     * from history and the rest. Never lower than the group of the line above, in [heldMenu]'s order.
     */
    fun heldGroup(action: DetailAction): Int = when {
        // Left out of a held menu, but a download line wherever else it is grouped.
        action == DetailAction.DownloadNotAllowed -> 1
        heldRank(action) <= SELECT_RANK -> 0
        heldRank(action) <= DOWNLOAD_RANK -> 1
        else -> 2
    }

    private const val SELECT_RANK = 1
    private const val DOWNLOAD_RANK = 5
    private const val REST = 7

    private fun heldRank(action: DetailAction): Int = when (action) {
        DetailAction.Resume, DetailAction.Play -> 0
        DetailAction.SelectVideos -> SELECT_RANK
        DetailAction.MarkWatched, DetailAction.MarkUnwatched -> 2
        DetailAction.AddWatchLater, DetailAction.RemoveWatchLater -> 3
        DetailAction.AddToList -> 4
        DetailAction.Download, DetailAction.SaveToDownloads, DetailAction.InDownloads,
        DetailAction.RemoveDownload, DetailAction.ResumeDownload, DetailAction.CancelDownload,
        -> DOWNLOAD_RANK
        DetailAction.RemoveFromHistory -> 6
        else -> REST
    }

    /** True for every action that makes or hands over a copy, which a restricted chat never gets. */
    fun keepsACopy(action: DetailAction): Boolean = action in COPYING

    private val COPYING = setOf(
        DetailAction.Download,
        DetailAction.SaveToDownloads,
        DetailAction.Share,
        DetailAction.OpenElsewhere,
        DetailAction.CopyLink,
        DetailAction.ExportCopy,
    )
}
