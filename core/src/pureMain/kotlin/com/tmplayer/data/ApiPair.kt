package com.tmplayer.data

/**
 * A Telegram API id and hash someone made for themselves at my.telegram.org (HX112), used in place
 * of the app's own pair. Only a whole, valid pair exists: [of] refuses anything else, so a half set
 * or mixed pair can never reach TDLib.
 *
 * The hash is a secret. [toString] never prints it, so a pair that ends up in a log line, a crash
 * report or a debugger's watch shows only its id.
 */
class ApiPair private constructor(val id: Int, val hash: String) {

    override fun equals(other: Any?): Boolean = other is ApiPair && other.id == id && other.hash == hash

    override fun hashCode(): Int = 31 * id + hash.hashCode()

    override fun toString(): String = "ApiPair(id=$id, hash=[hidden])"

    companion object {
        /** The pair, or null unless [id] is positive and [hash] is 32 lowercase hex characters. */
        fun of(id: Int, hash: String): ApiPair? =
            if (id > 0 && hash.length == ApiPairRules.HASH_LENGTH && hash.all(ApiPairRules::isLowerHex)) ApiPair(id, hash) else null
    }
}

/** What the API ID form makes of what was typed: a whole pair, or which of the two is wrong. */
sealed interface ApiPairInput {
    data class Valid(val pair: ApiPair) : ApiPairInput

    data class Invalid(val idWrong: Boolean, val hashWrong: Boolean) : ApiPairInput
}

/**
 * The rules for a pair typed in (HX112): the id is a positive whole number in ASCII digits, and the
 * hash is 32 hex characters. Spaces and line breaks inside the hash are dropped, so a hash typed in
 * two halves on a television, or pasted with a stray space, still counts; capitals are taken as the
 * same hex digit, since my.telegram.org shows the hash in lowercase. Anything else, a digit from
 * another script among them, is refused rather than guessed at.
 */
object ApiPairRules {
    const val HASH_LENGTH = 32

    /** One of the two boxes a television types the hash in: characters 1 to 16, or 17 to 32. */
    const val HALF_LENGTH = HASH_LENGTH / 2

    /** The longest id typed in: an Int has ten digits at most. */
    private const val ID_MAX_DIGITS = 10

    internal fun isLowerHex(c: Char): Boolean = c in '0'..'9' || c in 'a'..'f'

    private fun isHex(c: Char): Boolean = isLowerHex(c) || c in 'A'..'F'

    private fun isSpace(c: Char): Boolean = c == ' ' || c == '\t' || c == '\n' || c == '\r'

    /** The id in [text], or null: blank, not ASCII digits, zero, or too big for TDLib's int. */
    fun id(text: String): Int? {
        val digits = text.trim { isSpace(it) }
        if (digits.isEmpty() || digits.length > ID_MAX_DIGITS || !digits.all { it in '0'..'9' }) return null
        return digits.toIntOrNull()?.takeIf { it > 0 }
    }

    /** The hash in [text] in lowercase, or null unless it is 32 hex characters once spaces are dropped. */
    fun hash(text: String): String? {
        if (text.length > HASH_LENGTH * 4) return null
        val kept = text.filterNot(::isSpace)
        if (kept.length != HASH_LENGTH || !kept.all(::isHex)) return null
        return kept.lowercase()
    }

    /** Whether [text] is one whole half of a hash: exactly 16 hex characters (capitals count), nothing else. */
    fun isHashHalf(text: String): Boolean = text.length == HALF_LENGTH && text.all(::isHex)

    /**
     * What a television's first hash box keeps of [typed]: spaces dropped, 16 characters at most,
     * and what is past them (16 at most) for the second box, or null when nothing flows on. A whole
     * hash pasted into the first box so fills both.
     */
    fun firstHalf(typed: String): Pair<String, String?> {
        val kept = typed.take(HASH_LENGTH * 4).filterNot(::isSpace)
        if (kept.length <= HALF_LENGTH) return kept to null
        return kept.take(HALF_LENGTH) to kept.drop(HALF_LENGTH).take(HALF_LENGTH)
    }

