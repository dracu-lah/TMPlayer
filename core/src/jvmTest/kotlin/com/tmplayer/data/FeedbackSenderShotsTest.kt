package com.tmplayer.data

import com.tmplayer.data.FeedbackSender.State
import com.tmplayer.json.JSONObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

/** Screenshots on a report (T3): attached, shown, sent only after Send and only once the report is filed. */
class FeedbackSenderShotsTest {

    private val facts = Feedback.Facts("1.40.0", Feedback.Platform.Phone, "POCO X5, Android 14", "en")
    private val events = mutableListOf<String>()
    private var answer: TitleUpload.Outcome = TitleUpload.Outcome.Sent("FB-7K3Q-M4XP")
    private val shotAnswers = ArrayDeque<TitleUpload.Outcome>()
    private val shotsSent = mutableListOf<Triple<String, Int, Shot>>()
    private val store = MemoryFeedbackDraft()
    private val pictures = MemoryFeedbackShots()

    private fun sender(withShots: Boolean = true, draftStore: FeedbackDraftStore = store, shotStore: FeedbackShotStore = pictures) = FeedbackSender(
        store = draftStore,
        upload = { text ->
            events += "report"
            answer
        },
        uploadLogs = null,
        uploadShot = if (withShots) ({ id, n, shot ->
            events += "shot$n"
            shotsSent += Triple(id, n, shot)
            shotAnswers.removeFirstOrNull() ?: TitleUpload.Outcome.Sent("FB-7K3Q-M4XP")
        }) else null,
        shotStore = if (withShots) shotStore else null,
    )

    private fun TestScope.write(s: FeedbackSender, message: String = "The video stops after ten seconds.") {
        s.open(this, FeedbackReport.Kind.Problem, facts)
        advanceUntilIdle()
        s.edit { it.copy(message = message) }
    }

    private fun TestScope.toReview(s: FeedbackSender): State.Review {
        s.review(this)
        advanceUntilIdle()
        return assertIs(s.state.value)
    }

    @Test
    fun `screenshots are attached, kept in order, the same picture twice is one and the fourth is refused`() = runTest {
        val s = sender()
        write(s)
        s.addShots(listOf(ShotFixtures.shot(0), ShotFixtures.shot(0), ShotFixtures.shot(1)))
        var editing = assertIs<State.Editing>(s.state.value)
        assertEquals(2, editing.shots.size)
        assertNull(editing.shotNote)
        s.addShots(listOf(ShotFixtures.shot(2), ShotFixtures.shot(3)))
        editing = assertIs(s.state.value)
        assertEquals(3, editing.shots.size)
        assertEquals(FeedbackSender.ShotNote.TooMany, editing.shotNote)
        // Typing clears the note.
        s.edit { it.copy(message = "More words") }
        assertNull(assertIs<State.Editing>(s.state.value).shotNote)
    }

    @Test
    fun `a file that is not a safe picture is refused with a reason and never added`() = runTest {
        val s = sender()
        write(s)
        s.addShots(listOf(null))
        assertEquals(FeedbackSender.ShotNote.Unreadable, assertIs<State.Editing>(s.state.value).shotNote)
        s.addShots(listOf(Shot("hello".toByteArray(), FeedbackShots.Type.Png)))
        assertEquals(FeedbackSender.ShotNote.Unreadable, assertIs<State.Editing>(s.state.value).shotNote)
        // A picture that still carries EXIF (a decoder that kept it) is never taken.
        s.addShots(listOf(Shot(ShotFixtures.exifJpeg, FeedbackShots.Type.Jpeg)))
        assertEquals(FeedbackSender.ShotNote.Unreadable, assertIs<State.Editing>(s.state.value).shotNote)
        s.addShots(listOf(Shot(ShotFixtures.png(padding = FeedbackShots.MAX_BYTES), FeedbackShots.Type.Png)))
        assertEquals(FeedbackSender.ShotNote.TooLarge, assertIs<State.Editing>(s.state.value).shotNote)
        assertEquals(0, assertIs<State.Editing>(s.state.value).shots.size)
    }

    @Test
    fun `a picture is removed by its place, a place that is not there changes nothing`() = runTest {
        val s = sender()
        write(s)
        val a = ShotFixtures.shot(0)
        val b = ShotFixtures.shot(1)
        s.addShots(listOf(a, b))
        s.removeShot(7)
        s.removeShot(-1)
        assertEquals(listOf(a, b), assertIs<State.Editing>(s.state.value).shots)
        s.removeShot(0)
        assertEquals(listOf(b), assertIs<State.Editing>(s.state.value).shots)
    }

