package com.tmplayer.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** The closed informational cards: one set in the store, per id, kept until revived. */
class CardDismissalTest {

    private fun store(dir: java.nio.file.Path = Files.createTempDirectory("tm-cards")) =
        SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME).toFile()))

    @Test
    fun `a card is open until it is dismissed, and the others stay open`() = runBlocking {
        val store = store()
        assertFalse(store.cardDismissed(CardIds.MIGRATION).first())
        store.dismissCard(CardIds.MIGRATION)
        assertTrue(store.cardDismissed(CardIds.MIGRATION).first())
        assertFalse(store.cardDismissed(CardIds.FAVOURITES_HINT).first())
        assertFalse(store.cardDismissed(CardIds.NOTIFICATIONS_OFF).first())
    }

    @Test
    fun `dismissing twice is harmless and a revived card shows again`() = runBlocking {
        val store = store()
        store.dismissCard(CardIds.NOTIFICATIONS_OFF)
        store.dismissCard(CardIds.NOTIFICATIONS_OFF)
        store.dismissCard(CardIds.MIGRATION)
        store.reviveCard(CardIds.NOTIFICATIONS_OFF)
        assertFalse(store.cardDismissed(CardIds.NOTIFICATIONS_OFF).first())
        assertTrue("the other card stays closed", store.cardDismissed(CardIds.MIGRATION).first())
        store.reviveCard("never_dismissed")
    }

    @Test
    fun `a closed card is stored on disk and survives a sign out`() = runBlocking {
        val store = store()
        store.dismissCard(CardIds.MIGRATION)
        store.clearEverything()
        assertTrue("a device fact, not the account's", store.cardDismissed(CardIds.MIGRATION).first())
    }
}
