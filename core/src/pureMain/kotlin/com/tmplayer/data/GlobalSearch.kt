package com.tmplayer.data


import com.tmplayer.online.ChatLanguageHints
import com.tmplayer.online.MetaKind
import com.tmplayer.online.MetaQuery
import com.tmplayer.online.PosterChoice
import com.tmplayer.platform.currentYear

/**
 * A chat as a search result draws it: enough for an avatar and a name, read from `getChat` as the
 * page comes in, so a video from a chat that is not in the loaded list still says where it is.
 */
@androidx.compose.runtime.Immutable
data class ChatBrief(
    val id: Long,
    val title: String,
    val kind: ChatKind,
    val photoFileId: Int = 0,
    val miniThumbnail: ByteArray? = null,
) {
    override fun equals(other: Any?): Boolean =
        other is ChatBrief && id == other.id && title == other.title && kind == other.kind &&
            photoFileId == other.photoFileId && miniThumbnail.contentEquals(other.miniThumbnail)

    override fun hashCode(): Int = (id.hashCode() * 31 + title.hashCode()) * 31 + photoFileId

    companion object {
        fun of(chat: ChatSummary) = ChatBrief(chat.id, chat.title, chat.kind, chat.photoFileId, chat.miniThumbnail)
    }
}

/** Which kind of chat Telegram is asked to search: its own chat type filter, so a server side choice. */
enum class SearchChatType {
    All, Channels, Groups, People;

    /** Whether a chat of [kind] is one of these. */
    fun takes(kind: ChatKind): Boolean = when (this) {
        All -> true
        Channels -> kind == ChatKind.Channel
        Groups -> kind == ChatKind.Group
        People -> kind == ChatKind.Direct || kind == ChatKind.Saved
    }
}

/**
 * The picture size a result must have a copy at. Read off each copy as the detail panel reads it
 * ([MediaFacts]), so it is decided here, after Telegram has answered.
 */
enum class SearchQuality(val tag: String?) {
    Any(null),
    UHD("4K"),
    FullHd("1080p"),
    Hd("720p"),
}

/** The order of the results. Only [BestMatch] is Telegram's question; the rest reorder what came back. */
enum class SearchSort { BestMatch, Newest, BestQuality, Largest }

/** Which cards the kind tab keeps: every card, shows, films, non-show videos, or chats alone. */
enum class SearchKind { All, Shows, Films, Videos, Chats }

/** The filter chips over the results. The defaults are what a search with no chip touched asks. */
data class SearchFilters(
    val chatType: SearchChatType = SearchChatType.All,
    val quality: SearchQuality = SearchQuality.Any,
    /** Leaves out the copies under [SizeFilter.CLIP_MIN]: trailers, samples, clips. */
    val hideSmall: Boolean = false,
    /** On by default: somebody looking for a video does not care which list its chat was filed in. */
    val includeArchived: Boolean = true,
    /** Kind tab (T3.51): screens the answer, never asks Telegram again. */
    val kind: SearchKind = SearchKind.All,
) {
    val isDefault: Boolean get() = this == SearchFilters()

    /** How many filters in the Filters sheet (excluding the top kind tab) are non-default. */
    fun sheetCount(sort: SearchSort = SearchSort.BestMatch): Int {
        var count = 0
        if (chatType != SearchChatType.All) count++
        if (quality != SearchQuality.Any) count++
        if (hideSmall) count++
        if (!includeArchived) count++
        if (sort != SearchSort.BestMatch) count++
        return count
    }

    /** What changes the question put to Telegram, as opposed to what only screens its answer. */
    val serverSide: Pair<SearchChatType, Boolean> get() = chatType to includeArchived

    /**
     * The filters as one short line for the device's settings (remembered per device, SRCH):
     * `kind,chatType,quality,hideSmall,includeArchived` by name. [decode] reads it back.
     */
    fun encode(): String = listOf(kind.name, chatType.name, quality.name, hideSmall, includeArchived).joinToString(",")

    companion object {
        /** The longest stored line read: anything longer is not ours. */
        private const val MAX_STORED = 200

        /**
         * [stored] read back, each part on its own: an unknown or missing part keeps its default,
         * so a line from an older or newer build, cut short or garbage, never throws and never
         * hides results by accident. Null or blank is the defaults.
         */
        fun decode(stored: String?): SearchFilters {
            if (stored.isNullOrBlank() || stored.length > MAX_STORED) return SearchFilters()
            val parts = stored.split(',')
            fun part(i: Int) = parts.getOrNull(i)?.trim().orEmpty()
            val d = SearchFilters()
            return SearchFilters(
                kind = SearchKind.entries.firstOrNull { it.name == part(0) } ?: d.kind,
                chatType = SearchChatType.entries.firstOrNull { it.name == part(1) } ?: d.chatType,
                quality = SearchQuality.entries.firstOrNull { it.name == part(2) } ?: d.quality,
                hideSmall = part(3).toBooleanStrictOrNull() ?: d.hideSmall,
                includeArchived = part(4).toBooleanStrictOrNull() ?: d.includeArchived,
            )
        }
    }
}

/** A client side filter that left nothing, named so the empty state can say which and offer to clear it. */
enum class HidingFilter { Quality, SmallClips, ChatType, Archived, Kind }

/**
 * What was typed, read: the words to send Telegram, and a quality that acts as a filter.
 *
 * "1080p" alone is a filter over whatever Telegram finds for it, not a title, and among other
 * words it leaves the words to search ("night train 1080p" asks for "night train" and keeps the
 * 1080p copies). A year is never only a filter: years are titles ("1917", "2012", "1984") and in
 * titles ("Blade Runner 2049"), so a year alone is searched as text, the titles holding it ranked
 * first and the films of that year after them ([year]).
 */
data class SearchQuery(
    /** The cleaned query, as typed but tidied: what the field and the history show. */
    val text: String,
    /** What Telegram is asked. Empty when there is nothing to ask. */
    val server: String,
    /** The query is one year and nothing else: films of that year rank after titles naming it. */
    val year: Int? = null,
    val quality: SearchQuality = SearchQuality.Any,
) {
    /** A quality and nothing else: results are filtered by it and not ranked by title. */
    val filterOnly: Boolean get() = quality != SearchQuality.Any && titleWords.isEmpty()

    /** The words a title is ranked against: the text without a quality marker. */
    val titleWords: List<String>
        get() = Fuzzy.tokens(text).filter { qualityOfToken(it) == null }

    val isEmpty: Boolean get() = server.isEmpty()

    /** What names are held to on the device, read once for all of them ([GlobalSearch.matchesLocally]). */
    internal val prepared: Fuzzy.Prepared by lazy {
        Fuzzy.prepare(if (filterOnly) server else titleWords.joinToString(" "))
    }

    companion object {
        /**
         * The quality a word names. Not "hd": it is in "HDRip", "HDTV" and "HDR", and as a word on
         * its own says nothing about the picture's size.
         */
        internal fun qualityOfToken(token: String): SearchQuality? = when (token.lowercase()) {
            "4k", "2160p", "uhd" -> SearchQuality.UHD
            "1080p", "1080i" -> SearchQuality.FullHd
            "720p" -> SearchQuality.Hd
            else -> null
        }
    }
}

