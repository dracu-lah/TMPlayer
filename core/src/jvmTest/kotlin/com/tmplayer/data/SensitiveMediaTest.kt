package com.tmplayer.data

import dev.g000sha256.tdl.dto.Document
import dev.g000sha256.tdl.dto.File
import dev.g000sha256.tdl.dto.FormattedText
import dev.g000sha256.tdl.dto.LocalFile
import dev.g000sha256.tdl.dto.Message
import dev.g000sha256.tdl.dto.MessageDocument
import dev.g000sha256.tdl.dto.MessageSenderUser
import dev.g000sha256.tdl.dto.RemoteFile
import dev.g000sha256.tdl.dto.RestrictionInfo
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import com.tmplayer.data.ChatSensitivity.Read
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/**
 * LG6: Telegram's 18+ mark on a post or its chat reaches [MediaItem.sensitive] (the video still
 * lists and plays), a Telegram restriction reason still hides the video, and "Show sensitive media
 * without blur" is off on a fresh profile and after a settings import that lacks the key.
 */
class SensitiveMediaTest {

    private fun file(id: Int) =
        File(id, 1_000_000, 1_000_000, LocalFile("", true, false, false, false, 0, 0, 0), RemoteFile("r$id", "AQAD$id", false, true, 1_000_000))

    private fun message(restriction: RestrictionInfo?) = Message(
        id = 9, senderId = MessageSenderUser(1), receiverId = null, chatId = 7, sendingState = null, schedulingState = null,
        isOutgoing = false, isPinned = false, isFromOffline = false, canBeSaved = true, hasTimestampedMedia = false,
        isChannelPost = true, isPaidStarSuggestedPost = false, isPaidGramSuggestedPost = false, containsUnreadMention = false,
        containsUnreadPollVotes = false, date = 1_700_000_000, editDate = 0, forwardInfo = null, importInfo = null,
        interactionInfo = null, unreadReactions = emptyArray(), factCheck = null, suggestedPostInfo = null, replyTo = null,
        topicId = null, selfDestructType = null, selfDestructIn = 0.0, autoDeleteIn = 0.0, viaBotUserId = 0,
        guestBotCallerId = null, senderBusinessBotUserId = 0, senderBoostCount = 0, senderTag = "", paidMessageStarCount = 0,
        authorSignature = "", mediaAlbumId = 0, effectId = 0, restrictionInfo = restriction, summaryLanguageCode = "",
        content = MessageDocument(Document("Clip.mp4", "video/mp4", null, null, file(20)), FormattedText("", emptyArray())),
        ephemeralContent = null, replyMarkup = null, ephemeralMessageId = 0, chatInstance = 0,
    )

    @Test
    fun `the flag on the message marks the item`() {
        val item = MediaMapper.fromMessage(message(RestrictionInfo("", true)), chatProtected = false, chatSensitive = false)
        assertNotNull(item)
        assertTrue(item!!.sensitive)
    }

    @Test
    fun `the flag on the chat marks the item`() {
        assertTrue(MediaMapper.fromMessage(message(null), chatSensitive = true)!!.sensitive)
        assertTrue(MediaMapper.screen(listOf(message(null)), chatProtected = false, chatSensitive = true).items.single().sensitive)
    }

    @Test
    fun `both off leaves the item plain`() {
        assertFalse(MediaMapper.fromMessage(message(null), chatProtected = false, chatSensitive = false)!!.sensitive)
        assertFalse(MediaMapper.fromMessage(message(RestrictionInfo("", false)), chatProtected = false, chatSensitive = false)!!.sensitive)
    }

    @Test
    fun `a restriction reason still hides the video, marked or not`() {
        assertNull(MediaMapper.fromMessage(message(RestrictionInfo("all-ios: this video is not available", false)), chatProtected = false, chatSensitive = false))
        assertNull(MediaMapper.fromMessage(message(RestrictionInfo("all-ios: not available", true)), chatSensitive = true))
    }

    @Test
    fun `a saved Home keeps the mark`() {
        val item = MediaMapper.fromMessage(message(RestrictionInfo("", true)), chatProtected = false, chatSensitive = false)!!
        val back = HomeCache.itemOf(HomeCache.itemJson(item), keepIds = false)!!
        assertTrue(back.sensitive)
        assertFalse(HomeCache.itemOf(HomeCache.itemJson(item.copy(sensitive = false)), keepIds = false)!!.sensitive)
    }

