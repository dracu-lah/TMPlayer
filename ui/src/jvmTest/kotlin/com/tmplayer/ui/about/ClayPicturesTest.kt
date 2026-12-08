package com.tmplayer.ui.about

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The desktop's clay cut-outs (S6): every picture is on the classpath at 1x and 2x of the widest
 * size the desktop draws it, decodes, and a missing name gives null (the parts draw their heart).
 */
class ClayPicturesTest {

    @Test
    fun everyPictureIsThereAtOneAndTwoTimesItsSize() {
        for (picture in ClayPicture.entries) {
            for (twice in listOf(false, true)) {
                val name = clayFileName(picture, twice)
                val image = loadClay(name)
                assertNotNull("clay/$name", image)
                image ?: continue
                val want = if (twice) picture.dp * 2 else picture.dp
                assertEquals("clay/$name width", want, image.width)
                assertEquals("clay/$name height", want, image.height)
            }
        }
    }

    @Test
    fun aMissingPictureIsNullNotACrash() {
        assertNull(loadClay("nothing-here.png"))
    }
}
