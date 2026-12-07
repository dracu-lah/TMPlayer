package com.tmplayer.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tmplayer.data.Entitlements
import com.tmplayer.data.SupporterStatus
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Tone

/**
 * The Supporter badge (T10b): a small outlined pill with a heart, on the profile and in About, for
 * somebody who bought the one-time thank-you in the Google Play build. Draws nothing for everyone
 * else, which is every other build, so nothing moves for them.
 *
 * Like [FormatBadge] it is a label, not a control: no focus, no press, so the remote never lands
 * on it. A screen reader hears "Supporter of TMPlayer".
 */
@Composable
fun SupporterBadge(modifier: Modifier = Modifier) {
    val status by Entitlements.status.collectAsState()
    if (status == SupporterStatus.Supporter) SupporterPill(modifier)
}

/** The pill itself, whatever the state: for the thank-you screen and the tests. */
@Composable
fun SupporterPill(modifier: Modifier = Modifier) {
    val s = LocalStrings.current
    val label = s.supporterBadgeLabel
    Row(
        modifier
            .semantics(mergeDescendants = true) { contentDescription = label }
            .heightIn(min = 24.dp)
            .border(1.dp, Tone.accent, CircleShape)
            .padding(horizontal = 10.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(TmIcons.Favorite, contentDescription = null, tint = Tone.accent, modifier = Modifier.size(14.dp))
        Text(
            s.supporterBadge,
            style = MaterialTheme.typography.labelMedium,
            color = Tone.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
