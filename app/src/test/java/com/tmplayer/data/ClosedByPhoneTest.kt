package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ClosedByPhoneTest {

    @Test fun `only the phone's own endings, and only on Android 11 to 13`() {
        val phones = setOf(2, 3, 9, 10, 13, 14)
        for (reason in (0..18) + listOf(-1, Int.MAX_VALUE)) {
            for (sdk in listOf(29, 30, 33, 34)) {
                assertEquals("reason $reason, sdk $sdk", sdk in 30..33 && reason in phones, closedByPhone(reason, sdk))
            }
        }
    }
}
