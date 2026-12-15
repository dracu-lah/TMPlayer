package com.tmplayer.data

import com.tmplayer.data.SetupFlow.Next
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The first run after sign in (All chats on by default; the picker only for a replay): what the shell shows, for every combination of inputs. */
class SetupFlowTest {

    private fun next(
        pending: Boolean = true,
        answerLoaded: Boolean = true,
        mode: AddedMode = AddedMode.Unanswered,
        replay: Boolean = false,
        kidsLocked: Boolean = false,
        waived: Boolean = false,
        chatsLoaded: Boolean = true,
        total: Int = 40,
        connected: Boolean = true,
        offlineSure: Boolean = false,
        card: Boolean = false,
    ) = SetupFlow.next(
        SetupFlow.Inputs(pending, answerLoaded, mode, replay, kidsLocked, waived, chatsLoaded, total, connected, offlineSure, card),
    )

    @Test
    fun `an unarmed setup shows nothing`() {
        assertEquals(Next.Idle, next(pending = false))
        assertEquals(Next.Idle, next(pending = false, mode = AddedMode.Picked))
        assertFalse(SetupFlow.up(Next.Idle))
    }

    @Test
    fun `a first run asks nothing about chats and turns All chats on, whatever the list is doing`() {
        assertEquals(Next.UseAll, next())
        assertEquals(Next.UseAll, next(total = 100_000))
        assertEquals(Next.UseAll, next(total = 1))
        // No chat list yet, a slow one, a huge account, no network: nothing waits for it.
        assertEquals(Next.UseAll, next(chatsLoaded = false, total = 0))
        assertEquals(Next.UseAll, next(chatsLoaded = false, total = 0, connected = false, offlineSure = true))
        assertTrue(SetupFlow.up(Next.UseAll))
    }

    @Test
    fun `the picker is only a replay's question, once the chats are in`() {
        assertEquals(Next.Choose, next(replay = true))
        assertEquals(Next.Choose, next(replay = true, total = 100_000))
        assertTrue(SetupFlow.up(Next.Choose))
    }

    @Test
    fun `even one chat is asked about in a replay, so Saved Messages alone gets the hint`() {
        assertEquals(Next.Choose, next(replay = true, total = 1))
        assertEquals(Next.Choose, next(replay = true, total = 2))
        // The chat choice after an update still waits for four.
        assertTrue(ChatsGate.MIN_CHATS > 1)
    }

    @Test
    fun `after the chats step the sponsor card is the one thing left, whatever else is stored`() {
        assertEquals(Next.Card, next(card = true))
        assertEquals(Next.Card, next(card = true, mode = AddedMode.All))
        assertEquals(Next.Card, next(card = true, mode = AddedMode.Picked, kidsLocked = true, waived = true))
        assertEquals(Next.Card, next(card = true, chatsLoaded = false, total = 0, connected = false, offlineSure = true))
        assertTrue(SetupFlow.up(Next.Card))
        // The stored answer is still read first, and an unarmed setup shows nothing.
        assertEquals(Next.Hold, next(card = true, answerLoaded = false))
        assertEquals(Next.Idle, next(card = true, pending = false))
        // The card is no gate: the picker's run bookkeeping sees nothing to wait for.
        assertEquals(ChatsGate.Move.None, SetupFlow.toMove(Next.Card))
    }

    @Test
    fun `it waits for the stored answer, with a plain spinner`() {
        assertEquals(Next.Hold, next(answerLoaded = false))
        assertEquals(Next.Hold, next(answerLoaded = false, mode = AddedMode.Picked))
    }

    @Test
    fun `a sign in on a device that already had a setup asks nothing again`() {
        assertEquals(Next.Finish, next(mode = AddedMode.Picked))
        assertEquals(Next.Finish, next(mode = AddedMode.All))
        // An empty pick is an answer too.
        assertEquals(Next.Finish, next(mode = AddedMode.Picked, total = 0, chatsLoaded = false))
        // Not even a wait for the list: no flash of the spinner.
        assertEquals(Next.Finish, next(mode = AddedMode.Picked, chatsLoaded = false, connected = false))
    }

