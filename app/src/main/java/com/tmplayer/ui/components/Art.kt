package com.tmplayer.ui.components

import androidx.compose.runtime.Composable
import com.tmplayer.data.NameInitial
import androidx.compose.ui.Modifier
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text

/**
 * A media preview that never leaves a hole in the grid: the blurred inline preview paints
 * immediately, the real thumbnail replaces it when it arrives, and a stand-in fills the frame
 * when a message has no art at all. The loading is [MediaArt] in `:ui`; the stand-in is chosen
 * here.
 *
 * A video passes its [cover], and a file with no picture then gets its [GeneratedCover]. A chat's
 * or an account's picture passes none and gets [NameArtTile]: [fallbackLabel]'s own colour with
 * its first letter on it, which is what a missing face looks like everywhere else on the device.
 */
@Composable
fun MediaPreview(
    miniThumbnail: ByteArray?,
    thumbnailFileId: Int,
    fallbackLabel: String,
    modifier: Modifier = Modifier,
    cover: Cover? = null,
    /** False when the name is written beside or under the art: see [MediaArt]. */
    showCoverTitle: Boolean = true,
    /** Telegram's stable id of the picture, or empty: see [MediaArt]. */
    thumbnailKey: String = "",
) {
    if (cover != null) {
        MediaArt(miniThumbnail, thumbnailFileId, modifier, cover = cover, compactCover = isTouch(), showCoverTitle = showCoverTitle, thumbnailKey = thumbnailKey)
        return
    }
    MediaArt(miniThumbnail, thumbnailFileId, modifier, thumbnailKey = thumbnailKey) {
        // The name's own colour under the letter (HX30 a). A name of only emoji or symbols has no
        // letter at all: the colour then stands alone, which still reads as art and not as a hole.
        NameArtTile(fallbackLabel) {
            val letter = NameInitial.of(fallbackLabel) ?: return@NameArtTile
            // A picture sized to its tile, not text to read larger: at twice the font the letter outgrew a 36 dp
            // avatar (112 px of letter in 99), so it is laid out at font scale 1 (phone audit, 2026-11-25).
            val density = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density.density, 1f),
            ) {
                Text(
                    letter,
                    // The tile this letter stands in for is a third of the size on a phone, where a
                    // headline glyph fills it corner to corner and reads as a mistake.
                    style = if (isTouch()) {
                        MaterialTheme.typography.titleLarge
                    } else {
                        MaterialTheme.typography.headlineLarge
                    },
                    color = NameArt.onLetter,
                )
            }
        }
    }
}
