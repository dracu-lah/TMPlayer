package com.tmplayer.data

/**
 * The white glyphs a folder's mark can carry. The first [FolderGlyph.PICKABLE] are the Change icon
 * grid, in its order; the rest are only ever picked by the app.
 */
enum class FolderGlyph {
    FOLDER, VIDEO, CLAPPER, REEL, TV, MUSIC, NEWS, PHONE, WORK, STUDY, BOOK, CODE, MONEY, GROUP, KIDS, HOME,
    HEART, STAR, SPORT, GAME, TRAVEL, FOOD, NATURE, ART,
    IDEA, NOTE, TASKS, CAT, CROWN, MASK, PARTY, GUITAR, LIKE, CHART, TAKEOFF, FLOWER, TROPHY, FITNESS, GLOBE,
    PLAY, CHANNEL, PERSON, BELL, UNREAD, BOT, HEADPHONES, CHIP,
    ;

    /** The word written down for it: never its place in this list. */
    val key: String get() = name.lowercase()

    companion object {
        const val PICKABLE = 24
    }
}

/**
 * The eight colours, each one of the settings tiles'. The first seven stand in the order of
 * Telegram's folder colour 0 to 6, and all eight in the order of the Change icon row.
 */
enum class FolderHue {
    RED, ORANGE, VIOLET, GREEN, CYAN, BLUE, PINK, SLATE;

    val key: String get() = name.lowercase()
}

/**
 * How a folder is drawn: [glyph] on [hue]. [emoji], when set, is drawn instead of the glyph (an
 * emoji with no white glyph of its own); [letter] stands inside the plain folder on a big tile.
 */
data class FolderMark(val glyph: FolderGlyph, val hue: FolderHue, val emoji: String? = null, val letter: String? = null)

/** What the viewer chose for a folder; a null is left to the app. */
data class FolderMarkChoice(val glyph: FolderGlyph? = null, val hue: FolderHue? = null)

/**
 * Marks that tell folders apart. The web will read the same cases
 * (`core/src/jvmTest/resources/folder-marks.json`).
 *
 * Glyph, the first that answers: the viewer's choice; the emoji the name starts with; the icon a
 * person picked in Telegram; a word in the name; the icon Telegram gave by the folder's rules; a
 * plain folder with the name's first letter. Colour: the choice, Telegram's, else the least used.
 * Folders are taken in id order, so a new folder (the next id) moves nobody, and neither does a
 * choice or a reorder in Telegram.
 */
object FolderMarks {

    /** The most choices kept, and the longest text read back. */
    private const val MAX = 200
    private const val TEXT_MAX = 16_000

    /** The icons a person picks in Telegram. */
    private val CHOSEN = mapOf(
        "Setup" to FolderGlyph.TASKS, "Cat" to FolderGlyph.CAT, "Crown" to FolderGlyph.CROWN, "Favorite" to FolderGlyph.STAR,
        "Flower" to FolderGlyph.FLOWER, "Game" to FolderGlyph.GAME, "Home" to FolderGlyph.HOME, "Love" to FolderGlyph.HEART,
        "Mask" to FolderGlyph.MASK, "Party" to FolderGlyph.GUITAR, "Sport" to FolderGlyph.SPORT, "Study" to FolderGlyph.STUDY,
        "Trade" to FolderGlyph.CHART, "Travel" to FolderGlyph.TRAVEL, "Work" to FolderGlyph.WORK, "Airplane" to FolderGlyph.TAKEOFF,
        "Book" to FolderGlyph.BOOK, "Light" to FolderGlyph.IDEA, "Like" to FolderGlyph.LIKE, "Money" to FolderGlyph.MONEY,
        "Note" to FolderGlyph.MUSIC, "Palette" to FolderGlyph.ART,
    )

    /** The icons Telegram gives by itself from a folder's rules: they say less than its name. */
    private val RULES = mapOf(
        "Channels" to FolderGlyph.CHANNEL, "Groups" to FolderGlyph.GROUP, "Private" to FolderGlyph.PERSON,
        "Bots" to FolderGlyph.BOT, "Unread" to FolderGlyph.UNREAD, "Unmuted" to FolderGlyph.BELL,
    )

