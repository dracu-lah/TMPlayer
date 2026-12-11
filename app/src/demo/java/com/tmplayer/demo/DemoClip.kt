package com.tmplayer.demo

/**
 * One of the demo's three playable sample videos (CP35): an openly licensed excerpt served over
 * HTTPS, with the hash and size a download must match, and the chat and message the demo library
 * shows it under. [picture] is a drawable's name (`DemoPictures` maps it, so shrinking keeps it).
 */
data class DemoClip(
    val slug: String,
    val title: String,
    val url: String,
    val sha256: String,
    val sizeBytes: Long,
    val durationSec: Int,
    val credit: String,
    val chatId: Long,
    val messageId: Long,
    val picture: String,
)
