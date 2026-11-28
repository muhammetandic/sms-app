package com.anttech.smsapp.sync

import androidx.room.withTransaction
import com.anttech.smsapp.data.local.ConversationDao
import com.anttech.smsapp.data.local.ConversationEntity
import com.anttech.smsapp.data.local.DraftDao
import com.anttech.smsapp.data.local.DraftEntity
import com.anttech.smsapp.data.local.MessageDao
import com.anttech.smsapp.data.local.MessageDirection
import com.anttech.smsapp.data.local.MessageEntity
import com.anttech.smsapp.data.local.MessageExportRow
import com.anttech.smsapp.data.local.MessageStatus
import com.anttech.smsapp.data.local.SmsDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What one sync attempt did, so a caller can show it and decide about a retry. */
sealed interface SyncOutcome {

    /** Reached Drive; merged [mergedCount] messages the store did not already hold. */
    data class Success(val mergedCount: Int) : SyncOutcome

    /** The user has not granted Drive access, or revoked it. */
    data object NeedsSignIn : SyncOutcome

    /** Sync is switched off; nothing was attempted. */
    data object Disabled : SyncOutcome

    /** The attempt failed; a later one may succeed. */
    data class Failed(val message: String?) : SyncOutcome
}

/**
 * What a committed merge needs to remember.
 *
 * These markers live in SharedPreferences, a different store from the Room
 * transaction that applied them. Returning them instead of writing them from
 * inside [SyncRepository.merge] keeps a rollback from leaving a cursor or a
 * one-shot filing flag for data that never landed.
 */
private data class MergeResult(
    val inserted: Int,
    val appliedFolders: Map<String, String>,
    val restoredDrafts: Set<String>,
    /**
     * False when the file held an unreadable record. The valid records still
     * land, but the revision is not recorded: the next sync has to read the
     * file again in case the peer repaired it.
     */
    val cursorSafe: Boolean = true,
)

/**
 * Backs the local store up into the user's hidden Drive app-data folder, and
 * merges in whatever the user's other phones put there.
 *
 * The unit of exchange is one file per device, named for a locally generated
 * id. That choice is what makes this safe without any locking or coordination:
 * a device only ever writes its own file, so two phones syncing at the same
 * moment cannot overwrite each other, and the folder becomes a set of partial
 * snapshots that every device reads whole. A phone that is wiped and reinstalled
 * has a new id, so it writes a new file and reads the old one back - which is
 * exactly the restore case.
 *
 * Merge is a union keyed on the message `dedupe_key`, which the schema already
 * indexes uniquely and the provider import already relied on. So a merge is
 * order-independent and idempotent: syncing twice adds nothing the second time,
 * and a message that arrives from two phones at once lands once.
 *
 * What a sync does not do, and why:
 *  - Deletes and edits are not propagated. A merge that removed rows absent
 *    from a peer's file would delete every message on a device that synced while
 *    the peer was mid-upload. Propagating them needs a tombstone record the
 *    schema does not have yet, so this version is append-only.
 *  - Pin, mute and unread counts stay local: they are how this phone draws its
 *    list, not where the user filed the thread.
 *  - Restored messages do not bump an unread badge. They are history the user
 *    has already lived through, and a wall of unread rows for it would be a lie.
 *
 * Filing does travel, as one record per conversation: the spam and archive
 * folders and the thread's drafts. It is applied only to a conversation this
 * phone has not filed - an inbox thread gets the peer's folder, a draft the
 * user has not started gets the peer's text - and only once, tracked in
 * [SyncSettings]. Both rules exist so a restore cannot undo a later decision
 * here: without the first it would overwrite a move made on this phone, and
 * without the second the peer's next upload would re-apply the folder the user
 * just moved out of.
 */
