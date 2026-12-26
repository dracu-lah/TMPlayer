package com.tmplayer.data

import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.tmplayer.online.MatchBasis
import com.tmplayer.online.MetaInfo
import com.tmplayer.online.MetaKind
import com.tmplayer.online.MetaMatch
import com.tmplayer.online.MetaQuery
import com.tmplayer.online.MetaResult
import com.tmplayer.online.OnlineMetadata

/**
 * One film or one show, however many times it was posted: what keeps Home's carousel and rows,
 * and the search's cards, from listing the same title twice (user, 2026-10-22: "the same Khalifa
 * movie twice" in the carousel, "Wednesday" twice in Search).
 *
 * [SeriesShelf.sameVideoKey] folds copies whose file names agree; this catches the rest:
 *
 * - The online match: two files matched to the same film or show on the providers are one title,
 *   whatever their names say ([onlineKey]). Read from what is already in memory, never asked for.
 * - The film's name and year, read the way [SeriesShelf.isFilm] reads it: the viewer's own title,
 *   else the file name with its caption. That finds the year a bare "Khalifa.mkv" has only in its
 *   caption, so it folds with "Khalifa (2026) 1080p" posted elsewhere without any online match.
 *   A name without a year never folds by name alone: "Lecture 1080p" in two groups is two lectures.
 *
 * Folded copies keep the best one in front: one on this device, then the highest quality, then
 * the newest ([GlobalSearch.copyOrder]), with every copy in its [MediaItem.versions].
 */
object SameTitle {

    /** The film's normalised name and year, "film:khalifa|2026"; null for anything else. */
    fun filmKey(item: MediaItem): String? {
        // Home keys every tile by this on every build, so the answer for a video the viewer has
        // not corrected is worked out once and kept on the item.
        val corrections = VideoCorrections.current
        val correction = if (corrections.isEmpty()) null else corrections[item.id]
        return if (correction == null) item.uncorrectedFilmKey else filmKeyOf(item, correction)
    }

    /**
     * [filmKey] with the title's spelling twins folded in ([MediaName.spellingKey], N3): "Aarya 2 (2018)"
     * and "Arya 2 (2018)" give one. Null where [filmKey] is, so a video the viewer set apart ("Not the same
     * video") and a name with no year stay out of it. Only [keysOf] asks for it, as one more key an entry is
     * known by (and [dedupe] holds it to the length test), so the keys everything else reads keep their words.
     */
    fun spellingFilmKey(item: MediaItem): String? {
        val corrections = VideoCorrections.current
        return filmKeyOf(item, if (corrections.isEmpty()) null else corrections[item.id], spelling = true)
    }

    /** [filmKey] for [item] under [correction], the viewer's own for it or null for none. */
    internal fun filmKeyOf(item: MediaItem, correction: VideoCorrection?, spelling: Boolean = false): String? {
        if (item.extra != null) return null
        if (correction?.separate == true) return null
        val renamed = correction?.title
        if (renamed == null && item.fileName.isBlank() && item.caption.isBlank()) return null
        if (renamed == null && item.caption.isBlank() && item.genericFileName) return null
        val name = when {
            renamed != null -> MediaName.parse(renamed)
            // Read once per item where it reads the same name ([MediaItem.parsedName]).
            item.nameForParsing == item.fileName -> item.parsedName
            else -> MediaName.parse(item.fileName, item.caption)
        }
        if (name.isSeries || name.extra != null) return null
        val spelt = SeriesShelf.foldAccents(name.titleKey).ifEmpty { return null }
        val title = if (spelling) MediaName.spellingKey(name.title).ifEmpty { return null } else spelt
        val year = name.year ?: if (renamed == null) captionYear(item.caption, spelt) else null
        if (year == null) return null
        // As [SeriesShelf.episodeOf] reads it: the viewer's title where they gave one.
        // A tile that holds all its parts is the whole film, so it folds with a whole file of it.
        val part = if (item.parts.size > 1) null else if (correction == null) item.parsedName.part else SeriesShelf.episodeOf(item).part
        return "film:$title|$year" + if (part != null) "|part$part" else ""
    }