    private class Device(name: String) {
        val dir = Files.createTempDirectory("tm-sensitive-$name").toFile()
        val settings = SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME)))
    }

    @Test
    fun `the setting is off on a fresh profile, kept when set`() = runBlocking {
        val device = Device("fresh")
        assertFalse(device.settings.showSensitive.first())
        device.settings.setShowSensitive(true)
        assertTrue(device.settings.showSensitive.first())
    }

    @Test
    fun `a settings file imported without the key reads off`() = runBlocking {
        val device = Device("import")
        device.settings.setShowSensitive(true)
        val watched = WatchedStore(WatchedStore.openDataStore(device.dir.resolve(WatchedStore.FILE_NAME)))
        val metadata = com.tmplayer.online.MetadataStore(device.dir.resolve("metadata.properties"))
        val service = BackupService(device.settings, watched, metadata, "1.23.0", now = { 0L })
        val text = service.export()
        assertTrue(text.contains("show_sensitive"))
        val without = org.json.JSONObject(text).also { it.getJSONObject("settings").remove("show_sensitive") }.toString()
        assertFalse(without.contains("show_sensitive"))

        val other = Device("import-target")
        val otherService = BackupService(
            other.settings,
            WatchedStore(WatchedStore.openDataStore(other.dir.resolve(WatchedStore.FILE_NAME))),
            com.tmplayer.online.MetadataStore(other.dir.resolve("metadata.properties")),
            "1.23.0", now = { 0L },
        )
        otherService.restore((otherService.read(without) as BackupRead.Ok).backup)
        assertFalse(other.settings.showSensitive.first())
    }

    @Test
    fun `the setting is this profile's own and on the settings map`() {
        assertTrue("show_sensitive" in AccountKeys.ACCOUNT)
        assertNotNull(SettingsMap.row("show_sensitive"))
    }

    private fun backupWith(value: Boolean) = Backup(
        createdAt = 0L, appVersion = "1", settings = mapOf("show_sensitive" to value), metadata = emptyMap(),
        favourites = emptySet(), recentSearches = emptyList(), memory = emptyMap(), resume = emptyList(), watched = emptyList(),
    )

    private fun item() = MediaMapper.fromMessage(message(RestrictionInfo("", true)), chatProtected = false, chatSensitive = false)!!

    @Test
    fun `an item is shown plain only with the setting and the Telegram account both on`() {
        val marked = item()
        val plain = marked.copy(sensitive = false)
        assertFalse(SensitivePolicy.reveal(marked, showSetting = false, accountAllows = false))
        assertFalse(SensitivePolicy.reveal(marked, showSetting = true, accountAllows = false))
        assertFalse(SensitivePolicy.reveal(marked, showSetting = false, accountAllows = true))
        assertTrue(SensitivePolicy.reveal(marked, showSetting = true, accountAllows = true))
        for (setting in listOf(false, true)) for (account in listOf(false, true)) {
            assertTrue(SensitivePolicy.reveal(plain, setting, account))
        }
        assertTrue(SensitivePolicy.controlledByAccount(AccountSensitive(ignores = false, canIgnore = false)))
        assertFalse(SensitivePolicy.controlledByAccount(AccountSensitive(ignores = false, canIgnore = true)))
        assertFalse(SensitivePolicy.reveal(marked, true, AccountSensitive.BLURRED))
    }

    @Test
    fun `a backup can turn the blur on never, and off`() {
        val device = mapOf<String, Any>("show_sensitive" to true)
        val on = Backups.settingsWrites(mapOf("show_sensitive" to false), backupWith(true))
        assertFalse("show_sensitive" in on)
        val off = Backups.settingsWrites(device, backupWith(false))
        assertEquals(false, off["show_sensitive"])
    }

    @Test
    fun `chat lookup garbage a supergroup without restriction info, failures fail closed and are not cached`() = runBlocking {
        ChatSensitivity.forgetAll()
        // Null restrictionInfo: not marked.
        assertFalse(ChatSensitivity.of(1L, { 0L }, { Read.Ok(5L) }, { Read.Ok(null) }))
        // A private chat: not marked.
        assertFalse(ChatSensitivity.of(2L, { 0L }, { Read.Ok(null) }, { error("unused") }))
        // The marked supergroup.
        assertTrue(ChatSensitivity.of(3L, { 0L }, { Read.Ok(5L) }, { Read.Ok(RestrictionInfo("", true)) }))
        // Either read failing counts as marked (fail closed), and the next call asks again.
        assertTrue(ChatSensitivity.of(4L, { 0L }, { Read.Failed }, { error("unused") }))
        assertTrue(ChatSensitivity.of(5L, { 0L }, { Read.Ok(5L) }, { Read.Failed }))
        assertFalse(ChatSensitivity.of(4L, { 0L }, { Read.Ok(null) }, { error("unused") }))
        // A good answer is cached per chat, then expires.
        var reads = 0
        repeat(3) { ChatSensitivity.of(6L, { 1_000L }, { reads++; Read.Ok(null) }, { error("unused") }) }
        assertEquals(1, reads)
        ChatSensitivity.of(6L, { 1_000L + 11 * 60_000L }, { reads++; Read.Ok(null) }, { error("unused") })
        assertEquals(2, reads)
    }
}
