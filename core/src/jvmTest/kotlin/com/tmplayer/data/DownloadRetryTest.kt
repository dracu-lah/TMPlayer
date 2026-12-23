package com.tmplayer.data

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadRetryTest {
    private fun retry() = DownloadRetry(TransientRetry(random = { 0.5 }))

    @Test fun `request aborted is asked again five times`() {
        val r = retry()
        repeat(5) { assertNotNull(r.nextWaitMs(500, "Request aborted", 10)) }
        assertNull(r.nextWaitMs(500, "Request aborted", 10))
    }

    @Test fun `bytes since the last failure start the count again`() {
        val r = retry()
        repeat(5) { r.nextWaitMs(500, "Request aborted", 10) }
        assertNotNull(r.nextWaitMs(500, "Request aborted", 11))
    }

    @Test fun `a verdict or a full drive fails at once`() {
        assertNull(retry().nextWaitMs(400, "Message not found", 0))
        assertNull(retry().nextWaitMs(406, "something unmapped", 0))
        assertNull(retry().nextWaitMs(0, "No space left on device", 0))
        assertNull(retry().nextWaitMs(429, "Too Many Requests: retry after 4000", 0))
    }

    @Test fun `a short flood wait is waited out`() = assertNotNull(retry().nextWaitMs(429, "Too Many Requests: retry after 5", 0)).let {}
}
