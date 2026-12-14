package androidx.media3.common.util

/** Media3's utility methods used by the copied player; only language code normalisation is called on iOS. */
object Util {
    fun normalizeLanguageCode(language: String?): String? = language?.trim()?.lowercase()?.ifEmpty { null }
}
