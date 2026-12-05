package com.anttech.smsapp.ui.conversations

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.anttech.smsapp.R
import com.anttech.smsapp.ui.theme.iconNeutral
import com.anttech.smsapp.ui.theme.iconPin
import com.anttech.smsapp.ui.theme.iconRead
import com.anttech.smsapp.ui.theme.iconUnread

@Composable
internal fun AppBarMenu(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    overflowLabel: String,
    markAllReadLabel: String,
    settingsLabel: String,
    onMarkAllRead: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    IconButton(onClick = { onExpandedChange(true) }) {
        Icon(
            imageVector = Icons.Filled.MoreVert,
            contentDescription = overflowLabel,
            tint = MaterialTheme.colorScheme.iconNeutral,
        )
    }
    DropdownMenu(expanded = expanded, onDismissRequest = { onExpandedChange(false) }) {
        DropdownMenuItem(
            text = { Text(markAllReadLabel) },
            leadingIcon = {
                Icon(
                    painter = painterResource(R.drawable.ic_action_mark_read),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.iconRead,
                )
            },
            onClick = {
                onExpandedChange(false)
                onMarkAllRead()
            },
        )
        DropdownMenuItem(
            text = { Text(settingsLabel) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Filled.Settings,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.iconNeutral,
                )
            },
            onClick = {
                onExpandedChange(false)
                onOpenSettings()
            },
        )
    }
}

/**
 * The ⋮ menu while conversations are selected: pin and the two
 * read-state actions, which are batch operations on the selection.
 *
 * The title is the pin's own label because a mixed batch pins and an
 * all-pinned batch unpins, so the entry has to say which way it will
 * go rather than carrying a fixed "pin" word.
 */
@Composable
internal fun SelectionMenu(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    allPinned: Boolean,
    pinLabel: String,
    markUnreadLabel: String,
    markReadLabel: String,
    onTogglePinned: () -> Unit,
    onMarkUnread: () -> Unit,
    onMarkRead: () -> Unit,
) {
    IconButton(onClick = { onExpandedChange(true) }) {
        Icon(
            imageVector = Icons.Filled.MoreVert,
            contentDescription = stringResource(R.string.app_bar_overflow),
            tint = MaterialTheme.colorScheme.iconNeutral,
        )
    }
    DropdownMenu(expanded = expanded, onDismissRequest = { onExpandedChange(false) }) {
        DropdownMenuItem(
            text = { Text(pinLabel) },
            leadingIcon = {
                Icon(
                    painter = painterResource(R.drawable.ic_action_pin),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.iconPin,
                )
            },
            onClick = {
                onExpandedChange(false)
                onTogglePinned()
            },
        )
        DropdownMenuItem(
            text = { Text(markUnreadLabel) },
            leadingIcon = {
                Icon(
                    painter = painterResource(R.drawable.ic_action_unread),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.iconUnread,
                )
            },
            onClick = {
                onExpandedChange(false)
                onMarkUnread()
            },
        )
        DropdownMenuItem(
            text = { Text(markReadLabel) },
            leadingIcon = {
                Icon(
                    painter = painterResource(R.drawable.ic_action_mark_read),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.iconRead,
                )
            },
            onClick = {
                onExpandedChange(false)
                onMarkRead()
            },
        )
    }
}

/**
 * One conversation row, shared by the inbox and the spam folder.
 *
 * [trailingAction] carries the per-row control the spam folder needs; the inbox
 * passes nothing, because a conversation in the inbox has nothing to undo.
 * Selection is rendered in place of the leading avatar, and [showPin] decides
 * whether a pinned conversation advertises its pin.
 */
