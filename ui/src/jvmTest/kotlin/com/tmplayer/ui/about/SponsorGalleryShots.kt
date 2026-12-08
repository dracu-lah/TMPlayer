package com.tmplayer.ui.about

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.DeviceForm
import com.tmplayer.data.SponsorPrompt
import com.tmplayer.data.SupporterBilling
import com.tmplayer.data.SupporterStep
import com.tmplayer.i18n.Translator
import com.tmplayer.ui.theme.FocusStyle
import com.tmplayer.ui.theme.LocalFocusStyle
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The sponsor parts drawn per form factor, as the previews of this module are (no @Preview here:
 * the pictures are rendered by tests). A phone 393 dp wide in dark and light, at twice the font and
 * right to left; a tablet's 800 dp dialog; a television 960 x 540 dp at 2x; a desktop 1280 window.
 * Each picture must have drawn something; with WRITE_SHOTS=1 it is written to design/sponsor/ as
 * a WebP at quality 88 (docs/agents/screenshots.md), for the gallery page there.
 */
class SponsorGalleryShots {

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
        Form("phone-dark", 393, 1500, 2f, DeviceForm.Phone),
        Form("phone-light", 393, 1500, 2f, DeviceForm.Phone, dark = false),
        Form("phone-font2", 393, 2300, 2f, DeviceForm.Phone, fontScale = 2f),
        Form("phone-rtl", 393, 1500, 2f, DeviceForm.Phone, rtl = true),
        Form("tablet", 800, 760, 2f, DeviceForm.Desktop),
        Form("tv-1080p", 960, 540, 2f, DeviceForm.Tv),
        Form("desktop-1280", 1280, 800, 1f, DeviceForm.Desktop),
    )

    private enum class Page { Upi, Play, Coffee, Thanks, Cards, Scan }

    @Test
    fun everyFormFactorDrawsTheSponsorParts() {
        // Still pictures: the clay float would make every run differ.
        Motion.reduced = true
        for (form in forms) {
            for (page in Page.entries) {
                if (form.form == DeviceForm.Tv && page == Page.Coffee) continue
                // The code for a phone is a television's and a computer's only (S4a, S4c).
                if (page == Page.Scan && form.form == DeviceForm.Phone) continue
                val image = render(form, page)
                val share = shareNotBackground(image)
                assertTrue("${form.name} ${page.name}: drew ${"%.3f".format(share)} of the picture", share > 0.02f)
                if (System.getenv("WRITE_SHOTS") == "1") {
                    val out = File("../design/sponsor/${page.name.lowercase()}-${form.name}.webp")
                    out.parentFile.mkdirs()
                    val data = image.encodeToData(EncodedImageFormat.WEBP, 88) ?: error("WebP encoding failed")
                    out.writeBytes(data.bytes)
                }
            }
        }
    }

    private fun render(form: Form, page: Page): Image {
        val w = (form.widthDp * form.density).toInt()
        val h = (form.heightDp * form.density).toInt()
        val scene = ImageComposeScene(w, h, Density(form.density, form.fontScale)) {
            TmMaterialTheme(dark = form.dark) {
                CompositionLocalProvider(
                    LocalFocusStyle provides if (form.form == DeviceForm.Tv) FocusStyle.tv(false) else FocusStyle.Standard,
                    LocalLayoutDirection provides if (form.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                ) {
                    Box(Modifier.fillMaxSize().background(Tone.background), contentAlignment = Alignment.Center) {
                        SponsorFrame(form.form, narrow = page == Page.Thanks || page == Page.Cards || page == Page.Scan) {
                            Content(page, form.form, desktopArt = form.name == "desktop-1280")
                        }
                    }
                }
            }
        }
        try {
            scene.render(0)
            // The code is drawn off the main thread: let it land before the picture is taken.
            if (page == Page.Scan) Thread.sleep(QR_WAIT_MS)
            return scene.render(1_000_000_000L)
        } finally {
            scene.close()
        }
    }

    /**
     * [desktopArt]: the desktop's own classpath pictures at 1x or 2x (ClayPictures), as the app
     * draws them; the other forms read the cut-outs from design/clay.
     */
    @Composable
    private fun Content(page: Page, form: DeviceForm, desktopArt: Boolean) {
        val sponsor = if (desktopArt) clayPainter(ClayPicture.Sponsor) else remember { clay("13-sponsor") }
        val thanks = if (desktopArt) clayPainter(ClayPicture.Thanks) else remember { clay("15-thanks") }
        val medal = if (desktopArt) clayPainter(ClayPicture.Medal) else remember { clay("16-medal") }
        when (page) {
            Page.Upi -> SponsorSheet(SponsorWay.Upi(SponsorWays.rupees(s)), {}, {}, {}, {}, {}, art = sponsor, form = form)
            Page.Play -> SponsorSheet(
                SponsorWay.Play(SponsorWays.play(SupporterBilling.STEPS.mapIndexed { i, id -> SupporterStep(id, listOf("$0.99", "$1.99", "$2.99", "$5.99")[i]) }, s)),
                {}, {}, {}, {}, {}, snoozeStep = 1, art = sponsor, form = form,
            )
            Page.Coffee -> SponsorSheet(SponsorWay.Coffee, {}, {}, null, null, {}, art = sponsor, form = form)
            Page.Thanks -> SponsorThanks(
                SponsorThanksStep.Thanks, s.supportMedalSince("7 Dec 2026"), {}, {}, {}, {}, {},
                art = thanks, medalArt = medal, form = form,
            )
            Page.Cards -> Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                SponsorCard(s.supportPlaceCard, {}, {}, art = sponsor, form = form)
                SponsorCard(s.supportPlaceEmpty, {}, null, quiet = true, form = form)
                SponsorEndCard({}, {}, art = sponsor, form = form)
            }
            Page.Scan -> SponsorScanContent(
                SponsorPrompt.upiLink(About.UPI_LINK, 99), "₹99", {}, {},
                onCopy = if (form == DeviceForm.Desktop) ({ true }) else null, form = form,
            )
        }
    }

    /**
     * A clay cut-out for the pictures only, when it is on disk (`design/clay/out/cutout/<name>.png`,
     * or under CLAY_DIR); without it the parts draw their stand-in (the heart).
     */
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
        var all = 0
        for (y in 0 until bitmap.height step 4) for (x in 0 until bitmap.width step 4) {
            all++
            if (bitmap.getColor(x, y) != ground) other++
        }
        return if (all == 0) 0f else other.toFloat() / all
    }

    private companion object {
        const val QR_WAIT_MS = 400L
    }
}
