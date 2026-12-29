package com.tmplayer.player

/** How much decoded sound the AudioTrack is sized for. */
internal object PcmBufferSize {

    /**
     * The stick was seen leaving the AudioTrack unfed for over a second while its cores were busy
     * with the picture, and Media3's default half second cannot ride that out. 1.5 s is the floor
     * this app set before Media3 1.11, which in practice was the length every PCM track got.
     */
    const val LONG_US = 1_500_000

    const val SHORT_US = 500_000

    /**
     * Before Android 12 a track starts only once its whole buffer is full ([QuickStartOutputProvider]
     * cannot lower that there), so each start and seek waits for this much sound. A phone or tablet
     * there takes the short one; a TV, a weak device and Bluetooth sound keep the long one.
     */
    fun targetUs(sdk: Int, tv: Boolean, lowEnd: Boolean, bluetooth: Boolean): Int =
        if (sdk < 31 && !tv && !lowEnd && !bluetooth) SHORT_US else LONG_US
}
