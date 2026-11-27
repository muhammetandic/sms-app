package com.anttech.smsapp.notify

/**
 * Lines still represented by a conversation's notification.
 *
 * The notification is a view of unread mail, not a copy of the store: a line
 * belongs here from the moment it alerts until the alert goes away through a
 * read, spam, delete or swipe. Keeping it in memory lets the next message
 * extend the existing `MessagingStyle` group instead of replacing it, which is
 * what makes a burst from one sender expandable in the shade.
 *
 * The cap bounds a conversation that is left unread for a very long time. Only
 * the newest lines can be visible in the shade anyway, so dropping the oldest
 * ones loses no message from the store - just text the user can no longer see.
 */
internal object NotificationHistory {

    internal data class Line(val body: String, val timestampMillis: Long)

    private val lock = Any()
    private val byConversation = mutableMapOf<Long, ArrayDeque<Line>>()

    /** Appends a line and returns the whole group to render. */
    fun record(conversationId: Long?, line: Line): List<Line> = synchronized(lock) {
        val lines = byConversation.getOrPut(key(conversationId)) { ArrayDeque() }
        if (lines.size >= MAX_LINES) lines.removeFirst()
        lines.addLast(line)
        lines.toList()
    }

    /** Reads the group without changing it, for re-posts such as a quick reply. */
    fun lines(conversationId: Long?): List<Line> = synchronized(lock) {
        byConversation[key(conversationId)].orEmpty().toList()
    }

    /** Drops the group when its notification leaves the shade. */
    fun clear(conversationId: Long?) = synchronized(lock) {
        byConversation.remove(key(conversationId))
    }

    private fun key(conversationId: Long?): Long = conversationId ?: NO_CONVERSATION

    private const val NO_CONVERSATION = -1L
    private const val MAX_LINES = 50
}
