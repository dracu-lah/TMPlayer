package com.tmplayer.desktop

import org.junit.Assume

/**
 * A picture generator (pictures for people: review, site, store) that asserts nothing beyond a
 * png size runs only with `-Pshots=true` (desktop/build.gradle.kts passes the property on). A
 * whole class of them is excluded there; a single test inside a class that also has real asserts
 * starts with this call and is reported as skipped.
 */
fun assumeShots() {
    Assume.assumeTrue("picture generator: run with -Pshots=true", System.getProperty("tmplayer.shots") == "true")
}
