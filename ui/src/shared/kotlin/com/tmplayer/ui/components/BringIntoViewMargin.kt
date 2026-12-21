package com.tmplayer.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.relocation.BringIntoViewModifierNode
import androidx.compose.ui.relocation.bringIntoView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Asks for [bottom] of room under this item whenever it is scrolled into view, so a row the
 * remote moves down to stops a little clear of the list's lower edge instead of sitting on it (the
 * television's safe area; a lazy list's own scroll brings the row only just inside its viewport).
 */
fun Modifier.bringIntoViewMargin(bottom: Dp): Modifier =
    if (bottom <= 0.dp) this else this then BringMarginElement(bottom)

private class BringMarginElement(private val bottom: Dp) : ModifierNodeElement<BringMarginNode>() {
    override fun create() = BringMarginNode(bottom)

    override fun update(node: BringMarginNode) {
        node.bottom = bottom
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "bringIntoViewMargin"
        properties["bottom"] = bottom
    }

    override fun equals(other: Any?): Boolean = other is BringMarginElement && other.bottom == bottom

    override fun hashCode(): Int = bottom.hashCode()
}

private class BringMarginNode(var bottom: Dp) : Modifier.Node(), BringIntoViewModifierNode {
    override suspend fun bringIntoView(childCoordinates: LayoutCoordinates, boundsProvider: () -> Rect?) {
        val mine = requireLayoutCoordinates()
        val room = with(requireDensity()) { bottom.toPx() }
        bringIntoView {
            val rect = boundsProvider()
            if (rect == null || !childCoordinates.isAttached || !mine.isAttached) {
                null
            } else {
                val inMine = rect.translate(mine.localPositionOf(childCoordinates, Offset.Zero))
                inMine.copy(bottom = inMine.bottom + room)
            }
        }
    }
}
