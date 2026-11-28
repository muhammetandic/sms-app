package com.anttech.smsapp.notify

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import androidx.core.app.RemoteInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.anttech.smsapp.data.DataGraph
import com.anttech.smsapp.data.MessageRepository
import com.anttech.smsapp.data.local.SmsDatabase
import com.anttech.smsapp.sms.receive.InboundMessage
import com.anttech.smsapp.sms.send.ResultCode
import com.anttech.smsapp.sms.send.SendOutcome
import com.anttech.smsapp.sms.send.SendState
import com.anttech.smsapp.testing.DirectExecutor
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * What each notification button does to the store.
 *
 * Driven through a real broadcast rather than by calling the handler directly,
 * because the part worth protecting is that a tap arrives carrying its
 * conversation and message, and that the asynchronous write completes.
 *
 * The receiver posts to a `Dispatchers.IO` scope of its own, so the store is
 * read with [runBlocking] and polled until the expected change appears. There is
 * no test scheduler to advance, since the scope is not the test's.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class NotificationActionReceiverTest {

    private lateinit var context: Application
    private lateinit var database: SmsDatabase
    private lateinit var repository: MessageRepository
    // Conversation state, split out of the message store and shared by the
    // surfaces that work in whole conversations.
    private val conversations get() = repository.conversations

    private val address = "+15551234567"
    private var conversationId: Long = 0
    private var messageId: Long = 0

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        shadowOf(context).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)

        database = Room.inMemoryDatabaseBuilder(context, SmsDatabase::class.java)
            .setQueryExecutor(DirectExecutor)
            .setTransactionExecutor(DirectExecutor)
            .allowMainThreadQueries()
            .build()
        repository = MessageRepository(database.conversationDao(), database.messageDao(), database.draftDao())
        // The graph is a singleton, so the receiver under test has to be pointed
        // at this store rather than left to resolve the real on-device one.
        DataGraph.overrideForTest(context, repository)

        runBlocking {
            messageId = repository.recordInbound(
                InboundMessage(address, "buy now", 1_700_000_000_000L, parts = 1),
                partCount = 1,
            )!!
            conversationId = conversations.conversationIdFor(address)!!
        }
    }

    @After
    fun tearDown() {
        // The receiver works asynchronously on its own scope, so the store has to
        // outlive it: closing first would leave work in flight against a closed
        // database, and the resulting failure would land on whichever test class
        // happened to run next.
        NotificationActionReceiver.awaitIdle()
        DataGraph.overrideForTest(context, null)
        database.close()
    }

    @Test
    fun `mark read clears the unread count`() {
        assertEquals(1, unreadInInbox())

        send(NotificationActionReceiver.ACTION_MARK_READ) { unreadInInbox() == 0 }

        assertEquals(0, unreadInInbox())
    }

    @Test
    fun `mark spam moves the conversation out of the inbox`() {
        send(NotificationActionReceiver.ACTION_MARK_SPAM) { isSpam() }

        assertTrue("conversation should be gone from the inbox", inbox().isEmpty())
        assertTrue(isSpam())
    }

    @Test
    fun `mark spam keeps the message`() {
        send(NotificationActionReceiver.ACTION_MARK_SPAM) { isSpam() }

        assertEquals("folder is a view, not a delete", 1, spam().size)
        assertEquals(1, messages().size)
    }

    @Test
    fun `mark spam clears the unread count`() {
        send(NotificationActionReceiver.ACTION_MARK_SPAM) { isSpam() }

        assertEquals(0, spam().single().unreadCount)
    }

    @Test
    fun `delete removes the notified message`() {
        send(NotificationActionReceiver.ACTION_DELETE) { messages().isEmpty() }

        assertTrue(messages().isEmpty())
    }

    @Test
    fun `delete with an unknown message id is harmless`() {
        send(NotificationActionReceiver.ACTION_DELETE, message = 9_999L) { true }

        assertEquals(1, messages().size)
    }

    @Test
    fun `unknown action changes nothing`() {
        send("something_else", waitFor = { true })

        assertEquals(1, inbox().size)
        assertEquals(1, messages().size)
        assertFalse(isSpam())
    }

    @Test
    fun `missing extras are ignored`() {
        NotificationActionReceiver().onReceive(context, Intent())

        assertEquals(1, messages().size)
    }

    @Test
    fun `reply sends the typed text to the sender`() {
        var sentRecipient: String? = null
        var sentBody: String? = null

        NotificationActionReceiver(sendReply = { recipient, body ->
            sentRecipient = recipient
            sentBody = body
            SendOutcome(SendState.SENT, 0, 1, ResultCode.SENT)
        }).onReceive(context, replyIntent("on my way"))

        // The receiver sends from its own scope, so the captured values must be
        // polled until the write inside the coroutine has run.
        val deadline = System.currentTimeMillis() + WRITE_TIMEOUT_MILLIS
        while (System.currentTimeMillis() < deadline && sentBody == null) {
            shadowOf(context.mainLooper).idle()
            Thread.sleep(POLL_INTERVAL_MILLIS)
        }

        assertEquals(address, sentRecipient)
        assertEquals("on my way", sentBody)
        assertEquals("replying marks the alert read", 0, unreadInInbox())
    }

    @Test
    fun `reply with an empty reply text does not send`() {
        var sendCount = 0

        NotificationActionReceiver(sendReply = { _, _ ->
            sendCount += 1
            SendOutcome(SendState.SENT, 0, 1, ResultCode.SENT)
        }).onReceive(context, replyIntent("   "))
        NotificationActionReceiver.awaitIdle()

        assertEquals(0, sendCount)
    }

    @Test
    fun `a failed reply leaves the thread unread and the alert unreplied`() {
        NotificationActionReceiver(sendReply = { _, _ ->
            SendOutcome(SendState.FAILED, 0, 0, ResultCode.NO_DEFAULT_SMS_APP)
        }).onReceive(context, replyIntent("on my way"))
        NotificationActionReceiver.awaitIdle()

        assertEquals("a reply that never left must not mark the thread read", 1, unreadInInbox())
    }

    @Test
    fun `reply re-posts the alert instead of cancelling it`() {
        IncomingMessageNotifier(context).notify(
            InboundMessage(address, "buy now", 1_700_000_000_000L, parts = 1),
            messageId = messageId,
            conversationId = conversationId,
        )

        NotificationActionReceiver(sendReply = { _, _ ->
            SendOutcome(SendState.SENT, 0, 1, ResultCode.SENT)
        }).onReceive(context, replyIntent("on my way"))

        // The re-post happens on the receiver's own scope, so it is polled for
        // like the store writes are. The remote-input history is what marks the
        // entry as the re-post: the original alert above carries none.
        val manager = context.getSystemService(NotificationManager::class.java)
        val notificationId = NotificationIds.forConversation(conversationId)
        val deadline = System.currentTimeMillis() + WRITE_TIMEOUT_MILLIS
        var history: List<CharSequence>? = null
        while (System.currentTimeMillis() < deadline) {
            shadowOf(context.mainLooper).idle()
            history = shadowOf(manager).getNotification(notificationId)
                ?.extras?.getCharSequenceArray(Notification.EXTRA_REMOTE_INPUT_HISTORY)
                ?.toList()
            if (history != null) break
            Thread.sleep(POLL_INTERVAL_MILLIS)
        }

        assertEquals(
            "the reply should ride in the re-posted alert's remote-input history",
            listOf<CharSequence>("on my way"),
            history,
        )
        assertEquals("replying marks the alert read", 0, unreadInInbox())

        // The re-posted entry keeps every quick action, so the buttons the
        // shade still shows stay usable after the reply.
        assertEquals(
            4,
            shadowOf(manager).getNotification(notificationId)?.actions?.size,
        )
    }

    private fun inbox() = runBlocking { conversations.observeConversations().first() }
    private fun spam() = runBlocking { conversations.observeSpamConversations().first() }
    private fun messages() = runBlocking { repository.observeMessages(conversationId).first() }
    private fun unreadInInbox() = inbox().single().unreadCount
    private fun isSpam() = runBlocking { conversations.isSpam(conversationId) }

    /**
     * A reply broadcast carrying typed text, shaped the way the shade's remote
     * input delivers it: the results ride inside the intent the action's
     * button opened with.
     */
    private fun replyIntent(text: String): Intent {
        val intent = NotificationActionReceiver.intent(
            context,
            NotificationActionReceiver.ACTION_REPLY,
            conversationId,
            messageId,
            recipient = address,
        )
        RemoteInput.addResultsToIntent(
            arrayOf(RemoteInput.Builder(NotificationActionReceiver.KEY_QUICK_REPLY).build()),
            intent,
            android.os.Bundle().apply {
                putCharSequence(NotificationActionReceiver.KEY_QUICK_REPLY, text)
            },
        )
        return intent
    }

    /**
     * Fires a button and waits for its write to land.
     *
     * The poll is bounded so a genuine failure fails the test rather than
     * hanging the suite. [NotificationActionReceiver.awaitIdle] is not used as the
     * condition because a broken action never becomes idle, so the observed row
     * state is what is waited on.
     */
    private fun send(
        action: String,
        conversation: Long = conversationId,
        message: Long = messageId,
        waitFor: () -> Boolean,
    ) {
        NotificationActionReceiver().onReceive(
            context,
            NotificationActionReceiver.intent(context, action, conversation, message),
        )

        val deadline = System.currentTimeMillis() + WRITE_TIMEOUT_MILLIS
        while (System.currentTimeMillis() < deadline) {
            shadowOf(context.mainLooper).idle()
            if (waitFor()) return
            Thread.sleep(POLL_INTERVAL_MILLIS)
        }
        throw AssertionError("notification action '$action' did not settle within ${WRITE_TIMEOUT_MILLIS}ms")
    }

    private companion object {
        const val WRITE_TIMEOUT_MILLIS = 5_000L
        const val POLL_INTERVAL_MILLIS = 10L
    }
}
