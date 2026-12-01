package com.anttech.smsapp.ui.spam

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.anttech.smsapp.contacts.ContactNameResolver
import com.anttech.smsapp.data.ConversationRepository
import com.anttech.smsapp.data.local.ConversationSummary
import com.anttech.smsapp.ui.TimeFormat
import com.anttech.smsapp.ui.components.FolderUiState
import com.anttech.smsapp.ui.conversations.ConversationRow
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.util.Locale

/**
 * The spam folder: the conversations the user moved out of the inbox.
 *
 * Reads the same rows as the inbox from a different query, so marking something
 * as spam and restoring it is a single flag change rather than a move, and
 * neither list can disagree about which conversation it holds.
 */
class SpamViewModel(
    private val repository: ConversationRepository,
    private val contactNames: ContactNameResolver? = null,
    private val isSmsRoleHeld: () -> Boolean = { true },
    /**
     * Resource-resolved stand-in for the hardcoded "Yesterday" that
     * [TimeFormat.conversationTimestamp] falls back to. Injected rather than read
     * from a Context so the ViewModel stays free of framework services; the
     * default only exists for tests.
     */
    private val yesterdayLabel: String = "Yesterday",
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    private val resolvedNames = MutableStateFlow<Map<String, String?>>(emptyMap())

    val uiState: StateFlow<FolderUiState> = combine(
        repository.observeSpamConversations(),
        resolvedNames,
    ) { summaries, names ->
        // One zone for the whole folder; see [TimeFormat.defaultZone].
        // One locale for the whole folder; see [TimeFormat.defaultLocale].
        val zone = TimeFormat.defaultZone()
        val locale = TimeFormat.defaultLocale()
        FolderUiState(
            conversations = summaries.map { summary -> summary.toSpamRow(names[summary.addressKey], zone, locale) },
            isLoading = false,
        )
        // Row building formats a timestamp per conversation; keep it off the main
        // thread so a long spam folder does not stutter the frame that shows it.
    }.flowOn(dispatcher).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = FolderUiState(),
    )

    /** Contact names cannot be part of the query, so they resolve off the flow. */
    fun resolveContactNames() {
        val resolver = contactNames ?: return
        if (!resolver.hasPermission()) return

        viewModelScope.launch {
            resolver.preload()
            val summaries = repository.observeSpamConversations().first()
            resolvedNames.value = summaries.associate { summary ->
                summary.addressKey to resolver.displayLabel(summary.displayAddress)
            }
        }
    }

    /** Returns a conversation to the inbox. */
    fun restore(conversationId: Long) {
        viewModelScope.launch {
            repository.setConversationSpam(conversationId, isSpam = false)
        }
    }

    /** Returns several conversations to the inbox at once. */
    fun restore(ids: Set<Long>) {
        viewModelScope.launch {
            repository.setConversationsSpam(ids, isSpam = false)
        }
    }

    /** Deletes a conversation and every message it holds, permanently. */
    fun deleteConversation(conversationId: Long) {
        if (!isSmsRoleHeld()) return
        viewModelScope.launch { repository.deleteConversation(conversationId) }
    }

    /** Deletes several conversations and everything they hold, permanently. */
    fun delete(ids: Set<Long>) {
        if (!isSmsRoleHeld()) return
        viewModelScope.launch { repository.deleteConversations(ids) }
    }

    private fun ConversationSummary.toSpamRow(resolvedName: String?, zone: ZoneId, locale: Locale) = ConversationRow(
        id = id,
        address = displayAddress.ifBlank { addressKey },
        displayName = resolvedName,
        snippet = snippet.orEmpty(),
        timestampLabel = TimeFormat.conversationTimestamp(lastMessageAt, yesterdayLabel = yesterdayLabel, zone = zone, locale = locale),
        // Marking as spam clears the unread count in the same write, so a row
        // that reaches this screen is read unless a later message arrived.
        unreadCount = unreadCount,
    )

    companion object {
        private const val STOP_TIMEOUT_MILLIS = 5_000L

        fun factory(
            repository: ConversationRepository,
            contactNames: ContactNameResolver? = null,
            yesterdayLabel: String,
            isSmsRoleHeld: () -> Boolean = { true },
        ) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                SpamViewModel(repository, contactNames, isSmsRoleHeld, yesterdayLabel) as T
        }
    }
}
