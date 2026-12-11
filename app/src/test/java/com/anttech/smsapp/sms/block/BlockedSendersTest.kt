package com.anttech.smsapp.sms.block

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.anttech.smsapp.data.local.SmsDatabase
import com.anttech.smsapp.testing.inlineInMemoryDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class BlockedSendersTest {

    private val context: Application get() = ApplicationProvider.getApplicationContext()
    private lateinit var database: SmsDatabase

    @Before
    fun setUp() {
        context.getSharedPreferences("sms_blocks", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        database = inlineInMemoryDatabase(context, SmsDatabase::class.java)
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun newBlocks(): BlockedSenders =
        BlockedSenders(
            database.blockedSenderDao(),
            CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            context,
        )

    @Test
    fun `starts with no blocked senders`() = runBlocking {
        val blocks = newBlocks()
        assertFalse(blocks.isBlocked("+15551234567"))
        assertTrue(blocks.blocks.value.isEmpty())
    }

    @Test
    fun `a blocked sender is reported across instances`() = runBlocking {
        newBlocks().add("+15551234567")

        assertTrue(newBlocks().isBlocked("+15551234567"))
    }

    @Test
    fun `formatting differences still match the same sender`() = runBlocking {
        newBlocks().add("+1 (555) 123 4567")

        assertTrue(newBlocks().isBlocked("+15551234567"))
    }

    @Test
    fun `removing a sender unblocks them`() = runBlocking {
        val blocks = newBlocks()
        blocks.add("+15551234567")
        blocks.remove("+15551234567")

        assertFalse(newBlocks().isBlocked("+15551234567"))
    }

    @Test
    fun `duplicate adds are no-ops and stored once`() = runBlocking {
        val blocks = newBlocks()
        assertTrue(blocks.add("+15551234567"))
        assertFalse(blocks.add("+15551234567"))

        assertEquals(setOf("+15551234567"), newBlocks().blocks.value)
    }

    @Test
    fun `empty addresses cannot be blocked`() = runBlocking {
        val blocks = newBlocks()
        assertFalse(blocks.add(""))
        assertFalse(blocks.add("   "))

        assertTrue(newBlocks().blocks.value.isEmpty())
    }

    @Test
    fun `alphanumeric sender ids are matched case-insensitively`() = runBlocking {
        val blocks = newBlocks()
        assertTrue(blocks.add("NOTIFY"))

        assertTrue(newBlocks().isBlocked("notify"))
    }

    @Test
    fun `a number is stored in canonical form, not as typed`() {
        newBlocks().add("+1 (555) 123 4567")

        // The stored entry is the canonical key, so the same sender cannot be
        // added twice under two spellings and a later match uses the number a
        // thread would group it as.
        assertEquals(setOf("+15551234567"), newBlocks().blocks.value)
    }

    @Test
    fun `an alphanumeric sender is stored lowercased`() {
        newBlocks().add("Notify")

        assertEquals(setOf("notify"), newBlocks().blocks.value)
    }

    @Test
    fun `legacy shared preferences are imported once`() = runBlocking {
        context.getSharedPreferences("sms_blocks", android.content.Context.MODE_PRIVATE)
            .edit().putStringSet("blocked_senders", setOf("+15551234567", "Notify")).commit()

        val blocks = newBlocks()

        assertTrue(blocks.isBlocked("+15551234567"))
        assertTrue(blocks.isBlocked("notify"))
        assertTrue(
            context.getSharedPreferences("sms_blocks", android.content.Context.MODE_PRIVATE)
                .getStringSet("blocked_senders", emptySet())!!.isEmpty(),
        )
    }

    @Test
    fun `the kept list carries the entered display address`() = runBlocking {
        val blocks = newBlocks()
        blocks.add("+1 (555) 123 4567")

        val stored = blocks.all.value
        assertEquals(1, stored.size)
        assertEquals("+15551234567", stored.first().addressKey)
        assertEquals("+1 (555) 123 4567", stored.first().displayAddress)
    }
}
