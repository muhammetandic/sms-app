package com.anttech.smsapp.ui.conversations

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Badge
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.anttech.smsapp.R
import com.anttech.smsapp.ui.theme.OnAvatarColor
import com.anttech.smsapp.ui.theme.avatarColorFor
import com.anttech.smsapp.ui.theme.iconMute
import com.anttech.smsapp.ui.theme.iconPin

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ConversationItem(
    row: ConversationRow,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    selected: Boolean = false,
    showPin: Boolean = false,
    trailingAction: (@Composable () -> Unit)? = null,
) {
    // The row is one accessibility node: a screen reader should announce sender,
    // preview, time and unread count as a single item rather than four fragments.
    val unreadLabel = if (row.unreadCount > 0) {
        pluralStringResource(
            R.plurals.conversation_unread_count,
            row.unreadCount,
            row.unreadCount,
        )
    } else {
        ""
    }
    val rowDescription = stringResource(
        R.string.conversation_row_description,
        row.title,
        row.snippet,
        row.timestampLabel,
        unreadLabel,
    )

    // The sender, preview, time and unread count are announced as a single
    // accessibility item rather than four fragments, so the merge is scoped to
    // the text and the trailing column only. The trailing action sits outside
    // it: merging would fold the button into the row's label and leave it
    // unreachable as a button for a screen reader.
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            // The gutter lives here rather than on the list so the inbox and the
            // spam folder, which share this row, stay in step.
            .padding(horizontal = 12.dp, vertical = 3.dp),
        shape = MaterialTheme.shapes.large,
        // A tonal surface is what separates the rows now that the dividers are
        // gone. On a dynamic scheme this role is derived from the wallpaper, so
        // it stays distinct from the scaffold in both light and dark. A selected
        // row trades it for a filled container so the selection reads at a glance.
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                // Long-press enters selection; while selecting, tapping toggles,
                // otherwise a tap opens the conversation.
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (selected) {
                // Selected rows swap the avatar for a filled check so the choice
                // reads like a checkbox. Both are hidden from the accessibility
                // tree: the row still announces sender, preview, time and unread.
                Box(modifier = Modifier.clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
                    Surface(
                        modifier = Modifier.size(40.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                    ) {}
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            } else {
                Avatar(title = row.title, colorKey = row.address)
            }

            Row(
                modifier = Modifier
                    .weight(1f)
                    .semantics(mergeDescendants = true) { contentDescription = rowDescription },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = row.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (row.unreadCount > 0) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (row.isGroup) {
                        Text(
                            text = stringResource(R.string.conversations_group_label),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                    Text(
                        text = row.snippet,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (showPin && row.isPinned) {
                            // The pin means nothing to a screen reader here, so it
                            // stays out of the announcement rather than repeating
                            // itself on every pinned row.
                            Icon(
                                painter = painterResource(R.drawable.ic_action_pin),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.iconPin,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        if (row.isMuted) {
                            // Same reasoning as the pin: the label already names the
                            // thread, and a bell-off glyph adds nothing for a screen
                            // reader beyond repetition.
                            Icon(
                                painter = painterResource(R.drawable.ic_action_mute),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.iconMute,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        Text(
                            text = row.timestampLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (row.unreadCount > 0) {
                        // The count is already spoken by the row label, so the badge
                        // itself stays out of the announcement.
                        Box(modifier = Modifier.clearAndSetSemantics { }) {
                            Badge { Text(row.unreadCount.toString()) }
                        }
                    }
                }
            }

            trailingAction?.invoke()
        }
    }
}

/**
 * Leading circle carrying the sender's first character.
 *
 * The fill is picked per sender from [AvatarColors], keyed on the stored address
 * so a row keeps its colour once a contact name resolves. Hidden from the
 * accessibility tree because the row label already names the sender, and this
 * would repeat it.
 */
@Composable
internal fun Avatar(title: String, colorKey: String = title, size: Dp = 40.dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clearAndSetSemantics { },
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.matchParentSize(),
            shape = CircleShape,
            color = avatarColorFor(colorKey),
        ) {}
        Text(
            text = title.firstOrNull()?.uppercase() ?: "?",
            style = MaterialTheme.typography.titleMedium,
            color = OnAvatarColor,
        )
    }
}

@Composable
internal fun EmptyConversations() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            text = stringResource(R.string.conversations_empty),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