    private val WALK = listOf(
        FolderHue.BLUE, FolderHue.PINK, FolderHue.ORANGE, FolderHue.CYAN,
        FolderHue.GREEN, FolderHue.VIOLET, FolderHue.RED, FolderHue.SLATE,
    )

    private fun family(concept: FolderConcept): List<FolderGlyph> = when (concept) {
        FolderConcept.FILM -> listOf(FolderGlyph.CLAPPER, FolderGlyph.REEL, FolderGlyph.VIDEO, FolderGlyph.TV, FolderGlyph.PLAY)
        FolderConcept.VIDEO -> listOf(FolderGlyph.VIDEO, FolderGlyph.PLAY, FolderGlyph.TV, FolderGlyph.CLAPPER)
        FolderConcept.TV -> listOf(FolderGlyph.TV, FolderGlyph.PLAY, FolderGlyph.VIDEO)
        FolderConcept.MUSIC -> listOf(FolderGlyph.MUSIC, FolderGlyph.HEADPHONES, FolderGlyph.GUITAR)
        FolderConcept.NEWS -> listOf(FolderGlyph.NEWS, FolderGlyph.GLOBE, FolderGlyph.CHANNEL)
        FolderConcept.PHONE -> listOf(FolderGlyph.PHONE, FolderGlyph.CHIP, FolderGlyph.CODE)
        FolderConcept.WORK -> listOf(FolderGlyph.WORK, FolderGlyph.TASKS, FolderGlyph.NOTE)
        FolderConcept.STUDY -> listOf(FolderGlyph.STUDY, FolderGlyph.BOOK, FolderGlyph.NOTE, FolderGlyph.IDEA)
        FolderConcept.BOOK -> listOf(FolderGlyph.BOOK, FolderGlyph.NOTE)
        FolderConcept.CODE -> listOf(FolderGlyph.CODE, FolderGlyph.CHIP)
        FolderConcept.MONEY -> listOf(FolderGlyph.MONEY, FolderGlyph.CHART)
        FolderConcept.FAMILY -> listOf(FolderGlyph.GROUP, FolderGlyph.HEART, FolderGlyph.HOME)
        FolderConcept.KIDS -> listOf(FolderGlyph.KIDS, FolderGlyph.STAR)
        FolderConcept.HOME -> listOf(FolderGlyph.HOME)
        FolderConcept.LOVE -> listOf(FolderGlyph.HEART)
        FolderConcept.STAR -> listOf(FolderGlyph.STAR)
        FolderConcept.SPORT -> listOf(FolderGlyph.SPORT, FolderGlyph.TROPHY, FolderGlyph.FITNESS)
        FolderConcept.FITNESS -> listOf(FolderGlyph.FITNESS, FolderGlyph.TROPHY)
        FolderConcept.GAME -> listOf(FolderGlyph.GAME, FolderGlyph.TROPHY)
        FolderConcept.TRAVEL -> listOf(FolderGlyph.TRAVEL, FolderGlyph.GLOBE, FolderGlyph.TAKEOFF)
        FolderConcept.FOOD -> listOf(FolderGlyph.FOOD)
        FolderConcept.NATURE -> listOf(FolderGlyph.NATURE, FolderGlyph.FLOWER)
        FolderConcept.ART -> listOf(FolderGlyph.ART, FolderGlyph.IDEA)
    }

    /** A glyph found, with what makes two folders lookalikes: the concept, or a plain folder's name. */
    private class Found(val glyph: FolderGlyph, val alike: String?, val concept: FolderConcept? = null, val emoji: String? = null, val letter: String? = null)

    private fun find(folder: ChatFolderSummary, drawable: (String) -> Boolean): Found {
        val (emoji, name) = FolderNames.split(folder.title)
        fun plain() = Found(FolderGlyph.FOLDER, "plain:" + FolderWords.fold(name).trim(), letter = NameInitial.of(name))
        if (emoji != null) {
            val glyph = FolderWords.glyph(emoji)
            if (glyph == FolderGlyph.FOLDER) return plain()
            if (glyph != null) return Found(glyph, null)
            if (wellFormed(emoji) && drawable(emoji)) return Found(FolderGlyph.FOLDER, null, emoji = emoji)
        }
        CHOSEN[folder.icon]?.let { return Found(it, null) }
        FolderWords.concept(name)?.let { return Found(family(it).first(), it.name, concept = it) }
        RULES[folder.icon]?.let { return Found(it, null) }
        return plain()
    }

