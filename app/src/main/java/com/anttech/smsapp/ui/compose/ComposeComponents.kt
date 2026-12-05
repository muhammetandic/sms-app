package com.anttech.smsapp.ui.compose

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.anttech.smsapp.R
import com.anttech.smsapp.sms.send.SendValidator
import com.anttech.smsapp.ui.theme.iconNeutral

@Composable
internal fun RecipientEditor(
    state: ComposeUiState,
    onRecipientInputChanged: (String) -> Unit,
    onCommitRecipient: () -> Unit,
    onRemoveRecipient: (String) -> Unit,
    onPickContact: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val recipientLabel = stringResource(R.string.compose_recipient_label)
    val removeRecipientLabel = stringResource(R.string.compose_remove_recipient)
    // A recipient resolved to a contact is drawn as a chip carrying the
    // name; the address stays in the state and is what gets sent. The
    // chip's only action is its remove button.
    val recipients = recipientAddresses(state.recipient)
    if (recipients.isNotEmpty()) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (address in recipients) {
                InputChip(
                    selected = false,
                    onClick = {},
                    enabled = !state.isSending,
                    label = { Text(state.recipientNames[address] ?: address) },
                    trailingIcon = {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = removeRecipientLabel,
                            tint = MaterialTheme.colorScheme.iconNeutral,
                            modifier = Modifier
                                .size(InputChipDefaults.IconSize)
                                .clickable(enabled = !state.isSending) {
                                    onRemoveRecipient(address)
                                },
                        )
                    },
                )
            }
        }
    }

    // The "To" field only ever holds the address being typed; committed
    // recipients have moved into chips above it.
    OutlinedTextField(
        value = state.recipientInput,
        onValueChange = onRecipientInputChanged,
        label = { Text(stringResource(R.string.compose_recipient_hint)) },
        trailingIcon = {
            IconButton(
                onClick = onPickContact,
                enabled = !state.isSending,
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = stringResource(R.string.compose_pick_contact),
                    tint = MaterialTheme.colorScheme.iconNeutral,
                )
            }
        },
        shape = RoundedCornerShape(12.dp),
        singleLine = true,
        enabled = !state.isSending,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Phone,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(
            onDone = {
                onCommitRecipient()
                focusManager.clearFocus()
            },
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(ComposeTestTags.RECIPIENT_FIELD)
            .semantics { contentDescription = recipientLabel },
    )
}

/**
 * The (translatable) wording for a compose error, chosen here rather than in
 * the ViewModel so the state stays free of English text.
 */
@Composable
internal fun composeErrorText(error: ComposeError): String = when (error) {
    ComposeError.SendFailed -> stringResource(R.string.thread_send_failed)
    is ComposeError.Invalid -> when (error.reason) {
        SendValidator.Reason.EMPTY_RECIPIENT -> stringResource(R.string.compose_error_no_recipient)
        SendValidator.Reason.UNPARSEABLE_RECIPIENT ->
            stringResource(R.string.compose_error_bad_recipient)
        SendValidator.Reason.EMPTY_BODY -> stringResource(R.string.compose_error_empty_body)
        SendValidator.Reason.BODY_TOO_LONG ->
            pluralStringResource(
                R.plurals.compose_error_body_too_long,
                SendValidator.MAX_BODY_LENGTH,
                SendValidator.MAX_BODY_LENGTH,
            )
    }
}
