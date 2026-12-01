package com.anttech.smsapp.ui.drafts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.anttech.smsapp.contacts.ContactNameResolver
import com.anttech.smsapp.data.MessageRepository
import com.anttech.smsapp.data.local.DraftConversationSummary
import com.anttech.smsapp.ui.TimeFormat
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

data class DraftsUiState(
    val conversations: List<ConversationRow> = emptyList(),
    val isLoading: Boolean = true,
)

class DraftsViewModel(
    private val repository: MessageRepository,
    private val contactNames: ContactNameResolver? = null,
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

    val uiState: StateFlow<DraftsUiState> = combine(
        repository.observeDraftConversations(),
        resolvedNames,
    ) { drafts, names ->
        // One zone for the whole folder; see [TimeFormat.defaultZone].
        // One locale for the whole folder; see [TimeFormat.defaultLocale].
        val zone = TimeFormat.defaultZone()
        val locale = TimeFormat.defaultLocale()
        DraftsUiState(
            conversations = drafts.map { it.toRow(names[it.addressKey], zone, locale) },
            isLoading = false,
        )
        // Row building formats a timestamp per draft; keep it off the main thread
        // so the folder does not stutter the frame that shows it.
    }.flowOn(dispatcher).stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000L),
        DraftsUiState(),
    )

    fun resolveContactNames() {
        val resolver = contactNames ?: return
        if (!resolver.hasPermission()) return
        viewModelScope.launch {
            resolver.preload()
            val drafts = repository.observeDraftConversations().first()
            resolvedNames.value = drafts.associate { it.addressKey to resolver.displayLabel(it.displayAddress) }
        }
    }

    fun deleteDraft(draftId: Long) {
        viewModelScope.launch { repository.deleteDraft(draftId) }
    }

    private fun DraftConversationSummary.toRow(name: String?, zone: ZoneId, locale: Locale) = ConversationRow(
        id = draftId,
        address = displayAddress.ifBlank { addressKey },
        displayName = name,
        snippet = body,
        timestampLabel = TimeFormat.conversationTimestamp(lastMessageAt, yesterdayLabel = yesterdayLabel, zone = zone, locale = locale),
        unreadCount = 0,
    )

    companion object {
        fun factory(
            repository: MessageRepository,
            contactNames: ContactNameResolver? = null,
            yesterdayLabel: String,
        ) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                DraftsViewModel(repository, contactNames, yesterdayLabel) as T
        }
    }
}
