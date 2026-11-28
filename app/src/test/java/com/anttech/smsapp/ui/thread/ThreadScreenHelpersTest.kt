package com.anttech.smsapp.ui.thread

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The two one-way gates in [ThreadRoute] and [MessageList] that keep user text and scroll position. */
class ThreadScreenHelpersTest {

    @Test
    fun `the first null from room is not a stored draft`() {
        assertFalse(shouldSeedDraft(persistedDraft = null, seeded = false, touched = false))
    }

    @Test
    fun `a stored draft seeds the field once`() {
        assertTrue(shouldSeedDraft(persistedDraft = "hi", seeded = false, touched = false))
        assertFalse(shouldSeedDraft(persistedDraft = "hi", seeded = true, touched = false))
    }

    @Test
    fun `a keystroke wins over a late draft echo`() {
        assertFalse(shouldSeedDraft(persistedDraft = "old", seeded = false, touched = true))
    }

    @Test
    fun `a reader at the bottom follows new messages`() {
        assertTrue(shouldFollowNewMessages(previousRowsSize = 19, lastVisibleIndex = 19))
        assertTrue(shouldFollowNewMessages(previousRowsSize = 19, lastVisibleIndex = 18))
    }

    @Test
    fun `a reader in history is left alone`() {
        assertFalse(shouldFollowNewMessages(previousRowsSize = 19, lastVisibleIndex = 4))
    }
}
