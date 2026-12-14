package com.tmplayer.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.platform.Font
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSBundle
import platform.Foundation.NSData
import platform.Foundation.dataWithContentsOfFile
import platform.posix.memcpy

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toByteArray(): ByteArray {
    val out = ByteArray(length.toInt())
    if (out.isNotEmpty()) out.usePinned { memcpy(it.addressOf(0), bytes, length) }
    return out
}

private object Display {
    /** Read once off the app bundle (`assets/fonts`, copied from :app's assets); a missing file leaves the system face. */
    val family: FontFamily by lazy {
        val fonts = DisplayFonts.WEIGHTS.mapNotNull { weight ->
            val name = DisplayFonts.file(weight).removeSuffix(".ttf")
            NSBundle.mainBundle.pathForResource(name, "ttf", "assets/fonts")
                ?.let { NSData.dataWithContentsOfFile(it) }
                ?.let { Font("Manrope-${weight.weight}", it.toByteArray(), weight) }
        }
        if (fonts.isEmpty()) FontFamily.Default else FontFamily(fonts)
    }
}

/** Manrope from the app bundle. */
@Composable
fun displayFamily(): FontFamily = Display.family
