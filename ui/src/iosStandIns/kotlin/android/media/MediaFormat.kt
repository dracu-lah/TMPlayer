package android.media

/**
 * Android's description of a codec's input or output. No codec runs on iOS (the engine decodes), so
 * this only keeps the integers the player's code writes and reads ([com.tmplayer.player.PictureColourCodec]).
 */
class MediaFormat {
    private val integers = HashMap<String, Int>()

    fun setInteger(name: String, value: Int) {
        integers[name] = value
    }

    /** The integer under [name]; Android throws for a key that is not there, as this does. */
    fun getInteger(name: String): Int = integers[name] ?: throw NullPointerException(name)

    fun containsKey(name: String): Boolean = name in integers

    companion object {
        const val COLOR_STANDARD_BT709 = 1
        const val COLOR_STANDARD_BT601_PAL = 2
        const val COLOR_STANDARD_BT601_NTSC = 4
        const val COLOR_STANDARD_BT2020 = 6
        const val COLOR_TRANSFER_LINEAR = 1
        const val COLOR_TRANSFER_SDR_VIDEO = 3
        const val COLOR_TRANSFER_ST2084 = 6
        const val COLOR_TRANSFER_HLG = 7
    }
}
