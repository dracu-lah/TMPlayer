package com.tmplayer.data

import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.file.Files

/** A group upgraded to a supergroup gets a new chat id: what was chosen for it follows, once. */
class ChatUpgradesTest {

    private val old = -500L
    private val new = -1_000_000_000_900L
    private val links = mapOf(old to new)

    private fun store(): SettingsStore {
        val dir = Files.createTempDirectory("tm-upgrades").toFile().apply { deleteOnExit() }
        return SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))
    }

    @Test
    fun `only real group ids make a link`() {
        assertEquals(old to new, ChatUpgrades.link(500, 900))
        for ((group, supergroup) in listOf(500L to 0L, 0L to 900L, -500L to 900L, 500L to -1L, Long.MAX_VALUE to 1L, 1L to Long.MIN_VALUE)) {
            assertNull("$group $supergroup", ChatUpgrades.link(group, supergroup))
        }
    }

    @Test
    fun `garbage stored links read as none`() {
        assertEquals(links, ChatUpgrades.decode(ChatUpgrades.encode(links) + setOf("", ">", "a>b", "5", "5>", ">5")))
    }

    @Test
    fun `the choice, the kids lock and the favourite follow the upgrade and keep the old chat`() = runBlocking {
        val store = store()
        store.setAddedChats(listOf(AddedChat(old, "Family"), AddedChat(7, "Other")))
        store.setKidsChats(setOf(old))
        store.toggleFavorite(old)
        store.followUpgrades(links)
        assertEquals(listOf(AddedChat(old, "Family"), AddedChat(new, "Family"), AddedChat(7, "Other")), store.addedChats.first().chats)
        assertEquals(setOf(old, new), store.kidsChatsNow())
        assertEquals(setOf(old, new), store.favorites.first())
    }

    @Test
    fun `a group that was not allowed or chosen stays closed under both ids`() = runBlocking {
        val store = store()
        store.setAddedChats(listOf(AddedChat(7, "Other")))
        store.setKidsChats(setOf(7L, new - 1))
        store.followUpgrades(links)
        assertEquals(listOf(7L), store.addedChats.first().chats.map { it.id })
        assertEquals(setOf(7L, new - 1), store.kidsChatsNow())
    }

    @Test
    fun `a link is followed once, so a chat taken out afterwards stays out`() = runBlocking {
        val store = store()
        store.setKidsChats(setOf(old))
        store.followUpgrades(links)
        store.followUpgrades(links)
        assertEquals(setOf(old, new), store.kidsChatsNow())
        store.setKidsChats(setOf(old))
        store.followUpgrades(links)
        assertEquals(setOf(old), store.kidsChatsNow())
    }

    @Test
    fun `an allowed new chat never opens the old one`() = runBlocking {
        val store = store()
        store.setKidsChats(setOf(new))
        store.followUpgrades(links)
        assertEquals(setOf(new), store.kidsChatsNow())
    }

    @Test
    fun `each profile carries its own lists, and Home rows are the device's`() {
        assertTrue(AccountKeys.isAccount("chat_upgrades"))
        assertFalse(AccountKeys.isAccount("chat_upgrade_rows"))
    }

    @Test
    fun `an old id that arrives after the link was learnt is still carried`() = runBlocking {
        val store = store()
        store.followUpgrades(links)
        store.setAddedChats(listOf(AddedChat(old, "Family")))
        store.followUpgrades(links)
        assertEquals(listOf(old, new), store.addedChats.first().chats.map { it.id })
    }

    @Test
    fun `a restore that brings the old id back is carried, one that does not leaves a removal alone`() = runBlocking {
        val store = store()
        store.toggleFavorite(old)
        store.followUpgrades(links)
        store.toggleFavorite(new)
        store.restoreEntries { mapOf("favorite_chats" to setOf("$old")) }
        store.followUpgrades(links)
        assertEquals(setOf(old), store.favorites.first())
        store.toggleFavorite(old)
        store.restoreEntries { mapOf("favorite_chats" to setOf("$old")) }
        store.followUpgrades(links)
        assertEquals(setOf(old, new), store.favorites.first())
    }

    @Test
    fun `a parent who allows the old chat alone after the upgrade is not overruled`() = runBlocking {
        // Ids of its own: what Telegram has named is process wide.
        ChatUpgrades.learn(501, 901)
        val store = store()
        store.setKidsChats(setOf(-501L))
        store.followUpgrades(mapOf(-501L to -1_000_000_000_901L))
        assertEquals(setOf(-501L), store.kidsChatsNow())
    }

    @Test
    fun `a group left out of a followed folder stays out under its new id`() = runBlocking {
        val store = store()
        store.setAddedChoice(AddedChoice(AddedMode.Picked, folders = listOf(AddedFolder(3, "Home", leftOut = setOf(old)))))
        store.followUpgrades(links)
        assertEquals(setOf(old, new), store.addedChats.first().folders.single().leftOut)
    }

    @Test
    fun `a Home row turned back on stays on`() = runBlocking {
        val store = store()
        val rows = listOf(HomeOrder.chatKey(old))
        store.setHomeChannels(rows, rows.toSet())
        store.followUpgrades(links)
        store.setHomeChannels(rows, rows.toSet())
        store.followUpgrades(links)
        assertEquals(rows.joinToString(","), store.rawEntries()["home_channels_off"])
    }

    @Test
    fun `a failed write does not stop the added chats from updating`() = runBlocking {
        val answers = MutableStateFlow(AddedChoice(AddedMode.Picked, listOf(AddedChat(1, "One"))))
        val tried = CompletableDeferred<Unit>()
        var tries = 0
        val again = CompletableDeferred<Unit>()
        val failing = object : AddedChatsSource {
            override val addedChats = answers
            override suspend fun followUpgrades(links: Map<Long, Long>) {
                tried.complete(Unit)
                if (++tries > 1) again.complete(Unit)
                error("disk full")
            }
        }
        AddedChats.unfollowForTest()
        AddedChats.unreadForTest()
        try {
            ChatUpgrades.learn(502, 902)
            AddedChats.follow(failing)
            withTimeout(30_000) { tried.await() }
            delay(100)
            answers.value = AddedChoice(AddedMode.Picked, listOf(AddedChat(2, "Two")))
            val _ = withTimeout(30_000) { AddedChats.choice.first { it.chats.map { chat -> chat.id } == listOf(2L) } }
            // Tried again on that change, not only after a restart.
            withTimeout(30_000) { again.await() }
        } finally {
            AddedChats.unfollowForTest()
            AddedChats.set(AddedChoice())
        }
    }

    @Test
    fun `an old star restored while the app runs is carried without a restart`() = runBlocking {
        val store = store()
        AddedChats.unfollowForTest()
        AddedChats.unreadForTest()
        try {
            ChatUpgrades.learn(503, 903)
            AddedChats.follow(store)
            store.restoreEntries { mapOf("favorite_chats" to setOf("-503")) }
            val _ = withTimeout(30_000) { store.favorites.first { -1_000_000_000_903L in it } }
        } finally {
            AddedChats.unfollowForTest()
            AddedChats.set(AddedChoice())
        }
    }

    @Test
    fun `a restore that brings only a left out folder chat is carried`() = runBlocking {
        val store = store()
        store.setAddedChats(listOf(AddedChat(old, "Family")))
        store.followUpgrades(links)
        store.restoreEntries { mapOf("added_folders" to AddedFolders.encode(listOf(AddedFolder(3, "Home", leftOut = setOf(old))))) }
        store.followUpgrades(links)
        assertEquals(setOf(old, new), store.addedChats.first().folders.single().leftOut)
    }

    @Test
    fun `a carried star never beats a removal made on another device, a star set by hand does`() = runBlocking {
        val store = store()
        store.toggleFavorite(old)
        store.followUpgrades(links)
        suspend fun starredAt() = SyncDocuments.collect(
            settings = store.rawEntries(), watched = emptyMap(), base = SyncBase(), remoteFavourites = emptyMap(),
            account = 1, now = 9_000, appVersion = "t",
        ).favourites
        assertEquals(mapOf(old to 9_000L, new to 1L), starredAt())
        store.toggleFavorite(new)
        store.toggleFavorite(new)
        assertEquals(9_000L, starredAt()[new])
    }
}
