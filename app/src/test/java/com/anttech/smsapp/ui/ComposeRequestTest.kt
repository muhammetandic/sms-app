package com.anttech.smsapp.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** The identity rule the one-shot navigation effect in SmsApp relies on. */
class ComposeRequestTest {

    @Test
    fun `identical text from two deliveries is two requests`() {
        val first = ComposeRequest("+15551234567", "same", requestToken = 1L)
        val second = ComposeRequest("+15551234567", "same", requestToken = 2L)

        assertNotEquals(first, second)
    }

    @Test
    fun `a restored delivery keeps its identity`() {
        val original = ComposeRequest("+15551234567", "same", requestToken = 7L)
        val restored = original.copy()

        assertEquals(original, restored)
    }
}
