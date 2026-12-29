package com.tmplayer.data

import com.tmplayer.online.MetaQuery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** "_" parts the words of a file name as a dot or a space does, for every mark read off one. */
class UnderscoreMarksTest {

    private fun item(name: String) = MediaItem(
        chatId = 1, messageId = 1, fileId = 1, title = name, sizeBytes = 2_000_000_000, durationSec = 0,
        mimeType = "", thumbnailFileId = 0, miniThumbnail = null, date = 1_700_000_000, fileName = name,
    )

    @Test
    fun `the resolution is read between underscores`() {
        val table = mapOf(
            "Name_4K_.mkv" to listOf("4K"),
            "Name_4k.mkv" to listOf("4K"),
            "4K_Name.mkv" to listOf("4K"),
            "Name_2160p_HDR.mkv" to listOf("4K"),
            "Name_UHD_1080p.mkv" to listOf("4K", "1080p"),
            "Name_1080p_x265.mkv" to listOf("1080p"),
            "Name_HDRip_1080.mkv" to listOf("1080p"),
            "Name_WEB_720_.mkv" to listOf("720p"),
            "Name.4K.mkv" to listOf("4K"),
            "Name 4K.mkv" to listOf("4K"),
            "Name [4K].mkv" to listOf("4K"),
            "שם_4K_.mkv" to listOf("4K"),
            "اسم_2160p.mkv" to listOf("4K"),
            "4Kids_Name.mkv" to emptyList(),
            "Name_4Kids_.mkv" to emptyList(),
            "Name_A4K_.mkv" to emptyList(),
            "Name_uhdx.mkv" to emptyList(),
            "Name_1080.mkv" to emptyList(),
            "Name_x264_10800_.mkv" to emptyList(),
            "Name_rip_a1080b.mkv" to emptyList(),
            "___.mkv" to emptyList(),
            "_4_K_" to emptyList(),
            "\u0000_\u202E_" to emptyList(),
            "" to emptyList(),
        )
        for ((name, tags) in table) assertEquals(name, tags, MediaText.everyQualityTag(name))
        assertEquals(listOf("4K"), MediaText.everyQualityTag("_".repeat(100_000) + "4k_"))
    }

    @Test
    fun `every other mark reads the same with underscores as with dots`() {
        val marks = listOf("HDR", "HDR10", "DV", "HEVC", "x265", "H264", "AV1", "BluRay", "WEB_DL", "HDRip", "DDP5.1", "AAC", "Atmos", "10bit", "Tamil", "Hindi_Eng")
        for (mark in marks) {
            val dotted = MediaFacts.read("Name.${mark.replace('_', '.')}.mkv")
            val under = MediaFacts.read("Name_${mark}_.mkv")
            assertEquals(mark, dotted, under)
        }
    }

    @Test
    fun `other whole word marks see an underscore as a gap`() {
        assertEquals(listOf("ta"), MediaName.languageHints("Videos_Tamil_HD"))
        assertEquals(Archives.badge("Name Part 2 of 5.mkv"), Archives.badge("Name_Part_2_of_5_.mkv"))
        assertEquals(true, Archives.looksLocked("Name_password_.zip"))
        assertNull(MetaQuery.of("Name_4Kids_.mkv")?.season)
    }

    @Test
    fun `a zip's poster shows the quality before the kind`() {
        val zip = item("Name_4K_.zip")
        assertEquals("4K", FormatFacts.tileTag(zip)?.text)
        assertNull(Archives.tileBadge(zip, poster = true))
        assertEquals("ZIP", Archives.tileBadge(zip, poster = false))
        assertEquals("ZIP", Archives.tileBadge(item("Name_.zip"), poster = true))
    }
}
