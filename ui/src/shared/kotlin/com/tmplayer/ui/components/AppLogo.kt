package com.tmplayer.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tmplayer.ui.theme.Tone

/**
 * The player mark as a vector, in its own colours: the same five paths as Android's
 * `res/drawable/ic_logo.xml`, for the places that have no Android resources (the desktop's window
 * icon and its sign in pane). Drawn with `Image`, never `Icon`, which would tint it flat.
 */
object AppLogo {

    val Mark: ImageVector by lazy {
        ImageVector.Builder(
            name = "AppLogo",
            defaultWidth = 192.dp,
            defaultHeight = 192.dp,
            viewportWidth = 1024f,
            viewportHeight = 1024f,
        ).apply {
            addPath(
                pathData = PathParser().parsePathString(TILE).toNodes(),
                fill = Brush.linearGradient(
                    colors = listOf(Color(0xFF3B4256), Color(0xFF2A3040)),
                    start = Offset.Zero,
                    end = Offset(1024f, 1024f),
                ),
            )
            layer(0xFF0E1016, SCREEN)
            layer(0xFFFFFFFF, TRACK, alpha = 0.23f)
            layer(0xFF38B6FF, PROGRESS)
            layer(0xFFFFFFFF, PLAYHEAD_AND_TRIANGLE)
        }.build()
    }

    private fun ImageVector.Builder.layer(argb: Long, data: String, alpha: Float = 1f) {
        addPath(
            pathData = PathParser().parsePathString(data).toNodes(),
            fill = SolidColor(Color(argb)),
            fillAlpha = alpha,
        )
    }

    private const val TILE =
        "M512,0 C830,0 926,16 968,58 C1008,98 1024,194 1024,512 C1024,830 1008,926 968,968 " +
            "C926,1008 830,1024 512,1024 C194,1024 98,1008 58,968 C16,926 0,830 0,512 " +
            "C0,194 16,98 58,58 C98,16 194,0 512,0 Z"
    private const val SCREEN =
        "M512,118.2 C767.6,118.2 845,130.8 873.8,159.6 C897.2,183 897.2,249.6 897.2,409.8 " +
            "C897.2,570 897.2,636.6 873.8,660 C845,688.8 767.6,701.4 512,701.4 " +
            "C256.4,701.4 179,688.8 150.2,660 C126.8,636.6 126.8,570 126.8,409.8 " +
            "C126.8,249.6 126.8,183 150.2,159.6 C179,130.8 256.4,118.2 512,118.2 Z"
    private const val TRACK =
        "M623.6,804.9 H834.2 A20.7,20.7 0 0 1 834.2,846.3 H623.6 A20.7,20.7 0 0 1 623.6,804.9 Z"
    private const val PROGRESS =
        "M189.8,804.9 H623.6 A20.7,20.7 0 0 1 623.6,846.3 H189.8 A20.7,20.7 0 0 1 189.8,804.9 Z"
    private const val PLAYHEAD_AND_TRIANGLE =
        "M551.6,825.6 A72,72 0 1 1 695.6,825.6 A72,72 0 1 1 551.6,825.6 Z " +
            "M641.13,423.38 C635.53,444.65 609.07,459.69 556.15,489.75 " +
            "C504.99,518.82 479.41,533.35 458.8,527.51 C450.27,525.09 442.51,520.51 436.25,514.19 " +
            "C421.1,498.9 421.1,469.26 421.1,409.98 C421.1,350.7 421.1,321.06 436.25,305.77 " +
            "C442.51,299.46 450.27,294.87 458.8,292.45 C479.41,286.61 504.99,301.14 556.15,330.21 " +
            "C609.07,360.27 635.53,375.31 641.13,396.58 C643.44,405.36 643.44,414.6 641.13,423.38 Z"
}

/**
 * A word set beside the logo where this build is a preview: "Beta" in the browser build, nothing
 * in the apps. Each place that draws the logo draws [BrandBadge] beside it.
 */
val LocalBrandBadge = staticCompositionLocalOf<String?> { null }

