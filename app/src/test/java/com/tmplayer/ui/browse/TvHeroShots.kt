package com.tmplayer.ui.browse

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.BackdropArt
import com.tmplayer.ui.components.Cover
import com.tmplayer.ui.online.HeroLogoPicture
import com.tmplayer.ui.online.HeroLogoState
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TMPlayerTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * The television hero's pages of the design (design/tv-hero-2026-12-22) as the app draws them, with
 * the same invented names, art and logos, into its built/ folder. Only writes pictures (-Pshots=true).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvHeroShots {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
    }

    private val design = File("../design/tv-hero-2026-12-22").absoluteFile

    private class Page(
        val shot: String,
        val title: String,
        val art: String?,
        val logo: String?,
        val facts: HeroFacts,
        val desc: String,
        val rtl: Boolean = false,
        val play: String = "Play",
        val details: String = "Details",
    )

    private fun page(shot: String, title: String, art: String?, logo: String?, year: String?, genres: String, length: String?, rating: String?, desc: String) =
        Page(shot, title, art, logo, facts(year, genres.split(", ").filter { it.isNotEmpty() }, length, rating), desc)

    private val pages = listOf(
        page("tide", "Tidewater Clerks", "harbour", "tidewater", "2019", "Drama, Mystery", "2h 04m", "8.0", "Two night clerks at a harbour office notice that the same ferry has been signed in every evening for eleven years, and nobody has ever seen it leave."),
        page("marigold", "Marigold Engine", "market", "marigold", "2024", "Comedy, Music", "1h 48m", "7.1", "A street band rebuilds a steam organ out of parts from three broken scooters, one week before the largest night market of the year."),
        page("monsoon", "Velvet Monsoon", "salt", "monsoon", "2016", "Romance", "2h 31m", "7.4", "After a hard year in the city, a young photographer goes home to the salt flats and starts talking to an old weather man who answers with questions."),
        page("quiet", "The Quiet Cartographers of the North", "lantern", "quiet", "2021", "Adventure, History", "2h 12m", "8.6", "Three map makers winter in a hut that is on none of their maps."),
        page("comet", "Paper Comet", "faceleft", "comet", "2011", "Family", "1h 27m", "7.8", "A girl posts a letter to a comet and gets an answer with a stamp from a town that closed in 1961."),
        page("kite", "Kitewright", "kite", "kite", "2018", "Drama", "1h 55m", "7.2", "The last kite maker of a windy island takes on an apprentice who is afraid of heights."),
        page("lowres", "Harvest of Small Bells", "lowres", null, "2009", "Drama", "1h 41m", "6.4", "A village choir with only four singers left enters a contest meant for forty."),
        Page("show", "The Lamp Post Society", "dusk", null, facts("2023", listOf("Crime"), "24 min left", "8.3", "Series", 0.46f), "Neighbours who only ever meet during power cuts begin to compare what each of them has seen from the window.", play = "Resume S2 E4"),
        page("none", "Family trip evening walk", null, null, null, "", "12m", null, ""),
        page("long", "The Remarkably Patient and Occasionally Mistaken Travels of Two Lighthouse Inspectors and Their Goat", "harbour", null, "2014", "Comedy, Adventure", "1h 58m", "7.0", "An inspection that should take a week takes four years, and the goat keeps the only honest log book of the whole coast."),
        page("ml", "കടലാസ് തോണിക്കാരന്റെ മഴക്കാല കത്തുകൾ", "salt", null, "2022", "നാടകം", "2 മണി 18 മി", "8.1", "മഴക്കാലത്ത് പുഴ കടക്കാൻ കഴിയാത്ത ഒരു ഗ്രാമത്തിലേക്ക് കടലാസ് തോണികളിൽ കത്തുകൾ എത്തിക്കുന്ന ഒരാളുടെ കഥ."),
        page("hi", "काग़ज़ की नाव और ग्यारहवीं बारिश", "faceleft", null, "2015", "नाटक", "2 घं 9 मि", "7.5", "हर बरसात में एक लड़की नदी में काग़ज़ की नाव छोड़ती है, और ग्यारहवीं बारिश में पहली बार जवाब आता है।"),
        Page("ar", "حارس المنارة الورقية", "market", null, facts("2020", listOf("دراما", "مغامرة"), "ساعتان و5 د", "7.9"), "حارس عجوز يبني منارة من الورق كل شتاء، وتصل السفن إليها كل مرة رغم أن أحدا لا يعرف من أين يأتي ضوؤها.", rtl = true, play = "تشغيل", details = "التفاصيل"),
    )

    private fun picture(name: String): Bitmap = BitmapFactory.decodeFile(File(design, "art/$name.jpg").path)

    /** The logo and the box of its solid ink. */
    private fun logo(name: String): HeroLogoState {
        val bitmap = BitmapFactory.decodeFile(File(design, "logos/$name.png").path)
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h).also { bitmap.getPixels(it, 0, w, 0, 0, w, h) }
        var left = w
        var top = h
        var right = -1
        var bottom = -1
        for (y in 0 until h) for (x in 0 until w) if ((pixels[y * w + x] ushr 24) > 127) {
            left = minOf(left, x)
            right = maxOf(right, x)
            top = minOf(top, y)
            bottom = maxOf(bottom, y)
        }
        return HeroLogoState.Shown(HeroLogoPicture(bitmap.asImageBitmap(), left, top, right - left + 1, bottom - top + 1, dark = false, bright = false))
    }

    private var shown by mutableStateOf(0)

    @Test
    fun `draw the design's pages`() {
        FormFactor.override(true)
        Motion.reduced = true
        val nav = TouchNav(
            account = null, favoriteCount = 0, downloadCount = 0, updateVersion = null,
            onHome = {}, onChats = {}, onSearch = {}, onSettings = {},
            onFavourites = {}, onDownloads = {}, onHistory = {}, onUpdate = {},
        )
        rule.setContent {
            val page = pages[shown]
            CompositionLocalProvider(LocalLayoutDirection provides if (page.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                TMPlayerTheme {
                    key(page.shot) {
                        val art = remember { BackdropArt(picture = page.art?.let { picture(it).asImageBitmap() }) }
                        val logo = remember { page.logo?.let { logo(it) } ?: HeroLogoState.Name }
                        val ground = remember { mutableStateOf(Color.Black) }
                        val hero = TV_BAR_HEIGHT + tvFeaturedHeight(540.dp)
                        Box(Modifier.fillMaxSize().background(Tone.background)) {
                            TvHeroPicture(art, Cover(page.title, null, 1), ground, topFade = true, Modifier.fillMaxWidth().height(hero))
                            HeroBoard(page.title, logo, page.facts, page.desc, hero, play = page.play, details = page.details)
                            TvTopBar(
                                nav = nav, current = TvBarTab.Home, inProfile = false, searchOpen = false,
                                onHome = {}, onChats = {}, onSearch = {}, onRefresh = null,
                                currentFocus = FocusRequester(), contentFocus = FocusRequester(), overArt = true,
                            )
                        }
                    }
                }
            }
        }
        for (i in pages.indices) {
            shown = i
            rule.waitForIdle()
            Thread.sleep(300)
            rule.waitForIdle()
            save("${pages[i].shot}.png")
        }
    }

    private fun save(name: String) {
        val root = rule.activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val file = File(design, "built/$name")
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(file.length() > 0)
    }
}
