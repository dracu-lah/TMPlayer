package com.tmplayer.ui.auth

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.tmplayer.data.Accounts
import com.tmplayer.data.AuthState
import com.tmplayer.data.Country
import com.tmplayer.data.DialCodes
import com.tmplayer.data.PhoneCountries
import com.tmplayer.data.Td
import com.tmplayer.data.from
import com.tmplayer.ui.browse.regionName
import com.tmplayer.platform.JobFailures
import com.tmplayer.platform.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile
import kotlin.time.TimeSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The country a sign in's number starts on, filled in before the viewer types, the same way on
 * the phone, the television, the desktop and the browser.
 *
 * Telegram's own guess comes first: it reads the address the connection comes from. The device's
 * answer is the fallback (the SIM and the network on Android, the locale on a computer, the
 * browser's language region on the web). None of these needs a permission: a guess that would
 * have to ask for one, such as the browser's location, is not worth a prompt on the first screen.
 */
object CountryGuess {
    /**
     * How long the number waits for the guess, from the pane appearing: Telegram's country list and
     * its answer together. Past this the field opens with whatever was found, or "+" alone.
     */
    const val LIMIT_MS = 3_000L

    /**
     * The country to start on, or null when nothing could be found in time.
     *
     * [countries] suspends until Telegram's list is in. Telegram's guess shares [limitMs] with the
     * list; when it is late or blank, [localIso] still answers as long as the list arrived.
     */
    suspend fun country(
        countries: suspend () -> List<Country>,
        telegramIso: suspend () -> String,
        localIso: () -> String,
        limitMs: Long = LIMIT_MS,
    ): Country? {
        var list: List<Country> = emptyList()
        val fromTelegram = withTimeoutOrNull(limitMs) {
            list = countries()
            try {
                telegramIso()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ""
            }
        }.orEmpty()
        if (list.isEmpty()) return null
        return PhoneCountries.byIso(list, fromTelegram.trim())
            ?: PhoneCountries.byIso(list, runCatching(localIso).getOrDefault("").trim())
    }

    /**
     * The first region named in a list of language tags: "IN" for "en-IN", "TW" for "zh-Hant-TW".
     * A numeric region ("es-419", Latin America) names no one country and is passed over.
     */
    fun regionOf(tags: List<String>): String = tags.firstNotNullOfOrNull { tag ->
        tag.trim().split('-', '_').drop(1).firstOrNull { it.length == 2 && it.all(Char::isLetter) }?.uppercase()
    }.orEmpty()
}

/** A country from the built in table, named in the viewer's language ("India", not "IN"). */
fun offlineCountry(iso: String): Country? = DialCodes.country(iso)?.let { it.copy(name = regionName(it.iso)) }

/** What a country prefetch has found so far, and how much it can be trusted. */
data class PrefetchedCountry(
    /** Telegram's country list, in the picker's shape; empty until it arrived. */
    val countries: List<Country> = emptyList(),
    val country: Country? = null,
    val source: Source = Source.None,
) {
    enum class Source {
        None,

        /** From the SIM, network or locale and the built in code table only; Telegram not heard. */
        Offline,
        Telegram,

        /** Telegram's list is in but it would not guess; the device's answer was found in it. */
        Device,
    }

    /** A guess worth showing with no wait: Telegram's list was in when it was made. */
    val ready: Boolean get() = country != null && (source == Source.Telegram || source == Source.Device)
}

/**
 * Finds the country guess before the number pane opens (UR-09), so the pane has nothing to wait for.
 *
 * [start] is idempotent and runs in [scope] through [JobFailures]. It first publishes an offline
 * guess from [localIso] and the built in code table (no Telegram, no network), then waits for the
 * client to leave Connecting ([awaitClient]: TDLib answers an empty list while it has none), asks
 * for Telegram's list and guess, and replaces the offline guess with that. The whole run has
 * [budgetMs]; an empty list is never kept, so the next [start] tries again.
 */
class CountryPrefetcher(
    private val scope: CoroutineScope,
    private val awaitClient: suspend () -> Unit,
    private val loadCountries: suspend () -> List<Country>,
    private val telegramIso: suspend () -> String,
    private val budgetMs: Long = BUDGET_MS,
) {
    private val _state = MutableStateFlow(PrefetchedCountry())
    val state: StateFlow<PrefetchedCountry> = _state.asStateFlow()
    @Volatile
    private var job: Job? = null

    fun start(localIso: () -> String) {
        if (job?.isActive == true || _state.value.ready) return
        job = scope.launch { run(localIso) }
    }

    /** Waits for a running prefetch to end (success, empty or out of budget); returns at once if none runs. */
    suspend fun awaitFinished() {
        job?.join()
    }

    /** Forgets everything and stops a run: the account changed, or the sign in is over. */
    fun clear() {
        job?.cancel()
        job = null
        _state.value = PrefetchedCountry()
    }

    private suspend fun run(localIso: () -> String) {
        val began = TimeSource.Monotonic.markNow()
        val local = runCatching(localIso).getOrDefault("")
        offlineCountry(local)?.let { offline ->
            if (_state.value.country == null) _state.value = PrefetchedCountry(country = offline, source = PrefetchedCountry.Source.Offline)
        }
        val found = withTimeoutOrNull(budgetMs) {
            awaitClient()
            val list = loadCountries()
            if (list.isEmpty()) return@withTimeoutOrNull null
            var viaTelegram = false
            val country = CountryGuess.country(
                countries = { list },
                telegramIso = { telegramIso().also { viaTelegram = PhoneCountries.byIso(list, it.trim()) != null } },
                localIso = { local },
                limitMs = budgetMs,
            )
            PrefetchedCountry(list, country, if (viaTelegram) PrefetchedCountry.Source.Telegram else PrefetchedCountry.Source.Device)
        }
        if (found == null) {
            Logger.i(TAG, "country guess not found within ${began.elapsedNow().inWholeMilliseconds} ms, kept ${_state.value.source}")
            return
        }
        // Telegram's list is in but names no country for the device: the offline guess stands.
        val kept = _state.value.country
        val result = if (found.country == null && kept != null) found.copy(country = kept, source = PrefetchedCountry.Source.Device) else found
        _state.value = result
        Logger.i(TAG, "country guess ready in ${began.elapsedNow().inWholeMilliseconds} ms (${result.source})")
    }

    companion object {
        /** The whole run, from start: the client coming up, the list and the guess. */
        const val BUDGET_MS = 10_000L
        private const val TAG = "CountryPrefetch"
    }
}

/**
 * The app's prefetch, wired to TDLib. Started by the first screen that will need a country (the
 * intro, a QR pane, a number pane); cleared once auth is Ready and when the profile changes.
 */
object CountryPrefetch {
    private val scope = JobFailures.scope("CountryPrefetch", Dispatchers.Default)

    private val prefetcher = CountryPrefetcher(
        scope = scope,
        awaitClient = { Td.auth.first { it !is AuthState.Connecting } },
        loadCountries = { PhoneCountries.from(Td.countries()) },
        telegramIso = { Td.guessedCountryCode() },
    )

    val state: StateFlow<PrefetchedCountry> get() = prefetcher.state

    init {
        scope.launch { Td.auth.collect { if (it is AuthState.Ready) prefetcher.clear() } }
        scope.launch { Accounts.activeFolder.drop(1).collect { prefetcher.clear() } }
    }

    /** Idempotent. [localIso] is the device's own answer, used for the offline guess. */
    fun start(localIso: () -> String = { "" }) = prefetcher.start(localIso)

    suspend fun awaitFinished() = prefetcher.awaitFinished()
}

/** Starts the prefetch when a screen that will lead to the number pane (the intro, a QR pane) appears. */
@Composable
fun StartCountryPrefetch(localIso: () -> String) {
    val local by rememberUpdatedState(localIso)
    LaunchedEffect(Unit) { CountryPrefetch.start { local() } }
}

/**
 * Fills in the country through [onFound] and says whether the guess is still running, so the
 * number field can stay closed until it is: typing never races a code being put in front of it.
 *
 * [wanted] is read once, when the pane first appears: false when a number is being changed from
 * the code step, or anything is already in the field, and then nothing is guessed or held back.
 *
 * A guess the prefetch already holds fills in at once, with no waiting state from the first frame.
 * A running prefetch is awaited for [CountryGuess.LIMIT_MS] from the pane appearing; past that the
 * device's own answer (named by Telegram's list when it is in, else by the built in table) is used.
 */
@Composable
fun rememberCountryGuess(
    countries: List<Country>,
    wanted: Boolean,
    localIso: () -> String,
    onFound: (Country) -> Unit,
): Boolean {
    var finished by rememberSaveable { mutableStateOf(!wanted) }
    val ready = remember { if (wanted) CountryPrefetch.state.value.takeIf { it.ready }?.country else null }
    val latest by rememberUpdatedState(countries)
    val found by rememberUpdatedState(onFound)
    val stillWanted by rememberUpdatedState(wanted)
    val local by rememberUpdatedState(localIso)
    LaunchedEffect(Unit) {
        if (finished) return@LaunchedEffect
        val guess = ready ?: run {
            CountryPrefetch.start { local() }
            withTimeoutOrNull(CountryGuess.LIMIT_MS) { CountryPrefetch.awaitFinished() }
            CountryPrefetch.state.value.country
                ?: runCatching(local).getOrDefault("").let { PhoneCountries.byIso(latest, it.trim()) ?: offlineCountry(it) }
        }
        // Nothing is put into a field the viewer has typed in while the guess was on its way.
        if (stillWanted) guess?.let { found(it) }
        finished = true
    }
    return !finished && ready == null
}
