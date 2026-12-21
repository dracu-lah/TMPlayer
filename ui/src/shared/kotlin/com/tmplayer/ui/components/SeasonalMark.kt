package com.tmplayer.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.group
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The Christmas hat season: December 1 to January 6 (Epiphany), by the calendar day in UTC, so a
 * phone and a television agree and no time zone table is needed. [Seasonal.hatOn] is the one rule;
 * the site and the web player apply the same window in their own scripts.
 */
object Seasonal {

    /** Whether the hat is on the logo for [epochMillis]. */
    fun hatOn(epochMillis: Long = System.currentTimeMillis()): Boolean {
        val (month, day) = monthAndDay(epochMillis)
        return month == 12 || (month == 1 && day <= 6)
    }

    /** The month (1 to 12) and day of the month of [epochMillis] in UTC (the civil from days algorithm). */
    internal fun monthAndDay(epochMillis: Long): Pair<Int, Int> {
        val z = epochMillis.floorDiv(86_400_000L) + 719_468L
        val era = z.floorDiv(146_097L)
        val doe = z - era * 146_097L
        val yoe = (doe - doe / 1_460 + doe / 36_524 - doe / 146_096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val day = (doy - (153 * mp + 2) / 5 + 1).toInt()
        val month = (if (mp < 10) mp + 3 else mp - 9).toInt()
        return month to day
    }
}

/**
 * The mark at [size], with the Santa hat on its top right corner during the season ([Seasonal.hatOn]).
 * The hat is the locked V2a placement (design/logo-hat-2026-12-21): the mark's own tile is untouched
 * and keeps its place and size, the hat is drawn over it and overhangs the tile's top and right edges
 * by a few dp, so the parent must not clip it. Outside the season this is exactly the plain mark.
 */
@Composable
fun SeasonalMark(
    size: Dp,
    modifier: Modifier = Modifier,
    shape: Shape = LogoSquircleShape,
    hat: Boolean = remember { Seasonal.hatOn() },
) {
    Box(modifier.size(size), contentAlignment = Alignment.TopStart) {
        Image(AppLogo.Mark, contentDescription = null, modifier = Modifier.size(size).clip(shape))
        if (hat) {
            Image(
                HatOverlay,
                contentDescription = null,
                modifier = Modifier
                    .wrapContentSize(Alignment.TopStart, unbounded = true)
                    .size(size * (HAT_WIDTH / 1024f), size * (HAT_HEIGHT / 1024f))
                    .offset(y = size * (-HAT_TOP / 1024f)),
            )
        }
    }
}

/** The overlay's viewport in the mark's 1024 units: from the tile's left edge, [HAT_TOP] above its top. */
private const val HAT_WIDTH = 1190f
private const val HAT_HEIGHT = 1154f
private const val HAT_TOP = 130f

private val HatOverlay: ImageVector by lazy {
    ImageVector.Builder(
        name = "AppLogoHat",
        defaultWidth = 119.dp,
        defaultHeight = 115.4.dp,
        viewportWidth = HAT_WIDTH,
        viewportHeight = HAT_HEIGHT,
    ).apply {
        // The mark's 1024 box starts HAT_TOP down in the overlay's viewport.
        group(translationY = HAT_TOP) {
            // A flat contact shade clipped to the tile (a vector has no blur), offset as in the design.
            group(clipPathData = PathParser().parsePathString(TILE_PATH).toNodes()) {
                group(translationX = -4f, translationY = 12f) {
                    hatGroup {
                        addPath(
                            PathParser().parsePathString(HAT_PARTS.joinToString(" ") { it.second }).toNodes(),
                            fill = SolidColor(Color.Black.copy(alpha = 0.3f)),
                        )
                    }
                }
            }
            hatGroup {
                for ((argb, data) in HAT_PARTS) {
                    addPath(PathParser().parsePathString(data).toNodes(), fill = SolidColor(Color(argb)))
                }
            }
        }
    }.build()
}

/** The hat's 15 by 11 pixel art, placed as `translate(897.3 128.7) rotate(40) scale(30) translate(-6.5 -9.3)`. */
private fun ImageVector.Builder.hatGroup(content: ImageVector.Builder.() -> Unit) {
    group(
        rotate = 40f,
        pivotX = 6.5f,
        pivotY = 9.3f,
        scaleX = 30f,
        scaleY = 30f,
        translationX = 897.3f - 6.5f,
        translationY = 128.7f - 9.3f,
    ) { content() }
}

private const val TILE_PATH =
    "M512,0 C830,0 926,16 968,58 C1008,98 1024,194 1024,512 C1024,830 1008,926 968,968 C926,1008 830,1024 512,1024 C194,1024 98,1008 58,968 C16,926 0,830 0,512 C0,194 16,98 58,58 C98,16 194,0 512,0 Z"

/** The hat's colours and pixels, from design/holiday-branding/santa-hat.svg, outline first. */
private val HAT_PARTS = listOf(
    0xFF1A1424L to "M5 0h3v1h-3zM4 1h1v1h-1zM8 1h2v1h-2zM3 2h1v1h-1zM10 2h2v1h-2zM2 3h1v1h-1zM12 3h1v1h-1zM2 4h1v1h-1zM8 4h2v1h-2zM13 4h1v1h-1zM1 5h1v1h-1zM8 5h1v1h-1zM10 5h1v1h-1zM14 5h1v1h-1zM1 6h1v1h-1zM9 6h3v1h-3zM13 6h1v1h-1zM0 7h1v1h-1zM11 7h2v1h-2zM0 8h1v1h-1zM12 8h1v1h-1zM0 9h1v1h-1zM12 9h1v1h-1zM1 10h11v1h-11z",
    0xFFE8384FL to "M5 1h3v1h-3zM4 2h6v1h-6zM4 3h8v1h-8zM4 4h4v1h-4zM10 4h2v1h-2zM4 5h4v1h-4zM4 6h5v1h-5z",
    0xFFA3203AL to "M3 3h1v1h-1zM3 4h1v1h-1zM2 5h2v1h-2zM2 6h2v1h-2z",
    0xFFFFFFFFL to "M12 4h1v1h-1zM11 5h3v1h-3zM12 6h1v1h-1zM1 7h10v1h-10zM1 8h11v1h-11z",
    0xFFBCD4EEL to "M1 9h11v1h-11z",
)
