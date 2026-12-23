package com.tmplayer.player

import android.os.Looper
import android.widget.FrameLayout
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onRoot
import androidx.fragment.app.FragmentActivity
import androidx.media3.common.util.UnstableApi
import com.tmplayer.R
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/** The television's More panel: the fade at the foot of its list ends on the panel's own colour. */
@UnstableApi
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class PlayerMoreFadeTest {

    @get:Rule
    val drain = DrainMainLooperRule()

    @get:Rule
    val rule = createEmptyComposeRule()

    @After
    fun tearDown() = FormFactor.override(false)

    private fun idle() {
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        repeat(40) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(25))
            Thread.sleep(2)
        }
        rule.waitForIdle()
    }

    @Test
    fun `the foot of the list fades into the panel, not into a lighter band`() {
        FormFactor.override(true)
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        activity.setTheme(R.style.Theme_TMPlayer_Player)
        val root = android.view.LayoutInflater.from(activity).inflate(R.layout.activity_player, null) as FrameLayout
        PlayerMorePanel(activity, root, PlayerMoreRenderTest.FakeHost(true, true)).open()
        activity.setContentView(root)
        idle()
        val list = rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).fetchSemanticsNode()
        val range = list.config[SemanticsProperties.VerticalScrollAxisRange]
        assertTrue("more lines follow", range.value() < range.maxValue())
        val bounds = list.boundsInRoot
        val image = rule.onRoot().captureToImage().asAndroidBitmap()
        val y = bounds.bottom.toInt() - 1
        val panel = image.getPixel(bounds.left.toInt() - 8, y)
        val foot = image.getPixel(bounds.left.toInt() + 2, y)
        for (shift in listOf(16, 8, 0)) {
            val off = kotlin.math.abs((panel shr shift and 0xFF) - (foot shr shift and 0xFF))
            assertTrue("the foot ${Integer.toHexString(foot)} is the panel's ${Integer.toHexString(panel)}", off <= 1)
        }
    }
}