    @Test
    fun `where screenshots are not offered, none are added`() = runTest {
        val s = sender(withShots = false)
        write(s)
        assertTrue(!s.shotsAvailable)
        s.addShots(listOf(ShotFixtures.shot()))
        assertEquals(0, assertIs<State.Editing>(s.state.value).shots.size)
    }

    @Test
    fun `the review shows the pictures and the report says how many, and nothing goes before Send`() = runTest {
        val s = sender()
        write(s)
        s.addShots(listOf(ShotFixtures.shot(0), ShotFixtures.shot(1)))
        val review = toReview(s)
        assertEquals(2, review.shots.size)
        assertEquals(2, review.report.shots)
        assertEquals(2, JSONObject(review.report.toJson()).getInt("shots"))
        assertTrue(events.isEmpty())
        assertTrue(shotsSent.isEmpty())
        // Back keeps them on the form.
        s.back()
        assertEquals(2, assertIs<State.Editing>(s.state.value).shots.size)
    }

    @Test
    fun `Send files the report first, then each picture in order under the draft's id, and leaves nothing behind`() = runTest {
        val s = sender()
        write(s)
        s.addShots(listOf(ShotFixtures.shot(0), ShotFixtures.shot(1), ShotFixtures.shot(2)))
        val review = toReview(s)
        s.send(this)
        advanceUntilIdle()
        val sent = assertIs<State.Sent>(s.state.value)
        assertEquals("FB-7K3Q-M4XP", sent.code)
        assertEquals(3, sent.shotsSent)
        assertEquals(0, sent.shotsMissed)
        assertEquals(listOf("report", "shot1", "shot2", "shot3"), events)
        assertEquals(listOf(1, 2, 3), shotsSent.map { it.second })
        assertTrue(shotsSent.all { it.first == review.draft.id })
        assertEquals(review.shots, shotsSent.map { it.third })
        assertNull(store.draft)
        assertEquals(0, pictures.shots.size)
    }

    @Test
    fun `a report without pictures sends exactly what it did before, one request and no shots field`() = runTest {
        val s = sender()
        write(s)
        val review = toReview(s)
        assertTrue(!review.report.toJson().contains("shots"))
        s.send(this)
        advanceUntilIdle()
        assertEquals(listOf("report"), events)
        assertEquals(0, assertIs<State.Sent>(s.state.value).shotsSent)
    }

    @Test
    fun `a report refused by the inbox sends no picture`() = runTest {
        val s = sender()
        answer = TitleUpload.Outcome.Failed(400)
        write(s)
        s.addShots(listOf(ShotFixtures.shot()))
        toReview(s)
        s.send(this)
        advanceUntilIdle()
        assertIs<State.Refused>(s.state.value)
        assertEquals(listOf("report"), events)
        // The pictures are still there to change and send again.
        s.back()
        assertEquals(1, assertIs<State.Editing>(s.state.value).shots.size)
    }

    @Test
    fun `offline before the report queues it with its pictures, and Try again sends all of them`() = runTest {
        val s = sender()
        answer = TitleUpload.Outcome.NoConnection
        write(s)
        s.addShots(listOf(ShotFixtures.shot(0), ShotFixtures.shot(1)))
        toReview(s)
        s.send(this)
        advanceUntilIdle()
        assertIs<State.Queued>(s.state.value)
        assertTrue(shotsSent.isEmpty())
        // The pictures are on the device (the folder), kept with the draft.
        assertEquals(2, pictures.shots.size)
        answer = TitleUpload.Outcome.Sent("FB-7K3Q-M4XP")
        s.send(this)
        advanceUntilIdle()
        assertEquals(2, assertIs<State.Sent>(s.state.value).shotsSent)
        assertEquals(listOf("report", "report", "shot1", "shot2"), events)
    }