/**
 * What decides that two search results are one video, which copy a card leads with, and what is
 * an extra (a trailer, a sample) rather than the video.
 *
 * An interface because the same answers are wanted wherever copies are folded (a chat's grid, the
 * detail page's copies list), and the shared implementation of them lives with that work: the
 * search takes whichever it is given. [Default] is the cautious reading this search uses until
 * then: the same file, or the same name with a year (or the same episode) and lengths that agree.
 */
interface SearchIdentity {
    /** A cheap first cut: only results under the same bucket are compared with [sameVideo]. Null for none. */
    fun bucket(item: MediaItem): String? = SeriesShelf.sameVideoKey(item)

    /** Whether [a] and [b], already in one [bucket], are copies of one video. */
    fun sameVideo(a: MediaItem, b: MediaItem): Boolean

    /** A trailer, a teaser, a sample or a short clip, listed apart from the video it belongs to. */
    fun isExtra(item: MediaItem): Boolean

    /** The copies of one video, the one to lead with first. */
    fun copyOrder(copies: List<MediaItem>): List<MediaItem>

    /**
     * The film or show [item] was matched to online, when that is already known ([SameTitle.onlineKey]):
     * two results with one match are one card, whatever their file names say.
     */
    fun onlineKey(item: MediaItem): String? = SameTitle.onlineKey(item)

    companion object {
        /**
         * [base] with its copies led by the viewer's preferred audio [language] (a two letter code
         * as [com.tmplayer.player.TrackLanguages.normalise] gives it): [GlobalSearch.copyOrder]'s
         * language step. [base] itself for no language, or when it is not the shared [Default]
         * (a fixture's own order is left alone).
         */
        fun preferring(base: SearchIdentity, language: String?): SearchIdentity =
            if (language == null || base !== Default) base else object : SearchIdentity by Default {
                override fun copyOrder(copies: List<MediaItem>): List<MediaItem> = GlobalSearch.copyOrder(copies, language)
            }

        val Default: SearchIdentity = object : SearchIdentity {
            override fun sameVideo(a: MediaItem, b: MediaItem): Boolean {
                if (a.fileId != 0 && a.fileId == b.fileId) return true
                // A name alone is not enough evidence across chats: "Lecture 1080p" in two groups
                // is two lectures. A year (or an episode number) has to say it, and where both
                // lengths are known they have to agree.
                val name = SeriesShelf.episodeOf(a)
                if (name.year == null && name.episode == null) return false
                // The rest is the browse pages' own test ([SameVideo]): lengths, the player's
                // learned lengths, and the viewer's "Not the same video".
                return SameVideo.same(a, b)
            }

            override fun isExtra(item: MediaItem): Boolean =
                item.extra != null || item.parsedName.extra != null || GlobalSearch.isExtra(item)

            override fun copyOrder(copies: List<MediaItem>): List<MediaItem> = GlobalSearch.copyOrder(copies)
        }
    }
}

/**
 * One result card: every copy of one video the search found, across all the chats it was posted
 * in, or one show's episodes across every chat they are in (user, 2026-10-22: a show is listed
 * once, never once per chat).
 *
 * [copies] are in [GlobalSearch.copyOrder], so the first is the one a tap plays and the card shows.
 */
@androidx.compose.runtime.Immutable
data class ResultGroup(
    val key: String,
    val copies: List<MediaItem>,
    /** The show's name, for a group of episodes of one show; null for a video. */
    val show: String? = null,
    /** A trailer, a sample or a short clip of something longer: listed, never folded into the video. */
    val extra: Boolean = false,
    /** Parts of the card's sets that no video holds now, a newer post standing for each: a later page may give them a set of their own. */
    val spare: List<MediaItem> = emptyList(),
) {
    val lead: MediaItem get() = copies.first()

    /**
     * How many versions the copies are, as the video's page counts them ([VideoCopies.versionCount]):
     * the card said "4 copies" over a page of "3 versions" when one file had been forwarded to a
     * second chat. A show's episodes are counted by their files.
     */
    val fileCount: Int get() = if (isShow) VideoCopies.distinctFiles(copies).size else VideoCopies.versionsIn(copies)

    /** The chats the copies are in, the lead's first, each once. */
    val chatIds: List<Long> get() = copies.map { it.chatId }.distinct()

    /** A show with more than one episode found, which opens the series page rather than a video. */
    val isShow: Boolean get() = show != null && episodeCount > 1

    /** How many different episodes a show group holds. */
    val episodeCount: Int get() = copies.mapNotNull { SeriesShelf.sameVideoKey(it) }.distinct().size.coerceAtLeast(1)

    /** The best picture any copy has, as [MediaFacts] names it, or null when none says. */
    val bestQuality: String? get() = copies.mapNotNull(GlobalSearch::qualityOf).maxByOrNull(GlobalSearch::qualityRank)

    /**
     * The recommended copy's own picture ([QualityRead]), the one the card's badge names: it is the
     * copy a tap plays, so the badge and Play never disagree. [bestQuality] is the best any copy has.
     */
    val leadQuality: String? get() = GlobalSearch.qualityOf(lead)

    /** The smallest and the largest copy, in bytes, leaving out copies of unknown size. */
    val sizeRange: LongRange? get() {
        val sizes = copies.map { it.sizeBytes }.filter { it > 0 }
        return if (sizes.isEmpty()) null else sizes.min()..sizes.max()
    }

    val newest: Int get() = copies.maxOf { it.date }

    /** The lead with every copy as its [MediaItem.versions], for the detail page's copies list. */
    fun asItem(): MediaItem = if (copies.size < 2) lead else lead.copy(versions = copies).keptReads(lead)
}

/**
 * A film or show TMDB knows that the search answers (HX41), with the viewer's copies of it: the
 * cards of the search whose videos are this title, each led by its recommended copy (HX38), so
 * the title's own Play opens what the card would. Copies come only from the chats the search
 * read (the added chats, or every chat after "Search my other chats"): nothing is fetched from
 * anywhere else.
 *
 * [maybe] holds cards that carry this title's name and nothing that tells it from another title
 * of that name (no year, no language): listed as "might be", never counted as a copy.
 */
