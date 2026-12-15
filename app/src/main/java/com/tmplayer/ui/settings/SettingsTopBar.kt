package com.tmplayer.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.components.ClearButton
import com.tmplayer.ui.components.TmDropdownMenu
import com.tmplayer.ui.components.pressScale
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.collectIsFocusVisibleAsState
import com.tmplayer.ui.theme.focusRing

internal const val SETTINGS_BAR_TAG = "settings-top-bar"
internal const val SETTINGS_BAR_BACK_TAG = "settings-bar-back"
internal const val SETTINGS_BAR_SEARCH_TAG = "settings-bar-search"
internal const val SETTINGS_BAR_MORE_TAG = "settings-bar-more"
internal const val SETTINGS_SCRIM_TAG = "settings-top-scrim"
internal const val SETTINGS_MENU_ADD_TAG = "settings-menu-add"
internal const val SETTINGS_MENU_SIGN_OUT_TAG = "settings-menu-sign-out"

/** The touch bar's height: the round buttons' 48 dp targets with 8 dp above and below. */
internal val SETTINGS_BAR_HEIGHT = 64.dp

private const val MAX_QUERY = 80

/**
 * The touch Settings list's bar (UR-14), drawn over the content: Back at the start, Search and More
 * at the end, each a 40 dp disc in a 48 dp target. Search turns the bar into a field. It is a function
 * of plain values and callbacks so the list never recomposes when the menu opens: the menu's open
 * flag is read only inside [MoreButton], and its items are static (no effect, no IO, no flow).
 */
@Composable
internal fun SettingsTopBar(
    searching: Boolean,
    query: String,
    onQuery: (String) -> Unit,
    onBack: () -> Unit,
    onSearch: () -> Unit,
    onCloseSearch: () -> Unit,
    canAddAccount: Boolean,
    canSignOut: Boolean,
    onAddAccount: () -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = LocalStrings.current
    Box(
        modifier
            .fillMaxWidth()
            // The field's bar hides the rows under it; the buttons' bar lets them scroll beneath.
            .then(if (searching) Modifier.background(Tone.background) else Modifier)
            .testTag(SETTINGS_BAR_TAG),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .height(SETTINGS_BAR_HEIGHT)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (searching) {
                RoundButton(TmIcons.ArrowBack, s.commonBack, onCloseSearch, SETTINGS_BAR_BACK_TAG)
                SearchField(query, onQuery, Modifier.weight(1f).padding(end = 12.dp))
            } else {
                RoundButton(TmIcons.ArrowBack, s.commonBack, onBack, SETTINGS_BAR_BACK_TAG)
                Spacer(Modifier.weight(1f))
                RoundButton(TmIcons.Search, s.settingsSearch, onSearch, SETTINGS_BAR_SEARCH_TAG)
                if (canAddAccount || canSignOut) {
                    MoreButton(canAddAccount, canSignOut, onAddAccount, onSignOut)
                }
            }
        }
    }
}

/**
 * The fade under the status bar and the bar's buttons once the list has scrolled (UR-14): the page
 * background down to clear, so no row text reads through the buttons. In over [Motion.Normal] on
 * [Motion.Standard], at once when motion is off.
 */
@Composable
internal fun SettingsTopScrim(visible: Boolean, modifier: Modifier = Modifier) {
    val allowed = com.tmplayer.ui.theme.rememberMotionAllowed()
    androidx.compose.animation.AnimatedVisibility(
        visible = visible,
        enter = androidx.compose.animation.fadeIn(if (allowed) androidx.compose.animation.core.tween(com.tmplayer.ui.theme.Motion.Normal, easing = com.tmplayer.ui.theme.Motion.Standard) else androidx.compose.animation.core.snap()),
        exit = androidx.compose.animation.fadeOut(if (allowed) androidx.compose.animation.core.tween(com.tmplayer.ui.theme.Motion.Normal, easing = com.tmplayer.ui.theme.Motion.Standard) else androidx.compose.animation.core.snap()),
        modifier = modifier,
    ) {
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        Box(
            Modifier
                .fillMaxWidth()
                .height(top + SETTINGS_BAR_HEIGHT + 16.dp)
                .background(androidx.compose.ui.graphics.Brush.verticalGradient(0.6f to Tone.background, 1f to Tone.background.copy(alpha = 0f)))
                .testTag(SETTINGS_SCRIM_TAG),
        )
    }
}