    @Test
    fun `the line dropping between pictures keeps the report filed, and the next try sends only the rest`() = runTest {
        val s = sender()
        write(s)
        s.addShots(listOf(ShotFixtures.shot(0), ShotFixtures.shot(1), ShotFixtures.shot(2)))
        toReview(s)
        shotAnswers += TitleUpload.Outcome.Sent("FB-7K3Q-M4XP")
        shotAnswers += TitleUpload.Outcome.NoConnection
        s.send(this)
        advanceUntilIdle()
        val queued = assertIs<State.Queued>(s.state.value)
        assertNotNull(queued.draft.filed)
        assertEquals(1, queued.draft.shotsDone)
        assertNull(queued.draft.pending)
        assertEquals(1, JSONObject(store.draft!!.encode()).getInt("shotsDone"))
        s.send(this)
        advanceUntilIdle()
        val sent = assertIs<State.Sent>(s.state.value)
        assertEquals(3, sent.shotsSent)
        // The report went once; pictures 1 and 2 once each besides the one that failed.
        assertEquals(listOf("report", "shot1", "shot2", "shot2", "shot3"), events)
        assertNull(store.draft)
    }

    @Test
    fun `the inbox's limit on a picture waits and says how long`() = runTest {
        val s = sender()
        write(s)
        s.addShots(listOf(ShotFixtures.shot()))
        toReview(s)
        shotAnswers += TitleUpload.Outcome.SlowDown(60)
        s.send(this)
        advanceUntilIdle()
        assertEquals(60, assertIs<State.Queued>(s.state.value).waitSeconds)
        s.send(this)
        advanceUntilIdle()
        assertEquals(1, assertIs<State.Sent>(s.state.value).shotsSent)
        assertEquals(listOf("report", "shot1", "shot1"), events)
    }

    @Test
    fun `an inbox that does not know pictures (an older worker) takes the report, the result says the pictures did not go`() = runTest {
        val s = sender()
        write(s)
        s.addShots(listOf(ShotFixtures.shot(0), ShotFixtures.shot(1)))
        toReview(s)
        repeat(2) { shotAnswers += TitleUpload.Outcome.Failed(404) }
        s.send(this)
        advanceUntilIdle()
        val sent = assertIs<State.Sent>(s.state.value)
        assertEquals("FB-7K3Q-M4XP", sent.code)
        assertEquals(0, sent.shotsSent)
        assertEquals(2, sent.shotsMissed)
        assertNull(store.draft)
        assertEquals(0, pictures.shots.size)
    }

    @Test
    fun `one picture refused and the others taken is counted both ways`() = runTest {
        val s = sender()
        write(s)
        s.addShots(listOf(ShotFixtures.shot(0), ShotFixtures.shot(1), ShotFixtures.shot(2)))
        toReview(s)
        shotAnswers += TitleUpload.Outcome.Sent("FB-7K3Q-M4XP")
        shotAnswers += TitleUpload.Outcome.Failed(400)
        s.send(this)
        advanceUntilIdle()
        val sent = assertIs<State.Sent>(s.state.value)
        assertEquals(2, sent.shotsSent)
        assertEquals(1, sent.shotsMissed)
    }

    @Test
    fun `changing the pictures after a try is a new draft with a new id, so the old report is never mistaken for the new`() = runTest {
        val s = sender()
        answer = TitleUpload.Outcome.NoConnection
        write(s)
        s.addShots(listOf(ShotFixtures.shot(0)))
        val first = toReview(s).draft.id
        s.send(this)
        advanceUntilIdle()
        s.back()
        s.removeShot(0)
        val editing = assertIs<State.Editing>(s.state.value)
        assertNotEquals(first, editing.draft.id)
        assertNull(editing.draft.pending)
        assertEquals(0, editing.shots.size)
    }

    @Test
    fun `a window closed while the pictures go keeps the rest, and reopening finds it queued with them`() = runTest {
        val s = sender()
        write(s)
        s.addShots(listOf(ShotFixtures.shot(0), ShotFixtures.shot(1)))
        toReview(s)
        shotAnswers += TitleUpload.Outcome.Sent("FB-7K3Q-M4XP")
        shotAnswers += TitleUpload.Outcome.NoConnection
        s.send(this)
        advanceUntilIdle()
        s.close(this)
        advanceUntilIdle()
        assertEquals(1, store.draft?.shotsDone)
        val again = sender()
        again.open(this, FeedbackReport.Kind.Problem, facts)
        advanceUntilIdle()
        val queued = assertIs<State.Queued>(again.state.value)
        assertEquals(1, queued.draft.shotsDone)
        again.send(this)
        advanceUntilIdle()
        assertEquals(2, assertIs<State.Sent>(again.state.value).shotsSent)
    }