@androidx.compose.runtime.Immutable
data class TitleHit(
    val title: PosterChoice,
    val groups: List<ResultGroup> = emptyList(),
    val maybe: List<ResultGroup> = emptyList(),
) {
    /** At least one card is surely this title. */
    val inChats: Boolean get() = groups.isNotEmpty()

    /** Nothing in the chats read carries this title, even maybe: "Not in your chats". */
    val notInChats: Boolean get() = groups.isEmpty() && maybe.isEmpty()

    /** The card a press on the title opens: the best of its cards, whose lead is the recommended copy. */
    val best: ResultGroup? get() = groups.firstOrNull() ?: maybe.firstOrNull()

    /** The files the title's cards hold, the same file posted twice counted once ([ResultGroup.fileCount]). */
    val fileCount: Int get() = groups.sumOf { it.fileCount }

    /** The chats those files are in. */
    val chatCount: Int get() = groups.flatMap { it.chatIds }.distinct().size
}

/**
 * The pure half of the search across every chat (CP73): reading the query, turning pages of
 * Telegram's answer into one card per video, ranking and sorting them, the local matches that show
 * before Telegram answers, and the filters.
 *
 * Telegram's own search matches whole words, and a file name like `Harbour_Notes_2024.mkv` is one
 * word to it, since an underscore joins words rather than parting them: a search for "harbour"
 * can miss it. Two things answer that. A query of several words is tried again with underscores
 * ([variants]), and everything the app has already seen (chat listings, Continue watching,
 * downloads) is matched here with [Fuzzy], which treats dots, underscores and dashes as spaces and
 * forgives a typo, and merged in by message id ([localVideos]).
 *
 * Kept free of TDLib and of Compose so the whole of it runs in plain JVM tests.
 */
object GlobalSearch {

    /** Chats offered above the results before "Show all". */
    const val CHAT_PREVIEW = 3

    /** The first answer keeps asking until it has this many cards, so it never opens on two. */
    const val FIRST_GROUPS = 12

    /** ... or until it has asked this many times. */
    const val FIRST_PAGES = 3

    /**
     * ... except that an answer with no card at all keeps asking until it has one or the search
     * runs out: a page of nothing is not the end (chosen chats are read a window of them at a time,
     * 125 windows for 1,000 chats), and "Nothing found" must mean every chat was read.
     */
    const val MAX_EMPTY_PAGES = 400

    /** No list grows past this: a search that matched a thousand files was not specific enough. */
    const val MAX_GROUPS = 300

    /** Recent searches listed on an empty search. */
    const val RECENT_SHOWN = 8

    /** The longest query kept: longer than any real title, short enough to show in a row. */
    const val MAX_QUERY = 80

    /** Under ten minutes, with the same name as a longer copy, is a trailer or a clip of it. */
    const val SHORT_SECONDS = 600

    /**
     * The query tidied: trimmed, single spaced, a pasted link or a leading @handle taken off
     * (a handle alone keeps its name), and at most [MAX_QUERY] characters.
     */
    fun clean(raw: String): String {
        var words = raw.trim().split(WHITESPACE).filter { it.isNotEmpty() }
        words = words.filterNot { URL.matches(it) }
        if (words.size > 1 && words.first().startsWith("@")) words = words.drop(1)
        return words.joinToString(" ") { it.removePrefix("@") }.trim().take(MAX_QUERY).trim()
    }

    /**
     * Whether [raw] is a pasted post or invite link and nothing else: [clean] tidies a link away to
     * an empty query, so its answer is "Open this post" and no "Nothing found for ''" stands beside it.
     */
    fun isLinkOnly(raw: String): Boolean =
        raw.length <= ChatSearch.MAX_LINK && clean(raw).isEmpty() && TelegramLinks.opensSomething(raw)

    /**
     * Whether [query] is worth asking Telegram: two characters, or one in a script that writes a
     * word in a single character (Chinese, Japanese, Korean).
     */
    fun searchable(query: String): Boolean {
        val text = query.trim()
        if (text.isEmpty()) return false
        return text.length >= 2 || text.any(::isCjk)
    }

    /** [raw] read into what to ask and what to filter on; see [SearchQuery]. */
    fun parse(raw: String, maxYear: Int = currentYear() + 1): SearchQuery {
        val text = clean(raw)
        val tokens = text.split(' ').filter { it.isNotEmpty() }
        val qualities = tokens.mapNotNull { SearchQuery.qualityOfToken(it) }
        val rest = tokens.filter { SearchQuery.qualityOfToken(it) == null }
        val yearAlone = rest.singleOrNull()?.toIntOrNull()?.takeIf { it in 1900..maxYear }
        val server = when {
            !searchable(text) -> ""
            rest.isEmpty() -> tokens.first()
            else -> rest.joinToString(" ")
        }
        return SearchQuery(
            text = text,
            server = server.takeIf { searchable(it) }.orEmpty(),
            year = yearAlone,
            quality = qualities.firstOrNull() ?: SearchQuality.Any,
        )
    }

    /**
     * Other spellings to ask Telegram when the query found little: its words joined by underscores
     * and by dots, the way release names are written. Nothing for one word.
     */
    fun variants(server: String): List<String> {
        val words = Fuzzy.serverWords(server)
        if (words.size < 2) return emptyList()
        return listOf(words.joinToString("_"), words.joinToString("."))
    }

