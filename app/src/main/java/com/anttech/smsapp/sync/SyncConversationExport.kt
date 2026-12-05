package com.anttech.smsapp.sync

import com.anttech.smsapp.data.local.ConversationDao
import com.anttech.smsapp.data.local.DraftDao

/**
 * Every conversation with the drafts that belong to it, ready for the wire.
 *
 * Two queries rather than a join because a conversation can hold several
 * drafts: a join would repeat the conversation row per draft, and grouping
 * here keeps one record per thread.
 */
internal suspend fun exportSyncConversations(
    conversationDao: ConversationDao,
    draftDao: DraftDao,
): List<SyncConversation> {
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
