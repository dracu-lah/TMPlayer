package com.tmplayer.ui.browse

import com.tmplayer.i18n.L
import kotlinx.coroutines.TimeoutCancellationException
import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.SocketTimeoutException

class SearchErrorStatusTest {

    @Test
    fun `error classification distinguishes signed out, timeout, busy and other`() {
        assertEquals(SearchErrorKind.SignedOut, classifySearchError(RuntimeException("401 UNAUTHORIZED")))
        assertEquals(SearchErrorKind.SignedOut, classifySearchError(RuntimeException("SESSION_REVOKED")))
        assertEquals(SearchErrorKind.Timeout, classifySearchError(SocketTimeoutException("read timed out")))
        assertEquals(SearchErrorKind.Busy, classifySearchError(RuntimeException("FLOOD_WAIT_30")))
        assertEquals(SearchErrorKind.Other, classifySearchError(RuntimeException("unknown failure")))
    }

    @Test
    fun `a status code counts only where a code stands, never digits in a file's size or name`() {
        assertEquals(SearchErrorKind.SignedOut, classifySearchError(RuntimeException("[401] AUTH_KEY_UNREGISTERED")))
        assertEquals(SearchErrorKind.Busy, classifySearchError(RuntimeException("HTTP 429 Too Many Requests")))
        assertEquals(SearchErrorKind.Busy, classifySearchError(RuntimeException("error 429")))
        assertEquals(SearchErrorKind.Other, classifySearchError(RuntimeException("Could not read Night.Train.1401.mkv (429 MB)")))
        assertEquals(SearchErrorKind.Other, classifySearchError(RuntimeException("file of 4012 bytes, 401.5 MB free")))
    }

    @Test
    fun `searchStatus surfaces distinct messages for signed out, timeout, busy and too-short`() {
        assertEquals(L.searchErrorSignedOut, searchStatus(GlobalSearchState(error = "x", errorKind = SearchErrorKind.SignedOut)))
        assertEquals(L.searchErrorTimeout, searchStatus(GlobalSearchState(error = "x", errorKind = SearchErrorKind.Timeout)))
        assertEquals(L.searchErrorBusy, searchStatus(GlobalSearchState(error = "x", errorKind = SearchErrorKind.Busy)))
        assertEquals(L.searchKeepTyping, searchStatus(GlobalSearchState(tooShort = true)))
    }
}