    /**
     * Whether [a] and [b] run about as long, so one name and year is one film and not another cut of
     * it: within a sixth of the longer, or either length unknown.
     */
    fun sameLength(a: MediaItem, b: MediaItem): Boolean {
        if (a.durationSec <= 0 || b.durationSec <= 0) return true
        val longer = maxOf(a.durationSec, b.durationSec)
        return kotlin.math.abs(a.durationSec - b.durationSec) * 6 <= longer
    }

    /**
     * The year the caption's first line gives a film whose file name has none, when that line names
     * the same film ("Khalifa (2026)" under "Khalifa.mkv"); null when it names something else.
     */
    private fun captionYear(caption: String, title: String): Int? {
        val line = caption.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return null
        val read = MediaName.parse(line)
        if (read.isSeries || read.year == null) return null
        return read.year.takeIf { SeriesShelf.keyOf(read.title) == title }
    }

    /**
     * The film or show [item] was matched to online, "tmdb:film:123" or "tmdb:show:456", as a key
     * two cards may fold by: when that answer is already in memory and the tile trusts it. Null for
     * a video the viewer set apart, took out of a card or called a wrong match, and for an extra; a
     * numbered part keeps its number. A film's file name has to be that title (in English, where
     * the provider's is not translated). An episode gives its show's, so it is only read for a
     * show's tile or a file that is no episode.
     */
    fun onlineKey(item: MediaItem): String? {
        val corrections = VideoCorrections.current
        val correction = if (corrections.isEmpty()) null else corrections[item.id]
        if (item.extra != null || correction != null && (correction.separate || correction.unmerged || correction.wrongMatch)) return null
        val online = lookups() ?: return null
        val info = found(item) ?: return null
        val name = SeriesShelf.episodeOf(item)
        if (name.extra != null) return null
        val basis = online.peekMatched(item, name, info)?.basis ?: return null
        val film = info.kind != MetaKind.Show
        if (film && basis != MatchBasis.Chosen && english(online) && !isTitle(name, info)) return null
        val part = if (!film || item.parts.size > 1) null else name.part
        return matchKey(info) + if (part != null) "|part$part" else ""
    }

    /**
     * The season [item]'s title is the name of on the show it was matched to ([MetaInfo.titleSeason]),
     * for a file that names none: from the answer already in memory, under the guards of [onlineKey],
     * and null for a show whose seasons follow an episode group. Never a request.
     */
    fun titleSeason(item: MediaItem): Int? {
        val corrections = VideoCorrections.current
        val correction = if (corrections.isEmpty()) null else corrections[item.id]
        if (item.extra != null || correction != null && (correction.separate || correction.unmerged || correction.wrongMatch)) return null
        val online = lookups() ?: return null
        val query = VideoCorrections.queryOf(item) ?: return null
        // A tile asks for the show alone; a detail page for the episode.
        val info = (online.peek(query.showOnly()) as? MetaResult.Found)?.info?.takeIf { it.titleSeason != null }
            ?: found(item)
        val season = info?.takeIf { it.kind == MetaKind.Show }?.titleSeason ?: return null
        val name = SeriesShelf.episodeOf(item)
        if (name.extra != null || name.season != null) return null
        if (online.peekMatched(item, name, info)?.basis == null) return null
        if (online.peekExtras(info)?.seasonGroup != null) return null
        return season
    }

    /** The title [item] was matched to, for telling which title a card is: a part is still its film. */
    fun matchedTitle(item: MediaItem): String? {
        if (VideoCorrections.current[item.id]?.wrongMatch == true) return null
        return found(item)?.let(::matchKey)
    }

