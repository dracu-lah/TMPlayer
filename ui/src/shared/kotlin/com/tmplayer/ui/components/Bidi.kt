package com.tmplayer.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection

private const val BETWEEN_FACTS = "  ·  "

/**
 * A line of facts ("2 parts  ·  7.5 GB") for the direction it is drawn in. Right to left, each piece is
 * isolated (first strong isolate), so a number never changes sides with its unit ("GB 3.7", "parts  ·
 * 7.5 GB 2"); left to right the words are left as they are.
 */
@Composable
fun factsLine(line: String): String = if (LocalLayoutDirection.current == LayoutDirection.Rtl) isolateFacts(line) else line

internal fun isolateFacts(line: String): String = line.split(BETWEEN_FACTS).joinToString(BETWEEN_FACTS) { "\u2068$it\u2069" }
