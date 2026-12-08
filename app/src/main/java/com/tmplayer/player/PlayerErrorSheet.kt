package com.tmplayer.player

import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.settings.rememberSendLogs
import com.tmplayer.ui.settings.rememberSendToDeveloper
import com.tmplayer.ui.theme.TMPlayerTheme

/** The parts of the player's failure sheet that are built in code rather than in activity_player.xml. */
object PlayerErrorSheet {

    /**
     * "Send logs" ("Save logs" on a television), hosted as the last button of the sheet's column,
     * under Go back: the same width and height as the buttons above it and quieter than them (an
     * outline on the page rather than a filled seat), so it reads as the third of one set. Hidden
     * until a failure shows it; the activity and its render test both build it here, so the test
     * draws what the viewer sees. Where the build has an inbox a "Send to developer" pill of the
     * same kind stands under it.
     *
     * Where Go back and this fit side by side they share one row under the other buttons, the
     * same height, Go back first.
     *
     * The gap above it is [SheetActions]', as for every button: it ignores the margins on the
     * children, and a ComposeView carries none.
     */
    fun addSendLogs(openWith: View?): View? {
        val column = openWith?.parent as? ViewGroup ?: return null
        val logs = ComposeView(column.context).apply {
            setContent {
                TMPlayerTheme {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SendLogsPill()
                        SendToDeveloperPill()
                    }
                }
            }
            // An id for the focus search: Up from the pair returns to the button above it.
            id = View.generateViewId()
            visibility = View.GONE
        }
        column.addView(logs, ViewGroup.MarginLayoutParams(-2, -2))
        // Beside Go back, when the two fit in a row ([SheetActions.pairing]).
        (column as? SheetActions)?.pairedLast = logs
        return logs
    }

    @Composable
    private fun SendLogsPill() {
        val s = LocalStrings.current
        val send = rememberSendLogs()
        val tv = FormFactor.isTv(LocalContext.current)
        QuietPill(if (tv) s.logsSave else s.logsSend, TmIcons.Logs, send)
    }

    @Composable
    private fun SendToDeveloperPill() {
        val open = rememberSendToDeveloper() ?: return
        QuietPill(LocalStrings.current.logsSendDev, TmIcons.Send, open)
    }

    /**
     * The sheet's quiet button: the pill of `bg_control_pill` with no fill, a hairline outline and
     * softer words at rest; white with dark words under the remote, as the others.
     */
    @Composable
    private fun QuietPill(label: String, icon: ImageVector, onClick: () -> Unit) {
        val interactions = remember { MutableInteractionSource() }
        val focused by interactions.collectIsFocusedAsState()
        val ink = if (focused) Color(0xFF111114) else Color(0xFFD0D0D8)
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(CircleShape)
                .background(if (focused) Color.White else Color.Transparent)
                .border(1.dp, if (focused) Color.White else Color(0x33FFFFFF), CircleShape)
                .clickable(interactionSource = interactions, indication = androidx.compose.foundation.LocalIndication.current, role = Role.Button, onClick = onClick)
                .padding(horizontal = 28.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(label, color = ink, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}