/** A 40 dp disc of the high surface in a 48 dp target, a 24 dp glyph, a press that dips to 0.92. */
@Composable
private fun RoundButton(icon: ImageVector, label: String, onClick: () -> Unit, tag: String, modifier: Modifier = Modifier) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusVisibleAsState()
    Box(
        modifier
            .size(48.dp)
            .pressScale(interactions, depth = 0.92f)
            .clip(CircleShape)
            .focusRing(focused, CircleShape)
            .clickable(interactionSource = interactions, indication = ripple(), role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.86f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = Tone.text, modifier = Modifier.size(24.dp))
        }
    }
}

/** More and its menu: items 48 dp, static, the profile limit and the demo decided by the caller. */
@Composable
private fun MoreButton(canAddAccount: Boolean, canSignOut: Boolean, onAddAccount: () -> Unit, onSignOut: () -> Unit) {
    val s = LocalStrings.current
    // The only state the open menu touches; the list and the rest of the bar do not read it.
    var open by remember { mutableStateOf(false) }
    Box {
        RoundButton(TmIcons.MoreVert, s.commonMoreOptions, { open = true }, SETTINGS_BAR_MORE_TAG)
        TmDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (canAddAccount) {
                DropdownMenuItem(
                    text = { Text(s.profilesAdd, style = MaterialTheme.typography.bodyLarge) },
                    leadingIcon = { Icon(TmIcons.PersonAdd, contentDescription = null, tint = Tone.text, modifier = Modifier.size(24.dp)) },
                    onClick = {
                        open = false
                        onAddAccount()
                    },
                    modifier = Modifier.testTag(SETTINGS_MENU_ADD_TAG),
                )
            }
            if (canAddAccount && canSignOut) HorizontalDivider(color = Tone.surfaceHigh)
            if (canSignOut) {
                val error = MaterialTheme.colorScheme.error
                DropdownMenuItem(
                    text = { Text(s.settingsSignOutMenu, style = MaterialTheme.typography.bodyLarge, color = error) },
                    leadingIcon = { Icon(TmIcons.SignOut, contentDescription = null, tint = error, modifier = Modifier.size(24.dp)) },
                    onClick = {
                        open = false
                        onSignOut()
                    },
                    modifier = Modifier.testTag(SETTINGS_MENU_SIGN_OUT_TAG),
                )
            }
        }
    }
}

/** The 48 dp field the bar becomes: focused when it opens, the clear button once there is a word. */
@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit, modifier: Modifier = Modifier) {
    val s = LocalStrings.current
    val focus = LocalFocusManager.current
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { requester.requestFocus() } }
    Row(
        modifier
            .height(48.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(TmIcons.Search, contentDescription = null, tint = Tone.muted, modifier = Modifier.padding(start = 16.dp, end = 8.dp).size(20.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) {
                Text(s.settingsSearch, style = MaterialTheme.typography.bodyLarge, color = Tone.muted, maxLines = 1)
            }
            BasicTextField(
                value = query,
                onValueChange = { onQuery(it.take(MAX_QUERY)) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = Tone.text),
                cursorBrush = SolidColor(Tone.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                modifier = Modifier.fillMaxWidth().focusRequester(requester).testTag(SEARCH_TAG),
            )
        }
        if (query.isNotEmpty()) {
            ClearButton(s.settingsSearchClear, onClick = { onQuery("") }, target = 48.dp, disc = 40.dp)
        } else {
            Spacer(Modifier.size(16.dp))
        }
    }
}