/** [LocalBrandBadge] as a small outlined label in the accent, or nothing when the build has none. */
@Composable
fun BrandBadge(modifier: Modifier = Modifier) {
    val text = LocalBrandBadge.current ?: return
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = Tone.accent,
        maxLines = 1,
        modifier = modifier
            .border(1.dp, Tone.accent.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

/** The app's name beside its mark. A brand, never translated. */
const val BRAND_NAME = "TMPlayer"

/**
 * How large a [BrandLockup] is drawn: the mark's side, the name's type to go with it, and the
 * room between them. [Small] for bars and corners, [Medium] for sign in, the lock and setup,
 * [Large] for About and the start-up loader, [Desktop] for the computer's Home corner.
 */
class BrandSize(val mark: Dp, val name: TextUnit, val gap: Dp) {
    companion object {
        val Small = BrandSize(26.dp, 18.sp, 10.dp)
        val Medium = BrandSize(44.dp, 26.sp, 14.dp)
        val Large = BrandSize(64.dp, 36.sp, 18.dp)

        /**
         * The desktop's corner lockup over Home: a step above [Small] (which read smaller than the
         * row headings on a computer screen, 2026-11-01) and well under the 40 dp, 28 sp it was
         * drawn at, which was too big (HX60), most of all at 150% and 200% scale where a small
         * window has few dp to give.
         */
        val Desktop = BrandSize(32.dp, 22.sp, 12.dp)
    }
}

/** Whether a [BrandLockup] sets the name beside the mark, under it, or whichever fits. */
enum class BrandLayout { Auto, Row, Stacked }

/**
 * The mark and the name "TMPlayer" together, so whoever is looking knows which app this is
 * (user, 2026-10-22): side by side when the row fits in the width given, otherwise the name
 * centred under the mark. [BrandBadge] ("Beta" in the browser) follows the name, under it when
 * even that line has no room. The name is never cut short.
 *
 * Read out once, as the name: the mark is the name's picture. [mark] replaces the drawn mark
 * (the start-up loader's [LogoMark]); it gets the side to draw at. [color] is the name's, for a
 * lockup over a picture ([com.tmplayer.ui.theme.Tone.onArt]).
 */
@Composable
fun BrandLockup(
    modifier: Modifier = Modifier,
    size: BrandSize = BrandSize.Small,
    layout: BrandLayout = BrandLayout.Auto,
    color: Color = com.tmplayer.ui.theme.Tone.text,
    badge: Boolean = true,
    mark: (@Composable (Dp) -> Unit)? = null,
) {
    val badgeText = if (badge) LocalBrandBadge.current else null
    Layout(
        contents = listOf(
            {
                if (mark != null) {
                    mark(size.mark)
                } else {
                    Image(
                        AppLogo.Mark,
                        contentDescription = null,
                        modifier = Modifier.size(size.mark).clip(LogoSquircleShape),
                    )
                }
            },
            {
                Text(
                    BRAND_NAME,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = size.name,
                        lineHeight = size.name * 1.2f,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = color,
                    maxLines = 1,
                    softWrap = false,
                )
            },
            { if (badge) BrandBadge() },
        ),
        modifier = modifier.clearAndSetSemantics {
            contentDescription = listOfNotNull(BRAND_NAME, badgeText).joinToString(" ")
        },
    ) { (markM, nameM, badgeM), constraints ->
        // Measured at their own widths: the name never wraps or shortens.
        val loose = Constraints()
        val markP = markM.single().measure(loose)
        val nameP = nameM.single().measure(loose)
        val badgeP = badgeM.firstOrNull()?.measure(loose)
        val gap = size.gap.roundToPx()
        val badgeGap = (size.gap * 0.7f).roundToPx()
        val badgeW = badgeP?.let { it.width + badgeGap } ?: 0
        val rowW = markP.width + gap + nameP.width + badgeW
        val asRow = when (layout) {
            BrandLayout.Row -> true
            BrandLayout.Stacked -> false
            BrandLayout.Auto -> !constraints.hasBoundedWidth || rowW <= constraints.maxWidth
        }
        if (asRow) {
            val h = maxOf(markP.height, nameP.height, badgeP?.height ?: 0)
            layout(rowW.coerceAtLeast(constraints.minWidth), h.coerceAtLeast(constraints.minHeight)) {
                markP.placeRelative(0, (h - markP.height) / 2)
                val nameX = markP.width + gap
                nameP.placeRelative(nameX, (h - nameP.height) / 2)
                badgeP?.placeRelative(nameX + nameP.width + badgeGap, (h - badgeP.height) / 2)
            }
        } else {
            val under = (size.gap * 0.6f).roundToPx()
            val nameLine = nameP.width + badgeW
            // The badge stays on the name's line while that fits, else it takes a line of its own.
            val badgeBeside = badgeP != null && (!constraints.hasBoundedWidth || nameLine <= constraints.maxWidth)
            val badgeBelow = badgeP != null && !badgeBeside
            val lineW = if (badgeBeside) nameLine else nameP.width
            val lineH = maxOf(nameP.height, if (badgeBeside) badgeP!!.height else 0)
            val w = maxOf(markP.width, lineW, if (badgeBelow) badgeP!!.width else 0)
                .coerceAtLeast(constraints.minWidth)
            val h = markP.height + under + lineH + (if (badgeBelow) badgeGap + badgeP!!.height else 0)
            layout(w, h.coerceAtLeast(constraints.minHeight)) {
                markP.placeRelative((w - markP.width) / 2, 0)
                val lineY = markP.height + under
                val lineX = (w - lineW) / 2
                nameP.placeRelative(lineX, lineY + (lineH - nameP.height) / 2)
                if (badgeP != null) {
                    if (badgeBeside) {
                        badgeP.placeRelative(lineX + nameP.width + badgeGap, lineY + (lineH - badgeP.height) / 2)
                    } else {
                        badgeP.placeRelative((w - badgeP.width) / 2, lineY + lineH + badgeGap)
                    }
                }
            }
        }
    }
}
