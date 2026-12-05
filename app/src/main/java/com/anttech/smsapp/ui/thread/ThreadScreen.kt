package com.anttech.smsapp.ui.thread

import android.content.ClipData
import android.content.Intent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.anttech.smsapp.R
import com.anttech.smsapp.ui.components.ReadOnlyBanner
import com.anttech.smsapp.ui.theme.iconMute
import com.anttech.smsapp.ui.theme.iconNeutral
import kotlinx.coroutines.launch

/** Null means Room has not answered yet; never seed the field from that. */
internal fun shouldSeedDraft(persistedDraft: String?, seeded: Boolean, touched: Boolean): Boolean =
    persistedDraft != null && !seeded && !touched

/** Follow new rows only while the reader is still at the bottom of the thread. */
internal fun shouldFollowNewMessages(previousRowsSize: Int, lastVisibleIndex: Int): Boolean =
    lastVisibleIndex >= previousRowsSize - 2

class ThreadTestTags {
    companion object {
        const val DRAFT_FIELD = "thread_draft_field"
        const val SEND_BUTTON = "thread_send_button"
        const val COMPOSER = "thread_composer"
        const val MESSAGE_LIST = "thread_message_list"
        const val SEGMENT_COUNTER = "thread_segment_counter"
    }
}

@Composable
fun ThreadRoute(
    viewModel: ThreadViewModel,
    recipient: String,
    contactName: String? = null,
    initialMessageId: Long? = null,
    resolveContactName: (suspend (String) -> String?)? = null,
    roleHeldNow: Boolean,
    onBack: () -> Unit,
    onRequestSmsRole: () -> Unit,
    onForward: (String) -> Unit,
    onMessageNumber: (String) -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val sendFailedMessage = stringResource(R.string.thread_send_failed)

    LaunchedEffect(roleHeldNow) { viewModel.refreshRole() }

    // The role can be revoked from system settings while this screen sits in
    // the back stack, and both the read-only banner and the composer's enabled
    // state key off it. Re-read on resume: the value captured when the ViewModel
    // was created would otherwise outlive the revocation for as long as this
    // thread stays open.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(viewModel, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshRole()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // The composer's text lives here so it can be seeded from the stored draft
    // and pushed back into the store on every change. The seeding runs once; the
    // echo of a keystroke (the store answering our own save) must not reset the
    // field while the user is typing.
    val persistedDraft by viewModel.draft.collectAsStateWithLifecycle()
    var draftText by rememberSaveable { mutableStateOf("") }
    var draftSeeded by remember { mutableStateOf(false) }
    var draftTouched by remember { mutableStateOf(false) }
    LaunchedEffect(persistedDraft) {
        // The flow emits null before Room has spoken. Seeding on that first
        // value would lock the field to an empty string and drop a stored draft
        // that arrives a frame later. A keystroke also wins over a late echo.
        if (shouldSeedDraft(persistedDraft, draftSeeded, draftTouched)) {
            draftText = persistedDraft.orEmpty()
            draftSeeded = true
        }
    }

    LaunchedEffect(state.lastFailure) {
        state.lastFailure?.let {
            snackbarHostState.showSnackbar(sendFailedMessage)
            viewModel.dismissFailure()
        }
    }

    // Deleting the last message empties the thread, and the repository removes
    // the empty conversation with it. Pop back once a thread that held messages
    // becomes empty, instead of stranding the user on an empty screen. The flag
    // guards the initial empty frame (before Room has emitted), so a thread that
    // is already empty when it opens stays put.
    var sawMessage by remember { mutableStateOf(false) }
    LaunchedEffect(state.messages.isNotEmpty()) {
        if (state.messages.isNotEmpty()) sawMessage = true
    }
    LaunchedEffect(state.messages.isEmpty()) {
        if (state.messages.isEmpty() && sawMessage) onBack()
    }

    ThreadScreen(
        state = state,
        snackbarHostState = snackbarHostState,
        recipient = recipient,
        contactName = contactName,
        initialMessageId = initialMessageId,
        resolveContactName = resolveContactName,
        onBack = onBack,
        draft = draftText,
        onDraftChange = { text ->
            draftText = text
            draftTouched = true
            viewModel.onDraftChanged(text)
        },
        onSubmit = { body ->
            viewModel.onDraftSubmitted(body)
            draftText = ""
        },
        onRequestSmsRole = onRequestSmsRole,
        onDeleteMessage = viewModel::deleteMessage,
        onResendMessage = viewModel::resendMessage,
        onForward = onForward,
        onToggleMuted = viewModel::toggleMuted,
        onMessageNumber = onMessageNumber,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThreadScreen(
    state: ThreadUiState,
    snackbarHostState: SnackbarHostState,
    recipient: String,
    contactName: String? = null,
    initialMessageId: Long? = null,
    resolveContactName: (suspend (String) -> String?)? = null,
    onBack: () -> Unit,
    draft: String,
    onDraftChange: (String) -> Unit,
    onSubmit: (String) -> Unit,
    onRequestSmsRole: () -> Unit,
    onDeleteMessage: (Long) -> Unit,
    onResendMessage: (Long) -> Unit,
    onForward: (String) -> Unit,
    onToggleMuted: () -> Unit,
    onMessageNumber: (String) -> Unit,
) {
    // The bubble the user long-pressed, held until the action sheet is answered.
    var selectedBubble by remember { mutableStateOf<MessageBubble?>(null) }

    // The bubble offered for deletion, held until the confirmation dialog is
    // answered. Deleting a message is permanent, so it is never implicit.
    var pendingDelete by remember { mutableStateOf<MessageBubble?>(null) }

    val clipboard = LocalClipboard.current
    val clipboardScope = rememberCoroutineScope()
    val context = LocalContext.current
    val copiedLabel = stringResource(R.string.message_copied)
    // Each copy is a new trigger; a state change re-runs the one-shot snackbar,
    // and 0 means nothing to show yet. A plain Boolean would not re-fire for a
    // second consecutive copy.
    var copiedNotice by remember { mutableLongStateOf(0L) }
    LaunchedEffect(copiedNotice) {
        if (copiedNotice > 0) snackbarHostState.showSnackbar(copiedLabel)
    }

    // Naming the correspondent beats a generic "Messages" heading: it is the
    // one thing that tells you which thread you are in. Resolved outside the
    // title lambda because the fallback resource has to be read either way.
    val genericTitle = stringResource(R.string.conversations_title)
    val title = contactName ?: recipient.ifBlank { genericTitle }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    val backLabel = stringResource(R.string.thread_back)
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = backLabel,
                            tint = MaterialTheme.colorScheme.iconNeutral,
                        )
                    }
                },
                actions = {
                    // The glyph reflects the current state (bell = alerts on,
                    // struck-through bell = silenced) while the label names the
                    // action a tap performs, so the toggle reads correctly
                    // before and after it is pressed.
                    val muted = state.isMuted
                    IconButton(onClick = onToggleMuted) {
                        Icon(
                            painter = painterResource(
                                if (muted) {
                                    R.drawable.ic_action_mute
                                } else {
                                    R.drawable.ic_action_notifications
                                },
                            ),
                            contentDescription = stringResource(
                                if (muted) R.string.thread_unmute else R.string.thread_mute,
                            ),
                            // A silenced thread is the one with something to say:
                            // it takes the muted hue while the ordinary bell stays
                            // neutral, so the two states never read alike.
                            tint = if (muted) {
                                MaterialTheme.colorScheme.iconMute
                            } else {
                                MaterialTheme.colorScheme.iconNeutral
                            },
                        )
                    }
                },
                scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior(),
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (state.canSend) {
                Composer(
                    draft = draft,
                    onDraftChange = onDraftChange,
                    isSending = state.isSending,
                    onSubmit = onSubmit,
                )
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .navigationBarsPadding(),
        ) {
            if (state.isReadOnly) {
                ReadOnlyBanner(onAction = onRequestSmsRole)
            }

            Box(modifier = Modifier.fillMaxSize()) {
                if (state.messages.isEmpty()) {
                    Text(
                        text = stringResource(R.string.thread_empty),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.Center),
                    )
                } else {
                    MessageList(
                        messages = state.messages,
                        initialMessageId = initialMessageId,
                        onLongPress = { selectedBubble = it },
                        onResendMessage = onResendMessage,
                        onMessageNumber = onMessageNumber,
                        resolveContactName = resolveContactName,
                    )
                }
            }
        }
    }

    selectedBubble?.let { bubble ->
        MessageBubbleSheet(
            bubble = bubble,
            canDelete = !state.isReadOnly,
            onDismiss = { selectedBubble = null },
            onCopy = {
                selectedBubble = null
                // Clipboard writes are suspend now; the sheet dismisses at once
                // and the copy lands on the composition's scope.
                clipboardScope.launch {
                    clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(null, bubble.body)))
                }
                copiedNotice += 1
            },
            onShare = {
                selectedBubble = null
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, bubble.body)
                }
                runCatching { context.startActivity(Intent.createChooser(share, null)) }
            },
            onForward = {
                selectedBubble = null
                onForward(bubble.body)
            },
            onResend = {
                selectedBubble = null
                onResendMessage(bubble.id)
            },
            onDelete = {
                selectedBubble = null
                pendingDelete = bubble
            },
        )
    }

    pendingDelete?.let { bubble ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.delete_message_title)) },
            text = { Text(stringResource(R.string.delete_message_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDelete = null
                        if (!state.isReadOnly) onDeleteMessage(bubble.id)
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Text(stringResource(R.string.dialog_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(stringResource(R.string.dialog_cancel))
                }
            },
        )
    }
}
