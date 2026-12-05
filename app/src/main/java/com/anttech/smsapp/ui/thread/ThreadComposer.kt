package com.anttech.smsapp.ui.thread

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.anttech.smsapp.R
import com.anttech.smsapp.sms.send.SmsSegments

@Composable
internal fun Composer(
    draft: String,
    onDraftChange: (String) -> Unit,
    isSending: Boolean,
    onSubmit: (String) -> Unit,
) {
    val draftLabel = stringResource(R.string.thread_composer_description)
    val sendLabel = stringResource(R.string.thread_send)
    val hint = stringResource(R.string.thread_draft_hint)
    val canSend = draft.isNotBlank() && !isSending

    Surface(
        tonalElevation = 3.dp,
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag(ThreadTestTags.COMPOSER),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = onDraftChange,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(ThreadTestTags.DRAFT_FIELD)
                            .semantics { contentDescription = draftLabel },
                        placeholder = { Text(hint) },
                        shape = RoundedCornerShape(12.dp),
                        maxLines = 5,
                        enabled = !isSending,
                    )

                    if (draft.isNotEmpty()) {
                        // Warns before a send that will cost several messages.
                        // A blank field has no counter to show.
                        val estimate = SmsSegments.estimate(draft)
                        val counter = if (estimate.segments > 1) {
                            pluralStringResource(
                                R.plurals.thread_segment_parts,
                                estimate.segments,
                                estimate.usedInCurrentSegment,
                                estimate.segmentLimit,
                                estimate.segments,
                            )
                        } else {
                            stringResource(
                                R.string.thread_segment_counter,
                                estimate.usedInCurrentSegment,
                                estimate.segmentLimit,
                            )
                        }
                        Text(
                            text = counter,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .align(Alignment.End)
                                .padding(top = 2.dp, end = 4.dp)
                                .testTag(ThreadTestTags.SEGMENT_COUNTER),
                        )
                    }
                }

                FilledIconButton(
                    onClick = {
                        val body = draft
                        onDraftChange("")
                        onSubmit(body)
                    },
                    enabled = canSend,
                    modifier = Modifier
                        .testTag(ThreadTestTags.SEND_BUTTON)
                        .semantics { contentDescription = sendLabel },
                ) {
                    if (isSending) {
                        CircularProgressIndicator(
                            modifier = Modifier.padding(4.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(imageVector = Icons.AutoMirrored.Filled.Send, contentDescription = null)
                    }
                }
            }
        }
    }
}