    /**
     * [page] folded into [existing]: a copy of a video already on screen joins its card, which
     * stays where it is. With the best match the new cards are ranked among themselves and go
     * after, so paging never moves a card the viewer is looking at; any other order is the whole
     * list's, and is applied to all of it. At most [MAX_GROUPS] cards. Every video once, by
     * message id, whichever source found it.
     *
     * An episode goes under its show in its own chat, since a show opens on that chat's series
     * page. A card known only from the kept index ([MediaItem.fileId] 0) takes the video a page
     * brings for it. Anything else joins a card only when [identity] says it is the same video as a copy
     * there; an extra only ever joins other extras.
     */
    fun merge(
        listed: List<ResultGroup>,
        page: List<MediaItem>,
        query: SearchQuery,
        sort: SearchSort = SearchSort.BestMatch,
        identity: SearchIdentity = SearchIdentity.Default,
    ): List<ResultGroup> {
        if (page.isEmpty()) return listed
        val existing = filled(listed, page)
        // A joined video's pieces count as seen too: a later page that brings one again adds nothing.
        val seen = HashSet<String>()
        existing.forEach { group -> group.copies.forEach { copy -> seen += copy.id; copy.pieces.forEach { seen += it.id } } }
        existing.forEach { group -> group.spare.forEach { seen += it.id } }
        val fresh = page.filter { seen.add(it.id) }
        if (fresh.isEmpty()) return existing

        class Building(val key: String, val copies: MutableList<MediaItem>, val show: String?, val extra: Boolean, val old: ResultGroup?) {
            var changed = false
            var spare = old?.spare.orEmpty()
        }
        val building = existing.map { Building(it.key, it.copies.toMutableList(), it.show, it.extra, it) }.toMutableList()

        // A video cut into pieces to get past Telegram's limit ([SplitPieces]) is one result: its
        // pieces, from this page, an earlier one or the device's own lists, fold into the joined
        // video, which plays from its first piece. A card led by a lone piece opened that piece
        // alone, mid-video (device pass 2026-12-12). A set [SplitPieces.join] leaves as it is
        // (names that could be ordinary files, not cut alike) stays as its files.
        fun setKey(item: MediaItem): Pair<Long, String>? = item.splitPiece?.let { item.chatId to it.key }
        val freshSets = fresh.mapNotNull { item -> setKey(item)?.let { it to item } }.groupBy({ it.first }, { it.second })
        // The spares of a new video's card, kept by the video until the card is built.
        val pending = HashMap<String, List<MediaItem>>()
        val placing = if (freshSets.isEmpty()) fresh else {
            val held = HashMap<Pair<Long, String>, MutableList<Pair<Building, MediaItem>>>()
            for (group in building) for (copy in group.copies) {
                val set = setKey(copy) ?: continue
                if (set in freshSets) held.getOrPut(set) { mutableListOf() } += group to copy
            }
            val taken = HashSet<String>()
            val joinedNow = ArrayList<MediaItem>()
            for ((set, items) in freshSets) {
                val there = held[set].orEmpty()
                // A video already joined (the device's own lists) with nothing new to it stays as it is.
                if (there.isEmpty() && items.size == 1 && items[0].isJoined) continue
                val spares = building.flatMap { group -> group.spare.filter { setKey(it) == set } }
                val loose = ((there.map { it.second } + items).flatMap { it.pieces.ifEmpty { listOf(it) } } + spares).distinctBy { it.id }
                // Versions cut to one name join as one video each, so a set may answer several.
                val joinedSet = SplitPieces.join(loose)
                val videos = joinedSet.filter { it.isJoined }
                if (videos.isEmpty()) continue
                val left = joinedSet.filterNot { it.isJoined }.mapTo(HashSet()) { it.id }
                val inVideos = videos.flatMapTo(HashSet()) { video -> video.pieces.map { it.id } }
                val spare = loose.filter { it.id !in inVideos && it.id !in left }
                items.filter { it.id !in left }.forEach { taken += it.id }
                building.forEach { group -> group.spare = group.spare.filterNot { setKey(it) == set } }
                val used = HashSet<String>()
                var spareHome: Building? = null
                for (joined in videos) {
                    // Each video takes the first card copy of its own upload not already taken by
                    // another, so it does not move; the other copies of it go.
                    val here = there.filter { (_, copy) -> copy.id !in used && (videos.size == 1 || SplitPieces.sameUpload(joined, copy)) }
                    val home = here.firstOrNull()?.first ?: there.firstOrNull()?.first
                    if (home == null) {
                        joinedNow += joined
                        continue
                    }
                    if (spareHome == null) spareHome = home
                    val first = here.firstOrNull()?.second
                    val at = home.copies.indexOfFirst { it === first }
                    // Nothing to do where the card already holds this very video.
                    if (first != null && here.size == 1 && first.pieces.map { it.id } == joined.pieces.map { it.id }) {
                        used += first.id
                        continue
                    }
                    if (at >= 0) home.copies[at] = joined else home.copies += joined
                    home.changed = true
                    here.forEach { (group, copy) ->
                        used += copy.id
                        if (copy !== first) { group.copies.removeAll { it === copy }; group.changed = true }
                    }
                }
                // A copy no video took over, all its parts now elsewhere, goes too.
                there.forEach { (group, copy) ->
                    if (copy.id !in used && copy.id !in left && group.copies.removeAll { it === copy }) group.changed = true
                }
                if (spare.isNotEmpty()) {
                    val home = spareHome
                    if (home != null) home.spare = home.spare + spare else pending[videos.first().id] = spare
                }
            }
            // A card left empty hands its spares to the card holding the set now.
            building.filter { it.copies.isEmpty() && it.spare.isNotEmpty() }.forEach { gone ->
                building.firstOrNull { group -> group.copies.any { copy -> gone.spare.any { setKey(it) == setKey(copy) } } }?.let { it.spare = it.spare + gone.spare }
            }
            building.removeAll { it.copies.isEmpty() }
            fresh.filter { it.id !in taken } + joinedNow
        }

        val byKey = building.associateByTo(HashMap()) { it.key }
        val buckets = HashMap<String, MutableList<Building>>()
        // One film or show by its online match, and one film by its name and year ([SameTitle]):
        // what the file names alone do not tie together.
        val byOnline = HashMap<String, Building>()
        val byFilm = HashMap<String, Building>()
        val every = building.flatMap { it.copies } + placing
        val merged = TitleMerge.merge(every.map { TitleMerge.Claim(it, identity.bucket(it)) })
        val films = TitleMerge.merge(every.map { TitleMerge.Claim(it, SameTitle.filmKey(it)) })
        fun filmOf(item: MediaItem) = films.keys[item.id] ?: SameTitle.filmKey(item)
        fun bucketOf(item: MediaItem, extra: Boolean) = (merged.keys[item.id] ?: identity.bucket(item))?.let { (if (extra) "x|" else "v|") + it }
        fun note(group: Building, item: MediaItem) {
            if (group.extra) return
            // A show's card is where its match leads, ahead of a lone file matched to it.
            val online = identity.onlineKey(item)
            if (online != null) {
                if (group.show != null) byOnline[online] = group else { val _ = byOnline.getOrPut(online) { group } }
            }
            val film = if (group.show == null) filmOf(item) else null
            if (film != null) { val _ = byFilm.getOrPut(film) { group } }
        }
        building.filter { it.show == null }.forEach { group -> bucketOf(group.copies.first(), group.extra)?.let { buckets.getOrPut(it) { mutableListOf() } += group } }
        building.forEach { group -> group.copies.forEach { note(group, it) } }

        /** The show [item] belongs to without being an episode of it: a season pack, or a file matched to it online. */
        fun showFor(item: MediaItem): Building? {
            identity.onlineKey(item)?.let { key -> byOnline[key]?.takeIf { it.show != null }?.let { return it } }
            val name = SeriesShelf.episodeOf(item)
            if (!name.isSeries && name.year != null) return null
            val title = SeriesShelf.keyOf(name.title).ifEmpty { return null }
            return byKey["show:$title"]
        }

        // Episodes first, so a season pack or a file matched to the show finds the show's card.
        val (episodes, others) = placing.partition { !identity.isExtra(it) && showOf(it) != null }
        for (item in episodes + others) {
            val extra = identity.isExtra(item)
            val show = if (extra) null else showOf(item)
            if (show != null) {
                // One card per show, whichever chats its episodes are in.
                val key = "show:${SeriesShelf.keyOf(show)}"
                val group = byKey.getOrPut(key) { Building(key, mutableListOf(), show, false, null).also { building += it } }
                group.copies += item
                note(group, item)
                continue
            }
            if (!extra) {
                val owner = showFor(item)
                    // Another cut or a song under one match is no copy.
                    ?: identity.onlineKey(item)?.let { byOnline[it] }?.takeIf { group -> group.show != null || group.copies.any { SameTitle.sameLength(it, item) } }
                    ?: filmOf(item)?.let { byFilm[it] }?.takeIf { group -> group.copies.any { SameTitle.sameLength(it, item) } }
                if (owner != null) {
                    owner.copies += item
                    note(owner, item)
                    continue
                }
            }
            val bucket = bucketOf(item, extra)
            val match = bucket?.let { buckets[it] }?.firstOrNull { group -> group.copies.any { identity.sameVideo(it, item) } }
            if (match != null) {
                match.copies += item
                note(match, item)
            } else {
                val key = (if (extra) EXTRA else "video:") + item.id
                val group = Building(key, mutableListOf(item), null, extra, null)
                building += group
                byKey[key] = group
                if (bucket != null) buckets.getOrPut(bucket) { mutableListOf() } += group
                note(group, item)
            }
        }

        // A video card from an earlier page that turns out to be the show's (matched online, or a
        // season pack under its name) joins the show's card now that there is one.
        val gone = HashSet<Building>()
        for (group in building) {
            if (group.show != null || group.extra) continue
            val owner = group.copies.firstNotNullOfOrNull { showFor(it) } ?: continue
            owner.copies += group.copies
            gone += group
        }
        building.removeAll(gone)

        val built = building.map { group ->
            val old = group.old
            val spare = group.spare + group.copies.flatMap { pending[it.id].orEmpty() }
            if (old != null && !group.changed && group.copies.size == old.copies.size && spare == old.spare) old
            else ResultGroup(group.key, identity.copyOrder(group.copies).map(films::dated), group.show, group.extra, spare)
        }
        val kept = built.filterIndexed { index, _ -> building[index].old != null }
        val appended = built.filterIndexed { index, _ -> building[index].old == null }
        val all = if (sort == SearchSort.BestMatch) kept + rank(appended, query) else order(kept + appended, query, sort)
        return all.take(MAX_GROUPS)
    }

