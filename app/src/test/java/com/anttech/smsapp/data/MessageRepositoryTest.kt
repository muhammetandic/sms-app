package com.anttech.smsapp.data

import androidx.test.core.app.ApplicationProvider
import com.anttech.smsapp.data.local.MessageDirection
import com.anttech.smsapp.data.local.MessageStatus
import com.anttech.smsapp.data.local.SmsDatabase
import com.anttech.smsapp.sms.receive.InboundMessage
import com.anttech.smsapp.testing.inlineInMemoryDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class MessageRepositoryTest {

    private lateinit var database: SmsDatabase
    private lateinit var repository: MessageRepository
    // Conversation state, split out of the message store and shared by the
    // surfaces that work in whole conversations.
    private val conversations get() = repository.conversations

    @Before
    fun setUp() {
        database = inlineInMemoryDatabase(
            ApplicationProvider.getApplicationContext(),
            SmsDatabase::class.java,
        )
        repository = MessageRepository(
            database.conversationDao(),
            database.messageDao(),
            database.draftDao(),
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun inbound(
        address: String = "+15551234567",
        body: String = "hello",
        timestamp: Long = 1_700_000_000_000L,
    ) = InboundMessage(address, body, timestamp, parts = 1)

    @Test
    fun `inbound message creates conversation and message`() = runTest {
        val rowId = repository.recordInbound(inbound(), partCount = 1)

        assertNotNull(rowId)
        val conversations = repository.conversations.observeConversations().first()
        assertEquals(1, conversations.size)
        assertEquals("hello", conversations.single().snippet)
    }

    @Test
    fun `muting a conversation persists independently of the spam flag`() = runTest {
        repository.recordInbound(inbound(), partCount = 1)
        val conversationId = requireNotNull(conversations.conversationIdFor(inbound().address))
        assertFalse(conversations.isMuted(conversationId))

        conversations.setConversationMuted(conversationId, true)
        assertTrue(conversations.isMuted(conversationId))
        assertFalse(conversations.isSpam(conversationId))
        assertTrue(conversations.observeConversations().first().single().isMuted)

        conversations.setConversationMuted(conversationId, false)
        assertFalse(conversations.isMuted(conversationId))
    }

    @Test
    fun `one contact can have multiple standalone drafts`() = runTest {
        repository.saveDraftForRecipient("+15551234567", "first draft")
        repository.saveDraftForRecipient("+15551234567", "second draft")

        val drafts = repository.observeDraftConversations().first()
        assertEquals(2, drafts.size)
        assertEquals(setOf("first draft", "second draft"), drafts.map { it.body }.toSet())
        assertNotEquals(drafts[0].draftId, drafts[1].draftId)
    }

    @Test
    fun `a standalone draft id points at the draft row, not its conversation`() = runTest {
        // Give another conversation the first id so a wrong answer cannot hide
        // behind identical auto-increment values.
        repository.recordInbound(inbound(address = "+15550000000"), partCount = 1)
        val draftId = repository.saveDraftForRecipient("+15551234567", "first")!!
        val conversationId = requireNotNull(conversations.conversationIdFor("+15551234567"))
        assertNotEquals(conversationId, draftId)

        val returnedId = repository.saveDraftForRecipient("+15551234567", "second", draftId)

        assertEquals(draftId, returnedId)
        assertEquals(draftId, repository.observeDraftConversations().first().single().draftId)
        assertEquals("second", database.draftDao().byId(draftId)?.body)
    }

    @Test
    fun `clearing a standalone draft forgets its row id`() = runTest {
        val draftId = repository.saveDraftForRecipient("+15551234567", "first")!!

        val returnedId = repository.saveDraftForRecipient("+15551234567", "", draftId)

        assertNull(returnedId)
        assertNull(database.draftDao().byId(draftId))
    }

    @Test
    fun `a stale draft id creates a fresh row instead of losing text`() = runTest {
        val newId = repository.saveDraftForRecipient("+15551234567", "recovered", 9_999L)

        assertNotNull(newId)
        assertEquals("recovered", database.draftDao().byId(newId!!)?.body)
    }

    @Test
    fun `a draft to a new recipient stays out of the inbox`() = runTest {
        repository.saveDraftForRecipient("+15551234567", "not sent yet")

        // The draft belongs on the drafts screen; an inbox row with no message
        // and no snippet would be a blank entry the user cannot act on.
        assertTrue(conversations.observeConversations().first().isEmpty())
        assertEquals("not sent yet", repository.observeDraftConversations().first().single().body)

        // Sending it gives the conversation a message, so it joins the inbox.
        repository.recordOutgoing("+15551234567", "not sent yet", 1_000L)
        assertEquals(1, conversations.observeConversations().first().size)
    }

    @Test
    fun `duplicate inbound message is ignored`() = runTest {
        repository.recordInbound(inbound(), partCount = 1)
        val second = repository.recordInbound(inbound(), partCount = 1)

        assertNull(second)
        assertEquals(1, conversations.observeConversations().first().size)
    }

    @Test
    fun `duplicate does not bump unread count`() = runTest {
        repository.recordInbound(inbound(), partCount = 1)
        repository.recordInbound(inbound(), partCount = 1)

        assertEquals(1, conversations.observeConversations().first().single().unreadCount)
    }

    @Test
    fun `different body from same sender creates a second message`() = runTest {
        repository.recordInbound(inbound(body = "first"), partCount = 1)
        repository.recordInbound(inbound(body = "second"), partCount = 1)

        val conversation = conversations.observeConversations().first().single()
        assertEquals(2, conversation.unreadCount)
        assertEquals(2, repository.observeMessages(conversation.id).first().size)
    }

    /**
     * The launcher badge reads this total: it has to add every conversation
     * together and follow a read back down, or the icon would keep a count the
     * inbox no longer shows.
     */
    @Test
    fun `unread total sums conversations and follows a read`() = runTest {
        repository.recordInbound(inbound(address = "+15551111111"), partCount = 1)
        repository.recordInbound(inbound(address = "+15552222222", body = "second"), partCount = 1)
        repository.recordInbound(inbound(address = "+15552222222", body = "third"), partCount = 1)

        assertEquals(3, conversations.observeUnreadTotal().first())
        assertEquals(3, conversations.unreadTotal())

        conversations.setConversationsRead(setOf(conversations.conversationIdFor("+15552222222")!!))

        assertEquals(1, conversations.observeUnreadTotal().first())
    }

    /**
     * Archiving hides a thread without answering it, so its messages still
     * belong in the badge; moving to spam does answer it, and the spam move
     * zeroes the count.
     */
    @Test
    fun `archived unread is counted but spam is not`() = runTest {
        repository.recordInbound(inbound(address = "+15551111111"), partCount = 1)
        repository.recordInbound(inbound(address = "+15552222222"), partCount = 1)
        val first = conversations.conversationIdFor("+15551111111")!!
        val second = conversations.conversationIdFor("+15552222222")!!

        conversations.setConversationsArchived(listOf(first), isArchived = true)
        assertEquals(2, conversations.observeUnreadTotal().first())

        conversations.setConversationSpam(second, isSpam = true)
        assertEquals(1, conversations.observeUnreadTotal().first())
    }

    @Test
    fun `messages from same sender share one conversation`() = runTest {
        repository.recordInbound(inbound(body = "a", timestamp = 1L), partCount = 1)
        repository.recordInbound(inbound(body = "b", timestamp = 2L), partCount = 1)

        val conversations = repository.conversations.observeConversations().first()
        assertEquals(1, conversations.size)
        assertEquals(2, repository.observeMessages(conversations.single().id).first().size)
    }

    @Test
    fun `formatting variants of one number share a conversation`() = runTest {
        repository.recordInbound(inbound(address = "+1 (555) 123-4567", body = "a"), partCount = 1)
        repository.recordInbound(inbound(address = "+15551234567", body = "b"), partCount = 1)

        assertEquals(1, conversations.observeConversations().first().size)
    }

    @Test
    fun `different senders get separate conversations`() = runTest {
        repository.recordInbound(inbound(address = "+15551111111"), partCount = 1)
        repository.recordInbound(inbound(address = "+15552222222"), partCount = 1)

        assertEquals(2, conversations.observeConversations().first().size)
    }

    @Test
    fun `alphanumeric sender gets its own conversation`() = runTest {
        repository.recordInbound(inbound(address = "Google", body = "code 1234"), partCount = 1)

        val conversation = conversations.observeConversations().first().single()
        assertEquals("google", conversation.addressKey)
        assertEquals("Google", conversation.displayAddress)
    }

    @Test
    fun `conversation ordering follows most recent message`() = runTest {
        repository.recordInbound(inbound(address = "+15551111111", timestamp = 100L), partCount = 1)
        repository.recordInbound(inbound(address = "+15552222222", timestamp = 200L), partCount = 1)

        val conversations = repository.conversations.observeConversations().first()
        assertEquals("+15552222222", conversations.first().addressKey)
    }

    @Test
    fun `marking conversation read clears unread count`() = runTest {
        repository.recordInbound(inbound(), partCount = 1)
        val conversation = conversations.observeConversations().first().single()

        conversations.markConversationRead(conversation.id)

        assertEquals(0, conversations.observeConversations().first().single().unreadCount)
    }

    @Test
    fun `marking a conversation unread restores the unread count`() = runTest {
        repository.recordInbound(inbound(), partCount = 1)
        val conversation = conversations.observeConversations().first().single()
        conversations.markConversationRead(conversation.id)

        conversations.setConversationsUnread(setOf(conversation.id))

        assertEquals(1, conversations.observeConversations().first().single().unreadCount)
    }

    @Test
    fun `marking several conversations read clears their unread counts`() = runTest {
        repository.recordInbound(inbound(address = "+15551111111", timestamp = 1L), partCount = 1)
        repository.recordInbound(inbound(address = "+15552222222", timestamp = 2L), partCount = 1)
        val rows = conversations.observeConversations().first()

        conversations.setConversationsRead(rows.map { it.id }.toSet())

        assertTrue(
            "each selected conversation is read, not just the first",
            conversations.observeConversations().first().all { it.unreadCount == 0 },
        )
    }

    @Test
    fun `marking all conversations read clears every unread count`() = runTest {
        repository.recordInbound(inbound(address = "+15551111111", timestamp = 1L), partCount = 1)
        repository.recordInbound(inbound(address = "+15552222222", timestamp = 2L), partCount = 1)

        conversations.markAllConversationsRead()

        assertTrue(
            "every conversation is read, not just the selected ones",
            conversations.observeConversations().first().all { it.unreadCount == 0 },
        )
    }

    @Test
    fun `outgoing message is stored as sending`() = runTest {
        val id = repository.recordOutgoing("+15551234567", "reply", 1_700_000_000_000L)

        val message = database.messageDao().getById(id)
        assertEquals(MessageDirection.OUTGOING, message?.direction)
        assertEquals(MessageStatus.SENDING, message?.status)
    }

    @Test
    fun `outgoing message can share the inbound conversation`() = runTest {
        repository.recordInbound(inbound(address = "+15551234567", timestamp = 1L), partCount = 1)
        repository.recordOutgoing("+15551234567", "reply", 2L)

        assertEquals(1, conversations.observeConversations().first().size)
    }

    @Test
    fun `identical outgoing messages are both stored`() = runTest {
        repository.recordOutgoing("+15551234567", "hi", 1L)
        repository.recordOutgoing("+15551234567", "hi", 1L)

        val conversation = conversations.observeConversations().first().single()
        assertEquals(2, repository.observeMessages(conversation.id).first().size)
    }

    @Test
    fun `outgoing status updates to sent`() = runTest {
        val id = repository.recordOutgoing("+15551234567", "hi", 1L)

        repository.updateOutgoingStatus(id, MessageStatus.SENT, providerId = 42L)

        val message = database.messageDao().getById(id)
        assertEquals(MessageStatus.SENT, message?.status)
        assertEquals(42L, message?.providerId)
    }

    @Test
    fun `status-only update keeps the provider link`() = runTest {
        val id = repository.recordOutgoing("+15551234567", "hi", 1L)
        repository.updateOutgoingStatus(id, MessageStatus.SENT, providerId = 42L)

        // The per-part result arrives after mirrorSentToProvider; it must not
        // drop the id that makes the row writable back to the platform.
        repository.updateOutgoingStatus(id, MessageStatus.SENT)

        assertEquals(42L, database.messageDao().getById(id)?.providerId)
    }

    @Test
    fun `a late delivery report cannot revive a failed send`() = runTest {
        val id = repository.recordOutgoing("+15551234567", "hi", 1L)
        repository.updateOutgoingStatus(id, MessageStatus.FAILED)

        repository.updateOutgoingDelivery(id, 2L)

        val message = database.messageDao().getById(id)
        assertEquals(MessageStatus.FAILED, message?.status)
        assertNull(message?.deliveredAt)
    }

    @Test
    fun `stuck outgoing messages are failed at startup`() = runTest {
        repository.recordOutgoing("+15551111111", "a", 1L)
        repository.recordOutgoing("+15552222222", "b", 2L)
        repository.updateOutgoingStatus(1L, MessageStatus.SENT)

        repository.resolveStuckOutgoing()

        val statuses = conversations.observeConversations().first()
            .flatMap { repository.observeMessages(it.id).first() }
            .map { it.status }
        assertTrue(statuses.all { it != MessageStatus.SENDING })
    }

    @Test
    fun `messages within a conversation are ordered oldest first`() = runTest {
        repository.recordInbound(inbound(body = "newer", timestamp = 200L), partCount = 1)
        repository.recordInbound(inbound(body = "older", timestamp = 100L), partCount = 1)

        val conversation = conversations.observeConversations().first().single()
        val bodies = repository.observeMessages(conversation.id).first().map { it.body }

        assertEquals(listOf("older", "newer"), bodies)
    }

    @Test
    fun `snippet reflects the latest message`() = runTest {
        repository.recordInbound(inbound(body = "old text", timestamp = 100L), partCount = 1)
        repository.recordInbound(inbound(body = "new text", timestamp = 200L), partCount = 1)

        assertEquals("new text", conversations.observeConversations().first().single().snippet)
    }

    @Test
    fun `part count is retained`() = runTest {
        repository.recordInbound(inbound(), partCount = 4)

        val conversation = conversations.observeConversations().first().single()
        val message = repository.observeMessages(conversation.id).first().single()

        assertEquals(4, message.partCount)
    }

    /**
     * Deleting an unread message must take its unread badge with it.
     *
     * Found on the emulator: removing a message from a conversation that had
     * two unread left the row on `1`, so the inbox kept advertising a message
     * that was no longer there.
     */
    @Test
    fun `deleting an unread message drops one from the unread count`() = runTest {
        repository.recordInbound(inbound(body = "one", timestamp = 100L), partCount = 1)
        repository.recordInbound(inbound(body = "two", timestamp = 200L), partCount = 1)
        val conversation = conversations.observeConversations().first().single()
        assertEquals(2, conversation.unreadCount)

        val first = repository.observeMessages(conversation.id).first().first()
        repository.deleteMessage(first.id)

        assertEquals(1, conversations.observeConversations().first().single().unreadCount)
    }

    @Test
    fun `deleting the only message removes the conversation`() = runTest {
        repository.recordInbound(inbound(body = "only", timestamp = 100L), partCount = 1)
        val conversation = conversations.observeConversations().first().single()
        val message = repository.observeMessages(conversation.id).first().single()

        repository.deleteMessage(message.id)

        assertTrue(
            "an empty conversation must not linger in the inbox",
            conversations.observeConversations().first().isEmpty(),
        )
    }

    @Test
    fun `deleting a conversation removes it and its messages`() = runTest {
        repository.recordInbound(inbound(body = "one", timestamp = 100L), partCount = 1)
        repository.recordInbound(inbound(body = "two", timestamp = 200L), partCount = 1)
        val conversation = conversations.observeConversations().first().single()

        conversations.deleteConversation(conversation.id)

        assertTrue(conversations.observeConversations().first().isEmpty())
        assertTrue(
            "deleting the row must take every message with it",
            repository.observeMessages(conversation.id).first().isEmpty(),
        )
    }

    @Test
    fun `deleting one conversation leaves the others alone`() = runTest {
        repository.recordInbound(inbound(address = "+15551111111", timestamp = 1L), partCount = 1)
        repository.recordInbound(inbound(address = "+15552222222", timestamp = 2L), partCount = 1)
        val rows = repository.conversations.observeConversations().first()
        val keep = rows.first { it.displayAddress == "+15552222222" }
        val drop = rows.first { it.displayAddress == "+15551111111" }

        conversations.deleteConversation(drop.id)

        assertEquals(listOf(keep.id), conversations.observeConversations().first().map { it.id })
    }

    @Test
    fun `deleting a spam conversation removes it from the spam folder`() = runTest {
        repository.recordInbound(inbound(body = "spam", timestamp = 100L), partCount = 1)
        val conversation = conversations.observeConversations().first().single()
        conversations.setConversationSpam(conversation.id, isSpam = true)

        conversations.deleteConversation(conversation.id)

        assertTrue(conversations.observeSpamConversations().first().isEmpty())
    }

    @Test
    fun `deleting an outgoing message leaves the unread count alone`() = runTest {
        repository.recordInbound(inbound(body = "in", timestamp = 100L), partCount = 1)
        conversations.markConversationRead(conversations.conversationIdFor("+15551234567")!!)
        repository.recordOutgoing("+15551234567", "reply", 200L)
        val conversationId = conversations.conversationIdFor("+15551234567")!!
        val outgoing = repository.observeMessages(conversationId).first().single {
            it.direction == MessageDirection.OUTGOING
        }

        repository.deleteMessage(outgoing.id)

        assertEquals(
            "an outgoing message was never unread",
            0,
            conversations.observeConversations().first().single().unreadCount,
        )
    }

    @Test
    fun `pinning a conversation keeps it above a newer one`() = runTest {
        repository.recordInbound(inbound(address = "+15551111111", timestamp = 100L), partCount = 1)
        repository.recordInbound(inbound(address = "+15552222222", timestamp = 200L), partCount = 1)
        val older = conversations.observeConversations().first().first { it.addressKey == "+15551111111" }

        conversations.setConversationsPinned(listOf(older.id), isPinned = true)

        val conversations = repository.conversations.observeConversations().first()
        assertEquals(older.id, conversations.first().id)
        assertTrue(conversations.first().isPinned)
        assertTrue(conversations.last().isPinned.not())
    }

    @Test
    fun `unpinning restores recency ordering`() = runTest {
        repository.recordInbound(inbound(address = "+15551111111", timestamp = 100L), partCount = 1)
        repository.recordInbound(inbound(address = "+15552222222", timestamp = 200L), partCount = 1)
        val older = conversations.observeConversations().first().first { it.addressKey == "+15551111111" }
        conversations.setConversationsPinned(listOf(older.id), isPinned = true)
        assertEquals(
            older.id,
            conversations.observeConversations().first().first().id,
        )

        conversations.setConversationsPinned(listOf(older.id), isPinned = false)

        val conversations = repository.conversations.observeConversations().first()
        assertEquals("+15552222222", conversations.first().addressKey)
    }

    @Test
    fun `moving conversations to spam in a batch empties the inbox`() = runTest {
        repository.recordInbound(inbound(address = "+15551111111", timestamp = 1L), partCount = 1)
        repository.recordInbound(inbound(address = "+15552222222", timestamp = 2L), partCount = 1)
        val ids = conversations.observeConversations().first().map { it.id }

        conversations.setConversationsSpam(ids, isSpam = true)

        assertTrue(conversations.observeConversations().first().isEmpty())
        assertEquals(2, conversations.observeSpamConversations().first().size)
    }

    @Test
    fun `deleting conversations in a batch removes them everywhere`() = runTest {
        repository.recordInbound(inbound(address = "+15551111111", timestamp = 1L), partCount = 1)
        repository.recordInbound(inbound(address = "+15552222222", timestamp = 2L), partCount = 1)
        val rows = repository.conversations.observeConversations().first()
        val third = rows.first().id
        conversations.setConversationSpam(third, isSpam = true)
        val keep = conversations.observeConversations().first().first()

        conversations.deleteConversations(listOf(third, keep.id))

        assertTrue(conversations.observeConversations().first().isEmpty())
        assertTrue(conversations.observeSpamConversations().first().isEmpty())
    }

    @Test
    fun `deleting an empty batch leaves the store alone`() = runTest {
        repository.recordInbound(inbound(), partCount = 1)

        conversations.deleteConversations(emptyList())
        conversations.setConversationsPinned(emptyList(), isPinned = true)
        conversations.setConversationsSpam(emptyList(), isSpam = true)

        assertEquals(1, conversations.observeConversations().first().size)
    }

    @Test
    fun `search finds a message by a word in its body`() = runTest {
        repository.recordInbound(inbound(body = "dinner at eight"), partCount = 1)

        val hits = repository.observeMessageSearch("dinner").first()

        assertEquals(1, hits.size)
        assertEquals("dinner at eight", hits.single().body)
    }

    @Test
    fun `search matches a body word while it is still being typed`() = runTest {
        repository.recordInbound(inbound(body = "dinner at eight"), partCount = 1)

        assertEquals(1, repository.observeMessageSearch("dinn").first().size)
    }

    @Test
    fun `search matches a body word through turkish diacritics`() = runTest {
        repository.recordInbound(inbound(body = "şeker gibi bir gün"), partCount = 1)

        // unicode61 folds diacritics, so the ASCII spelling finds it as well.
        assertEquals(1, repository.observeMessageSearch("şeker").first().size)
        assertEquals(1, repository.observeMessageSearch("seker").first().size)
    }

    @Test
    fun `search still finds a conversation by a partial address`() = runTest {
        repository.recordInbound(inbound(address = "+15551234567", body = "unrelated"), partCount = 1)

        val hits = repository.observeMessageSearch("5551234").first()

        assertEquals(1, hits.size)
        assertEquals("unrelated", hits.single().body)
    }

    @Test
    fun `search treats an operator word as a term instead of failing`() = runTest {
        repository.recordInbound(inbound(body = "either this or that"), partCount = 1)

        // A raw MATCH 'OR' is a syntax error; the builder quotes it.
        assertEquals(1, repository.observeMessageSearch("OR").first().size)
    }

    @Test
    fun `search drops a message once it is deleted`() = runTest {
        repository.recordInbound(inbound(body = "keep me"), partCount = 1)
        val conversationId = requireNotNull(conversations.conversationIdFor(inbound().address))
        val doomed = repository.observeMessages(conversationId).first().single()

        database.messageDao().delete(doomed.id)

        assertTrue(repository.observeMessageSearch("keep").first().isEmpty())
    }
}
