package com.tmplayer.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text as M3Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text
import com.tmplayer.data.BillingProblem
import com.tmplayer.data.SupporterStatus
import com.tmplayer.data.SupporterUi
import com.tmplayer.i18n.Strings
import com.tmplayer.ui.components.FloatingWindow
import com.tmplayer.ui.components.PhonePad
import com.tmplayer.ui.components.SupporterPill
import com.tmplayer.ui.components.TmButton
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.components.PressButton
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.floatingSurface

/** What a press of the Supporter row does. */
enum class SupporterAction {
    /** Opens Google Play's own purchase sheet. */
    Buy,

    /** Asks Google Play again after a failure, or while a payment waits. */
    Retry,

    /** Shows the thank-you again. */
    Thanks,

    /** Nothing: Play is being asked. */
    None,
}

/** The Supporter row's words and its press, from the store's state: a pure model the tests hold. */
data class SupporterRowModel(
    val title: String,
    val subtitle: String,
    val busy: String?,
    val action: SupporterAction,
    val supporter: Boolean,
)

/**
 * The row (T10b): "Supporter" with the price Play gives in the buyer's own currency, never a
 * number of ours. No countdown, no "limited", no nag: one row in About, pressed when wanted. A
 * Supporter reads a thank-you; a payment that waits says so and grants nothing; a failure says
 * what happened in plain words, and that nothing was charged.
 */
fun supporterRowModel(ui: SupporterUi, s: Strings): SupporterRowModel {
    if (ui.status == SupporterStatus.Supporter) {
        return SupporterRowModel(s.supporterTitleOwned, s.supporterDetailOwned, null, SupporterAction.Thanks, supporter = true)
    }
    val problem = ui.problem
    val price = ui.price
    val subtitle = when {
        problem != null -> problemWords(problem, s)
        ui.status == SupporterStatus.Pending -> s.supporterPending
        price != null -> s.supporterDetail(price = price)
        else -> s.supporterDetailNoPrice
    }
    val action = when {
        ui.busy -> SupporterAction.None
        problem != null || ui.status == SupporterStatus.Pending -> SupporterAction.Retry
        else -> SupporterAction.Buy
    }
    return SupporterRowModel(s.supporterTitle, subtitle, if (ui.busy) s.supporterChecking else null, action, supporter = false)
}

internal fun problemWords(problem: BillingProblem, s: Strings): String = when (problem) {
    BillingProblem.Network -> s.supporterErrorNetwork
    BillingProblem.Service -> s.supporterErrorService
    BillingProblem.Developer -> s.supporterErrorDeveloper
    BillingProblem.Product -> s.supporterErrorProduct
    BillingProblem.Failed -> s.supporterErrorFailed
}

internal const val SUPPORTER_THANKS_TAG = "supporter-thanks"

/**
 * The calm thank-you after a purchase went through (or from the row later): the words, the badge
 * and one Close. On a phone and a tablet a dialog with the button across the width; on a
 * television a floating panel whose Close has the remote at once. Back closes it everywhere.
 */
@Composable
fun SupporterThanks(onClose: () -> Unit) {
    val s = LocalStrings.current
    if (isTouch()) {
        Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            ThanksCard(
                tv = false,
                modifier = Modifier
                    .systemBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 24.dp)
                    .widthIn(max = 560.dp)
                    .floatingSurface(),
            ) {
                PressButton(onClick = onClose, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { M3Text(s.commonClose) }
            }
        }
        return
    }
    val close = remember { FocusRequester() }
    FloatingWindow(onDismiss = onClose) {
        ThanksCard(
            tv = true,
            modifier = Modifier.width(min(maxWidth - PhonePad.Side * 2, THANKS_MAX)).padding(vertical = 24.dp).floatingSurface(),
        ) {
            TmButton(onClick = onClose, modifier = Modifier.focusRequester(close)) { Text(s.commonClose) }
        }
    }
    LaunchedEffect(Unit) { val _ = runCatching { close.requestFocus() } }
}

@Composable
private fun ThanksCard(tv: Boolean, modifier: Modifier, actions: @Composable () -> Unit) {
    val s = LocalStrings.current
    Column(
        modifier.testTag(SUPPORTER_THANKS_TAG).verticalScroll(rememberScrollState()).padding(if (tv) 32.dp else 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SupporterPill()
        Text(
            s.supporterThanksTitle,
            style = if (tv) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
            color = Tone.text,
        )
        Text(s.supporterThanksText, style = MaterialTheme.typography.bodyLarge, color = Tone.muted)
        actions()
    }
}

/** As wide as the television's thank-you gets. */
private val THANKS_MAX = 620.dp
