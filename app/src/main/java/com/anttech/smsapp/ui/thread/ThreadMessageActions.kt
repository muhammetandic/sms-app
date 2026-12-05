package com.anttech.smsapp.ui.thread

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.anttech.smsapp.R
import com.anttech.smsapp.data.local.MessageStatus
import com.anttech.smsapp.sms.send.ResultCode
import com.anttech.smsapp.ui.TimeFormat
import com.anttech.smsapp.ui.theme.iconDelete
import com.anttech.smsapp.ui.theme.iconNeutral
import com.anttech.smsapp.ui.theme.iconSend

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MessageBubbleSheet(
    bubble: MessageBubble,
    canDelete: Boolean,
    onDismiss: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onForward: () -> Unit,
    onResend: () -> Unit,
    onDelete: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp)) {
            Text(
                text = stringResource(R.string.message_details_title),
                style = MaterialTheme.typography.titleMedium,
            )

            val sentLabel = stringResource(R.string.message_details_sent_at)
            val deliveredLabel = stringResource(R.string.message_details_delivered_at)
            val partsLabel = pluralStringResource(R.plurals.message_details_parts, bubble.partCount, bubble.partCount)
            val partsTitle = stringResource(R.string.message_details_parts_title)

            DetailRow(sentLabel, bubble.timestampLabel)
            bubble.deliveredAt?.let {
                DetailRow(deliveredLabel, TimeFormat.messageTimestamp(it, locale = TimeFormat.defaultLocale()))
            }
            if (bubble.partCount > 1) {
                DetailRow(partsTitle, partsLabel)
            }
            bubble.simSlot?.let {
                DetailRow(stringResource(R.string.message_details_sim), it.toString())
            }
            bubble.errorCode?.let {
                ResultCode.fromPlatformCode(it)
                    .takeIf { status -> status != ResultCode.UNKNOWN }
                    ?.let { status -> DetailRow(stringResource(R.string.message_details_error), status.name) }
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

        SheetAction(
            // Wrapped in Icon so the vector is drawn and tinted; a bare
            // painterResource() only builds a Painter and renders nothing.
            icon = { Icon(painterResource(R.drawable.ic_action_copy), contentDescription = null) },
            label = stringResource(R.string.message_action_copy),
            onClick = onCopy,
        )
        SheetAction(
            icon = { Icon(Icons.Filled.Share, contentDescription = null) },
            label = stringResource(R.string.message_action_share),
            onClick = onShare,
        )
        SheetAction(
            icon = { Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null) },
            label = stringResource(R.string.message_action_forward),
            iconColor = MaterialTheme.colorScheme.iconSend,
            onClick = onForward,
        )
        if (bubble.isOutgoing && bubble.status == MessageStatus.FAILED) {
            SheetAction(
                icon = { Icon(Icons.Filled.Refresh, contentDescription = null) },
                label = stringResource(R.string.message_action_resend),
                iconColor = MaterialTheme.colorScheme.iconSend,
                onClick = onResend,
            )
        }
        if (canDelete) {
            SheetAction(
                icon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                label = stringResource(R.string.dialog_delete),
                labelColor = MaterialTheme.colorScheme.error,
                iconColor = MaterialTheme.colorScheme.iconDelete,
                onClick = onDelete,
            )
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun SheetAction(
    icon: @Composable () -> Unit,
    label: String,
    onClick: () -> Unit,
    labelColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface,
    iconColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.iconNeutral,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // The slot draws an Icon with its default tint, which reads
        // LocalContentColor; providing the hue here colours every action without
        // each call site having to remember to set one.
        CompositionLocalProvider(LocalContentColor provides iconColor) { icon() }
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = labelColor,
        )
    }
}