    /** What a television's second hash box keeps of [typed]: spaces dropped, 16 characters at most. */
    fun secondHalf(typed: String): String = typed.take(HASH_LENGTH * 4).filterNot(::isSpace).take(HALF_LENGTH)

    /** Both fields at once: the pair, or which of the two is wrong (both when both are). */
    fun check(idText: String, hashText: String): ApiPairInput {
        val id = id(idText)
        val hash = hash(hashText)
        val pair = if (id != null && hash != null) ApiPair.of(id, hash) else null
        return pair?.let { ApiPairInput.Valid(it) } ?: ApiPairInput.Invalid(idWrong = id == null, hashWrong = hash == null)
    }
}

/**
 * What a device keeps about one profile's own pair (HX112), in a file of its own that is never
 * synced or backed up: the pair asked for ([wanted]) and the pair the profile's TDLib database was
 * made with ([bound]). Null in either means the app's built in pair.
 *
 * TDLib ties a database to the api_id it was made with, so [bound] is what every client over that
 * database uses; [wanted] takes over only with a new database, that is after a sign out, or at the
 * sign in screen, where the database holds no account and is started afresh ([ApiPairChoice]).
 */
data class ApiPairRecord(val wanted: ApiPair? = null, val bound: ApiPair? = null) {

    /** A pair is waiting for the next new database: what the screens call "from the next sign in". */
    val pending: Boolean get() = wanted != bound

    fun encode(): String = buildString {
        appendLine("v=1")
        wanted?.let {
            appendLine("wanted_id=${it.id}")
            appendLine("wanted_hash=${it.hash}")
        }
        bound?.let {
            appendLine("bound_id=${it.id}")
            appendLine("bound_hash=${it.hash}")
        }
    }

    companion object {
        /** The longest file read; a real one is a few lines. */
        const val MAX_TEXT = 4_096

        private val KEYS = setOf("v", "wanted_id", "wanted_hash", "bound_id", "bound_hash")

        /**
         * The record in [text] exactly as [encode] writes it, or null when the file is damaged:
         * empty, too big, binary, cut short, a key it never writes, a key twice, a version it does
         * not know, or half of a pair. Never throws. A damaged file is never read as the built in
         * pair: the database beside it may have been made with an own one (HX112).
         */
        fun parse(text: String): ApiPairRecord? {
            if (text.isEmpty() || text.length > MAX_TEXT) return null
            val fields = HashMap<String, String>()
            for (raw in text.split('\n')) {
                val line = raw.removeSuffix("\r")
                if (line.isEmpty()) continue
                val at = line.indexOf('=')
                if (at <= 0) return null
                val key = line.substring(0, at)
                if (key !in KEYS || fields.put(key, line.substring(at + 1)) != null) return null
            }
            if (fields["v"] != "1") return null
            val wanted = half(fields, "wanted") ?: return null
            val bound = half(fields, "bound") ?: return null
            return ApiPairRecord(wanted = wanted.pair, bound = bound.pair)
        }

        /** Both of a pair's lines or neither ([Side] of null); anything else is damage: null. */
        private fun half(fields: Map<String, String>, prefix: String): Side? {
            val id = fields["${prefix}_id"]
            val hash = fields["${prefix}_hash"]
            if (id == null && hash == null) return Side(null)
            if (id == null || hash == null || id.isEmpty() || id.length > 10 || !id.all { it in '0'..'9' }) return null
            val number = id.toIntOrNull() ?: return null
            return ApiPair.of(number, hash)?.let(::Side)
        }

        private class Side(val pair: ApiPair?)
    }
}

/**
 * What the API ID screen shows: the pair the open profile's database uses, and the one asked for
 * (null: built in), or [damaged] when its file could not be read and neither is known.
 */
data class ApiPairStatus(val inUse: ApiPair? = null, val wanted: ApiPair? = null, val damaged: Boolean = false) {
    val pending: Boolean get() = !damaged && wanted != inUse
}

