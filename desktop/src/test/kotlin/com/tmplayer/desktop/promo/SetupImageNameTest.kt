package com.tmplayer.desktop.promo

import com.tmplayer.ui.onboarding.SetupChoice
import com.tmplayer.ui.onboarding.setupImageName
import org.junit.Assert.assertEquals
import org.junit.Test

class SetupImageNameTest {

    /** The setup reads these names; the specs in scripts/annotations and the classpath stay in step with them. */
    @Test
    fun `the setup picture for posters on, dark, is posters-on-dark`() {
        assertEquals("posters-on-dark.webp", setupImageName(SetupChoice.PostersOn, dark = true))
    }
}
