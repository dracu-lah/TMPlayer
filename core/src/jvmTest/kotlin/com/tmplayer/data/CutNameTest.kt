package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** A name Telegram cut to about 64 characters, whole again from the caption's first line. */
class CutNameTest {

    private val stem = "Harbour.Notes.The.Long.Winter.Of.The.Lighthouse.Keeper.2024"

    private fun full(name: String, caption: String?) = MediaText.fullName(name, caption)

    @Test
    fun `a cut split zip gets its inner extension back`() {
        val whole = "$stem.1080p.WEB-DL.zip.001"
        assertEquals(whole, full("$stem.001", whole))
        assertEquals(whole, MediaText.archiveName("$stem.001", "$whole\nSent by a friend"))
    }

    @Test
    fun `a cut rar volume gets its part number back`() {
        val whole = "$stem.1080p.WEB-DL.part2.rar"
        assertEquals(whole, full("$stem.rar", whole))
    }

    @Test
    fun `a cut episode name gets its episode and quality back`() {
        val whole = "$stem.S01E05.1080p.mkv"
        assertEquals(whole, full("${stem}.S0.mkv", whole))
        // Underscores for dashes and signs Telegram drops fold away.
        val signs = "Harbour Notes - The Long Winter & Of The Lighthouse Keeper (2024) - Part Two.mkv"
        assertEquals(signs, full("Harbour_Notes_The_Long_Winter_Of_The_Lighthouse_Keeper_2024_Pa.mkv", signs))
    }

    @Test
    fun `anything else keeps the file name`() {
        val name = "$stem.mkv"
        assertEquals(name, full(name, null))
        assertEquals(name, full(name, "Another.Video.Entirely.With.A.Very.Long.Name.Of.Its.Own.2023.1080p.mkv"))
        assertEquals(name, full(name, "Join our group for more updates and requests every single day.mkv"))
        assertEquals(name, full(name, "$stem.1080p.zip"))
        assertEquals(name, full(name, "$stem $stem /etc/x.mkv"))
        assertEquals(name, full(name, "$stem.${"x".repeat(5_000)}.mkv"))
        // A short name was not cut.
        assertEquals("Harbour.mkv", full("Harbour.mkv", "Harbour.Notes.S01E01.1080p.mkv"))
        // A stem of signs alone says nothing to compare.
        assertEquals("${".".repeat(70)}.mkv", full("${".".repeat(70)}.mkv", "$stem.mkv"))
    }
}