    /** The show [item] is an episode of, by its own name, or null for anything that is not an episode. */
    fun showOf(item: MediaItem): String? {
        val name = SeriesShelf.episodeOf(item)
        if (name.episode == null) return null
        return name.title.takeIf { SeriesShelf.keyOf(it).isNotEmpty() }
    }

    /** Whether the name itself says trailer, teaser, sample or promo. */
    internal fun namesExtra(item: MediaItem): Boolean = EXTRA_WORDS.containsMatchIn(Fuzzy.normalize(item.nameForParsing))

    /**
     * A trailer, a teaser, a sample, or a film's name on something under [SHORT_SECONDS]: what a
     * channel posts beside the film, not a copy of it. An episode is never one by length alone,
     * since short episodes are common.
     */
    fun isExtra(item: MediaItem): Boolean {
        if (namesExtra(item)) return true
        val name = SeriesShelf.episodeOf(item)
        if (name.episode != null) return false
        return item.durationSec in 1 until SHORT_SECONDS && SeriesShelf.sameVideoKey(item) != null && name.year != null
    }

    /** [groups] in [sort]'s order: see [rank] for the best match. */
    fun order(groups: List<ResultGroup>, query: SearchQuery, sort: SearchSort): List<ResultGroup> {
        if (sort == SearchSort.BestMatch) return rank(groups, query)
        // The sort keys read file names, so each card's are worked out once, not per comparison.
        class Keyed(val group: ResultGroup, val quality: Int, val largest: Long, val newest: Int)
        val keyed = groups.map { Keyed(it, it.bestQuality?.let(::qualityRank) ?: 0, it.sizeRange?.last ?: 0L, it.newest) }
        val comparator = when (sort) {
            SearchSort.Newest -> compareBy<Keyed> { it.group.extra }.thenByDescending { it.newest }
            SearchSort.BestQuality -> compareByDescending<Keyed> { it.quality }.thenBy { it.group.extra }.thenByDescending { it.newest }
            else -> compareByDescending<Keyed> { it.largest }.thenByDescending { it.newest }
        }
        return keyed.sortedWith(comparator).map { it.group }
    }

    /** [cards] with each video that had no file yet replaced by the one [page] has for it. */
    private fun filled(cards: List<ResultGroup>, page: List<MediaItem>): List<ResultGroup> {
        if (cards.none { group -> group.copies.any { it.fileId == 0 } }) return cards
        val real = page.filter { it.fileId != 0 }.associateBy { it.id }
        return cards.map { group ->
            if (group.copies.none { it.fileId == 0 && it.id in real }) group
            else group.copy(copies = group.copies.map { if (it.fileId == 0) real[it.id] ?: it else it })
        }
    }

    /**
     * Best first: an exact title, then one that starts with the query, then one holding every
     * word, then a file name that matches, and a mention in a caption last. For a query that is a
     * year, the films of that year come next. Extras go after the video they are extras of. Ties
     * go to more copies (a widely posted video is the likelier one), then a better picture, then
     * the newest. A query that is only a quality has no title to rank by, so it is newest first.
     *
     * Each card is scored once before sorting: the score reads file names, and doing that inside
     * the comparator would read each one a dozen times on a stick that has no time for it.
     */
    fun rank(groups: List<ResultGroup>, query: SearchQuery): List<ResultGroup> {
        class Scored(val group: ResultGroup, val relevance: Int, val year: Boolean, val quality: Int)
        return groups.map { group ->
            Scored(
                group,
                if (query.filterOnly) 0 else relevance(group, query),
                query.year != null && SeriesShelf.episodeOf(group.lead).year == query.year,
                group.bestQuality?.let(::qualityRank) ?: 0,
            )
        }.sortedWith(
            compareByDescending<Scored> { it.relevance }
                .thenByDescending { it.year }
                .thenBy { it.group.extra }
                .thenByDescending { it.group.copies.size }
                .thenByDescending { it.quality }
                .thenByDescending { it.group.newest },
        ).map { it.group }
    }

