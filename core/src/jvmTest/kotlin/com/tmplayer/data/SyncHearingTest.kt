package com.tmplayer.data

import dev.g000sha256.tdl.dto.Document
import dev.g000sha256.tdl.dto.File
import dev.g000sha256.tdl.dto.FormattedText
import dev.g000sha256.tdl.dto.LocalFile
import dev.g000sha256.tdl.dto.MessageContent
import dev.g000sha256.tdl.dto.MessageDocument
import dev.g000sha256.tdl.dto.MessageText
import dev.g000sha256.tdl.dto.RemoteFile
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The sync hearing of changes at once (EG2-1): a read when the app is back in front, or when
 * Telegram says another device wrote the file. Never for this device's own write, never more than
 * once per gap, never in the background or during playback, and two devices never answer each
 * other for ever.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SyncHearingTest {

    private val minute = 60_000L

    private companion object {
        const val EPOCH = 1_800_000_000_000L
        const val CHAT = 5L
        const val MESSAGE = 900L
    }

    private class Rig(
        private val scope: TestScope,
        var foreground: Boolean = true,
        lowEnd: Boolean = false,
    ) {
        var playing = false
        var holdUntil = 0L
        var lastRun = 0L
        val ran = mutableListOf<Pair<Long, SyncScheduler.Why>>()
        val scheduler = SyncScheduler(
            scope = scope.backgroundScope,
            clock = { scope.testScheduler.currentTime + EPOCH },
            foreground = { foreground },
            lowEnd = lowEnd,
            lastRunAt = { lastRun },
            job = { why -> ran += (scope.testScheduler.currentTime to why); true },
            onRan = { lastRun = it },
            holdUntil = { holdUntil },
            playing = { playing },
        )
        var asked = 0
        val ears = SyncEars(
            clock = { scope.testScheduler.currentTime + EPOCH },
            syncChat = { CHAT },
            fileMessage = { MESSAGE },
            afterRun = {},
            ask = { asked++; scheduler.hear() },
        )

        fun hear(content: MessageContent?, chat: Long = CHAT, message: Long = MESSAGE) {
            scope.backgroundScope.launch { ears.heard(chat, message, content) }
            scope.runCurrent()
        }
    }

    private fun file(unique: String, name: String = "tmplayer-sync.json.gz", caption: String = ResumeSync.FILE_TAG + "\nx") =
        MessageDocument(
            Document(name, "", null, null, File(1, 10, 10, LocalFile("", true, false, false, false, 0, 0, 0), RemoteFile("r", unique, false, true, 10))),
            FormattedText(caption, emptyArray()),
        )

    // ---- return to front ------------------------------------------------------------------------

    @Test
    fun comingBackToTheFrontReadsWhenTheLastRunIsOld() = runTest {
        val rig = Rig(this)
        rig.lastRun = EPOCH - SyncScheduler.MIN_GAP_MS - 1
        rig.scheduler.foregrounded()
        advanceTimeBy(5_000)
        assertEquals(listOf(SyncScheduler.Why.Front), rig.ran.map { it.second })
        // Back again right after: the last run is new, nothing is asked.
        rig.scheduler.foregrounded()
        advanceTimeBy(10 * minute)
        assertEquals(1, rig.ran.size)
    }

    @Test
    fun comingBackNeverRunsDuringPlaybackNorOnceTheAppLeftAgain() = runTest {
        val rig = Rig(this)
        rig.lastRun = EPOCH - 10 * minute
        rig.playing = true
        rig.scheduler.foregrounded()
        advanceTimeBy(minute)
        assertTrue(rig.ran.isEmpty())
        rig.playing = false
        rig.scheduler.foregrounded()
        rig.foreground = false
        advanceTimeBy(minute)
        assertTrue(rig.ran.isEmpty())
    }

    // ---- another device's edit ------------------------------------------------------------------

    @Test
    fun anotherDevicesEditIsReadWithinSecondsWhateverTheWriteCapSays() = runTest {
        val rig = Rig(this)
        rig.lastRun = EPOCH - minute
        rig.hear(file("theirs"))
        advanceTimeBy(5_000)
        assertEquals(listOf(SyncScheduler.Why.Heard), rig.ran.map { it.second })
    }

    @Test
    fun aNewFileWithOurTagInTheSyncChatIsReadButNotOtherMessages() = runTest {
        val rig = Rig(this)
        rig.hear(file("a"), message = 1234L)
        assertEquals(1, rig.asked)
        rig.hear(file("b"), chat = 99L)
        rig.hear(file("c", name = "movie.mkv"), message = 1234L)
        rig.hear(file("d", caption = "hello"), message = 1234L)
        rig.hear(MessageText(FormattedText(ResumeSync.FILE_TAG, emptyArray()), null, null), message = 1234L)
        assertEquals(1, rig.asked)
    }

    @Test
    fun ourOwnWriteComingBackIsIgnored() = runTest {
        val rig = Rig(this)
        rig.ears.wrote("mine")
        rig.hear(file("mine"))
        assertEquals(0, rig.asked)
        rig.hear(file("theirs"))
        assertEquals(1, rig.asked)
    }

    @Test
    fun ourEditHeardBeforeTheWriteIsRecordedIsStillIgnored() = runTest {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        var asked = 0
        val ears = SyncEars(clock = { 0L }, syncChat = { CHAT }, fileMessage = { MESSAGE }, afterRun = { gate.await() }, ask = { asked++ })
        backgroundScope.launch { ears.heard(CHAT, MESSAGE, file("mine")) }
        runCurrent()
        ears.wrote("mine")
        gate.complete(Unit)
        runCurrent()
        assertEquals(0, asked)
    }

    @Test
    fun fiftyEditsGiveAtMostOneReadPerGap() = runTest {
        val rig = Rig(this)
        repeat(50) {
            rig.hear(file("e$it"))
            advanceTimeBy(2_500)
        }
        advanceTimeBy(5 * minute)
        assertTrue("read at all", rig.ran.isNotEmpty())
        for ((a, b) in rig.ran.map { it.first }.zipWithNext()) assertTrue("gap ${b - a}", b - a >= SyncScheduler.HEARD_GAP_MS)
        // The last edit is not lost: a read follows it.
        assertTrue(rig.ran.last().first >= 49 * 2_500L)
    }

    @Test
    fun aHeardReadDoesNotPushBackOrReplaceAWaitingWrite() = runTest {
        val rig = Rig(this)
        rig.scheduler.ask(SyncScheduler.Why.Settled)
        rig.hear(file("theirs"))
        advanceTimeBy(SyncScheduler.PUSH_SETTLE_MS + 1)
        assertEquals(listOf(SyncScheduler.Why.Heard, SyncScheduler.Why.Settled), rig.ran.map { it.second })
    }

    @Test
    fun aFloodWaitHoldsAHeardRead() = runTest {
        val rig = Rig(this)
        rig.holdUntil = EPOCH + 5 * minute
        rig.hear(file("theirs"))
        advanceTimeBy(5 * minute - 1_000)
        assertTrue(rig.ran.isEmpty())
        advanceTimeBy(2_000)
        assertEquals(1, rig.ran.size)
    }

    @Test
    fun aLowEndDeviceInTheBackgroundReadsNothingUntilItIsBack() = runTest {
        for (lowEnd in listOf(true, false)) {
            val rig = Rig(this, foreground = false, lowEnd = lowEnd)
            rig.hear(file("theirs"))
            advanceTimeBy(10 * minute)
            assertTrue("lowEnd=$lowEnd", rig.ran.isEmpty())
            rig.foreground = true
            rig.scheduler.foregrounded()
            advanceTimeBy(5_000)
            assertEquals("lowEnd=$lowEnd", listOf(SyncScheduler.Why.Heard), rig.ran.map { it.second })
        }
    }

    @Test
    fun nothingIsReadDuringPlaybackAndTheEditIsReadAfterIt() = runTest {
        val rig = Rig(this)
        rig.playing = true
        rig.hear(file("theirs"))
        advanceTimeBy(10 * minute)
        assertTrue(rig.ran.isEmpty())
        rig.playing = false
        rig.scheduler.playbackEnded()
        advanceTimeBy(5_000)
        assertEquals(1, rig.ran.size)
    }

    @Test
    fun anAccountSwitchDropsWhatWasHeardAndWritten() = runTest {
        val rig = Rig(this)
        rig.playing = true
        rig.ears.wrote("mine")
        rig.hear(file("theirs"))
        advanceTimeBy(5_000)
        rig.ears.reset()
        rig.scheduler.reset()
        rig.playing = false
        rig.scheduler.playbackEnded()
        advanceTimeBy(10 * minute)
        assertTrue(rig.ran.isEmpty())
        // A waiting read is dropped too, and the next account's news is its own.
        rig.hear(file("theirs"))
        rig.scheduler.reset()
        advanceTimeBy(minute)
        assertTrue(rig.ran.isEmpty())
        val before = rig.asked
        rig.hear(file("mine"))
        assertEquals(before + 1, rig.asked)
    }

    // ---- garbage --------------------------------------------------------------------------------

    @Test
    fun garbageInTheEditedMessageNeverBreaksAnything() = runTest {
        val rig = Rig(this)
        rig.ears.wrote("")
        // The known message edited into anything: read it, so the sync says what is wrong with it.
        for (content in listOf(null, MessageText(FormattedText("x".repeat(100_000), emptyArray()), null, null), file("", name = "", caption = ""))) {
            rig.hear(content)
        }
        assertEquals(3, rig.asked)
        rig.hear(null, message = 1L)
        rig.hear(file("z".repeat(10_000), name = "x".repeat(100_000)), message = 1L)
        assertEquals(3, rig.asked)
    }

    // ---- two devices ----------------------------------------------------------------------------

    /** One fake device: its places, and one shared fake file the two write and hear of. */
    private class Fake(val scope: TestScope, val shared: Shared, val name: String, val restless: Boolean = false) {
        val own = HashSet<String>()
        var reads = 0
        var writes = 0
        lateinit var other: Fake
        val scheduler: SyncScheduler = SyncScheduler(
            scope = scope.backgroundScope,
            clock = { scope.testScheduler.currentTime + EPOCH },
            foreground = { true },
            lowEnd = false,
            lastRunAt = { 0L },
            job = { why -> run(why); true },
        )
        val ears = SyncEars(
            clock = { scope.testScheduler.currentTime + EPOCH },
            syncChat = { CHAT },
            fileMessage = { MESSAGE },
            afterRun = {},
            ask = { scheduler.hear() },
        )

        fun run(why: SyncScheduler.Why) {
            reads++
            val echo = why == SyncScheduler.Why.Heard
            own += shared.lists
            // A device whose merge never agrees with the file.
            if (restless) own += "$name$reads"
            if (own == shared.lists || (echo && !ears.mayWrite())) return
            shared.lists = own.toSet()
            writes++
            scheduler.wrote()
            if (echo) ears.echoWrote()
            val stamp = "$name$writes"
            val content = shared.content(stamp)
            ears.wrote(stamp)
            for (device in listOf(this, other)) scope.backgroundScope.launch { device.ears.heard(CHAT, MESSAGE, content) }
        }
    }

    private inner class Shared {
        var lists: Set<String> = emptySet()
        fun content(stamp: String) = file(stamp)
    }

    private fun pair(scope: TestScope, restless: Boolean): Pair<Fake, Fake> {
        val shared = Shared()
        val a = Fake(scope, shared, "a", restless)
        val b = Fake(scope, shared, "b", restless)
        a.other = b
        b.other = a
        return a to b
    }

    @Test
    fun aStopOnOneDeviceReachesTheOtherWithinAMinuteAndBothSettle() = runTest {
        val (phone, tv) = pair(this, restless = false)
        tv.own += "tv"
        tv.scheduler.ask(SyncScheduler.Why.Manual)
        advanceTimeBy(5 * minute)
        phone.own += "stopped"
        phone.scheduler.ask(SyncScheduler.Why.LeftPlayer)
        advanceTimeBy(minute)
        assertTrue("on the TV: ${tv.own}", "stopped" in tv.own)
        val reads = phone.reads + tv.reads
        val writes = phone.writes + tv.writes
        advanceTimeBy(60 * minute)
        assertEquals("reads go on", reads, phone.reads + tv.reads)
        assertEquals("writes go on", writes, phone.writes + tv.writes)
        assertTrue("$writes", writes <= 3)
    }

    @Test
    fun changesInTurnAndAtTheSameMomentAllArriveAndBothGoQuiet() = runTest {
        val (phone, tv) = pair(this, restless = false)
        for (i in 1..4) {
            val device = if (i % 2 == 0) tv else phone
            device.own += "turn$i"
            device.scheduler.ask(SyncScheduler.Why.Settled)
            advanceTimeBy(45_000)
        }
        phone.own += "same-phone"
        tv.own += "same-tv"
        phone.scheduler.ask(SyncScheduler.Why.Settled)
        tv.scheduler.ask(SyncScheduler.Why.Settled)
        advanceTimeBy(10 * minute)
        val all = setOf("turn1", "turn2", "turn3", "turn4", "same-phone", "same-tv")
        assertTrue("phone ${phone.own}", phone.own.containsAll(all))
        assertTrue("tv ${tv.own}", tv.own.containsAll(all))
        val reads = phone.reads + tv.reads
        val writes = phone.writes + tv.writes
        advanceTimeBy(60 * minute)
        assertEquals("reads go on", reads, phone.reads + tv.reads)
        assertEquals("writes go on", writes, phone.writes + tv.writes)
        assertTrue("$writes", writes <= 8)
    }

    @Test
    fun twoDevicesThatNeverAgreeStopAnsweringEachOther() = runTest {
        val (a, b) = pair(this, restless = true)
        a.scheduler.ask(SyncScheduler.Why.Manual)
        advanceTimeBy(60 * minute)
        assertTrue("${a.writes} ${b.writes}", a.writes + b.writes <= 2 * 3 + 1)
    }
}