class SyncRepository(
    private val conversationDao: ConversationDao,
    private val messageDao: MessageDao,
    private val draftDao: DraftDao,
    private val database: SmsDatabase,
    private val settings: SyncSettings,
    private val drive: DriveClient,
    private val now: () -> Long = System::currentTimeMillis,
) {

    /**
     * Serialises attempts. The singleton repository is reachable both from the
     * periodic worker and from the settings screen's button, and two uploads of
     * the same file racing is pointless work even though it is harmless.
     */
    private val mutex = Mutex()

    suspend fun sync(): SyncOutcome = mutex.withLock {
        if (!settings.isEnabled()) return@withLock SyncOutcome.Disabled

        try {
            val merged = withContext(Dispatchers.IO) { exchange() }
            settings.recordSuccess(now(), merged)
            SyncOutcome.Success(merged)
        } catch (cancelled: CancellationException) {
            // A cancelled sync is not a failed one: the periodic worker or the
            // next launch will run it again, so it must not be recorded as an
            // error the user would see.
            throw cancelled
        } catch (signIn: SignInRequiredException) {
            settings.recordStatus(SyncStatus.NEEDS_SIGN_IN, signIn.message)
            SyncOutcome.NeedsSignIn
        } catch (error: Exception) {
            settings.recordStatus(SyncStatus.FAILED, error.message)
            SyncOutcome.Failed(error.message)
        }
    }

    /**
     * Pulls every file this device has not already read, then publishes this
     * device's own snapshot.
     *
     * Pulling first means the upload that follows already carries what the other
     * phones added, so a freshly restored phone reaches a steady state in one
     * pass instead of two.
     */
    private suspend fun exchange(): Int {
        val deviceId = settings.deviceId()
        val ownFileName = fileNameFor(deviceId)
        val knownVersions = settings.mergedVersions()

        var merged = 0
        var ownFileId: String? = null
        for (file in drive.listAppData()) {
            // This device's own file is written, never read: everything in it
            // came from here in the first place.
            if (file.name == ownFileName) {
                ownFileId = file.id
                continue
            }
            if (!file.name.startsWith(FILE_PREFIX)) continue
            if (knownVersions[file.name] == file.version) continue

            val result = mergeFrom(file)
            if (result != null) {
                // The Room transaction has committed. Preferences are a separate
                // store, so their writes come after the commit; a rolled-back
                // merge must not leave a cursor that skips the file forever or
                // a filing flag that suppresses a later, successful restore.
                result.appliedFolders.forEach { (key, folder) ->
                    settings.recordAppliedFolder(key, folder)
                }
                result.restoredDrafts.forEach(settings::recordDraftsRestored)
                if (result.cursorSafe) settings.recordMergedVersion(file.name, file.version)
                merged += result.inserted
            }
        }

        val snapshot = SyncPayload.encode(
            deviceId = deviceId,
            exportedAt = now(),
            messages = messageDao.exportForSync(),
            conversations = exportConversations(),
        )
        // The revision the upload returns is deliberately not recorded as a
        // cursor: the cursor map is for files this device *reads*, and this one
        // is skipped by name on every sync because everything in it came from
        // here. Recording it would put an entry in the map that no code reads.
        drive.upload(ownFileName, snapshot, ownFileId)
        return merged
    }

    /**
     * Downloads and merges one file, returning how many messages landed, or
     * null when the file could not be read and the cursor must not advance.
     *
     * A file that cannot be read leaves the cursor alone, so it is retried on
     * the next sync rather than being written off for good - a corrupt upload
     * today should not silently cost those messages forever.
     */
    private suspend fun mergeFrom(file: DriveFile): MergeResult? {
        val contents = try {
            SyncPayload.decode(drive.download(file.id))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (unreadable: Exception) {
            return null
        }
        return merge(contents).copy(cursorSafe = !contents.hasMalformedRecords)
    }

    /**
     * Every conversation with the drafts that belong to it, ready for the wire.
     *
     * Two queries rather than a join because a conversation can hold several
     * drafts: a join would repeat the conversation row per draft, and grouping
     * here keeps one record per thread.
     */
    private suspend fun exportConversations(): List<SyncConversation> {
        val draftsByKey = draftDao.exportForSync().groupBy({ it.addressKey }, { it.body })
        return conversationDao.exportForSync()
            .map { conversation ->
                SyncConversation(
                    addressKey = conversation.addressKey,
                    displayAddress = conversation.displayAddress,
                    lastMessageAt = conversation.lastMessageAt,
                    isSpam = conversation.isSpam,
                    isArchived = conversation.isArchived,
                    drafts = draftsByKey[conversation.addressKey].orEmpty(),
                )
            }
            // A thread in the inbox with no draft has nothing to file, and
            // writing a line for every conversation would add one record per
            // thread to every snapshot for no information.
            .filter { it.isSpam || it.isArchived || it.drafts.isNotEmpty() }
    }

    /** Inserts every message that is not already stored, returning what committed. */
    private suspend fun merge(contents: SyncContents): MergeResult = database.withTransaction {
        var inserted = 0
        val appliedFolders = mutableMapOf<String, String>()
        val restoredDrafts = mutableSetOf<String>()
        // The conversation timestamp is raised once per conversation at the end
        // rather than once per message, so a 5,000-message history is one write
        // per thread instead of 5,000.
        val raisedTo = mutableMapOf<Long, Long>()

        for (record in contents.messages) {
            val conversationId = conversationFor(record, raisedTo)
            val rowId = messageDao.insert(
                MessageEntity(
                    conversationId = conversationId,
                    dedupeKey = record.dedupeKey,
                    body = record.body,
                    sentAt = record.sentAt,
                    direction = record.direction,
                    // A restored incoming message did arrive, so DELIVERED is
                    // true of it. A restored outgoing one must not claim a
                    // delivery report this phone never saw, so it gets SENT -
                    // the state it would have reached here without a radio.
                    status = if (record.direction == MessageDirection.INCOMING) {
                        MessageStatus.DELIVERED
                    } else {
                        MessageStatus.SENT
                    },
                    partCount = record.partCount,
                    // provider_id, delivered_at, error_code and sim_slot stay
                    // null: they describe what happened on the phone the message
                    // came from, and nothing here can reproduce them.
                ),
            )
            if (rowId != NO_ROW) inserted += 1
        }

        for ((conversationId, newest) in raisedTo) {
            conversationDao.updateLastMessageAt(conversationId, newest)
        }

        // After the messages, so a filing finds the conversation they created
        // rather than racing it. The markers are collected here and published
        // by exchange() once this transaction commits.
        applyFiling(contents.conversations, appliedFolders, restoredDrafts)
        MergeResult(inserted, appliedFolders, restoredDrafts)
    }

    /**
     * Applies the folders and drafts a peer's snapshot carries, without
     * overwriting a filing this phone already has.
     *
     * Each conversation is resolved (created when the file brings one this
     * phone has never seen, which is how a draft-only thread arrives), then the
     * folder is filled in only if the thread is still in the inbox, and drafts
     * only if no draft exists here. Both are one-shot per conversation per
     * folder, recorded in [SyncSettings] so a later peer upload cannot undo a
     * move the user made after the restore. The records are returned to the
     * caller rather than written here, because here runs inside a Room
     * transaction and the preferences are outside it.
     */
    private suspend fun applyFiling(
        states: List<SyncConversation>,
        appliedFolders: MutableMap<String, String>,
        restoredDrafts: MutableSet<String>,
    ) {
        for (state in states) {
            val filesSomething = state.isSpam || state.isArchived || state.drafts.isNotEmpty()
            if (!filesSomething) continue

            val conversation = conversationDao.getByAddressKey(state.addressKey)
                ?: conversationFromFiling(state)

            if (state.isSpam || state.isArchived) {
                applyFolder(conversation, state)?.let { appliedFolders[state.addressKey] = it }
            }
            if (state.drafts.isNotEmpty() && restoreDrafts(conversation.id, state)) {
                restoredDrafts += state.addressKey
            }
        }
    }

    /**
     * Creates the conversation a filing names, for a thread this phone has never
     * seen - a draft written to a recipient with no history is the case that
     * needs it.
     */
    private suspend fun conversationFromFiling(state: SyncConversation): ConversationEntity {
        conversationDao.insertOrIgnore(
            ConversationEntity(
                addressKey = state.addressKey,
                displayAddress = state.displayAddress,
                lastMessageAt = state.lastMessageAt,
            ),
        )
        return conversationDao.getByAddressKey(state.addressKey)
            ?: error("Conversation ${state.addressKey} missing immediately after insert")
    }

    /**
     * Moves a conversation into the folder the peer filed it in, when this
     * phone has not filed it at all.
     *
     * A thread already in spam or the archive keeps that place: the user put it
     * there, and a restore is not a reason to disagree. The peer's folder is
     * still reported as applied, though, so moving the thread back to the inbox
     * later does not let this same filing re-apply. Only a genuinely new peer
     * filing (a different folder) gets a turn.
     */
    private suspend fun applyFolder(
        conversation: ConversationEntity,
        state: SyncConversation,
    ): String? {
        // Spam wins over archive, matching the folder queries, so a peer that
        // somehow carries both is applied as spam and recorded as such.
        val folder = if (state.isSpam) FOLDER_SPAM else FOLDER_ARCHIVE
        if (settings.appliedFolder(state.addressKey) == folder) return null
        if (conversation.isSpam || conversation.isArchived) return folder

        if (state.isSpam) conversationDao.setSpam(conversation.id, isSpam = true)
        if (state.isArchived) conversationDao.setArchived(listOf(conversation.id), isArchived = true)
        return folder
    }

    /**
     * Brings over the drafts the peer has for a conversation this phone has no
     * draft for.
     *
     * Text the user has started here is never replaced: a draft is their own
     * unfinished writing, and a restore that overwrote it would lose work no
     * copy of the backup can give back. That local draft still counts as this
     * filing having been seen, so deleting it later does not summon the peer's
     * older text back on the next sync.
     */
    private suspend fun restoreDrafts(conversationId: Long, state: SyncConversation): Boolean {
        if (settings.draftsRestored(state.addressKey)) return false
        if (!draftDao.get(conversationId).isNullOrBlank()) return true

        for (body in state.drafts) {
            draftDao.save(DraftEntity(conversationId = conversationId, body = body))
        }
        return true
    }

    /**
     * Resolves the conversation a restored message belongs to, creating it when
     * the file brings a thread this phone has never seen.
     *
     * The shipped `address_key` is used as-is rather than re-derived from the
     * display address: the key is the identity the schema indexes and the
     * sending device already computed it, so recomputing it here could only
     * disagree. An existing row keeps its own display address and its flags
     * (the insert is ignored), because those are this phone's choices.
     */
    private suspend fun conversationFor(
        record: MessageExportRow,
        raisedTo: MutableMap<Long, Long>,
    ): Long {
        conversationDao.insertOrIgnore(
            ConversationEntity(
                addressKey = record.addressKey,
                displayAddress = record.displayAddress,
                lastMessageAt = record.sentAt,
            ),
        )
        val conversation = conversationDao.getByAddressKey(record.addressKey)
            ?: error("Conversation ${record.addressKey} missing immediately after insert")

        val newest = maxOf(raisedTo[conversation.id] ?: conversation.lastMessageAt, record.sentAt)
        if (newest > conversation.lastMessageAt) raisedTo[conversation.id] = newest
        return conversation.id
    }

    private fun fileNameFor(deviceId: String): String = "$FILE_PREFIX$deviceId.jsonl.gz"

    companion object {
        /**
         * Every file this app reads or writes starts with this, so anything else
         * that ends up in the folder is left alone rather than parsed.
         */
        const val FILE_PREFIX = "messages-"

        /** Room's `insert` returns this when the unique index rejected the row. */
        private const val NO_ROW = -1L

        /** Folder names as [SyncSettings] records them, one per conversation. */
        private const val FOLDER_SPAM = "spam"
        private const val FOLDER_ARCHIVE = "archive"
    }
}
