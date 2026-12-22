package com.tmplayer.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import com.tmplayer.ui.components.edgeFade
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** The row fade painted over a plain page looks as the one cut out of an offscreen layer did. */
class RowFadeTest {

    private fun picture(ground: Color, painted: Boolean, scrolled: Int) =
        ImageComposeScene(400, 60, Density(1f)) {
            Box(Modifier.size(400.dp, 60.dp).background(ground)) {
                val row = LazyListState(firstVisibleItemIndex = 0, firstVisibleItemScrollOffset = scrolled)
                LazyRow(
                    Modifier.size(400.dp, 60.dp).edgeFade(row, 40.dp, 48.dp, ground = ground.takeIf { painted }),
                    state = row,
                    contentPadding = PaddingValues(start = 40.dp, end = 48.dp),
                ) {
                    items(20) { n -> Box(Modifier.size(70.dp, 60.dp).background(if (n % 2 == 0) Color(0xFFE5484D) else Color(0xFF2AABEE))) }
                }
            }
        }.use { scene -> scene.render().toComposeImageBitmap().toPixelMap() }

    @Test
    fun `painted and offscreen fades match at rest and scrolled, on light, dark and black`() {
        for (ground in listOf(Color.White, Color(0xFF14141A), Color.Black)) {
            for (scrolled in listOf(0, 3, 200)) {
                val old = picture(ground, painted = false, scrolled)
                val new = picture(ground, painted = true, scrolled)
                var worst = 0f
                for (x in 0 until 400) {
                    val a = old[x, 30]
                    val b = new[x, 30]
                    worst = maxOf(worst, abs(a.red - b.red), abs(a.green - b.green), abs(a.blue - b.blue))
                }
                assertTrue("$ground at $scrolled: off by ${worst * 255} levels", worst * 255 <= 2.01f)
            }
        }
    }
}
