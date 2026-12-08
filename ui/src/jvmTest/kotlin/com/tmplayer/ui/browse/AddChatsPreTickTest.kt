package com.tmplayer.ui.browse

import com.tmplayer.data.ChatCountCalls
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.ChatVideoCount
import com.tmplayer.data.CountAnswer
import com.tmplayer.data.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * The first run's question ticks the chats that hold the most videos once (2026-12-08): from the
 * counts the picker already makes for its Recommended band, never from a scan of its own, never
 * over a tick the viewer made, never the fallback band, and never outside the first run.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AddChatsPreTickTest {

    private val dir: File = Files.createTempDirectory("add-chats-pretick").toFile()

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        ChatVideoCount.forget()
    }

    @After fun tearDown() {
        Dispatchers.resetMain()
        ChatVideoCount.forget()
        dir.deleteRecursively()
    }

    private val saved = ChatSummary(1, "Saved Messages", miniThumbnail = null, photoFileId = 0, kind = ChatKind.Saved)
    private fun chat(id: Long) = ChatSummary(id, "Chat $id", miniThumbnail = null, photoFileId = 0, kind = ChatKind.Channel)
    private val chats = listOf(saved) + (10L..40L).map(::chat)

    /** Chat 10 + n holds `videos[n]` videos; everything else holds none. */
    private fun counts(videos: Map<Long, Int>) = object : ChatCountCalls {
        override suspend fun videoCount(chatId: Long, localOnly: Boolean): CountAnswer = CountAnswer.Counted(videos[chatId] ?: 0)
    }

    private fun store() = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))

    private fun model(videos: Map<Long, Int>, preTick: Boolean) =
        AddChatsViewModel(store(), counts(videos), countsRest = false, preTickRecommended = preTick).also { it.open() }

    private fun waitFor(what: String, check: () -> Boolean) {
        val until = System.currentTimeMillis() + 10_000
        while (!check()) {
            check(System.currentTimeMillis() < until) { "timed out waiting for $what" }
            Thread.sleep(20)
        }
    }

    /** Fifteen chats over the bar; 10 holds the most. */
    private val library = (10L..24L).associateWith { 500 - (it.toInt() - 10) * 10 }

    @Test
    fun `the fullest chats come ticked in the first run, at most ten, with Saved Messages and no Back question`() {
        val model = model(library, preTick = true)
        try {
            model.start(chats)
            waitFor("the band ticked") { model.state.value.ticked.size > 1 }
            val ticked = model.state.value.ticked
            assertEquals(1 + AddChatsViewModel.PRETICK_MAX, ticked.size)
            assertTrue(1L in ticked)
            assertTrue("the fullest is in", 10L in ticked)
            assertFalse("the eleventh fullest is not", 20L in ticked)
            assertFalse("ticks nobody made are not a change", model.changed)
        } finally {
            model.stop()
        }
    }

    @Test
    fun `nothing is ticked outside the first run`() {
        val model = model(library, preTick = false)
        try {
            model.start(chats)
            waitFor("the band") { model.state.value.recommended.isNotEmpty() }
            assertEquals(setOf(1L), model.state.value.ticked)
        } finally {
            model.stop()
        }
    }

    @Test
    fun `a band that never reached the bar is shown and not ticked`() {
        val model = model(mapOf(10L to 3, 11L to 2), preTick = true)
        try {
            model.start(chats)
            waitFor("the fallback band") { model.state.value.recommended.isNotEmpty() }
            assertTrue(model.state.value.belowBar)
            assertEquals(setOf(1L), model.state.value.ticked)
        } finally {
            model.stop()
        }
    }

    @Test
    fun `no counts at all leaves today's plain list, nothing blocked`() {
        val model = AddChatsViewModel(store(), null, preTickRecommended = true).also { it.open() }
        try {
            model.start(chats)
            waitFor("Saved Messages") { model.state.value.ticked == setOf(1L) }
            assertTrue(model.state.value.recommended.isEmpty())
            assertFalse(model.state.value.recommending)
        } finally {
            model.stop()
        }
    }

    @Test
    fun `a tick the viewer made first is theirs, and a band that lands later adds nothing`() {
        val model = model(library, preTick = true)
        try {
            model.toggle(30)
            model.start(chats)
            waitFor("the band") { model.state.value.recommended.isNotEmpty() }
            assertFalse(10L in model.state.value.ticked)
            assertTrue(30L in model.state.value.ticked)
        } finally {
            model.stop()
        }
    }
}
