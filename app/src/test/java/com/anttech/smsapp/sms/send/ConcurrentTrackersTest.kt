package com.anttech.smsapp.sms.send

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/** The token has to survive a process restart, so it cannot be process-local. */
class ConcurrentTrackersTest {

    @Test
    fun `token is the persisted row id`() {
        val trackers = ConcurrentTrackers()

        assertEquals(42L, trackers.register(rowId = 42L, parts = 2))
        assertEquals(43L, trackers.register(rowId = 43L, parts = 1))
    }

    @Test
    fun `a new process registers the same row under the same token`() {
        val beforeRestart = ConcurrentTrackers()
        val afterRestart = ConcurrentTrackers()

        val token = beforeRestart.register(rowId = 7L, parts = 2)
        assertEquals(token, afterRestart.register(rowId = 7L, parts = 2))
        assertNotNull(afterRestart.trackerFor(token))
    }
}
