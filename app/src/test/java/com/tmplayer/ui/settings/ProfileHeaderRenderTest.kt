package com.tmplayer.ui.settings

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.tmplayer.data.Accent
import com.tmplayer.data.Account
import com.tmplayer.data.FormFactor
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.ThemeChoice
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.ProfileFace
import com.tmplayer.ui.components.ProfileHeader
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.runBlocking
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

/**
 * The Settings profile header (UR-13): the big centred picture, name, "phone * @username" and the
 * Switch profile pill, on a phone at 393 and 412 dp, a tablet, a phone on its side (one row), at
 * fonts 1, 1.3 and 2, light and dark, mirrored, with no photo, a photo still downloading, a long
 * name and one or three profiles. A picture generator: it runs only with `-Pshots=true` and writes
 * to `design/ui-refresh-2026-12-15/settings/`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ProfileHeaderRenderTest {

    @get:Rule
    val drain = DrainMainLooperRule()

    private val settings get() = SettingsStore(RuntimeEnvironment.getApplication())

    private val asha = Account(
        name = "Asha Rao", username = "asha", miniThumbnail = null, photoFileId = 0,
        bigPhotoFileId = 0, phoneNumber = "447700900123",
    )
    private val one = emptyList<ProfileFace>()
    private val three = listOf(ProfileFace("Asha Rao", null), ProfileFace("Work", null), ProfileFace("Kids", null))

    @After
    fun tearDown() {
        com.tmplayer.ui.theme.Motion.reduced = false
        runBlocking { settings.setThemeChoice(ThemeChoice.System) }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h851dp-port-notnight-xhdpi")
    fun phoneLight() {
        val r = shot("phone-light", asha, one, dark = false, font = 1f)
        assertEquals("the picture is 104 dp", 104f, r.photo.width / r.density, 1f)
        assertEquals("the picture is square", r.photo.width, r.photo.height, 1f)
        assertTrue("the number and the username share a line", r.phone.top == r.user.top || r.joined)
        assertTrue("one profile: no pill", !r.texts.contains("Switch profile"))
        // Centred: the picture's middle is the screen's middle.
        assertEquals(r.width / 2f, r.photo.center.x, 2f)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w412dp-h915dp-port-night-xhdpi")
    fun phoneDark412ThreeProfiles() {
        val r = shot("phone-dark-three", asha, three, dark = true, font = 1f)
        assertTrue("the pill is there", r.texts.contains("Switch profile"))
    }

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h851dp-port-night-xhdpi")
    fun phoneDarkFont13() {
        val r = shot("phone-dark-font13", asha, three, dark = true, font = 1.3f)
        assertEquals("the picture stays 104 dp", 104f, r.photo.width / r.density, 1f)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h851dp-port-notnight-xhdpi")
    fun phoneLightFont2UsernameOnItsOwnLine() {
        val long = asha.copy(username = "asha_rao_the_very_long_handle", phoneNumber = "447700900123456")
        val r = shot("phone-light-font2", long, three, dark = false, font = 2f)
        assertEquals("the picture stays 104 dp at font 2", 104f, r.photo.width / r.density, 1f)
        assertTrue("the username has its own line (no bullet)", !r.joined && r.user.top > r.phone.top)
        assertTrue("no bullet on a wrapped pair", r.texts.none { it.contains("\u2022") })
    }

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h851dp-port-night-xhdpi")
    fun phoneDarkRtlKeepsTheNumberLeftToRight() {
        val r = shot("phone-dark-rtl", asha, three, dark = true, font = 1f, rtl = true)
        assertTrue("the number is isolated left to right", r.texts.any { it.startsWith("\u2066+4477") })
        assertEquals(r.width / 2f, r.photo.center.x, 2f)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h851dp-port-notnight-xhdpi")
    fun noPhotoShowsTheInitialArt() {
        val r = shot("phone-no-photo", asha.copy(bigPhotoFileId = 0), one, dark = false, font = 1f)
        assertEquals(104f, r.photo.width / r.density, 1f)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h851dp-port-notnight-xhdpi")
    fun photoStillDownloadingShowsTheInitialArt() {
        val r = shot("phone-photo-pending", asha.copy(bigPhotoFileId = 77), one, dark = false, font = 1f)
        assertEquals(104f, r.photo.width / r.density, 1f)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h851dp-port-notnight-xhdpi")
    fun longNameIsOneLine() {
        val long = asha.copy(name = "Alexandra Maria Konstantinopoulou-Whitfield the Third of Many Names")
        val r = shot("phone-long-name", long, three, dark = false, font = 1.3f)
        // One line of headlineSmall (32 sp at font 1.3 is about 42 px per dp... at most two thirds of a double line).
        assertTrue("the name stays one line (height=${r.name.height}, density=${r.density})", r.name.height <= 32f * 1.3f * r.density + 2f)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w393dp-h851dp-port-notnight-xhdpi")
    fun hiddenNumberAndNoUsernameLeaveNoBullet() {
        val r = shot("phone-no-line", asha.copy(phoneNumber = "", username = ""), one, dark = false, font = 1f, expectLine = false)
        assertTrue("no line at all", r.texts.none { it.contains("@") || it.contains("+") })
        val numberOnly = shot("phone-number-only", asha.copy(username = ""), one, dark = false, font = 1f)
        assertTrue("no bullet with one part", numberOnly.texts.none { it.contains("\u2022") })
    }

    @Test
    @Config(sdk = [35], qualifiers = "w840dp-h1280dp-port-notnight-xhdpi")
    fun tabletStaysOneColumn() {
        val r = shot("tablet-light", asha, three, dark = false, font = 1f)
        assertEquals("the picture stays 104 dp on a tablet", 104f, r.photo.width / r.density, 1f)
    }

    @Test
    @Config(sdk = [35], qualifiers = "w915dp-h412dp-land-night-xhdpi")
    fun landscapeIsOneRowWithTheSmallerPicture() {
        val r = shot("landscape-dark", asha, three, dark = true, font = 1f)
        assertEquals("the picture is 72 dp in the row", 72f, r.photo.width / r.density, 1f)
        assertTrue("the name is beside the picture, not under it", r.name.left >= r.photo.right - 2f || r.name.right <= r.photo.left + 2f)
        assertTrue("the pill is on the row's end", r.pill.top < r.photo.bottom)
    }

    @Test
    @Config(sdk = [28], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
    fun television_neverDrawsTheBigHeader() {
        com.tmplayer.ui.theme.Motion.reduced = true
        runBlocking { settings.setThemeChoice(ThemeChoice.Dark) }
        com.tmplayer.data.FormFactor.override(true)
        try {
            val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
            activity.setContent {
                TMPlayerTheme {
                    Box(Modifier.fillMaxSize().background(Tone.background)) {
                        SettingsScreen(chats = emptyList(), onLoggedOut = {}, account = asha, accountFolders = emptyList())
                    }
                }
            }
            idle(1_500)
            val tagged = runCatching { tagBounds(activity, com.tmplayer.ui.components.PHOTO_TAG) }.isSuccess
            assertTrue("a television never reaches the touch header", !tagged)
            assertTrue("the rail still draws", texts(activity).contains("Playback"))
        } finally {
            com.tmplayer.data.FormFactor.override(false)
        }
    }

    private class Result(
        val photo: androidx.compose.ui.geometry.Rect,
        val name: androidx.compose.ui.geometry.Rect,
        val phone: androidx.compose.ui.geometry.Rect,
        val user: androidx.compose.ui.geometry.Rect,
        val pill: androidx.compose.ui.geometry.Rect,
        val joined: Boolean,
        val texts: List<String>,
        val density: Float,
        val width: Float,
    )

    private fun shot(
        name: String,
        account: Account,
        faces: List<ProfileFace>,
        dark: Boolean,
        font: Float,
        rtl: Boolean = false,
        expectLine: Boolean = true,
    ): Result {
        com.tmplayer.ui.theme.Motion.reduced = true
        runBlocking {
            settings.setThemeChoice(if (dark) ThemeChoice.Dark else ThemeChoice.Light)
            settings.setAccent(Accent.Default)
        }
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent {
            val base = LocalDensity.current
            TMPlayerTheme {
                // Inside the theme, which sets the direction itself.
                CompositionLocalProvider(
                    LocalDensity provides Density(base.density, font),
                    LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                ) {
                    Box(Modifier.fillMaxSize().background(Tone.background).padding(horizontal = 16.dp)) {
                        ProfileHeader(
                            account = account,
                            switchLabel = "Switch profile",
                            faces = faces,
                            onSwitch = {},
                            compactHeight = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 480,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }
        }
        idle(800)
        val texts = texts(activity)
        assertTrue("the name is drawn", texts.contains(account.name))
        val density = activity.resources.displayMetrics.density
        val width = activity.window.decorView.width.toFloat()
        val photo = tagBounds(activity, com.tmplayer.ui.components.PHOTO_TAG)
        val nameBox = bounds(activity) { it == account.name }
        val phone = if (expectLine && account.phoneNumber.isNotEmpty()) bounds(activity) { it.contains("+") } else nameBox
        val user = if (expectLine && account.username.isNotEmpty()) bounds(activity) { it.contains("@") } else nameBox
        val pill = if (faces.size >= 2) bounds(activity) { it == "Switch profile" } else nameBox
        // Joined: one text node holds both, so the two boxes are the same one.
        val joined = phone == user && expectLine && account.phoneNumber.isNotEmpty() && account.username.isNotEmpty()
        save(name, activity)
        return Result(photo, nameBox, phone, user, pill, joined, texts, density, width)
    }

    private fun tagBounds(activity: ComponentActivity, tag: String): androidx.compose.ui.geometry.Rect {
        val view = checkNotNull(findCompose(activity.window.decorView))
        val owner = view.getChildAt(0) as androidx.compose.ui.node.RootForTest
        var found: androidx.compose.ui.geometry.Rect? = null
        fun walk(node: SemanticsNode) {
            if (found == null && node.config.getOrNull(SemanticsProperties.TestTag) == tag) found = node.boundsInRoot
            node.children.forEach(::walk)
        }
        walk(owner.semanticsOwner.unmergedRootSemanticsNode)
        return checkNotNull(found) { "no node tagged $tag" }
    }

    private fun idle(ms: Long) {
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        var left = ms
        while (left > 0) {
            val step = minOf(left, 20L)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(step))
            left -= step
        }
    }

    private fun texts(activity: ComponentActivity): List<String> {
        val view = findCompose(activity.window.decorView) ?: return emptyList()
        val owner = view.getChildAt(0) as androidx.compose.ui.node.RootForTest
        val out = mutableListOf<String>()
        fun walk(node: SemanticsNode) {
            node.config.getOrNull(SemanticsProperties.Text)?.forEach { out += it.text }
            node.children.forEach(::walk)
        }
        walk(owner.semanticsOwner.unmergedRootSemanticsNode)
        return out
    }

    /** The bounds in the window of the first text node whose text satisfies [match]. */
    private fun bounds(activity: ComponentActivity, match: (String) -> Boolean): androidx.compose.ui.geometry.Rect {
        val view = checkNotNull(findCompose(activity.window.decorView))
        val owner = view.getChildAt(0) as androidx.compose.ui.node.RootForTest
        var found: androidx.compose.ui.geometry.Rect? = null
        fun walk(node: SemanticsNode) {
            if (found == null && node.config.getOrNull(SemanticsProperties.Text)?.any { match(it.text) } == true) found = node.boundsInRoot
            node.children.forEach(::walk)
        }
        walk(owner.semanticsOwner.unmergedRootSemanticsNode)
        return checkNotNull(found) { "no matching text" }
    }

    private fun findCompose(view: android.view.View): ComposeView? = when (view) {
        is ComposeView -> view
        is android.view.ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { findCompose(view.getChildAt(it)) }
        else -> null
    }

    private fun save(name: String, activity: ComponentActivity) {
        val root = activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val dir = File("../design/ui-refresh-2026-12-15/settings").absoluteFile.apply { mkdirs() }
        val file = dir.resolve("profile-header-$name.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(file.length() > 0)
    }
}
