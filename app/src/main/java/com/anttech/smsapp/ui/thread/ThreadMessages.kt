package com.anttech.smsapp.ui.thread

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.anttech.smsapp.R
import com.anttech.smsapp.data.local.MessageStatus
import com.anttech.smsapp.ui.TimeFormat
import com.anttech.smsapp.ui.components.LinkifiedText

@Composable
internal fun MessageList(
    messages: List<MessageBubble>,
    initialMessageId: Long? = null,
    onLongPress: (MessageBubble) -> Unit,
    onResendMessage: (Long) -> Unit,
    onMessageNumber: (String) -> Unit,
    resolveContactName: (suspend (String) -> String?)? = null,
) {
    val listState = rememberLazyListState()
    var hasInitialPosition by remember(initialMessageId) { mutableStateOf(false) }
    var previousRowsSize by remember(initialMessageId) { mutableStateOf(0) }

    val todayLabel = stringResource(R.string.date_today)
    val yesterdayLabel = stringResource(R.string.date_yesterday)

    // The list rows - a sticky day separator plus its bubbles - are derived from
    // the messages, not from the frame. Building them inline in the LazyColumn
    // scope ran a date comparison, and for a separator a zone lookup and format,
    // for every message on every recomposition, so an in-flight send flipping a
    // flag redid the whole thread's date math. Keying the work to the messages
    // keeps it off the recomposition path.
    val rows = remember(messages, todayLabel, yesterdayLabel) {
        val zone = TimeFormat.defaultZone()
        val locale = TimeFormat.defaultLocale()
        buildList {
            var previousSentAt: Long? = null
            messages.forEach { bubble ->
                val needsSeparator = previousSentAt == null ||
                    !TimeFormat.isSameDay(previousSentAt, bubble.sentAt, zone)
                if (needsSeparator) {
                    val label = TimeFormat.dateSeparator(
                        timestampMillis = bubble.sentAt,
                        todayLabel = todayLabel,
                        yesterdayLabel = yesterdayLabel,
                        zone = zone,
                        locale = locale,
                    )
                    add(ThreadRow.Separator(key = "sep_${bubble.sentAt}", label = label))
                }
                previousSentAt = bubble.sentAt
                add(ThreadRow.Message(key = bubble.id, bubble = bubble))
            }
        }
    }

    // If an initialMessageId was requested (e.g. from search), scroll directly
    // to that message instead of the newest one. The separators are already
    // interleaved in [rows], so a message's index there is its list index.
    // Afterwards, only follow new rows when the reader was still near the
    // bottom; scrolling up to read history must not be yanked away by an
    // incoming message.
    LaunchedEffect(messages.size, initialMessageId) {
        if (messages.isEmpty()) return@LaunchedEffect
        if (!hasInitialPosition) {
            val target = initialMessageId?.let { id ->
                rows.indexOfFirst { it is ThreadRow.Message && it.bubble.id == id }
            } ?: -1
            listState.scrollToItem(if (target >= 0) target else rows.lastIndex)
            hasInitialPosition = true
            previousRowsSize = rows.lastIndex
            return@LaunchedEffect
        }
        val lastVisibleIndex = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index
            ?: listState.firstVisibleItemIndex
        if (shouldFollowNewMessages(previousRowsSize, lastVisibleIndex)) {
            listState.animateScrollToItem(rows.lastIndex)
        }
        previousRowsSize = rows.lastIndex
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .testTag(ThreadTestTags.MESSAGE_LIST),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        rows.forEach { row ->
            when (row) {
                is ThreadRow.Separator -> stickyHeader(key = row.key) {
                    DateSeparator(label = row.label)
                }

                is ThreadRow.Message -> item(key = row.key) {
                    MessageBubbleRow(
                        bubble = row.bubble,
                        onLongPress = { onLongPress(row.bubble) },
                        onResend = { onResendMessage(row.bubble.id) },
                        onMessageNumber = onMessageNumber,
                        resolveContactName = resolveContactName,
                    )
                }
            }
        }
    }
}

