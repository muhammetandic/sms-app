package com.anttech.smsapp.ui.conversations

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.anttech.smsapp.R
import com.anttech.smsapp.ui.components.ConfirmDeleteConversations
import com.anttech.smsapp.ui.components.ReadOnlyBanner
import com.anttech.smsapp.ui.components.toggleSelection
import kotlinx.coroutines.launch
import com.anttech.smsapp.ui.theme.iconArchive
import com.anttech.smsapp.ui.theme.iconDelete
import com.anttech.smsapp.ui.theme.iconDrafts
import com.anttech.smsapp.ui.theme.iconNeutral
import com.anttech.smsapp.ui.theme.iconSpam

@Composable
fun ConversationsRoute(
    viewModel: ConversationsViewModel,
    roleHeldNow: Boolean,
    onOpenConversation: (ConversationRow) -> Unit,
    onRequestSmsRole: () -> Unit,
    onResume: () -> Unit,
    onOpenSpam: () -> Unit,
    onOpenDrafts: () -> Unit,
    onOpenArchive: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onCompose: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(roleHeldNow) { viewModel.refreshRole() }

    // Contact names are resolved per address off the Room flow, so they cannot
    // be part of the query. Re-resolved on resume because a name can be added to
    // the device while this screen is in the background. The role is re-read for
    // the same reason: it can be revoked from system settings while the app is
    // paused, and the read-only banner keys off the ViewModel's copy of it.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(viewModel, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshRole()
                onResume()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    ConversationsScreen(
        state = state,
        onOpenConversation = onOpenConversation,
        onRequestSmsRole = onRequestSmsRole,
        onOpenSpam = onOpenSpam,
        onOpenDrafts = onOpenDrafts,
        onOpenArchive = onOpenArchive,
        onOpenSearch = onOpenSearch,
        onOpenSettings = onOpenSettings,
        onCompose = onCompose,
        onDeleteConversations = viewModel::deleteConversations,
        onMoveToSpam = viewModel::moveToSpam,
        onSetPinned = viewModel::setConversationsPinned,
        onMarkUnread = viewModel::markConversationsUnread,
        onMarkRead = viewModel::markConversationsRead,
        onMarkAllRead = viewModel::markAllConversationsRead,
        onArchiveConversations = viewModel::archiveConversations,
        onUndoArchive = viewModel::undoArchive,
        onUndoSpam = viewModel::undoSpam,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConversationsScreen(
    state: ConversationsUiState,
    onOpenConversation: (ConversationRow) -> Unit,
    onRequestSmsRole: () -> Unit,
    onOpenSpam: () -> Unit,
    onOpenDrafts: () -> Unit,
    onOpenArchive: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onCompose: () -> Unit,
    onDeleteConversations: (Set<Long>) -> Unit,
    onMoveToSpam: (Set<Long>) -> Unit,
    onSetPinned: (Set<Long>, Boolean) -> Unit,
    onMarkUnread: (Set<Long>) -> Unit,
    onMarkRead: (Set<Long>) -> Unit,
    onMarkAllRead: () -> Unit,
    onArchiveConversations: (Set<Long>) -> Unit,
    onUndoArchive: (Set<Long>) -> Unit = {},
    onUndoSpam: (Set<Long>) -> Unit = {},
) {
    // Selected conversation ids; an empty set means normal mode, anything else
    // puts the bar into selection mode. Long-pressing a row enters it with that
    // row selected, and tapping rows while it is active toggles them.
    var selectedIds by remember { mutableStateOf(setOf<Long>()) }
    val isSelecting = selectedIds.isNotEmpty()

    // The overflow menus are anchored to the same app-bar button in both
    // modes, so one flag drives whichever menu is currently shown.
    var overflowExpanded by remember { mutableStateOf(false) }

    // The batch being deleted, held until the confirmation dialog is answered.
    // A dialog is required because deletion is permanent.
    var pendingDelete by remember { mutableStateOf<Set<Long>?>(null) }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current

    val closeSelectionLabel = stringResource(R.string.selection_close)
    val pinLabel = stringResource(R.string.conversations_pin)
    val unpinLabel = stringResource(R.string.conversations_unpin)
    val moveToSpamLabel = stringResource(R.string.conversations_move_to_spam)
    val markUnreadLabel = stringResource(R.string.conversations_mark_unread)
    val markReadLabel = stringResource(R.string.conversations_mark_read)
    val moveToArchiveLabel = stringResource(R.string.conversations_move_to_archive)
    val deleteLabel = stringResource(R.string.dialog_delete)
    val overflowLabel = stringResource(R.string.app_bar_overflow)
    val undoLabel = stringResource(R.string.action_undo)

    Scaffold(
        // The list scrolls under the bar, so the bar has to be told the content
        // goes behind it rather than just painting over the top of it.
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (isSelecting) {
                            pluralStringResource(
                                R.plurals.selection_count,
                                selectedIds.size,
                                selectedIds.size,
                            )
                        } else {
                            stringResource(R.string.app_name)
                        },
                    )
                },
                navigationIcon = {
                    if (isSelecting) {
                        IconButton(onClick = { selectedIds = emptySet() }) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = closeSelectionLabel,
                                tint = MaterialTheme.colorScheme.iconNeutral,
                            )
                        }
                    }
                },
                actions = {
                    if (isSelecting) {
                        // Recomputed only when the selection or the list changes:
                        // this sits in the app bar's composition, and filtering
                        // the whole store on every unrelated recomposition (a menu
                        // opening, a snackbar, the dialog) was pure waste.
                        val selectedRows = remember(state.conversations, selectedIds) {
                            state.conversations.filter { it.id in selectedIds }
                        }
                        // All pinned flips to unpin; a mixed or unpinned batch pins.
                        val allPinned = selectedRows.isNotEmpty() && selectedRows.all { it.isPinned }
                        IconButton(onClick = {
                            val affected = selectedIds
                            onMoveToSpam(affected)
                            selectedIds = emptySet()
                            scope.launch {
                                val msg = resources.getQuantityString(
                                    R.plurals.action_marked_spam, affected.size, affected.size
                                )
                                val result = snackbarHostState.showSnackbar(
                                    message = msg,
                                    actionLabel = undoLabel,
                                )
                                if (result == SnackbarResult.ActionPerformed) onUndoSpam(affected)
                            }
                        }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_action_spam),
                                contentDescription = moveToSpamLabel,
                                tint = MaterialTheme.colorScheme.iconSpam,
                            )
                        }
                        IconButton(onClick = {
                            val affected = selectedIds
                            onArchiveConversations(affected)
                            selectedIds = emptySet()
                            scope.launch {
                                val msg = resources.getQuantityString(
                                    R.plurals.action_archived, affected.size, affected.size
                                )
                                val result = snackbarHostState.showSnackbar(
                                    message = msg,
                                    actionLabel = undoLabel,
                                )
                                if (result == SnackbarResult.ActionPerformed) onUndoArchive(affected)
                            }
                        }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_action_archive),
                                contentDescription = moveToArchiveLabel,
                                tint = MaterialTheme.colorScheme.iconArchive,
                            )
                        }
                        if (!state.isReadOnly) {
                            IconButton(onClick = { pendingDelete = selectedIds }) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_action_delete),
                                    contentDescription = deleteLabel,
                                    tint = MaterialTheme.colorScheme.iconDelete,
                                )
                            }
                        }
                        // Pin and the read-state actions sit in the overflow
                        // rather than the bar: with these three plus the close
                        // control, a fifth icon would squeeze the count title
                        // until it ellipsised.
                        SelectionMenu(
                            expanded = overflowExpanded,
                            onExpandedChange = { overflowExpanded = it },
                            allPinned = allPinned,
                            pinLabel = if (allPinned) unpinLabel else pinLabel,
                            markUnreadLabel = markUnreadLabel,
                            markReadLabel = markReadLabel,
                            onTogglePinned = {
                                overflowExpanded = false
                                onSetPinned(selectedIds, !allPinned)
                                selectedIds = emptySet()
                            },
                            onMarkUnread = {
                                overflowExpanded = false
                                onMarkUnread(selectedIds)
                                selectedIds = emptySet()
                            },
                            onMarkRead = {
                                overflowExpanded = false
                                onMarkRead(selectedIds)
                                selectedIds = emptySet()
                            },
                        )
                    } else {
                        IconButton(onClick = onOpenSearch) {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = stringResource(R.string.search_title),
                                tint = MaterialTheme.colorScheme.iconNeutral,
                            )
                        }
                        IconButton(onClick = onOpenSpam) {
                            Icon(
                                painter = painterResource(R.drawable.ic_action_spam),
                                contentDescription = stringResource(R.string.spam_open),
                                tint = MaterialTheme.colorScheme.iconSpam,
                            )
                        }
                        IconButton(onClick = onOpenDrafts) {
                            Icon(
                                painter = painterResource(R.drawable.ic_action_unread),
                                contentDescription = stringResource(R.string.drafts_open),
                                tint = MaterialTheme.colorScheme.iconDrafts,
                            )
                        }
                        IconButton(onClick = onOpenArchive) {
                            Icon(
                                painter = painterResource(R.drawable.ic_action_archive),
                                contentDescription = stringResource(R.string.archive_open),
                                tint = MaterialTheme.colorScheme.iconArchive,
                            )
                        }
                        AppBarMenu(
                            expanded = overflowExpanded,
                            onExpandedChange = { overflowExpanded = it },
                            overflowLabel = overflowLabel,
                            markAllReadLabel = stringResource(R.string.conversations_mark_all_read),
                            settingsLabel = stringResource(R.string.settings_open),
                            onMarkAllRead = onMarkAllRead,
                            onOpenSettings = onOpenSettings,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
        floatingActionButton = {
            // Composing while selecting would end the selection, so the button
            // is hidden to keep the two modes visually distinct.
            if (!isSelecting) {
                FloatingActionButton(onClick = onCompose) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = stringResource(R.string.conversations_compose),
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (state.isReadOnly) {
                ReadOnlyBanner(onAction = onRequestSmsRole)
            }

            when {
                state.isLoading -> Unit
                state.conversations.isEmpty() -> EmptyConversations()
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    // Clears the floating action button, which would otherwise sit
                    // on top of the last row.
                    contentPadding = PaddingValues(bottom = 88.dp),
                ) {
                    items(state.conversations, key = { it.id }) { row ->
                        ConversationItem(
                            row = row,
                            onClick = {
                                if (isSelecting) {
                                    selectedIds = toggleSelection(selectedIds, row.id)
                                } else {
                                    onOpenConversation(row)
                                }
                            },
                            onLongClick = { selectedIds = toggleSelection(selectedIds, row.id) },
                            selected = row.id in selectedIds,
                            showPin = true,
                        )
                    }
                }
            }
        }
    }

    pendingDelete?.let { ids ->
        ConfirmDeleteConversations(
            count = ids.size,
            onConfirm = {
                pendingDelete = null
                selectedIds = emptySet()
                if (!state.isReadOnly) onDeleteConversations(ids)
            },
            onDismiss = { pendingDelete = null },
        )
    }
}

/**
 * The app bar's ⋮ button and its menu while nothing is selected.
 *
 * The folder shortcuts (spam, drafts, archive) stay as direct icons
 * because they are destinations the user navigates to often; the two
 * whole-list actions that are used less live here so the bar keeps a
 * readable title. Each menu icon is tinted with the palette rather
 * than left the default grey, so the entries read as the same
 * coloured actions their toolbar icons do.
 */
