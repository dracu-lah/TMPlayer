package com.tmplayer.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import com.tmplayer.R
import com.tmplayer.data.FormFactor
import com.tmplayer.i18n.L
import com.tmplayer.ui.DrainMainLooperRule
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration
import kotlin.math.abs

/**
 * The failure page ("Can't play this") as one layout on every form factor (2026-12-08, "not enough
 * symmetry, looks broken"): the picture block and the words block share a centre line, the pair
 * stands centred on the screen with equal margins, the words are as wide as the buttons (and, on a
 * television, as the picture), the buttons share one height, Go back and Save logs share a row under
 * the primary button where they fit, the icon starts where the title starts, the message has no
 * orphan last word and the file name breaks at its separators in two lines at most. Each form
 * factor is drawn to `build/device-test/review/error-*.png`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StatusSheetLayoutTest {

    /** A state write left on the looper must not silence Compose for the next test (HX92). */
    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
    }

    private val message = "This video isn't fully downloaded. Connect to the internet and try again."
    private val fileName = "The_Substitute_S01E02_1080p_AMZN_WEB_DL_MULTi_DDP2_0_H_264_JeRi.mkv"
    private val hugeName = "Some.Very.Long.Release.Name." + "Part.Of.A.Series.2026.1080p.WEB-DL.DDP5.1.Atmos.H.264-GROUP.".repeat(4) + "mkv"

    private fun idle(ms: Long = 600) {
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        var left = ms
        while (left > 0) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            left -= 20
        }
    }

    private class Page(val activity: FragmentActivity, val logs: View, val developer: View?) {
        val overlay: View = activity.findViewById(R.id.status_overlay)
        val sheet: View = activity.findViewById(R.id.status_sheet)
        val side: View = activity.findViewById(R.id.status_side)
        val column: View = activity.findViewById(R.id.status_column)
        val icon: View = activity.findViewById(R.id.status_icon)
        val title: TextView = activity.findViewById(R.id.status_title)
        val text: TextView = activity.findViewById(R.id.status_text)
        val name: TextView = activity.findViewById(R.id.status_name)
        val poster: View = activity.findViewById(R.id.status_poster)
        val reload: Button = activity.findViewById(R.id.status_reload)
        val back: Button = activity.findViewById(R.id.status_back)
    }

    private fun View.left() = IntArray(2).also(::getLocationInWindow)[0]
    private fun View.top() = IntArray(2).also(::getLocationInWindow)[1]
    private fun View.right() = left() + width
    private fun View.bottom() = top() + height

    /**
     * The page as the player leaves it for a file that is only part way down. [inbox] is whether the
     * build has a log inbox (Send to developer): given here, never taken from the build, so a CI run
     * without the address and a release run with it test the same page.
     */
    private fun open(tv: Boolean, name: String = fileName, fontScale: Float = 1f, text: String = message, withPoster: Boolean = true, rtl: Boolean = false, inbox: Boolean = false): Page {
        FormFactor.override(tv)
        RuntimeEnvironment.setFontScale(fontScale)
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        activity.setTheme(R.style.Theme_TMPlayer_Player)
        activity.setContentView(R.layout.activity_player)
        // The test window does not follow a qualifier on its own.
        if (rtl) {
            activity.window.decorView.layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val sendLogs = requireNotNull(PlayerErrorSheet.addSendLogs(activity.findViewById(R.id.status_open_with), inbox = if (inbox) "https://inbox.invalid/v1/report" else ""))
        activity.findViewById<View>(R.id.status_overlay).visibility = View.VISIBLE
        activity.findViewById<View>(R.id.status_icon).visibility = View.VISIBLE
        activity.findViewById<View>(R.id.status_spinner)?.visibility = View.GONE
        activity.findViewById<View>(R.id.status_progress).visibility = View.GONE
        activity.findViewById<View>(R.id.status_detail).visibility = View.GONE
        if (withPoster) {
            activity.findViewById<ImageView>(R.id.status_poster).apply {
                setImageDrawable(android.graphics.drawable.ColorDrawable(0xFF55606E.toInt()))
                visibility = View.VISIBLE
            }
        }
        activity.findViewById<TextView>(R.id.status_name).apply {
            this.text = name
            visibility = View.VISIBLE
        }
        activity.findViewById<TextView>(R.id.status_title).text = L.playerCantPlay
        activity.findViewById<TextView>(R.id.status_meta).apply {
            this.text = "Friends and family"
            visibility = View.VISIBLE
        }
        activity.findViewById<TextView>(R.id.status_text).text = text
        activity.findViewById<Button>(R.id.status_reload).apply {
            this.text = L.commonReload
            visibility = View.VISIBLE
            setBackgroundResource(R.drawable.bg_control_pill_primary)
            setTextColor(context.getColorStateList(R.color.player_primary_text))
        }
        activity.findViewById<Button>(R.id.status_back).apply {
            this.text = L.playerGoBack
            visibility = View.VISIBLE
        }
        sendLogs.shown = true
        idle()
        return Page(activity, sendLogs.logs, sendLogs.developer)
    }

    private fun draw(page: Page, file: String) {
        val root = page.activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val out = File("../build/device-test/review/$file").absoluteFile
        out.parentFile?.mkdirs()
        out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(out.length() > 0)
    }

    private fun assertClose(what: String, a: Int, b: Int, slack: Int = 2) =
        assertTrue("$what: $a against $b (within $slack px)", abs(a - b) <= slack)

    /** The rules every form factor keeps. */
    private fun assertOnePage(page: Page, twoColumns: Boolean, row: Boolean = false) {
        val density = page.activity.resources.displayMetrics.density
        val wide = page.column.width
        // The words and the buttons share one width.
        assertEquals("the title is as wide as the column", wide, page.title.width)
        assertEquals("the message is as wide as the column", wide, page.text.width)
        assertEquals("Reload and Go back are the same height", page.reload.height, page.back.height)
        if (row) {
            // A phone held sideways has no height for a column: one row of equal buttons.
            assertEquals("Reload, Go back and Save logs share a line", page.reload.top(), page.back.top())
            assertEquals(page.reload.top(), page.logs.top())
            assertEquals("equal buttons", page.reload.width, page.back.width)
            assertEquals("equal buttons", page.reload.width, page.logs.width)
            assertEquals("equal heights", page.reload.height, page.logs.height)
            val left = minOf(page.side.left(), page.column.left())
            val right = maxOf(page.side.right(), page.column.right())
            assertClose("left and right margins", left, page.overlay.width - right, 2)
            return
        }
        assertEquals("Reload is as wide as the column", wide, page.reload.width)
        // Go back and Save logs: one row of two equal halves, or two full rows; never a stray size.
        val together = page.back.top() == page.logs.top()
        if (together) {
            assertEquals("the pair is two equal halves", page.back.width, page.logs.width)
            assertEquals("the pair is the same height", page.back.height, page.logs.height)
            assertTrue("the pair fills the column", abs(page.back.width * 2 + 8 * density - wide) <= 2)
            assertTrue("Go back is above Reload's foot", page.back.top() > page.reload.bottom())
        } else {
            assertEquals("Go back is as wide as the column", wide, page.back.width)
            assertEquals("Save logs is as wide as the column", wide, page.logs.width)
            assertTrue("Save logs is under Go back", page.logs.top() >= page.back.bottom())
        }
        assertClose("one gap between the buttons", page.back.top() - page.reload.bottom(), (8 * density).toInt(), 2)
        // The icon's drawing, not its box, starts where the title starts.
        if (page.sheet.layoutDirection == View.LAYOUT_DIRECTION_RTL) {
            assertClose("the icon aligns with the title", page.icon.right() - (2 * density).toInt(), page.title.right(), 2)
        } else {
            assertClose("the icon aligns with the title", page.icon.left() + (2 * density).toInt(), page.title.left(), 2)
        }
        // No orphan: a last line is a fair share of the longest.
        val layout = page.text.layout
        if (layout.lineCount > 1) {
            val longest = (0 until layout.lineCount).maxOf { layout.getLineWidth(it) }
            assertTrue("the last line of the message is ${layout.getLineWidth(layout.lineCount - 1)} of $longest", layout.getLineWidth(layout.lineCount - 1) >= longest * 0.4f)
        }
        // The name: two lines at most, broken only after a separator or at the gap.
        val nameLayout = page.name.layout
        assertTrue("the file name is ${nameLayout.lineCount} lines", nameLayout.lineCount <= 2)
        val shown = nameLayout.text
        for (line in 0 until nameLayout.lineCount - 1) {
            val before = shown[nameLayout.getLineEnd(line) - 1]
            assertTrue("a line of the name ends in '$before', mid word", before in "_.-+ ​…")
        }
        if (twoColumns) {
            // The pair of blocks is centred: the margin to its left equals the margin to its right.
            val left = minOf(page.side.left(), page.column.left())
            val right = maxOf(page.side.right(), page.column.right())
            assertClose("left and right margins", left, page.overlay.width - right, 2)
            // And both are centred on the same line.
            val sideMid = (page.side.top() + page.side.bottom()) / 2
            val columnMid = (page.column.top() + page.column.bottom()) / 2
            assertClose("the blocks' centre lines", sideMid, columnMid, 2)
            // A television's picture is as wide as the words under it.
            if (page.poster.width == wide) assertEquals(wide, page.poster.width)
        } else {
            assertClose("the column is centred", page.column.left(), page.overlay.width - page.column.right(), 2)
        }
    }

    // ---- television -------------------------------------------------------------------------

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun television1080p() {
        val page = open(tv = true)
        assertEquals("the sheet's shape", StatusSheetShape.Shape.Tv, page.activity.findViewById<StatusSheet>(R.id.status_sheet).shape)
        assertOnePage(page, twoColumns = true)
        assertEquals("the picture is as wide as the words", page.column.width, page.poster.width)
        assertEquals("Go back and Save logs share a row", page.back.top(), page.logs.top())
        draw(page, "error-tv-1080p.png")
    }

    @Test
    @Config(sdk = [35], qualifiers = "w853dp-h480dp-land-television-night-xhdpi")
    fun television720p() {
        val page = open(tv = true)
        assertOnePage(page, twoColumns = true)
        draw(page, "error-tv-720p.png")
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun televisionLongName() {
        val page = open(tv = true, name = hugeName)
        assertOnePage(page, twoColumns = true)
        assertTrue("the middle is dropped", page.name.text.contains("…"))
        assertTrue("the end is kept", page.name.text.toString().replace("​", "").endsWith(".mkv"))
        draw(page, "error-tv-long-name.png")
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun televisionLargeFont() {
        for (scale in listOf(1.3f, 2f)) {
            val page = open(tv = true, fontScale = scale)
            assertOnePage(page, twoColumns = true)
            assertTrue("the buttons are on the screen", page.logs.bottom() <= page.overlay.height || page.activity.findViewById<View>(R.id.status_sheet).height > page.overlay.height)
            draw(page, "error-tv-font-${scale.toString().replace('.', '_')}.png")
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "ldrtl-w960dp-h540dp-land-television-night-xhdpi")
    fun televisionRightToLeft() {
        val page = open(tv = true, rtl = true)
        assertOnePage(page, twoColumns = true)
        // Mirrored: the picture is at the right, Go back right of Save logs.
        assertTrue("the picture is at the right: side ${page.side.left()} column ${page.column.left()} direction ${page.sheet.layoutDirection} config ${page.activity.resources.configuration.layoutDirection}", page.side.left() > page.column.left())
        assertTrue("Go back is right of Save logs", page.back.left() > page.logs.left())
        draw(page, "error-tv-rtl.png")
    }

    /**
     * The remote: Reload first, Down to the row (Go back), Right to Save logs, Left back, Up to
     * Reload; mirrored on a right to left screen.
     */
    private fun focusWalk(rtl: Boolean) {
        val page = open(tv = true, rtl = rtl)
        val actions = page.activity.findViewById<android.view.ViewGroup>(R.id.status_actions)
        for (i in 0 until actions.childCount) actions.getChildAt(i).isFocusableInTouchMode = true
        page.reload.requestFocus()
        idle(100)
        assertTrue("Reload starts focused", page.reload.isFocused)
        assertEquals("Down from Reload is Go back", page.back, page.reload.focusSearch(View.FOCUS_DOWN))
        val across = if (rtl) View.FOCUS_LEFT else View.FOCUS_RIGHT
        val across2 = if (rtl) View.FOCUS_RIGHT else View.FOCUS_LEFT
        assertEquals("the next in the row is Save logs", page.logs, page.back.focusSearch(across))
        assertEquals("and back to Go back", page.back, page.logs.focusSearch(across2))
        assertEquals("Up from Save logs is Reload", page.reload, page.logs.focusSearch(View.FOCUS_UP))
        assertEquals("Up from Go back is Reload", page.reload, page.back.focusSearch(View.FOCUS_UP))
        // The order of the column in the tree is the order of the walk.
        val order = (0 until actions.childCount).map(actions::getChildAt).filter { it.visibility == View.VISIBLE }
        assertTrue("Reload, Go back, Save logs", order.indexOf(page.reload) < order.indexOf(page.back) && order.indexOf(page.back) < order.indexOf(page.logs))
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun televisionFocusWalk() = focusWalk(rtl = false)

    @Test
    @Config(sdk = [35], qualifiers = "ldrtl-w960dp-h540dp-land-television-night-xhdpi")
    fun televisionFocusWalkRightToLeft() = focusWalk(rtl = true)

    /**
     * A build with a log inbox (every release): Send to developer is a button of its own, full width
     * under Go back and Save logs, which still share their row; the remote reaches it with Down from
     * either and goes back Up to Go back. It sat inside Save logs until 2026-12-10, which made that
     * two buttons tall, so the pair never formed in a release build.
     */
    private fun inboxOnTelevision(rtl: Boolean) {
        val page = open(tv = true, rtl = rtl, inbox = true)
        val developer = requireNotNull(page.developer)
        assertOnePage(page, twoColumns = true)
        val density = page.activity.resources.displayMetrics.density
        assertEquals("Go back and Save logs share a row", page.back.top(), page.logs.top())
        assertEquals("Save logs is one button tall", page.back.height, page.logs.height)
        assertEquals("Send to developer is as wide as the column", page.column.width, developer.width)
        assertEquals("and as tall as the others", page.reload.height, developer.height)
        assertClose("one gap under the pair", developer.top() - page.logs.bottom(), (8 * density).toInt(), 2)
        val actions = page.activity.findViewById<android.view.ViewGroup>(R.id.status_actions)
        for (i in 0 until actions.childCount) actions.getChildAt(i).isFocusableInTouchMode = true
        assertEquals("Down from Reload is Go back", page.back, page.reload.focusSearch(View.FOCUS_DOWN))
        assertEquals("the next in the row is Save logs", page.logs, page.back.focusSearch(if (rtl) View.FOCUS_LEFT else View.FOCUS_RIGHT))
        assertEquals("Down from Go back is Send to developer", developer, page.back.focusSearch(View.FOCUS_DOWN))
        assertEquals("Down from Save logs is Send to developer", developer, page.logs.focusSearch(View.FOCUS_DOWN))
        assertEquals("Up from Send to developer is Go back", page.back, developer.focusSearch(View.FOCUS_UP))
        draw(page, if (rtl) "error-tv-inbox-rtl.png" else "error-tv-inbox.png")
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun televisionWithInbox() = inboxOnTelevision(rtl = false)

    @Test
    @Config(sdk = [35], qualifiers = "ldrtl-w960dp-h540dp-land-television-night-xhdpi")
    fun televisionWithInboxRightToLeft() = inboxOnTelevision(rtl = true)

    // ---- phone and tablet -------------------------------------------------------------------

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun phoneUpright() {
        val page = open(tv = false)
        assertEquals(StatusSheetShape.Shape.Stacked, page.activity.findViewById<StatusSheet>(R.id.status_sheet).shape)
        assertOnePage(page, twoColumns = false)
        // The picture is over the words, centred on the same line.
        assertTrue("the picture is above the words", page.side.bottom() <= page.column.top())
        assertClose("the picture is centred", page.poster.left(), page.overlay.width - page.poster.right(), 2)
        draw(page, "error-phone.png")
    }

    @Test
    @Config(sdk = [35], qualifiers = "w891dp-h411dp-land-night-xhdpi")
    fun phoneSideways() {
        val page = open(tv = false)
        assertEquals(StatusSheetShape.Shape.SideBySide, page.activity.findViewById<StatusSheet>(R.id.status_sheet).shape)
        assertOnePage(page, twoColumns = true, row = true)
        draw(page, "error-phone-land.png")
    }

    /**
     * A sideways phone in a build with a log inbox: Send to developer is one more equal button of the
     * row, and no button is stretched to the height of two (Reload and Go back were, while Send to
     * developer stood inside Save logs).
     */
    @Test
    @Config(sdk = [35], qualifiers = "w891dp-h411dp-land-night-xhdpi")
    fun phoneSidewaysWithInbox() {
        val page = open(tv = false, inbox = true)
        val developer = requireNotNull(page.developer)
        assertOnePage(page, twoColumns = true, row = true)
        assertEquals("Reload is drawn as tall as it measured", page.reload.measuredHeight, page.reload.height)
        assertEquals("Save logs is one button tall", page.reload.height, page.logs.height)
        assertEquals("Send to developer too", page.reload.height, developer.height)
        assertEquals("and as wide as the others", page.reload.width, developer.width)
        draw(page, "error-phone-land-inbox.png")
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun phoneUprightWithInbox() {
        val page = open(tv = false, inbox = true)
        val developer = requireNotNull(page.developer)
        assertOnePage(page, twoColumns = false)
        assertEquals("Send to developer is as wide as the column", page.column.width, developer.width)
        assertEquals("and as tall as the others", page.reload.height, developer.height)
        assertTrue("under Save logs", developer.top() >= page.logs.bottom())
        draw(page, "error-phone-inbox.png")
    }

    @Test
    @Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun tablet() {
        val page = open(tv = false)
        assertOnePage(page, twoColumns = true, row = true)
        draw(page, "error-tablet.png")
    }

    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun phoneLargeFont() {
        for (scale in listOf(1.3f, 2f)) {
            val page = open(tv = false, fontScale = scale)
            assertOnePage(page, twoColumns = false)
            draw(page, "error-phone-font-${scale.toString().replace('.', '_')}.png")
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "ldrtl-w411dp-h891dp-port-night-xhdpi")
    fun phoneRightToLeft() {
        val page = open(tv = false, rtl = true)
        assertOnePage(page, twoColumns = false)
        draw(page, "error-phone-rtl.png")
    }

    /** A long translation: the two labels no longer fit side by side, so they stack at full width. */
    @Test
    @Config(sdk = [35], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun longLabelsStackInsteadOfClipping() {
        val page = open(tv = false)
        page.back.text = "Zurück zur vorherigen Auswahl der Videos in diesem Chat"
        idle()
        assertTrue("Go back is on one row of its own", page.back.top() != page.logs.top())
        assertEquals("and as wide as the column", page.column.width, page.back.width)
        assertTrue("its label is whole: ${page.back.lineCount} lines", page.back.layout.getEllipsisCount(page.back.lineCount - 1) == 0)
        draw(page, "error-phone-long-label.png")
    }

    @Test
    @Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun noPictureKeepsTheWordsCentred() {
        val page = open(tv = true, withPoster = false)
        page.activity.findViewById<TextView>(R.id.status_name).visibility = View.GONE
        idle()
        assertClose("the words are centred without a picture", page.column.left(), page.overlay.width - page.column.right(), 2)
    }
}