/**
 * One entry in the message list: a sticky day header or a message bubble.
 *
 * Modelling the list as rows rather than recomputing the separator positions
 * inside the LazyColumn scope keeps the date math off the recomposition path and
 * gives every entry a stable key. Separator and message keys cannot collide: one
 * is a prefixed string, the other a row id.
 */
private sealed interface ThreadRow {
    val key: Any

    data class Separator(override val key: Any, val label: String) : ThreadRow

    data class Message(override val key: Any, val bubble: MessageBubble) : ThreadRow
}

/**
 * Sticky day header separating groups of messages in the thread.
 *
 * Floats at the top of the visible area as the user scrolls through a day's
 * messages, giving temporal context without cluttering individual bubbles.
 */
@Composable
private fun DateSeparator(label: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = MaterialTheme.shapes.small,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubbleRow(
    bubble: MessageBubble,
    onLongPress: () -> Unit,
    onResend: () -> Unit,
    onMessageNumber: (String) -> Unit,
    resolveContactName: (suspend (String) -> String?)? = null,
) {
    // The accessibility label folds the whole body into a format string, so
    // rebuilding it on every recomposition copies every bubble's body again.
    // Keyed to the bubble and the Resources so a locale change still re-reads it.
    val resources = LocalResources.current
    val description = remember(bubble.isOutgoing, bubble.timestampLabel, bubble.body, resources) {
        resources.getString(
            if (bubble.isOutgoing) R.string.thread_outgoing_description else R.string.thread_incoming_description,
            bubble.timestampLabel,
            bubble.body,
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (bubble.isOutgoing) Arrangement.End else Arrangement.Start,
    ) {
        // The leading corner is squared off on the sender's side, so
        // consecutive bubbles read as one group rather than a column of
        // identical pills. 28dp on the long edges is the Material 3 bubble
        // radius; start/top/bottom-left is zeroed for outgoing messages,
        // top-right/bottom-right for incoming.
        val shape = if (bubble.isOutgoing) {
            RoundedCornerShape(topStart = 0.dp, topEnd = 28.dp, bottomEnd = 28.dp, bottomStart = 28.dp)
        } else {
            RoundedCornerShape(topStart = 28.dp, topEnd = 0.dp, bottomEnd = 28.dp, bottomStart = 28.dp)
        }

        Surface(
            color = if (bubble.isOutgoing) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
            contentColor = if (bubble.isOutgoing) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            shape = shape,
            modifier = Modifier
                .fillMaxWidth(0.85f)
                .combinedClickable(
                    onClick = {
                        if (bubble.isOutgoing && bubble.status == MessageStatus.FAILED) {
                            onResend()
                        }
                    },
                    onLongClick = onLongPress,
                )
                .semantics(mergeDescendants = true) { contentDescription = description },
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                // URLs, emails, WhatsApp links, phone numbers and coordinates
                // are tappable inside the bubble. The body stays plain text in
                // the accessibility label, which already reads out the message.
                if (bubble.body.isNotBlank()) {
                    LinkifiedText(
                        text = bubble.body,
                        style = MaterialTheme.typography.bodyLarge,
                        onMessage = onMessageNumber,
                        resolveContactName = resolveContactName,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = bubble.timestampLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    StatusLabel(status = bubble.status)
                    if (bubble.isOutgoing && bubble.status == MessageStatus.FAILED) {
                        IconButton(
                            onClick = onResend,
                            modifier = Modifier.size(24.dp).padding(start = 4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = stringResource(R.string.message_action_resend),
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusLabel(status: MessageStatus) {
    val label = when (status) {
        MessageStatus.SENDING -> stringResource(R.string.thread_status_sending)
        MessageStatus.SENT -> stringResource(R.string.thread_status_sent)
        MessageStatus.DELIVERED -> stringResource(R.string.thread_status_delivered)
        MessageStatus.FAILED -> stringResource(R.string.thread_status_failed)
    }

    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = if (status == MessageStatus.FAILED) {
            MaterialTheme.colorScheme.error
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
    )
}

/**
 * Bottom sheet for a long-pressed message: what is known about the message, and
 * what can be done with it. Details live here rather than behind a second
 * dialog so one long-press answers both "what happened to this?" and "what now?".
 */