    /** 5 exact title, 4 prefix, 3 every word in the title, 2 the file name, 1 anything else, 0 nothing. */
    fun relevance(group: ResultGroup, query: SearchQuery): Int {
        val wanted = query.titleWords
        if (wanted.isEmpty()) return 0
        val joined = wanted.joinToString(" ")
        // The parsed name, without its year or tags, so "Night.Train.2019" is exactly "night train".
        val parsed = Fuzzy.normalize(group.show ?: SeriesShelf.episodeOf(group.lead).title.ifBlank { titleOf(group) })
        val title = Fuzzy.normalize(titleOf(group))
        return when {
            parsed == joined || title == joined -> 5
            parsed.startsWith(joined) || title.startsWith(joined) -> 4
            wanted.all { it in title.split(' ') } -> 3
            group.copies.any { Fuzzy.score(it.fileName.ifBlank { it.title }, joined) > 0 } -> 2
            group.copies.any { Fuzzy.score(it.searchText, joined) > 0 } -> 1
            else -> 0
        }
    }

    /** The name a card goes by: the show's, or the tile title, never a shortened poster title. */
    fun titleOf(group: ResultGroup): String = group.show?.takeIf { group.isShow } ?: SeriesShelf.tileTitle(group.asItem())

    /**
     * The recommended copy first (HX38), in this order: on this device; not a low quality copy (a screen recording or an early cut)
     * ([QualityRead.lowGrade]); one this device plays smoothly ([tooSlow], the
     * decode judge); the copy whose name carries the viewer's preferred audio [language]
     * (EG-F5: "Hindi" in the name of a Hindi copy; a copy that names no language ranks between
     * one that names it and one that names only others, since it may well be in it); the best
     * picture the device suits ([cap]: the tallest at or under it, then the lowest above it, so a
     * 4K copy stays selectable but does not lead on a phone or a 1 GB stick); the newest. The
     * picture is [QualityRead]'s, the stated size before the name. [language] null leaves the
     * language step out. Two copies equal on everything keep the newer.
     */
    fun copyOrder(
        copies: List<MediaItem>,
        language: String? = null,
        tooSlow: (MediaItem) -> Boolean = VideoCopies.tooSlowHere,
        cap: Int = VideoCopies.heightCap(VideoCopies.deviceWord),
    ): List<MediaItem> {
        if (copies.size < 2) return copies.toList()
        // Each copy's picture, grade and language read once, not on every comparison of the sort.
        class Keyed(val item: MediaItem, val fit: Int, val language: Int, val smooth: Boolean, val grade: Boolean)
        return copies.map { copy ->
            val height = VideoCopies.heightOf(copy)
            val fit = when {
                height == null -> UNKNOWN_FIT
                height <= cap -> height
                else -> -height
            }
            Keyed(copy, fit, languageTier(copy, language), !tooSlow(copy), !QualityRead.lowGrade(copy))
        }.sortedWith(
            compareByDescending<Keyed> { it.item.onDevice }
                .thenByDescending { it.grade }
                .thenByDescending { it.smooth }
                .thenByDescending { it.language }
                .thenByDescending { it.fit }
                .thenByDescending { it.item.date }
                .thenByDescending { it.item.messageId },
        ).map { it.item }
    }

    private const val UNKNOWN_FIT = -1_000_000

    /** 2 when the name carries [language], 1 when it names no language, 0 when it names only others or none is wanted. */
    private fun languageTier(item: MediaItem, language: String?): Int {
        if (language == null) return 0
        val named = VideoCopies.languagesOf(item)
        return when {
            language in named -> 2
            named.isEmpty() -> 1
            else -> 0
        }
    }

    /** What the count line over the results says: how many videos, in how many chats. */
    data class Tally(val videos: Int, val chats: Int)

    /** The videos and the chats [groups] hold, a show counted by its episodes, a video once however many copies. */
    fun tally(groups: List<ResultGroup>): Tally {
        val chats = HashSet<Long>()
        var videos = 0
        for (group in groups) {
            videos += if (group.isShow) group.episodeCount else 1
            group.copies.forEach { chats += it.chatId }
        }
        return Tally(videos, chats.size)
    }

    /** "4K", "1080p", "720p", "SD", or null when neither the stated size nor the name says: see [QualityRead]. */
    fun qualityOf(item: MediaItem): String? = QualityRead.of(item)

    fun qualityRank(quality: String): Int = QualityRead.rank(quality)

    /**
     * [groups] screened by the client side filters and by a quality the query named: each card
     * keeps only its copies that pass, and a card with none left goes. Order is kept, so a filter
     * changed while results are on screen never asks Telegram again.
     */
    fun filter(groups: List<ResultGroup>, filters: SearchFilters, query: SearchQuery? = null): List<ResultGroup> {
        val quality = filters.quality.takeIf { it != SearchQuality.Any } ?: query?.quality ?: SearchQuality.Any
        // A small part named like nothing waits here for its set and is no card of its own.
        val cards = groups.mapNotNull { group ->
            val whole = group.copies.filterNot { MediaText.isSmallSetPiece(it) }
            when {
                whole.isEmpty() -> null
                whole.size == group.copies.size -> group
                else -> group.copy(copies = whole)
            }
        }
        val kinds = when (filters.kind) {
            SearchKind.All -> cards
            SearchKind.Shows -> cards.filter { it.show != null }
            SearchKind.Films -> cards.filter { isFilm(it) }
            SearchKind.Videos -> cards.filter { it.show == null }
            SearchKind.Chats -> emptyList()
        }
        if (quality == SearchQuality.Any && !filters.hideSmall) return kinds
        return kinds.mapNotNull { group ->
            val kept = group.copies.filter { copy ->
                (quality.tag == null || qualityOf(copy) == quality.tag) &&
                    (!filters.hideSmall || SizeFilter.matches(copy.sizeBytes, SizeFilter.CLIP_MIN, SizeFilter.DEFAULT_MAX))
            }
            when {
                kept.isEmpty() -> null
                kept.size == group.copies.size -> group
                else -> group.copy(copies = kept)
            }
        }
    }

    /**
     * Whether [group] is a film rather than a show or a short clip: not a show, not an extra, and
     * either names a release year, lasts at least [FILM_MIN_SEC], or has unknown duration and is not
     * a small clip.
     */
    fun isFilm(group: ResultGroup): Boolean {
        if (group.show != null || group.extra) return false
        val lead = group.lead
        if (SeriesShelf.episodeOf(lead).year != null) return true
        if (lead.durationSec >= FILM_MIN_SEC) return true
        return lead.durationSec <= 0 && (lead.sizeBytes <= 0L || lead.sizeBytes >= SizeFilter.CLIP_MIN)
    }

    /** Minimum length (40 minutes) for a yearless non-show video to count under the Films tab. */
    const val FILM_MIN_SEC = 40 * 60

