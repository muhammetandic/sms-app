package com.anttech.smsapp.data.local

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * A conversation as the Drive backup reads it: the key that identifies it on
 * every phone, the name this phone shows for it, and where it was filed.
 *
 * Spam and archive travel as their own booleans rather than one folder enum
 * because they are independent columns here; the folder queries already give
 * spam precedence, so a conversation filed in both stays consistent without
 * this record flattening the choice.
 *
 * Drafts are not part of this row - they live in their own table - and the
 * sync repository pairs them in from [DraftDao.exportForSync] before encoding.
 */
data class ConversationExportRow(
    @ColumnInfo(name = "address_key") val addressKey: String,
    @ColumnInfo(name = "display_address") val displayAddress: String,
    @ColumnInfo(name = "last_message_at") val lastMessageAt: Long,
    @ColumnInfo(name = "is_spam") val isSpam: Boolean,
    @ColumnInfo(name = "is_archived") val isArchived: Boolean,
)

/** Conversation row plus a snippet of its most recent message, for the thread list. */
data class ConversationSummary(
    val id: Long,
    @ColumnInfo(name = "address_key") val addressKey: String,
    @ColumnInfo(name = "display_address") val displayAddress: String,
    @ColumnInfo(name = "last_message_at") val lastMessageAt: Long,
    @ColumnInfo(name = "unread_count") val unreadCount: Int,
    @ColumnInfo(name = "is_pinned") val isPinned: Boolean,
    @ColumnInfo(name = "is_muted") val isMuted: Boolean,
    @ColumnInfo(name = "snippet") val snippet: String?,
)

@Dao
interface ConversationDao {

    /**
     * Preview of the newest message in the conversation, shared by the inbox and
     * spam queries so the two lists cannot drift apart. Referenced by both
     * because Room requires a compile-time constant, so the projection cannot be
     * assembled at runtime.
     */
    /**
     * The inbox: everything not moved to spam or archived. Pinned rows float
     * above the rest, each group ordered by most recent message.
     *
     * Message-less conversations are excluded: the only way one exists is a
     * draft composed to a new recipient, and that draft belongs on the drafts
     * screen rather than as a blank row with no snippet. Once the draft is sent
     * the conversation has a message and joins the inbox normally.
     */
    @Query(
        "$SNIPPET_QUERY WHERE c.is_spam = 0 AND c.is_archived = 0 " +
            "AND EXISTS (SELECT 1 FROM messages m2 WHERE m2.conversation_id = c.id) " +
            "ORDER BY c.is_pinned DESC, c.last_message_at DESC",
    )
    fun observeConversations(): Flow<List<ConversationSummary>>

    /** The spam folder: the same rows, minus the inbox. */
    @Query(
        "$SNIPPET_QUERY WHERE c.is_spam = 1 " +
            "AND EXISTS (SELECT 1 FROM messages m2 WHERE m2.conversation_id = c.id) " +
            "ORDER BY c.last_message_at DESC"
    )
    fun observeSpamConversations(): Flow<List<ConversationSummary>>

    /**
     * The archive: the same rows, hidden from the inbox but treated as ordinary
     * mail. Spam wins over archive, so a conversation moved to spam never shows
     * in both folders.
     */
    @Query(
        "$SNIPPET_QUERY WHERE c.is_spam = 0 AND c.is_archived = 1 " +
            "AND EXISTS (SELECT 1 FROM messages m2 WHERE m2.conversation_id = c.id) " +
            "ORDER BY c.last_message_at DESC"
    )
    fun observeArchivedConversations(): Flow<List<ConversationSummary>>

    /**
     * The unread messages across every folder the badge speaks for.
     *
     * Spam is excluded because it is mail the user has dismissed, and the spam
     * move already zeroes the count; the guard keeps a stale row from leaking
     * into the launcher badge. Archived conversations are included: they still
     * hold messages the user has not read.
     */
    @Query("SELECT COALESCE(SUM(unread_count), 0) FROM conversations WHERE is_spam = 0")
    fun observeUnreadTotal(): Flow<Int>

    @Query("SELECT COALESCE(SUM(unread_count), 0) FROM conversations WHERE is_spam = 0")
    suspend fun unreadTotal(): Int

    @Query("SELECT * FROM conversations WHERE id = :id")
    suspend fun getById(id: Long): ConversationEntity?

    @Query("SELECT * FROM conversations WHERE address_key = :addressKey LIMIT 1")
    suspend fun getByAddressKey(addressKey: String): ConversationEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(conversation: ConversationEntity): Long

    /**
     * Inserts a conversation row, silently skipping the write if another worker
     * already inserted the same address_key between our read and this write.
     * The caller follows up with [getByAddressKey] to obtain the winning row's
     * id regardless of which insert won.
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertOrIgnore(conversation: ConversationEntity): Long

    @Update
    suspend fun update(conversation: ConversationEntity)

    /**
     * Raises a conversation's most-recent timestamp, only when the new one is
     * newer. The guard keeps a replayed import (older rows) from pushing the
     * timestamp backwards, and lets one statement do the job of the read +
     * compare the old path ran per row.
     */
    @Query("UPDATE conversations SET last_message_at = :lastMessageAt WHERE id = :id AND last_message_at < :lastMessageAt")
    suspend fun updateLastMessageAt(id: Long, lastMessageAt: Long)

