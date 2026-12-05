package com.anttech.smsapp.sync

import com.anttech.smsapp.data.local.ConversationDao
import com.anttech.smsapp.data.local.ConversationEntity
import com.anttech.smsapp.data.local.DraftDao
import com.anttech.smsapp.data.local.DraftEntity

/** Filing markers to publish only after the surrounding Room transaction commits. */
internal data class SyncFilingResult(
    val appliedFolders: Map<String, String>,
    val restoredDrafts: Set<String>,
)

/** Applies peer folder and draft state within the caller's Room transaction. */
internal class SyncFilingMerger(
    private val conversationDao: ConversationDao,
    private val draftDao: DraftDao,
    private val settings: SyncSettings,
) {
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
    suspend fun apply(states: List<SyncConversation>): SyncFilingResult {
        val appliedFolders = mutableMapOf<String, String>()
        val restoredDrafts = mutableSetOf<String>()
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
        return SyncFilingResult(appliedFolders, restoredDrafts)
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


    private companion object {
        const val FOLDER_SPAM = "spam"
        const val FOLDER_ARCHIVE = "archive"
    }
}
