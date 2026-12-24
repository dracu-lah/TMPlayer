package com.tmplayer.data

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
}
