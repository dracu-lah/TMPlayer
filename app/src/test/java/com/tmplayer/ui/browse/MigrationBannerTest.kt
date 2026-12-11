package com.tmplayer.ui.browse

import org.junit.Test
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

class MigrationBannerTest {
    @Test fun `the Play and F-Droid builds never draw the migration card`() {
        assertFalse(migrationBannerShown(touch = true, updateCheck = false))
        assertFalse(migrationBannerShown(touch = false, updateCheck = false))
    }

    @Test fun `the GitHub build keeps it on touch only`() {
        assertTrue(migrationBannerShown(touch = true, updateCheck = true))
        assertFalse(migrationBannerShown(touch = false, updateCheck = true))
    }
}
