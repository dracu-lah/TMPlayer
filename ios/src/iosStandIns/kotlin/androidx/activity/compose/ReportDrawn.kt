package androidx.activity.compose

import androidx.compose.runtime.Composable

/** Android hears from these when a screen is complete; iOS takes no such report. */
@Composable
fun ReportDrawn() = Unit

@Composable
@Suppress("UNUSED_PARAMETER")
fun ReportDrawnWhen(predicate: () -> Boolean) = Unit