    @Test
    fun `a child's profile is not given All chats`() {
        assertEquals(Next.Finish, next(kidsLocked = true))
        assertEquals(Next.Finish, next(kidsLocked = true, chatsLoaded = false, total = 0))
    }

    @Test
    fun `continue without choosing finishes the setup for this visit`() {
        assertEquals(Next.Finish, next(waived = true))
        assertEquals(Next.Finish, next(waived = true, chatsLoaded = false, total = 0))
    }

    @Test
    fun `a replay waits for a slow chat list, and never ends by itself`() {
        assertEquals(Next.Wait, next(replay = true, chatsLoaded = false, total = 0))
        // Connected but nothing arrives for a long time: still the spinner, with its way out.
        assertEquals(Next.Wait, next(replay = true, chatsLoaded = false, total = 0, offlineSure = true))
        // The list answered with no chat at all: the same wait, the way out is Continue without choosing.
        assertEquals(Next.Wait, next(replay = true, chatsLoaded = true, total = 0))
    }

    @Test
    fun `a replay with no list and no network shows the offline card, but not at the first moment`() {
        assertEquals(Next.Wait, next(replay = true, chatsLoaded = false, total = 0, connected = false, offlineSure = false))
        assertEquals(Next.Offline, next(replay = true, chatsLoaded = false, total = 0, connected = false, offlineSure = true))
        // The list that is already in wins over the network flag.
        assertEquals(Next.Choose, next(replay = true, connected = false, offlineSure = true))
        // And the card goes by itself when the list comes.
        assertEquals(Next.Choose, next(replay = true, chatsLoaded = true, total = 12, connected = true, offlineSure = true))
    }

    @Test
    fun `running it again from Settings asks even with an answer, and Back is allowed`() {
        assertEquals(Next.Choose, next(mode = AddedMode.Picked, replay = true))
        assertEquals(Next.Choose, next(mode = AddedMode.All, replay = true))
        assertEquals(Next.Wait, next(mode = AddedMode.Picked, replay = true, chatsLoaded = false, total = 0))
        assertTrue(SetupFlow.required(replay = false))
        assertFalse(SetupFlow.required(replay = true))
        // It still ends without a chat list when the way out is used.
        assertEquals(Next.Finish, next(replay = true, waived = true))
    }

    @Test
    fun `the picker's run bookkeeping sees the question as a shown gate and every wait as a wait`() {
        assertEquals(ChatsGate.Move.Show, SetupFlow.toMove(Next.Choose))
        for (wait in listOf(Next.Hold, Next.Wait, Next.Offline, Next.UseAll)) assertEquals(ChatsGate.Move.Wait, SetupFlow.toMove(wait))
        assertEquals(ChatsGate.Move.None, SetupFlow.toMove(Next.Finish))
        assertEquals(ChatsGate.Move.None, SetupFlow.toMove(Next.Idle))
    }

    @Test
    fun `every combination ends in a defined move and an armed setup is never idle`() {
        for (answer in listOf(false, true)) for (mode in AddedMode.entries) for (replay in listOf(false, true))
            for (kids in listOf(false, true)) for (waived in listOf(false, true)) for (loaded in listOf(false, true))
                for (total in listOf(0, 1, 5)) for (connected in listOf(false, true)) for (sure in listOf(false, true)) {
                    val move = next(true, answer, mode, replay, kids, waived, loaded, total, connected, sure)
                    if (answer) assertEquals("the card ends every other move", Next.Card, next(true, true, mode, replay, kids, waived, loaded, total, connected, sure, card = true))
                    assertTrue("armed is never Idle", move != Next.Idle)
                    // Choose is only ever offered in a replay, with a chat to tick.
                    if (move == Next.Choose) assertTrue(replay && loaded && total >= 1)
                    // All chats by default is for a first run with nothing answered and no kids lock, never a replay.
                    if (move == Next.UseAll) assertTrue(!replay && mode == AddedMode.Unanswered && !kids && !waived && answer)
                    // Offline is only ever said with no network and no chats.
                    if (move == Next.Offline) assertTrue(replay && !connected && !(loaded && total >= 1))
                }
    }
}