    private fun matchKey(info: MetaInfo): String =
        "${info.provider.name.lowercase()}:${if (info.kind == MetaKind.Show) "show" else "film"}:${info.id}"

    /** [item]'s film match and its year, when already in memory: what [TitleMerge] weighs. */
    fun matchOf(item: MediaItem): TitleMatch? {
        if (VideoCorrections.current[item.id]?.wrongMatch == true) return null
        val info = found(item)?.takeIf { it.kind != MetaKind.Show } ?: return null
        return TitleMatch("${info.provider.name}:${info.id}", info.year)
    }

    /**
     * [item]'s film match where it may join two spellings: trusted by the tile, not turned down,
     * and either picked by the viewer or for a name that is that very title.
     */
    fun sureFilmOf(item: MediaItem): SureFilm? {
        if (VideoCorrections.current[item.id]?.wrongMatch == true) return null
        val online = lookups() ?: return null
        val info = found(item)?.takeIf { it.kind != MetaKind.Show } ?: return null
        val name = SeriesShelf.episodeOf(item)
        val basis = online.peekMatched(item, name, info)?.basis ?: return null
        val english = english(online)
        val named = basis == MatchBasis.Chosen || english && isTitle(name, info)
        return SureFilm("${info.provider.name}:${info.id}", name.title, named, byNames = !english)
    }

    /**
     * What late matches change in a listing of [items]: a hash of the keys the matches move, 0 for
     * none. The same number, the same grouping, so nothing is arranged again. Reads every name: off
     * the main thread. [acrossChats] also counts the cards one match joins in a folder.
     */
    fun joinStamp(items: List<MediaItem>, acrossChats: Boolean = false): Int {
        val corrections = VideoCorrections.current
        val claims = items.filter { it.extra == null }.map { item ->
            val name = SeriesShelf.episodeOf(item, corrections)
            val key = SeriesShelf.candidateKey(item, corrections, name, spelling = true)
            TitleMerge.Claim(item, key, SeriesShelf.foldAccents(name.titleKey))
        }
        val moves = TitleMerge.merge(claims, corrections).keys.mapTo(ArrayList()) { "${it.key}>${it.value}" }
        if (acrossChats) {
            items.mapNotNull { item -> onlineKey(item)?.let { it to item.id } }
                .groupBy({ it.first }, { it.second })
                .forEach { (key, ids) -> if (ids.size > 1) moves += "$key=${ids.sorted()}" }
        }
        // A show whose answer names its season moves to that season: each title's newest file is asked once.
        items.filter { it.extra == null && it.parsedName.isSeries && it.parsedName.season == null }
            .sortedByDescending { it.date }
            .distinctBy { it.chatId to it.parsedName.titleKey }
            .forEach { item -> titleSeason(item)?.let { moves += "season:${item.chatId}:${item.parsedName.titleKey}=$it" } }
        if (moves.isEmpty()) return 0
        moves.sort()
        return moves.hashCode().let { if (it == 0) 1 else it }
    }

    /**
     * Brings the answers already kept on disk for the films of [items] into memory: no request.
     * [KEPT_AT_ONCE] reads at a time on [context], [KEPT_READS] in all over the life of [asked], and
     * none while [playing].
     */
    suspend fun readKept(
        items: List<MediaItem>,
        asked: MutableSet<MetaQuery>,
        context: CoroutineContext,
        playing: () -> Boolean = { false },
    ) {
        val online = OnlineMetadata.current?.takeIf { it.settings.value.enabled } ?: return
        val wanted = withContext(context) {
            items.asSequence()
                .filter { it.extra == null && !it.parsedName.isSeries }
                .mapNotNull { VideoCorrections.queryOf(it) }
                .filter { it !in asked && online.peek(it) == null }
                .distinct()
                .take((KEPT_READS - asked.size).coerceAtLeast(0))
                .toList()
        }
        for (some in wanted.chunked(KEPT_AT_ONCE)) {
            if (playing()) return
            asked += some
            coroutineScope { some.forEach { launch(context) { val _ = online.cachedAnswer(it) } } }
        }
    }

