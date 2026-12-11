package com.tmplayer.demo

/**
 * The demo's three playable videos (CP35): 60 s H.264 720p excerpts of Blender Foundation films
 * (CC BY 3.0) on the `tmplayer-media` R2 bucket's public r2.dev URL (tmplayer.org is not on Cloudflare), with the sha256 and size
 * a download must match. The
 * hashes and sizes are the ones `private/demo-clips/out` measured; a re-encode is a new `v2/` path.
 */
object DemoClips {

    /** The chat the three sit in, first in the demo's list. */
    const val CHAT_ID = 107L

    private const val BASE = "https://pub-cf357c8999ee40b4b61b9906f9206257.r2.dev/demo/v1/"
    private const val LICENCE = "CC BY 3.0. 60 s excerpt, re-encoded."

    val bigBuckBunny = DemoClip(
        slug = "big-buck-bunny",
        title = "Big Buck Bunny",
        url = "${BASE}big-buck-bunny-60s-720p.mp4",
        sha256 = "99b5c223682c4f171a153864b894082c15147687eb4b5b2a17f86e8129174446",
        sizeBytes = 14_556_108,
        durationSec = 60,
        credit = "(c) 2008 Blender Foundation, peach.blender.org. $LICENCE",
        chatId = CHAT_ID,
        messageId = 1_602,
        picture = "promo_bbb_backdrop",
    )

    val sintel = DemoClip(
        slug = "sintel",
        title = "Sintel",
        url = "${BASE}sintel-60s-720p.mp4",
        sha256 = "9f7ee184da436fe82d4953f87acc5d54c3bb88af64c94126fc45e7829209c3b2",
        sizeBytes = 17_455_787,
        durationSec = 60,
        credit = "(c) Blender Foundation, durian.blender.org. $LICENCE",
        chatId = CHAT_ID,
        messageId = 1_601,
        picture = "demo_clip_sintel_backdrop",
    )

    val tearsOfSteel = DemoClip(
        slug = "tears-of-steel",
        title = "Tears of Steel",
        url = "${BASE}tears-of-steel-60s-720p.mp4",
        sha256 = "2ced5824601974b354a6718e66c26df05e98ad68f4a480a91eb8769d7941a0be",
        sizeBytes = 19_894_396,
        durationSec = 60,
        credit = "(CC) Blender Foundation, mango.blender.org. $LICENCE",
        chatId = CHAT_ID,
        messageId = 1_600,
        picture = "demo_clip_tears_backdrop",
    )

    /** Newest first, as the chat lists them. */
    val all: List<DemoClip> = listOf(bigBuckBunny, sintel, tearsOfSteel)

    /** The clip a library item (chat and message) stands for, or null for a browse only card. */
    fun find(chatId: Long, messageId: Long): DemoClip? = all.firstOrNull { it.chatId == chatId && it.messageId == messageId }

    /** The pixel size of each clip's video, for its library card: 1280 wide, the height by its aspect ratio. */
    fun height(clip: DemoClip): Int = when (clip.slug) {
        "sintel" -> 546
        "tears-of-steel" -> 534
        else -> 720
    }
}