    @Query("UPDATE conversations SET unread_count = 0 WHERE id = :id")
    suspend fun markRead(id: Long)

    /** Marks a batch of conversations read, for selection mode. */
    @Query("UPDATE conversations SET unread_count = 0 WHERE id IN (:ids)")
    suspend fun markRead(ids: List<Long>)

    /** Marks every conversation read, for the inbox's "mark all read". */
    @Query("UPDATE conversations SET unread_count = 0")
    suspend fun markAllRead()

    /** Every conversation id, so the provider write-back can cover the store. */
    @Query("SELECT id FROM conversations")
    suspend fun allIds(): List<Long>

    /**
     * Marks a batch of conversations unread again. The count floors at one
     * rather than accumulating, so tapping "mark unread" in selection mode
     * restores a badge without turning the count into a tally of the button
     * presses.
     */
    @Query("UPDATE conversations SET unread_count = MAX(unread_count, 1) WHERE id IN (:ids)")
    suspend fun markUnread(ids: List<Long>)

    /**
     * Drops one from the unread count after an incoming message is deleted,
     * floored at zero so a stale count cannot produce a negative badge.
     */
    @Query("UPDATE conversations SET unread_count = MAX(unread_count - 1, 0) WHERE id = :id")
    suspend fun decrementUnread(id: Long)

    /**
     * Increments the unread count by one and, if the conversation was archived,
     * pulls it back into the inbox so the user sees the new message. A single
     * UPDATE avoids the read-modify-write race that a Kotlin copy() would
     * introduce between concurrent deliveries.
     */
    @Query("UPDATE conversations SET unread_count = unread_count + 1, is_archived = 0 WHERE id = :id")
    suspend fun incrementUnread(id: Long)

    /**
     * Moves a conversation into or out of the spam folder. Read alongside the
     * move, because a message the user has just dismissed as spam should not
     * reappear as an unread badge in the spam folder itself.
     */
    @Query("UPDATE conversations SET is_spam = :isSpam, unread_count = 0 WHERE id = :id")
    suspend fun setSpam(id: Long, isSpam: Boolean)

    @Query("SELECT is_spam FROM conversations WHERE id = :id")
    suspend fun isSpam(id: Long): Boolean?

    /** Moves a batch of conversations into or out of the spam folder. */
    @Query("UPDATE conversations SET is_spam = :isSpam, unread_count = 0 WHERE id IN (:ids)")
    suspend fun setSpam(ids: List<Long>, isSpam: Boolean)

    /** Mutes or unmutes one conversation, silencing only its alerts. */
    @Query("UPDATE conversations SET is_muted = :isMuted WHERE id = :id")
    suspend fun setMuted(id: Long, isMuted: Boolean)

    @Query("SELECT is_muted FROM conversations WHERE id = :id")
    suspend fun isMuted(id: Long): Boolean?

    /** Pins or unpins a batch of conversations. */
    @Query("UPDATE conversations SET is_pinned = :isPinned WHERE id IN (:ids)")
    suspend fun setPinned(ids: List<Long>, isPinned: Boolean)

    /**
     * Archives or unarchives a batch of conversations. Unlike spam this leaves
     * the unread count alone: an archived thread that is restored should still
     * show the badges it earned while hidden.
     */
    @Query("UPDATE conversations SET is_archived = :isArchived WHERE id IN (:ids)")
    suspend fun setArchived(ids: List<Long>, isArchived: Boolean)

    /** Deletes a batch of conversations; their messages cascade with them. */
    @Query("DELETE FROM conversations WHERE id IN (:ids)")
    suspend fun delete(ids: List<Long>)

    @Query("DELETE FROM conversations WHERE id = :id")
    suspend fun delete(id: Long)

    /**
     * Every conversation with where it was filed, for the Drive backup.
     *
     * Message-less conversations are included on purpose: a draft written to a
     * recipient with no history exists only as a conversation row, and that
     * draft is exactly what a restore needs to bring back.
     */
    @Query(
        """
        SELECT address_key, display_address, last_message_at, is_spam, is_archived
          FROM conversations
         ORDER BY id ASC
        """,
    )
    suspend fun exportForSync(): List<ConversationExportRow>

    private companion object {
        const val SNIPPET_QUERY = """
            SELECT c.id, c.address_key, c.display_address,
                   c.last_message_at, c.unread_count, c.is_pinned, c.is_muted,
                   (SELECT COALESCE(NULLIF(m.body, ''), '') FROM messages m
                     WHERE m.conversation_id = c.id
                     ORDER BY m.sent_at DESC LIMIT 1) AS snippet
              FROM conversations c
        """
    }
}