/**
 * Why a sign in stopped before TDLib was started, over the viewer's own pair (HX112): its file
 * could not be saved ([Unsaved]: Try again), or could not be read ([Damaged]: the screen asks for
 * the pair again or offers to start over, never a guess at which pair the database was made with).
 */
enum class ApiPairTrouble { Unsaved, Damaged }

/** What became of a pair chosen on the API ID screen. */
enum class ApiPairOutcome {
    /** Already the pair in use; nothing waits. */
    InUse,

    /** Nobody is signed in: the sign in starts over with a new database and the chosen pair. */
    Restarting,

    /** Signed in: saved, and used once this account signs out (the screen offers the sign out). */
    NeedsSignOut,

    /** Saved; a sign out or a sign in already under way ends in a new database, which takes it. */
    Pending,

    /** The device could not save it. */
    Failed,
}

/** Which pair a new TDLib client is given (HX112). */
object ApiPairChoice {

    /**
     * What a chosen pair does now, by TDLib's last [state] for the open profile: a database that
     * holds no account (a sign in step) is started afresh at once, a signed in one waits for a sign
     * out, and anything between (starting, logging out, closing) waits for the new database that
     * follows. Never a new database under a signed in or possibly signed in session.
     */
    fun outcome(state: TdAuthorization?, pending: Boolean): ApiPairOutcome = when {
        !pending -> ApiPairOutcome.InUse
        state == TdAuthorization.Ready -> ApiPairOutcome.NeedsSignOut
        state == null -> ApiPairOutcome.Pending
        signInStep(state) -> ApiPairOutcome.Restarting
        else -> ApiPairOutcome.Pending
    }

    /** A sign in step: TDLib's database holds no account yet. */
    fun signInStep(state: TdAuthorization): Boolean = when (state) {
        TdAuthorization.WaitParameters, TdAuthorization.WaitPhoneNumber, is TdAuthorization.WaitCode,
        is TdAuthorization.WaitOtherDevice, is TdAuthorization.WaitPassword, TdAuthorization.WaitEmailAddress,
        is TdAuthorization.WaitEmailCode, TdAuthorization.WaitRegistration -> true
        else -> false
    }

    /**
     * The own pair for a client over a database that is on the disk ([databaseOnDisk]) or not, or
     * null for the built in one, with the record to keep afterwards. A database on the disk keeps the
     * pair it was made with; a new one takes the pair asked for and is bound to it from then on.
     */
    fun forClient(record: ApiPairRecord, databaseOnDisk: Boolean): Pair<ApiPair?, ApiPairRecord> =
        if (databaseOnDisk) {
            record.bound to record
        } else {
            record.wanted to record.copy(bound = record.wanted)
        }
}

/**
 * Takes an API hash out of text bound for a log, a crash report or a report the viewer sends: any
 * run of exactly 32 hex characters, which is how a hash looks. Nothing TMPlayer logs is meant to
 * hold one; this is the net under TDLib's own log and anything that slips.
 */
object ApiSecretScrub {
    const val MARK = "[secret]"

    /** By hand rather than a lookbehind pattern: this file also builds for the browser, old TV ones among them. */
    fun scrub(text: String): String {
        if (text.length < ApiPairRules.HASH_LENGTH) return text
        var out: StringBuilder? = null
        var copied = 0
        var i = 0
        while (i < text.length) {
            if (!isHex(text[i])) {
                i++
                continue
            }
            var end = i
            while (end < text.length && isHex(text[end])) end++
            if (end - i == ApiPairRules.HASH_LENGTH) {
                val builder = out ?: StringBuilder(text.length).also { out = it }
                builder.appendRange(text, copied, i).append(MARK)
                copied = end
            }
            i = end
        }
        val builder = out ?: return text
        return builder.appendRange(text, copied, text.length).toString()
    }

    private fun isHex(c: Char): Boolean = c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'
}
