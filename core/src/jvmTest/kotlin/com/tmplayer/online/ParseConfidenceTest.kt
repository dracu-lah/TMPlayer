package com.tmplayer.online

import com.tmplayer.data.ChatKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParseConfidenceTest {

    @Test
    fun `camera, screen recording, messenger and hash filenames classify as Personal`() {
        val personal = listOf(
            "VID_20241013_120000.mp4",
            "IMG_3936.MOV",
            "PXL_20240101_093000.mp4",
            "DSC_0412.MOV",
            "WhatsApp Video 2024-03-05 at 12.14.50.mp4",
            "WhatsAppVideo2024.mp4",
            "Screen Recording 2024-03-05 at 12.14.50 PM.mov",
            "RPReplay_Final1710001234.MP4",
            "AQPUK8FDgxqQzJvMPqihvWf_xhEFR2j4NIig4HtBv_tQ_psWJPGPKGgT482p2Lj.mp4",
            "9f86d081884c7d659a2feaa0c55ad015.mp4",
            "video.mp4",
        )
        for (name in personal) {
            assertTrue("expected isPersonalClip for $name", ParseConfidence.isPersonalClip(name))
            assertEquals("expected Level.Personal for $name", ParseConfidence.Level.Personal, ParseConfidence.levelOf(name))
            assertNull("expected null buildResolveItem for $name", ParseConfidence.buildResolveItem(name, durationSec = 5_400))
            assertNull("expected null MetaQuery.forResolve for $name", MetaQuery.forResolve(name, durationSec = 5_400))
        }

        // A camera file whose caption gives a real title uses the caption (not the VID_ filename).
        assertEquals(ParseConfidence.Level.High, ParseConfidence.levelOf("VID_20241013_120000.mp4", "Harbour Notes (2022)"))
        val captioned = ParseConfidence.buildResolveItem("VID_20241013_120000.mp4", "Harbour Notes (2022)")
        assertNotNull(captioned)
        assertFalse(captioned!!.name.contains("VID_", ignoreCase = true))
        assertTrue(captioned.name.contains("Harbour Notes"))
    }

    @Test
    fun `bare episodes, 64-char truncations, YouTube IDs and long yearless promo names classify as Low`() {
        assertEquals(ParseConfidence.Level.High, ParseConfidence.levelOf("Big.Buck.Bunny.2008.1080p.BluRay.mkv"))
        assertEquals(ParseConfidence.Level.High, ParseConfidence.levelOf("Harbour.Notes.S01E02.1080p.WEB-DL.mkv"))

        // NoTitle bare episode
        assertEquals(ParseConfidence.Level.Low, ParseConfidence.levelOf("S01E01.1080p.WEB-DL.mkv"))
        // Embedded 11-char YouTube ID
        assertEquals(ParseConfidence.Level.Low, ParseConfidence.levelOf("Silent Harbor XEjHWs39Z6A.mkv"))
        // 60-64 char Telegram mid-word filename stem truncation
        val truncated62 = "Harbour_Chronicles_Malayalam_Full_Video_Dual_Audio_1080p_Part_.mkv"
        assertTrue(truncated62.substringBeforeLast('.').length in 58..66)
        assertEquals(ParseConfidence.Level.Low, ParseConfidence.levelOf(truncated62))
        // > 5 words without year
        assertEquals(ParseConfidence.Level.Low, ParseConfidence.levelOf("Superhit Full HD Coastal Lantern Story Official Release.mkv"))
    }

    @Test
    fun `scrub strips emails, phones, handles, URLs, hashes and embedded IDs while keeping dates and years`() {
        val raw = "@ChannelBot Watch.Silent.Harbor.2024 +91 98765 43210 user@example.org https://t.me/joinchat/AbCd https://cdn.example.com/dl?token=xyz 9f86d081884c7d659a2feaa0c55ad015 [A1B2C3D4] XEjHWs39Z6A.mkv"
        val scrubbed = ParseConfidence.scrub(raw)
        assertFalse(scrubbed.contains("@"))
        assertFalse(scrubbed.contains("98765"))
        assertFalse(scrubbed.contains("example"))
        assertFalse(scrubbed.contains("t.me"))
        assertFalse(scrubbed.contains("9f86d081"))
        assertFalse(scrubbed.contains("A1B2C3D4"))
        assertFalse(scrubbed.contains("XEjHWs39Z6A"))
        assertTrue(scrubbed.contains("2024"))

        val dated = ParseConfidence.scrub("Daily.News.2024-10-14 (555) 123-4567.mp4")
        assertTrue(dated.contains("2024-10-14"))
        assertFalse(dated.contains("123-4567"))
    }

    @Test
    fun `scrubChatTitle excludes 1 to 1 private user chats, Saved Messages and secret chats`() {
        // 1:1 private people chats (positive IDs or ChatKind.Direct) -> always null
        assertNull(ParseConfidence.scrubChatTitle(123_456_789L, "Alice Smith"))
        assertNull(ParseConfidence.scrubChatTitle(-1_001_234_567_890L, "Alice Smith", chatKind = ChatKind.Direct))
        // Saved Messages -> always null
        assertNull(ParseConfidence.scrubChatTitle(123_456_789L, "Saved Messages", chatKind = ChatKind.Saved))
        assertNull(ParseConfidence.scrubChatTitle(-1_001_234_567_890L, "Saved Messages", chatKind = ChatKind.Saved))
        // TDLib secret chat -> always null
        assertNull(ParseConfidence.scrubChatTitle(-1_999_999_999_000L, "Bob"))
        // Small basic group without topic -> null
        assertNull(ParseConfidence.scrubChatTitle(-4242L, "Family Group", chatKind = ChatKind.Group))

        // Broadcast channel / supergroup (-100...) -> scrubbed title included
        assertEquals(
            "Harbour Notes Season 1",
            ParseConfidence.scrubChatTitle(-1_001_234_567_890L, "@HarbourOfficial Harbour Notes Season 1 +91 98765 43210", chatKind = ChatKind.Channel),
        )
        // Forum supergroup with topic title -> both scrubbed and combined
        assertEquals(
            "Anime Archive Harbour Notes",
            ParseConfidence.scrubChatTitle(-1_001_234_567_890L, "Anime Archive", chatKind = ChatKind.Group, topicTitle = "@Bot Harbour Notes"),
        )

        // Bare S01E01 in 1:1 private chat builds nothing; in a channel it builds an edge-only query.
        assertNull(
            MetaQuery.forResolve(
                fileName = "S01E01.1080p.mkv",
                chatId = 42L,
                chatTitle = "Alice Smith",
                chatKind = ChatKind.Direct,
            ),
        )
        val channelBare = MetaQuery.forResolve(
            fileName = "S01E01.1080p.mkv",
            chatId = -1_001_234_567_890L,
            chatTitle = "@HarbourOfficial Harbour Notes",
            chatKind = ChatKind.Channel,
        )
        assertNotNull(channelBare)
        assertEquals(MetaKind.Show, channelBare!!.kind)
        assertEquals(1, channelBare.season)
        assertEquals(1, channelBare.episode)
    }
}