    private fun wellFormed(text: String): Boolean = text.indices.none { i ->
        val c = text[i]
        (c.isHighSurrogate() && text.getOrNull(i + 1)?.isLowSurrogate() != true) ||
            (c.isLowSurrogate() && text.getOrNull(i - 1)?.isHighSurrogate() != true)
    }

    /**
     * The mark of every folder in [folders], by id. Give it the whole list Home keeps, so the first
     * paint and the live list agree. [drawable]: whether this device can draw an emoji.
     */
    fun of(
        folders: List<ChatFolderSummary>,
        choices: Map<Int, FolderMarkChoice> = emptyMap(),
        drawable: (String) -> Boolean = { true },
    ): Map<Int, FolderMark> {
        val marks = LinkedHashMap<Int, FolderMark>()
        val glyphs = HashSet<FolderGlyph>()
        val used = IntArray(FolderHue.entries.size)
        val alikeOn = HashMap<String, IntArray>()
        for (folder in folders.distinctBy { it.id }.sortedBy { it.id }) {
            val found = find(folder, drawable)
            val glyph = found.concept?.let { concept -> family(concept).let { all -> all.firstOrNull { it !in glyphs } ?: all.first() } }
                ?: found.glyph
            if (found.emoji == null) glyphs.add(glyph)
            val alike = found.alike?.let { alikeOn.getOrPut(it) { IntArray(FolderHue.entries.size) } }
            val hue = FolderHue.entries.getOrNull(folder.color)?.takeIf { it != FolderHue.SLATE } ?: run {
                val start = ((folder.id.mod(WALK.size)) - 2).mod(WALK.size)
                // Fewest lookalikes, then fewest folders, then the nearest in the walk.
                List(WALK.size) { WALK[(start + it) % WALK.size] }.minWith(
                    compareBy<FolderHue> { alike?.get(it.ordinal) ?: 0 }.thenBy { used[it.ordinal] },
                )
            }
            used[hue.ordinal]++
            alike?.let { it[hue.ordinal]++ }
            marks[folder.id] = FolderMark(glyph, hue, found.emoji, found.letter)
        }
        // Laid on top, so a choice never moves another folder's mark.
        for (folder in folders) {
            val id = folder.id
            val choice = choices[id] ?: continue
            val mark = marks.getValue(id)
            marks[id] = FolderMark(
                glyph = choice.glyph ?: mark.glyph,
                hue = choice.hue ?: mark.hue,
                emoji = if (choice.glyph == null) mark.emoji else null,
                letter = when (choice.glyph) {
                    null -> mark.letter
                    FolderGlyph.FOLDER -> NameInitial.of(FolderNames.split(folder.title).second)
                    else -> null
                },
            )
        }
        return marks
    }

    /** The stored text back: `id:glyph:hue` by commas. Anything that does not read is not chosen. */
    fun parse(text: String?): Map<Int, FolderMarkChoice> {
        if (text.isNullOrEmpty()) return emptyMap()
        val out = LinkedHashMap<Int, FolderMarkChoice>()
        var at = 0
        val end = minOf(text.length, TEXT_MAX)
        while (at < end && out.size < MAX) {
            val comma = text.indexOf(',', at).let { if (it < 0 || it > end) end else it }
            val parts = text.substring(at, comma).split(':', limit = 4)
            at = comma + 1
            if (parts.size != 3) continue
            val id = parts[0].toIntOrNull() ?: continue
            val glyph = FolderGlyph.entries.firstOrNull { it.key == parts[1] }
            val hue = FolderHue.entries.firstOrNull { it.key == parts[2] }
            if ((glyph == null && hue == null) || id in out) continue
            out[id] = FolderMarkChoice(glyph, hue)
        }
        return out
    }

    fun encode(choices: Map<Int, FolderMarkChoice>): String = choices.entries
        .filter { it.value.glyph != null || it.value.hue != null }
        .take(MAX)
        .joinToString(",") { "${it.key}:${it.value.glyph?.key.orEmpty()}:${it.value.hue?.key.orEmpty()}" }
}
