package com.tmplayer.ui.browse

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.tmplayer.data.MatchChoice
import com.tmplayer.data.VideoFix
import com.tmplayer.ui.components.ChoiceLine
import com.tmplayer.ui.components.ChoiceList
import com.tmplayer.ui.components.ChoiceSection
import com.tmplayer.ui.components.ChoiceSheet
import com.tmplayer.ui.components.FocusOnOpen
import com.tmplayer.ui.components.SheetTextField
import com.tmplayer.ui.components.ignoreStrayRelease
import com.tmplayer.ui.components.isTouch
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.icons.TmIcons

/**
 * "Fix this video" on the phone and the television (2026-12-05): one sheet in place of Rename,
 * Wrong match, Choose the right poster and Wrong title?. Three parts, top to bottom: Name (the
 * field, and "Use the file name"), Poster and details (Automatic, Choose the right title, No match:
 * one is marked, and it is the one stored, so a save never changes the match by itself), and,
 * where the build has an inbox, "Tell the developer the right title" (never on until the viewer
 * turns it on; it shows the exact two lines first, and after Save the review asks once more).
 * Save is last.
 *
 * Under a remote the focus starts on the marked match line; Up reaches the field, which raises the
 * keyboard only on OK; Down walks to Save. "Choose the right title" opens
 * the list of titles as a window over this one: Back closes that first, and the remote is back on
 * its line. The sheet is a window over the page (or the hold menu), so when it closes the remote
 * is back on the row that opened it.
 *
 * @param onSave the viewer pressed Save; the host writes [state] ([saveFix]) and closes.
 */
@Composable
internal fun FixVideoSheet(
    state: FixVideoState,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    val s = LocalStrings.current
    val touch = isTouch()
    val fix = state.fix
    val marked = remember { FocusRequester() }
    val saveLine = remember { FocusRequester() }
    val pickOwn = rememberOwnPosterPicker(state)
    val save: () -> Unit = {
        if (state.takeSave()) onSave()
    }
    ChoiceSheet(title = s.fixTitle, onDismiss = onDismiss, onClose = onDismiss, ignoreRelease = !touch, fullScreen = true, keepOnOutsidePress = state.fix.changed) {
        ChoiceList {
            ChoiceSection(s.fixName)
            SheetTextField(
                value = fix.name,
                onValueChange = { state.fix = fix.withName(it) },
                hint = s.fixNameHint,
                onDone = {},
                modifier = Modifier.testTag(FIX_NAME_TAG),
                next = saveLine,
            )
            ChoiceLine(
                s.fixFileName,
                detail = s.fixFileNameDetail(fix.automaticName.ifBlank { state.item.fileName }),
                icon = TmIcons.Refresh,
            ) { state.fix = fix.useFileName() }
            val captionTitle = VideoFix.captionTitle(state.item.caption)
            if (captionTitle.isNotEmpty() && captionTitle != VideoFix.clean(fix.name)) {
                ChoiceLine(
                    s.fixCaption,
                    detail = s.fixCaptionDetail(captionTitle),
                    icon = TmIcons.Refresh,
                    modifier = Modifier.testTag(FIX_CAPTION_TAG),
                ) {
                    // This line goes once the name is the caption: the remote goes to the marked match
                    // line first, or the window would hand it to the name field.
                    if (!touch) {
                        val _ = runCatching { marked.requestFocus() }
                    }
                    state.fix = fix.useCaption(state.item.caption)
                }
            }

            ChoiceSection(s.fixMatch)
            fun Modifier.markedIf(on: Boolean) = if (on) focusRequester(marked) else this
            ChoiceLine(
                s.fixAutomatic,
                modifier = Modifier.markedIf(fix.match == MatchChoice.Automatic),
                detail = fixAutomaticDetail(state),
                selected = fix.match == MatchChoice.Automatic,
            ) { state.choose(MatchChoice.Automatic) }
            ChoiceLine(
                s.fixPicked,
                modifier = Modifier.markedIf(fix.match is MatchChoice.Picked),
                detail = fixPickedDetail(state),
                selected = fix.match is MatchChoice.Picked,
            ) { state.picking = true }
            ChoiceLine(
                s.fixNone,
                modifier = Modifier.markedIf(fix.match == MatchChoice.None),
                detail = s.fixNoneDetail,
                selected = fix.match == MatchChoice.None,
            ) { state.choose(MatchChoice.None) }

            // A picture from this device. Phone only: a television has no picker, and its remote cannot browse files.
            if (touch) {
                ChoiceSection(s.fixOwnSection)
                if (fix.ownPoster) {
                    Box(Modifier.padding(horizontal = 20.dp, vertical = 4.dp).testTag(FIX_OWN_PREVIEW_TAG)) {
                        OwnPosterPreview(state, description = s.fixOwnPicture)
                    }
                }
                ChoiceLine(
                    fixOwnLabel(state),
                    modifier = Modifier.testTag(FIX_OWN_TAG),
                    detail = if (state.ownBusy) null else fixOwnDetail(state),
                    icon = TmIcons.Image,
                    enabled = !state.ownBusy,
                    onClick = pickOwn,
                )
                if (fix.ownPoster) {
                    ChoiceLine(
                        s.fixOwnRemove,
                        modifier = Modifier.testTag(FIX_OWN_REMOVE_TAG),
                        detail = s.fixOwnRemoveDetail,
                        icon = TmIcons.Delete,
                    ) { state.removeOwn() }
                }
            }

            if (state.canReportTitle) {
                ChoiceSection(s.fixReport)
                ChoiceLine(
                    s.fixReportTick,
                    detail = fixReportDetail(state),
                    selected = fix.report,
                    enabled = fix.canReport,
                ) { state.fix = fix.withReport(!fix.report) }
            }
            // A keyboard that acted on OK's press for its Done may hand the release on to this line.
            ChoiceLine(
                s.fixSave,
                modifier = Modifier.focusRequester(saveLine).ignoreStrayRelease(),
                icon = TmIcons.Check,
                onClick = save,
            )
        }
        // Again once the window has the focus: a window that gains it hands it to its first line
        // (the name field), so the marked line asks after that.
        FocusOnOpen(marked, key = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused)
    }
    if (state.picking) {
        PosterPickerSheet(
            item = state.item,
            correction = state.pickerCorrection,
            shown = state.shown,
            onPick = { choice, others -> state.pick(choice, others) },
            onReset = { state.pickAutomatic() },
            onDismiss = { state.picking = false },
        )
    }
}

/** The own picture lines' tags, for the tests. */
internal const val FIX_OWN_TAG = "fix_own"
internal const val FIX_CAPTION_TAG = "fix_caption"
internal const val FIX_OWN_REMOVE_TAG = "fix_own_remove"
internal const val FIX_OWN_PREVIEW_TAG = "fix_own_preview"

/** The name field's tag, for the tests. */
internal const val FIX_NAME_TAG = "fix_name"
