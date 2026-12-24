package com.tmplayer.ui.components

import com.tmplayer.data.Effects
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.theme.Floating
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.displayFamily
import com.tmplayer.ui.theme.rememberMotionAllowed

/** Tags tests find [CollapsingTopBar], its title and its bottom hairline by. */
const val COLLAPSING_TOP_BAR_TAG = "collapsing-top-bar"
const val COLLAPSING_TOP_BAR_TITLE_TAG = "collapsing-top-bar-title"
const val COLLAPSING_TOP_BAR_HAIRLINE_TAG = "collapsing-top-bar-hairline"

/** Defaults for [CollapsingTopBar]. */
object CollapsingTopBarDefaults {
    /** Opacity of the surface ground once the art has scrolled past. */
    const val SurfaceAlpha = 0.92f

    /** Gap between the floating Back button's trailing edge and the title text. */
    val TitleGap = 12.dp

    /** Start inset that clears a 48 dp [FloatingChrome.PageButton] standing at [FloatingChrome.Inset]. */
    val StartClearance: Dp = FloatingChrome.Inset + FloatingChrome.PageButton + TitleGap
}

/**
 * Top bar that fades in ([Motion.Role.Fade]) once a detail page's art has scrolled past, while the
 * floating Back button stays in its own layer above it.
 *
 * The bar's content band is [FloatingChrome.Bar] (`56.dp`) tall, padded below the status bar and
 * horizontal cutouts when [applyStatusInsets] is true, over a [Tone.surface] ground at
 * [CollapsingTopBarDefaults.SurfaceAlpha] and a 1 dp bottom hairline in [Tone.outline]. When hidden
 * (`!visible` and faded to `0f`), pointer interception and semantics are turned off so the art
 * beneath takes touches and screen readers ignore the bar.
 */
@Composable
fun CollapsingTopBar(
    title: String,
    visible: Boolean,
    modifier: Modifier = Modifier,
    applyStatusInsets: Boolean = true,
    insets: WindowInsets? = null,
    startClearance: Dp = CollapsingTopBarDefaults.StartClearance,
    endClearance: Dp = FloatingChrome.Inset,
    /** The ground's opacity; whole on a short page, where a button under it read as part of the bar. */
    surfaceAlpha: Float = CollapsingTopBarDefaults.SurfaceAlpha,
) {
    val motionAllowed = rememberMotionAllowed()
    val targetAlpha = if (visible) 1f else 0f
    val alphaState = animateFloatAsState(
        targetValue = targetAlpha,
        animationSpec = Motion.enter(Motion.Role.Fade, if (motionAllowed) Effects.Full else Effects.Off),
        label = "collapsingTopBarAlpha",
    )
    val visibleState = rememberUpdatedState(visible)
    val motionAllowedState = rememberUpdatedState(motionAllowed)
    val hidden by remember {
        derivedStateOf {
            !visibleState.value && (!motionAllowedState.value || alphaState.value == 0f)
        }
    }

    // Use Manrope on titleMedium while still letting a viewer's Serif or Typewriter choice win.
    val inheritedHeadingFamily = MaterialTheme.typography.titleLarge.fontFamily
    val titleFamily = if (
        inheritedHeadingFamily == null ||
        inheritedHeadingFamily == FontFamily.Default ||
        inheritedHeadingFamily == FontFamily.SansSerif
    ) {
        displayFamily()
    } else {
        inheritedHeadingFamily
    }
    val titleStyle = MaterialTheme.typography.titleMedium.copy(fontFamily = titleFamily)

    val insetModifier = when {
        insets != null -> Modifier.windowInsetsPadding(insets)
        applyStatusInsets -> Modifier.windowInsetsPadding(topChromeInsets())
        else -> Modifier
    }

    Box(
        modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = if (motionAllowedState.value) {
                    alphaState.value
                } else {
                    if (visibleState.value) 1f else 0f
                }
            }
            .then(
                if (hidden) {
                    Modifier.clearAndSetSemantics { hideFromAccessibility() }
                } else {
                    Modifier
                        .testTag(COLLAPSING_TOP_BAR_TAG)
                        .background(Tone.surface.copy(alpha = surfaceAlpha))
                        .then(
                            if (visible) {
                                Modifier.pointerInput(Unit) { detectTapGestures { } }
                            } else {
                                Modifier
                            },
                        )
                },
            ),
    ) {
        if (!hidden) {
            Box(
                insetModifier
                    .fillMaxWidth()
                    .height(FloatingChrome.Bar)
                    .padding(start = startClearance, end = endClearance),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = title,
                    style = titleStyle,
                    color = Tone.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .semantics { heading() }
                        .testTag(COLLAPSING_TOP_BAR_TITLE_TAG),
                )
            }
            HorizontalDivider(
                thickness = Floating.Border,
                color = Tone.outline,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .testTag(COLLAPSING_TOP_BAR_HAIRLINE_TAG),
            )
        }
    }
}
