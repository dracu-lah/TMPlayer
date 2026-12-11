package com.tmplayer.demo

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.onboarding.QuietButton
import com.tmplayer.ui.theme.Tone

/**
 * The thin "Demo mode" line at the top of the demo's Home (CP35): what this is, and Sign in, which
 * leaves the demo for the real sign in. The card of the app's other notices (the offline banner),
 * on Home's gutters; the words wrap rather than cut at a large font, and Sign in drops under them
 * when the line is full.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DemoBanner(onSignIn: () -> Unit, modifier: Modifier = Modifier) {
    val s = LocalStrings.current
    FlowRow(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Tone.surfaceHigh)
            .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(TmIcons.Info, contentDescription = null, tint = Tone.accent, modifier = Modifier.size(20.dp))
        Text(
            s.demoBanner,
            style = MaterialTheme.typography.bodyMedium,
            color = Tone.text,
            modifier = Modifier.weight(1f).padding(vertical = 8.dp).semantics { heading() },
        )
        QuietButton(s.demoSignIn, onClick = onSignIn)
    }
}