    /**
     * True when the active kind tab hides everything, while another kind (or matching chats) has
     * results for this query (T3.53 "Other kinds have results").
     */
    fun hasOtherKindResults(
        groups: List<ResultGroup>,
        filters: SearchFilters,
        query: SearchQuery? = null,
        chatMatchCount: Int = 0,
    ): Boolean {
        if (filters.kind == SearchKind.All) return false
        val shownHere = if (filters.kind == SearchKind.Chats) chatMatchCount > 0 else filter(groups, filters, query).isNotEmpty()
        if (shownHere) return false
        val anyVideo = filter(groups, filters.copy(kind = SearchKind.All), query).isNotEmpty()
        return anyVideo || (filters.kind != SearchKind.Chats && chatMatchCount > 0)
    }

    /**
     * True when [raw] is a single non-CJK letter/digit: too short to ask Telegram yet, so the
     * screen shows "Keep typing" rather than an empty state (T3.53).
     */
    fun isTooShort(raw: String): Boolean {
        val text = clean(raw)
        return text.isNotEmpty() && !searchable(text)
    }

    /**
     * Which of the filters in force each, on its own, empties [groups], for an empty state that
     * says what hides the results and clears it in one tap. Empty when nothing was found at all.
     */
    fun hiddenBy(groups: List<ResultGroup>, filters: SearchFilters, query: SearchQuery): List<HidingFilter> {
        if (groups.isEmpty()) {
            return buildList {
                if (filters.chatType != SearchChatType.All) add(HidingFilter.ChatType)
                if (!filters.includeArchived) add(HidingFilter.Archived)
            }
        }
        return buildList {
            if (filters.quality != SearchQuality.Any && filter(groups, SearchFilters(quality = filters.quality)).isEmpty()) add(HidingFilter.Quality)
            if (filters.hideSmall && filter(groups, SearchFilters(hideSmall = true)).isEmpty()) add(HidingFilter.SmallClips)
            if (filters.kind != SearchKind.All && filter(groups, SearchFilters(kind = filters.kind)).isEmpty()) add(HidingFilter.Kind)
            if (isEmpty() && filters.quality != SearchQuality.Any && filters.hideSmall) {
                add(HidingFilter.Quality)
                add(HidingFilter.SmallClips)
            }
            if (query.quality != SearchQuality.Any && filter(groups, SearchFilters(), query).isEmpty()) add(HidingFilter.Quality)
        }.distinct()
    }

    /** The chats whose names answer [query], best first, starred chats ahead of the rest on a tie. */
    fun localChats(chats: List<ChatSummary>, query: String, favourites: Set<Long> = emptySet()): List<ChatSummary> {
        val text = clean(query)
        if (text.isBlank()) return emptyList()
        val prepared = Fuzzy.prepare(text)
        // Words of nothing but marks or emoji are no words: every chat answers them.
        val scored = chats.map { it to if (prepared.words.isEmpty()) 1 else Fuzzy.score(Fuzzy.fold(it.title), prepared) }.filter { it.second > 0 }
        return scored.sortedWith(
            compareByDescending<Pair<ChatSummary, Int>> { it.second }.thenByDescending { it.first.id in favourites },
        ).map { it.first }
    }

    /**
     * Whether [item] answers [query] by anything the app knows about it: the tile title, the file
     * name, the caption, and [names] (the online title, in its own language and in English).
     * [Fuzzy] folds case, accents, dots, underscores and dashes, and forgives a typo.
     */
    fun matchesLocally(item: MediaItem, query: SearchQuery, names: List<String> = emptyList()): Boolean {
        val prepared = query.prepared
        if (query.filterOnly) return Fuzzy.score(item.searchFolded, prepared) > 0
        if (prepared.words.isEmpty()) return false
        // The file name is a line of the search text, so it is not asked on its own.
        if (Fuzzy.score(item.searchFolded, prepared) > 0) return true
        val tile = SeriesShelf.tileTitle(item)
        if (tile.isNotBlank() && tile != item.fileName && Fuzzy.score(item.foldedTitle(tile), prepared) > 0) return true
        return names.any { it.isNotBlank() && Fuzzy.score(Fuzzy.fold(it), prepared) > 0 }
    }

    /**
     * The videos the app already knows of that answer [query], as cards, before Telegram has said
     * anything and whatever it says: what chat listings loaded, Continue watching, downloads.
     * Found without a connection, and merged with Telegram's pages by message id, so a file
     * Telegram's word search cannot see is still found. [names] gives a video's online titles.
     */
    fun localVideos(
        known: List<MediaItem>,
        query: SearchQuery,
        allowed: Set<Long>? = null,
        names: (MediaItem) -> List<String> = { emptyList() },
    ): List<MediaItem> {
        if (query.isEmpty) return emptyList()
        return known.asSequence()
            .filter { KidsLock.allows(allowed, it.chatId) }
            .distinctBy { it.id }
            .filter { matchesLocally(it, query, names(it)) }
            .toList()
    }

    /**
     * The recent chats row of an empty search: starred chats first, then the rest in Telegram's
     * own order, which is already newest activity first.
     */
    fun recentChats(chats: List<ChatSummary>, favourites: Set<Long>, limit: Int = 12): List<ChatSummary> {
        val (starred, rest) = chats.filter { !it.isArchived }.partition { it.id in favourites }
        return (starred + rest).take(limit)
    }

    /** Whether the first answer should ask for another page before it is shown as finished. */
    fun wantsMore(groups: Int, pagesAsked: Int, done: Boolean): Boolean =
        !done && ((groups < FIRST_GROUPS && pagesAsked < FIRST_PAGES) || (groups == 0 && pagesAsked < MAX_EMPTY_PAGES))

    // ---- any film or show (HX41) ----------------------------------------------------------------

    /** Titles listed above the cards: a screenful on a remote. */
    const val TITLES_SHOWN = 6

    /** Cards read per title search, and copies per card read for languages: a bound on a huge answer. */
    private const val TITLE_GROUPS = MAX_GROUPS
    private const val TITLE_COPIES = 40

    /** The longest name compared: longer than any real title. */
    private const val TITLE_NAME_MAX = 200

    /**
     * What TMDB is asked for [query] (HX41): its title words, with a year at the end taken as the
     * year ("night train 2019"), except where no film has that year yet ("Blade Runner 2049"
     * stays whole). A year alone is a title ("1917"). Null when there is no title to look up: an
     * empty query, a quality alone, a single letter.
     */
    fun titleQuery(query: SearchQuery, maxYear: Int = currentYear() + 1): MetaQuery? {
        if (query.isEmpty || query.filterOnly) return null
        // The words as typed, not folded: TMDB is asked "Blade Runner", not "blade runner".
        val words = query.text.split(' ').filter { it.isNotEmpty() && SearchQuery.qualityOfToken(it) == null }
        if (words.isEmpty()) return null
        val year = words.lastOrNull()?.takeIf { words.size > 1 && it.length == 4 }?.toIntOrNull()?.takeIf { it in 1880..maxYear }
        val title = (if (year != null) words.dropLast(1) else words).joinToString(" ").trim()
        if (title.isEmpty() || title.length > MAX_QUERY || !searchable(title)) return null
        return MetaQuery(title = title, year = year, kind = MetaKind.Film)
    }