    @Test
    fun `a draft kept with pictures reopens with them, a blank one leaves none`() = runTest {
        val s = sender()
        write(s)
        s.addShots(listOf(ShotFixtures.shot(0), ShotFixtures.shot(1)))
        advanceUntilIdle()
        s.close(this)
        advanceUntilIdle()
        assertEquals(2, pictures.shots.size)
        val again = sender()
        again.open(this, FeedbackReport.Kind.Problem, facts)
        advanceUntilIdle()
        assertEquals(2, assertIs<State.Editing>(again.state.value).shots.size)
        // The words go; pictures with no words are not worth keeping.
        again.edit { it.copy(message = "") }
        again.close(this)
        advanceUntilIdle()
        assertEquals(0, pictures.shots.size)
        assertNull(store.draft)
    }

    @Test
    fun `discard throws the pictures away with the draft`() = runTest {
        val s = sender()
        write(s)
        s.addShots(listOf(ShotFixtures.shot()))
        advanceUntilIdle()
        s.discard(this)
        advanceUntilIdle()
        assertNull(store.draft)
        assertEquals(0, pictures.shots.size)
    }

    @Test
    fun `flush at the next start sends what waits a report with pictures, then the pictures of a filed one`() = runTest {
        val s = sender()
        answer = TitleUpload.Outcome.NoConnection
        write(s)
        s.addShots(listOf(ShotFixtures.shot(0), ShotFixtures.shot(1)))
        toReview(s)
        s.send(this)
        advanceUntilIdle()
        s.close(this)
        advanceUntilIdle()
        answer = TitleUpload.Outcome.Sent("FB-7K3Q-M4XP")
        val next = sender()
        next.flush()
        assertEquals(listOf("report", "report", "shot1", "shot2"), events)
        assertNull(store.draft)
        assertEquals(0, pictures.shots.size)
    }

    @Test
    fun `flush with the line down again for a picture keeps the filed draft for the next time`() = runTest {
        val s = sender()
        write(s)
        s.addShots(listOf(ShotFixtures.shot(0), ShotFixtures.shot(1)))
        toReview(s)
        shotAnswers += TitleUpload.Outcome.NoConnection
        s.send(this)
        advanceUntilIdle()
        s.close(this)
        advanceUntilIdle()
        shotAnswers += TitleUpload.Outcome.Sent("FB-7K3Q-M4XP")
        shotAnswers += TitleUpload.Outcome.NoConnection
        sender().flush()
        assertEquals(1, store.draft?.shotsDone)
        assertNotNull(store.draft?.filed)
        sender().flush()
        assertNull(store.draft)
    }

    @Test
    fun `a stored draft with a filed code, a done count or a missed count that is nonsense falls back`() {
        val id = "0123456789abcdef0123456789abcdef"
        val json = """{"kind":"problem","message":"x","contact":"","logs":false,"id":"$id","filed":"not a code","shotsDone":99,"shotsMissed":-5}"""
        val draft = FeedbackDraft.decode(json)!!
        assertNull(draft.filed)
        assertEquals(FeedbackShots.MAX_COUNT, draft.shotsDone)
        assertEquals(0, draft.shotsMissed)
        val round = FeedbackDraft.decode(FeedbackDraft(id = id, message = "x", filed = "FB-7K3Q-M4XP", shotsDone = 2, shotsMissed = 1).encode())!!
        assertEquals("FB-7K3Q-M4XP", round.filed)
        assertEquals(2, round.shotsDone)
        assertEquals(1, round.shotsMissed)
    }

    @Test
    fun `the report json counts pictures only from 1 to 3 and parses back the same`() {
        val id = "0123456789abcdef0123456789abcdef"
        fun report(n: Int) = FeedbackReport.of(id, FeedbackReport.Kind.Feature, "Please add this", null, null, facts, n)!!
        assertEquals(0, report(0).shots)
        assertTrue(!report(0).toJson().contains("\"shots\""))
        assertEquals(3, report(9).shots)
        assertEquals(0, report(-4).shots)
        for (n in 1..3) assertEquals(n, FeedbackReport.parse(report(n).toJson())?.shots)
        // Nonsense in the field is none.
        for (bad in listOf("\"2\"", "1.5", "-1", "5", "null", "[]", "{}", "1e30")) {
            val text = report(0).toJson().replace("\"v\":1", "\"v\":1,\"shots\":$bad")
            assertEquals(0, FeedbackReport.parse(text)?.shots ?: -1, bad)
        }
    }
}