    internal const val KEPT_READS = 200
    private const val KEPT_AT_ONCE = 2

    private fun english(online: OnlineMetadata): Boolean = online.tmdbLanguage().startsWith("en")

    private fun isTitle(name: ParsedName, info: MetaInfo): Boolean {
        val year = name.year
        val of = info.year
        val agrees = year != null && of != null && kotlin.math.abs(year - of) <= 1
        return sameTitleName(name.title, info.title, agrees) || info.aliases.any { sameTitleName(name.title, it, agrees) }
    }

    /**
     * Whether the file's [name] is really [title]: the same words, the same initials or letters, or
     * all but alike as written or as spoken. Only a [provided] title (the provider's, or its alias)
     * may be shortened to its head before the subtitle, never the file's name to the title:
     * "Harbour - Title Song" is not "Harbour". Never the looser "most of the words".
     */
    internal fun sameTitleName(name: String, title: String, yearAgrees: Boolean, provided: Boolean = true): Boolean {
        val own = MetaMatch.normalise(name)
        if (own.isEmpty()) return false
        val other = MetaMatch.normalise(title)
        if (own == other) return true
        // Words after the whole title name something else: its song, its sequel.
        if (own.startsWith("$other ") || MediaName.spellingKey(name).startsWith("${MediaName.spellingKey(title)} ")) return false
        return alike(name, title, yearAgrees) ||
            provided && MetaMatch.subtitleHeads(title).any { alike(name, it, yearAgrees) }
    }

    private fun alike(a: String, b: String, yearAgrees: Boolean): Boolean =
        MetaMatch.normalise(a) == MetaMatch.normalise(b) ||
            MetaMatch.sameInitials(a, b, true) ||
            MetaMatch.sameSquashed(a, b, yearAgrees) ||
            MetaMatch.sorensenDice(a, b) >= MetaMatch.DICE_THRESHOLD ||
            MetaMatch.sorensenDice(MediaName.spellingKey(a), MediaName.spellingKey(b)) >= MetaMatch.DICE_THRESHOLD

    /** The lookups, where they are on and hold any answer at all: without one nothing is worth asking. */
    private fun lookups(): OnlineMetadata? = OnlineMetadata.current?.takeIf { it.mayKnow() }

    private fun found(item: MediaItem): MetaInfo? {
        val online = lookups() ?: return null
        val query = VideoCorrections.queryOf(item) ?: return null
        return (runCatching { online.peek(query) }.getOrNull() as? MetaResult.Found)?.info
    }

    /** Every key [entry] is known by: its online match, its film name and year, its show's name. */
    fun keysOf(entry: ShelfEntry, online: (MediaItem) -> String? = ::onlineKey): List<String> = when (entry) {
        is ShelfEntry.Show -> listOfNotNull(
            "show:" + SeriesShelf.keyOf(entry.series.title),
            // The same show spelt another way in another chat (N3): "Kathanayakan" and "Kadhanayakan".
            "show~" + MediaName.spellingKey(entry.series.title),
            online(entry.series.cover)?.let { "online:$it" },
        ).filter { it != "show:" && it != "show~" }
        is ShelfEntry.File -> {
            val item = entry.item
            if (item.extra != null || SeriesShelf.episodeOf(item).extra != null) {
                emptyList()
            } else {
                val episode = SeriesShelf.episodeOf(item).isEpisode
                listOfNotNull(
                    // An episode's online match is its show's: only a whole show is one with it.
                    if (episode) null else online(item)?.let { "online:$it" },
                    filmKey(item),
                    // The same film with its title spelt another way (N3), the year agreeing and [dedupe] the length.
                    spellingFilmKey(item)?.let { "film~$it" },
                    SeriesShelf.sameVideoKey(item)?.let { "copy:$it" },
                )
            }
        }
    }

