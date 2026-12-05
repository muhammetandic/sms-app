package com.anttech.smsapp.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.anttech.smsapp.R
import com.anttech.smsapp.notify.NotificationActionReceiver
import com.anttech.smsapp.sync.SyncStatus

/**
 * Notification action to its label, in display order. The action strings come
 * from [NotificationActionReceiver] so the screen cannot offer an action the
 * receiver does not understand; the order here is the one the screen shows.
 */
internal val NOTIFICATION_ACTION_LABELS = listOf(
    NotificationActionReceiver.ACTION_REPLY to R.string.notification_action_reply,
    NotificationActionReceiver.ACTION_MARK_READ to R.string.notification_action_read,
    NotificationActionReceiver.ACTION_MARK_SPAM to R.string.notification_action_spam,
    NotificationActionReceiver.ACTION_DELETE to R.string.notification_action_delete,
)

/**
 * The one line under the switch that says whether the last attempt worked.
 *
 * Kept as a `when` over the stored status rather than a stored message: the
 * persisted state must not carry user-facing text, or a translation change
 * would leave old English behind in a preference.
 */
@Composable
internal fun syncStatusText(state: SettingsUiState): String = when (state.syncStatus) {
    SyncStatus.NEVER -> stringResource(R.string.settings_sync_never)

    SyncStatus.SUCCESS -> if (state.syncLastMergedCount > 0) {
        // A plural, because "merged 1 messages" is the kind of wrong the whole
        // translated file exists to avoid.
        pluralStringResource(
            R.plurals.settings_sync_success,
            state.syncLastMergedCount,
            state.syncLastMergedCount,
        )
    } else {
        stringResource(R.string.settings_sync_success_none)
    }

    SyncStatus.NEEDS_SIGN_IN -> stringResource(R.string.settings_sync_needs_sign_in)

    SyncStatus.FAILED -> state.syncLastError
        ?.let { stringResource(R.string.settings_sync_failed_detail, it) }
        ?: stringResource(R.string.settings_sync_failed)
}

@Composable
internal fun NotificationActionSetting(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/** One selectable SIM option: a radio button to the left, its names to the right. */
@Composable
internal fun SubscriptionRow(
    label: CharSequence,
    secondary: CharSequence?,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            // The whole row is the radio button: the reachable node announces
            // the label and its checked state instead of an unlabelled circle.
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = label.toString(),
                style = MaterialTheme.typography.bodyLarge,
            )
            if (!secondary.isNullOrEmpty()) {
                Text(
                    text = secondary.toString(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * A titled group of settings, wrapped in the tonal surface the conversation
 * rows use so the list reads as cards rather than floating text.
 */
@Composable
internal fun SettingsSection(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Medium,
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Box(modifier = Modifier.padding(16.dp)) { content() }
        }
    }
}
