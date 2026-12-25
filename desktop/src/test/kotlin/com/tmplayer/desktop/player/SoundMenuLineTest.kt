package com.tmplayer.desktop.player

import com.tmplayer.i18n.L
import org.junit.Assert.assertEquals
import org.junit.Test

/** The sound menu with no track listed: "no audio tracks" only once the file is open. */
class SoundMenuLineTest {
    @Test
    fun loadingUntilTheFileIsOpen() {
        assertEquals(L.commonLoading, noSoundLine(opened = false, L))
        assertEquals(L.playerNoAudioTracks, noSoundLine(opened = true, L))
    }
}