    /**
     * [entries] with each title once, where its first entry stood: copies of one film folded into
     * one tile led by the best copy, and a film's file met again as (or after) a whole show it
     * belongs to dropped for that show.
     */
    fun dedupe(entries: List<ShelfEntry>, online: (MediaItem) -> String? = ::onlineKey): List<ShelfEntry> {
        if (entries.size < 2) return entries
        // One year apart is one film here too ([TitleMerge]), as on a chat's own page.
        val files = entries.mapNotNull { (it as? ShelfEntry.File)?.item?.takeIf { item -> item.extra == null } }
        val merged = TitleMerge.merge(files.map { TitleMerge.Claim(it, filmKey(it)) })
        val out = ArrayList<ShelfEntry?>(entries.size)
        val at = HashMap<String, Int>()
        for (entry in entries) {
            val own = (entry as? ShelfEntry.File)?.item
            val keys = keysOf(entry, online) + listOfNotNull(own?.let { merged.keys[it.id] })
            val index = keys.firstNotNullOfOrNull { key ->
                at[key]?.takeIf { held -> mayFold(key, (out[held] as? ShelfEntry.File)?.item, own, merged) && !otherSeason(key, out[held], entry) }
            }
            if (index == null) {
                // A key already held stays where it was: a song of another length must not take a film's.
                keys.forEach { val _ = at.getOrPut(it) { out.size } }
                out += entry
                continue
            }
            val held = out[index]!!
            out[index] = when {
                held is ShelfEntry.File && entry is ShelfEntry.File -> ShelfEntry.File(fold(held.item, entry.item))
                // A whole show stands for its lone file, never the other way round.
                held is ShelfEntry.File && entry is ShelfEntry.Show -> entry
                else -> held
            }
            keys.forEach { val _ = at.getOrPut(it) { index } }
        }
        return out.filterNotNull().map { if (it is ShelfEntry.File) ShelfEntry.File(merged.dated(it.item)) else it }
    }

    /**
     * Two seasons of one show told apart by their names ([Series.titleSeason]) are two cards, though
     * one online match covers both. A card whose files or packs say that same season is one with it.
     */
    private fun otherSeason(key: String, held: ShelfEntry?, entry: ShelfEntry): Boolean {
        if (!key.startsWith("online:") || held !is ShelfEntry.Show || entry !is ShelfEntry.Show) return false
        val a = held.series
        val b = entry.series
        if (a.titleSeason == b.titleSeason) return false
        if (a.titleSeason != null && b.titleSeason != null) return true
        val (season, other) = a.titleSeason?.let { it to b } ?: (b.titleSeason!! to a)
        return other.seasons.none { it.number == season } && other.packs.none { season in it.season..(it.seasonEnd ?: it.season) }
    }

    /**
     * Whether an entry may fold into the one holding [key]. A spelling twin ("film~") folds only into
     * a file of about its length, and so do two files joined by an online match.
     */
    private fun mayFold(key: String, held: MediaItem?, own: MediaItem?, merged: TitleMerge.Merged): Boolean {
        if (held == null || own == null) return !key.startsWith("film~")
        val byMatch = key.startsWith("online:") || key in merged.joined && filmKey(held) != filmKey(own)
        return !byMatch && !key.startsWith("film~") || sameLength(held, own)
    }

    /** Two tiles of one film as one: every copy, the best leading ([GlobalSearch.copyOrder]). */
    fun fold(a: MediaItem, b: MediaItem): MediaItem {
        val copies = (copiesOf(a) + copiesOf(b)).distinctBy { it.id }
        val ordered = GlobalSearch.copyOrder(copies)
        return ordered.first().copy(versions = ordered.map { it.copy(versions = emptyList()).keptReads(it) }).keptReads(ordered.first())
    }

    private fun copiesOf(item: MediaItem): List<MediaItem> = item.versions.ifEmpty { listOf(item) }
}
