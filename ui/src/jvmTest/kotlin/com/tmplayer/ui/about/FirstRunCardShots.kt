package com.tmplayer.ui.about

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.tmplayer.data.DeviceForm
import com.tmplayer.data.SupporterBilling
import com.tmplayer.data.SupporterStep
import com.tmplayer.i18n.Translator
import com.tmplayer.ui.nav.BackStack
import com.tmplayer.ui.nav.LocalBackStack
import com.tmplayer.ui.theme.FocusStyle
import com.tmplayer.ui.theme.LocalFocusStyle
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The full screen sponsor ask ([SponsorPage]: the first run's card and the reminder ladder's asks) per
 * form factor: a phone 393 dp wide in dark and light, at twice the font and right to left; a tablet;
 * a television 960 x 540 dp and 640 x 360 dp at 2x; a desktop 1280 window. The slider at its start, at
 * 0 ("Continue"), at the top, on Play, in dollars, and the list of ways. Each picture must have drawn
 * something; with WRITE_SHOTS=1 it is written to design/first-run/ and design/sponsor/ as a WebP at
 * quality 88 (docs/agents/screenshots.md), for the gallery pages there.
 */
class FirstRunCardShots {

    @After
    fun reset() {
        Motion.reduced = false
    }

    private val s = Translator.english()

    private class Form(
        val name: String,
        val widthDp: Int,
        val heightDp: Int,
        val density: Float,
        val form: DeviceForm,
        val dark: Boolean = true,
        val fontScale: Float = 1f,
        val rtl: Boolean = false,
    )

    private val forms = listOf(
        Form("phone-dark", 393, 851, 2f, DeviceForm.Phone),
        Form("phone-light", 393, 851, 2f, DeviceForm.Phone, dark = false),
        Form("phone-font2", 393, 851, 2f, DeviceForm.Phone, fontScale = 2f),
        Form("phone-rtl", 393, 851, 2f, DeviceForm.Phone, rtl = true),
        Form("tablet", 800, 1280, 1.5f, DeviceForm.Phone),
        Form("tv-1080p", 960, 540, 2f, DeviceForm.Tv),
        Form("tv-720p", 640, 360, 2f, DeviceForm.Tv),
        Form("desktop-1280", 1280, 800, 1f, DeviceForm.Desktop),
    )

    private val upi = SponsorWay.Upi(SponsorWays.rupees(s))
    private val play = SponsorWay.Play(
        SponsorWays.play(SupporterBilling.STEPS.mapIndexed { i, id -> SupporterStep(id, listOf("$0.99", "$1.99", "$2.99", "$5.99")[i]) }, s),
    )

    private val coffee = SponsorWay.Coffee(SponsorWays.dollars(s))

    /** The page's pictures: the slider at its start, at 0, at the top, on Play, in dollars, and the list of ways. */
    private enum class Page(val stem: String, val step: SponsorStep, val index: Int = -1) {
        Ask("page-ask", SponsorStep.Amount),
        AskZero("page-ask-zero", SponsorStep.Amount, index = 0),
        AskTop("page-ask-top", SponsorStep.Amount, index = 4),
        AskPlay("page-ask-play", SponsorStep.Amount),
        AskDollars("page-ask-dollars", SponsorStep.Amount),
        WaysUpi("page-ways-upi", SponsorStep.Ways, index = 1),
        WaysCoffee("page-ways-coffee", SponsorStep.Ways, index = 1),
    }

    @Test
    fun everyFormFactorDrawsTheFirstRunCard() {
        // Still pictures: the clay float would make every run differ.
        Motion.reduced = true
        for (form in forms) {
            for (page in Page.entries) {
                val image = render(form, page)
                val share = shareNotBackground(image)
                assertTrue("${form.name} ${page.name}: drew ${"%.3f".format(share)} of the picture", share > 0.02f)
                if (System.getenv("WRITE_SHOTS") == "1") {
                    val data = image.encodeToData(EncodedImageFormat.WEBP, 88) ?: error("WebP encoding failed")
                    // The first run's gallery and the sponsor gallery list the same page.
                    for (folder in listOf("first-run", "sponsor")) {
                        val out = File("../design/$folder/${page.stem}-${form.name}.webp")
                        out.parentFile.mkdirs()
                        out.writeBytes(data.bytes)
                    }
                }
            }
        }
    }

    private fun render(form: Form, page: Page): Image {
        val scene = ImageComposeScene((form.widthDp * form.density).toInt(), (form.heightDp * form.density).toInt(), Density(form.density, form.fontScale)) {
            TmMaterialTheme(dark = form.dark) {
                CompositionLocalProvider(
                    LocalFocusStyle provides if (form.form == DeviceForm.Tv) FocusStyle.tv(false) else FocusStyle.Standard,
                    LocalLayoutDirection provides if (form.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                    LocalBackStack provides BackStack(),
                ) {
                    val art = remember { clay("13-sponsor") }
                    SponsorPage(
                        way = when (page) {
                            Page.AskPlay -> play
                            Page.AskDollars, Page.WaysCoffee -> coffee
                            else -> upi
                        },
                        step = page.step,
                        onStep = {},
                        onSponsor = {},
                        onCoffee = {},
                        onContinue = {},
                        onBack = {},
                        index = page.index,
                        art = art,
                        form = form.form,
                    )
                }
            }
        }
        try {
            scene.render(0)
            return scene.render(1_000_000_000L)
        } finally {
            scene.close()
        }
    }

    /** A clay cut-out for the pictures only, when it is on disk (`design/clay/out/cutout/<name>.png`, or under CLAY_DIR). */
    private fun clay(name: String): Painter? {
        val dirs = listOfNotNull(System.getenv("CLAY_DIR"), "../design/clay/out/cutout")
        val file = dirs.map { File(it, "$name.png") }.firstOrNull { it.isFile } ?: return null
        return runCatching { BitmapPainter(Image.makeFromEncoded(file.readBytes()).toComposeImageBitmap()) }.getOrNull()
    }

    /** The share of the picture whose colour is not the background's (its top left corner). */
    private fun shareNotBackground(image: Image): Float {
        val bitmap = Bitmap.makeFromImage(image)
        val ground = bitmap.getColor(0, 0)
        var other = 0
        for (y in 0 until bitmap.height step 4) for (x in 0 until bitmap.width step 4) if (bitmap.getColor(x, y) != ground) other++
        val total = ((bitmap.height + 3) / 4) * ((bitmap.width + 3) / 4)
        bitmap.close()
        return other.toFloat() / total
    }
}
