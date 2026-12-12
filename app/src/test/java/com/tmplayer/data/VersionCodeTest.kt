package com.tmplayer.data

import com.tmplayer.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * app/build.gradle.kts works the versionCode out of the version name itself, outside :core; it
 * must agree with [ReleaseVersion.androidCode], which the release workflow's script is checked
 * against (RL1).
 */
class VersionCodeTest {

    @Test
    fun `this build's versionCode is the release numbering's`() {
        val name = BuildConfig.VERSION_NAME
        val code = BuildConfig.VERSION_CODE
        if (name.endsWith("-dev")) {
            // A development build sits one above the newest tag, which may be a test version of
            // its own x.y.z: from that x.y.z's stage 0 up to, not including, its release.
            val floor = ReleaseVersion.androidCode(name)!!
            assertTrue("$name is $code", code in floor until floor + 99)
        } else {
            assertEquals(ReleaseVersion.androidCode(name), code)
        }
    }
}
