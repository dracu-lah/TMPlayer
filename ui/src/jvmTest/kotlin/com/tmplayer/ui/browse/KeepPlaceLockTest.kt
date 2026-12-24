package com.tmplayer.ui.browse

import com.tmplayer.data.SettingsStore
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class KeepPlaceLockTest {

    @get:Rule
    val dir = TemporaryFolder()

    @Test
    fun `a restored card stays hidden until the kids lock is read`() {
        val store = SettingsStore(SettingsStore.openDataStore(dir.root.resolve(SettingsStore.FILE_NAME)))
        val state = KeepPlaceCardState(store) {}
        state.keep = true
        assertFalse(state.visible)
        state.locked = false
        assertTrue(state.visible)
    }
}