    /**
     * The titles TMDB gave for [query] ([choices], in its ranked order), each with the cards of
     * [groups] that are copies of it, in the cards' own order:
     *
     * - A card is a title's when its lead was matched online to that very title ([online]), or
     *   when its name is the title's (or the original title's) and nothing disagrees: a film's
     *   year within one of the title's, a show's year no earlier than its first season, a show's
     *   episodes never a film's copies, a trailer never a copy.
     * - Two titles of one name (a film with a common name, a remake): the year decides, then the
     *   languages the copies' names list or their chats' names give (HX24), and a card neither
     *   decides is "might be" under both, never a copy of one at a guess.
     * - Order: the title the words name exactly, then one that starts with them, then one holding
     *   every word, then the year the words give, then titles with copies ahead of titles with
     *   none, then TMDB's own order. A title with no copies whose name does not hold the words
     *   is left out: TMDB's looser matches are noise when the viewer has nothing of them.
     *
     * At most [limit]. Pure, and cheap on a huge answer: [TITLE_GROUPS] cards, each card's name
     * read once, [TITLE_COPIES] copies of a card read for languages.
     */
    fun titles(
        choices: List<PosterChoice>,
        groups: List<ResultGroup>,
        query: SearchQuery,
        online: (MediaItem) -> String? = SameTitle::matchedTitle,
        chatLanguages: (Long) -> List<String> = ChatLanguageHints::of,
        limit: Int = TITLES_SHOWN,
    ): List<TitleHit> {
        val asked = titleQuery(query) ?: return emptyList()
        val titles = choices.filter { it.tmdbId > 0 && it.title.isNotBlank() }.distinctBy { it.onlineKey }
        if (titles.isEmpty()) return emptyList()
        val names = titles.map { t -> listOf(titleKey(t.title), titleKey(t.originalTitle)).filter { it.isNotEmpty() }.toSet() }
        val byOnline = HashMap<String, Int>().apply { titles.forEachIndexed { i, t -> put(t.onlineKey, i) } }
        val sure = Array(titles.size) { ArrayList<ResultGroup>() }
        val maybe = Array(titles.size) { ArrayList<ResultGroup>() }
        for (group in groups.asSequence().take(TITLE_GROUPS)) {
            if (group.extra || group.copies.isEmpty()) continue
            val matched = runCatching { online(group.lead) }.getOrNull()?.let { byOnline[it] }
            if (matched != null) {
                sure[matched] += group
                continue
            }
            val name = SeriesShelf.episodeOf(group.lead)
            val key = titleKey(group.show ?: name.title.ifBlank { titleOf(group) })
            if (key.isEmpty()) continue
            val isShow = group.show != null || name.episode != null
            val year = name.year
            var fits = titles.indices.filter { i -> titles[i].show == isShow && key in names[i] && yearFits(titles[i], year, isShow) }
            if (fits.isEmpty()) continue
            if (fits.size > 1 && year != null && !isShow) {
                fits.filter { titles[it].year == year }.takeIf { it.isNotEmpty() }?.let { fits = it }
            }
            if (fits.size > 1) {
                val copies = group.copies.take(TITLE_COPIES)
                val languages = copies.flatMapTo(HashSet()) { VideoCopies.languagesOf(it) }
                copies.map { it.chatId }.distinct().forEach { languages += chatLanguages(it) }
                fits.filter { titles[it].originalLanguage.isNotEmpty() && titles[it].originalLanguage in languages }
                    .takeIf { it.size == 1 }?.let { fits = it }
            }
            if (fits.size == 1) sure[fits[0]] += group else fits.forEach { maybe[it] += group }
        }
        val wanted = titleKey(asked.title)
        val wantedWords = wanted.split(' ').filter { it.isNotEmpty() }
        class Scored(val hit: TitleHit, val relevance: Int, val year: Boolean, val presence: Int, val order: Int)
        return titles.indices.map { i ->
            val keys = names[i]
            val relevance = when {
                wanted in keys -> 3
                keys.any { it.startsWith(wanted) } -> 2
                keys.any { k -> k.split(' ').let { words -> wantedWords.all { it in words } } } -> 1
                else -> 0
            }
            val hit = TitleHit(titles[i], sure[i].toList(), maybe[i].toList())
            val presence = when {
                hit.inChats -> 2
                hit.notInChats -> 0
                else -> 1
            }
            Scored(hit, relevance, asked.year != null && titles[i].year == asked.year, presence, i)
        }
            .filter { it.relevance > 0 || it.presence > 0 }
            .sortedWith(
                compareByDescending<Scored> { it.relevance }
                    .thenByDescending { it.year }
                    .thenByDescending { it.presence }
                    .thenBy { it.order },
            )
            .take(limit.coerceAtLeast(0))
            .map { it.hit }
    }

    /**
     * Whether the search says "Not in your chats" (HX41): TMDB named the title the words ask for
     * and nothing the viewer has carries it. False with no titles at all (lookups off, no key,
     * offline): then the cards speak for themselves.
     */
    fun notInChats(hits: List<TitleHit>): Boolean = hits.firstOrNull()?.notInChats == true

    /** A name as titles are compared: [Fuzzy.normalize]d, a leading "the" dropped. */
    internal fun titleKey(name: String): String {
        if (name.isBlank()) return ""
        return Fuzzy.normalize(name.take(TITLE_NAME_MAX)).removePrefix("the ").trim()
    }

    private fun yearFits(title: PosterChoice, year: Int?, isShow: Boolean): Boolean {
        val known = title.year ?: return true
        if (year == null) return true
        return if (isShow) year >= known - 1 else kotlin.math.abs(year - known) <= 1
    }

    private fun isCjk(c: Char): Boolean {
        // The Unicode blocks: CJK Unified Ideographs and Extension A, Hiragana, Katakana, Hangul.
        val code = c.code
        return code in 0x4E00..0x9FFF || code in 0x3400..0x4DBF || code in 0x3040..0x309F ||
            code in 0x30A0..0x30FF || code in 0xAC00..0xD7AF
    }

    private const val EXTRA = "extra:"
    private val WHITESPACE = Regex("\\s+")
    private val URL = Regex("""^(https?://|www\.|t\.me/|telegram\.me/)\S*$""", RegexOption.IGNORE_CASE)
    private val EXTRA_WORDS = Regex("""(?<![a-z0-9])(trailer|teaser|sample|promo)(?![a-z0-9])""")
}
