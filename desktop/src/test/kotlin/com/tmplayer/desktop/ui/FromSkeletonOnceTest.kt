package com.tmplayer.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import com.tmplayer.ui.components.UiState
import com.tmplayer.ui.components.fromSkeleton
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A listing fades in once as it takes its grey tiles' place. Put back later under the same state box
 * (grid for list on a resize, a filter emptied and cleared) it is simply there.
 */
@OptIn(InternalComposeUiApi::class)
class FromSkeletonOnceTest {

    private var state by mutableStateOf<UiState<Unit>>(UiState.Loading())
    private var listed by mutableStateOf(true)

    @Test
    fun theListingFadesOnlyTheFirstTime() {
        var now = 0L
        val scene = ImageComposeScene(200, 200, Density(1f)) {
            TmMaterialTheme(dark = true) {
                StateBox(state, skeleton = {}) {
                    if (listed) Box(Modifier.fromSkeleton().fillMaxSize().background(Color.White))
                }
            }
        }
        fun frame(): ByteArray {
            Snapshot.sendApplyNotifications()
            now += 16
            return scene.render(now * 1_000_000).encodeToData()!!.bytes
        }
        fun settle(): ByteArray {
            var last = frame()
            repeat(60) { last = frame() }
            return last
        }
        fun firstAndRest(act: () -> Unit): Pair<ByteArray, ByteArray> {
            act()
            frame()
            val first = frame()
            return first to settle()
        }
        settle()

        val (first, rest) = firstAndRest { state = UiState.Content(Unit) }
        assertFalse("no fade from the grey tiles", first.contentEquals(rest))

        listed = false
        settle()
        val (again, still) = firstAndRest { listed = true }
        assertTrue("faded a second time", again.contentEquals(still))
        scene.close()
    }
}
