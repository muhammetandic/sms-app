package com.anttech.smsapp.sms.receive

import androidx.test.core.app.ApplicationProvider
import com.anttech.smsapp.data.DataGraph
import com.anttech.smsapp.data.MessageRepository
import com.anttech.smsapp.data.local.SmsDatabase
import com.anttech.smsapp.sms.block.BlockedSenders
import com.anttech.smsapp.testing.RecordingTelephonyMessageWriter
import com.anttech.smsapp.testing.inlineInMemoryDatabase
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The receive path end to end: store locally, then write the same message into
 * the provider inbox. The second half is the default-SMS-app contract - a
 * message that only exists in Room is invisible to every other reader of the
 * device's messages.
 */
@RunWith(RobolectricTestRunner::class)
class SmsReceiveWorkerTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    private lateinit var database: SmsDatabase
    private lateinit var repository: MessageRepository
    // Conversation state, split out of the message store and shared by the
    // surfaces that work in whole conversations.
    private val conversations get() = repository.conversations
    private lateinit var writer: RecordingTelephonyMessageWriter
    private lateinit var blockedSenders: BlockedSenders

    @Before
    fun setUp() {
        context.getSharedPreferences("sms_blocks", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        database = inlineInMemoryDatabase(context, SmsDatabase::class.java)
        writer = RecordingTelephonyMessageWriter()
        blockedSenders = BlockedSenders(
            database.blockedSenderDao(),
            CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            context,
        )
        repository = MessageRepository(
            database.conversationDao(),
            database.messageDao(),
            database.draftDao(),
            writer,
            database,
            blockedSenders,
        )
        DataGraph.overrideForTest(context, repository, blockedSenders)
    }

    @After
    fun tearDown() {
        DataGraph.overrideForTest(context, null)
        database.close()
    }

    @Test
    fun `an incoming sms is stored locally and written to the provider inbox`() {
        val message = SmsPart(originatingAddress = "+15551234567", messageBody = "hello", timestampMillis = 1L)

        awaitReceive(listOf(message))

        val expected = InboundMessage("+15551234567", "hello", 1L, parts = 1)
        assertEquals(listOf(expected), writer.insertedInbound)

        val stored = runBlocking {
            repository.observeMessages(conversations.observeConversations().first().single().id).first().single()
        }
        assertEquals(100L, stored.providerId)
        assertEquals("hello", stored.body)
    }

    @Test
    fun `a duplicate part is not written to the provider twice`() {
        val message = SmsPart(originatingAddress = "+15551234567", messageBody = "hello", timestampMillis = 1L)

        awaitReceive(listOf(message))
        awaitReceive(listOf(message))

        assertEquals(1, writer.insertedInbound.size)
    }

    @Test
    fun `a corrupt queue file is dropped instead of blocking later batches`() {
        val directory = File(context.filesDir, "sms-incoming").apply { mkdirs() }
        val file = File(directory, "corrupt.sms").apply {
            // A count of three with only one address byte: no amount of retrying
            // will turn this into a valid batch.
            writeBytes(byteArrayOf(0, 0, 0, 3, 1))
        }
        val result = kotlinx.coroutines.runBlocking { SmsReceiveWork.processFile(context, file.name) }

        assertTrue(result is androidx.work.ListenableWorker.Result.Failure)
        assertTrue("the poisoned file must not stay in the queue", !file.exists())
    }

    @Test
    fun `manual spam keeps future messages from the same sender out of the inbox after deletion`() {
        val address = "+15551234567"
        val conversationId = runBlocking {
            repository.recordInbound(InboundMessage(address, "first", 1L, 1), 1)
            conversations.conversationIdFor(address)!!
        }
        runBlocking { conversations.setConversationSpam(conversationId, isSpam = true) }
        runBlocking { conversations.deleteConversation(conversationId) }

        awaitReceive(listOf(SmsPart(originatingAddress = address, messageBody = "second", timestampMillis = 2L)))

        val inbox = runBlocking { conversations.observeConversations().first() }
        val spam = runBlocking { conversations.observeSpamConversations().first() }
        assertTrue("deleted spam thread must not reappear in inbox", inbox.isEmpty())
        assertEquals(1, spam.size)
        assertEquals(1, runBlocking { repository.observeMessages(spam.single().id).first().size })
    }

    /** Runs one receive batch synchronously. */
    private fun awaitReceive(parts: List<SmsPart>) = kotlinx.coroutines.runBlocking {
        SmsReceiveWorker.handle(context, parts)
    }
}
