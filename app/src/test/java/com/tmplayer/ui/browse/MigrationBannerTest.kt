package com.tmplayer.ui.browse

import org.junit.Test
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals

class MigrationBannerTest {
    @Test fun `the Play and F-Droid builds never draw the migration card`() {
        assertFalse(migrationBannerShown(touch = true, updateCheck = false))
        assertFalse(migrationBannerShown(touch = false, updateCheck = false))
    }

    @Test fun `the GitHub build draws it on touch only, while the switch is on`() {
        assertEquals(SHOW_ORG_MIGRATION_BANNER, migrationBannerShown(touch = true, updateCheck = true))
        assertFalse(migrationBannerShown(touch = false, updateCheck = true))
    }

    @Test fun `the move to org tmplayer is off for GitHub users for now (user, 2026-12-12)`() {
        assertFalse(SHOW_ORG_MIGRATION_BANNER)
    }
}
