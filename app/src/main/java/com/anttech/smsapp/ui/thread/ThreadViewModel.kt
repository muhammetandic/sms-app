package com.anttech.smsapp.ui.thread

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import android.util.Log
import com.anttech.smsapp.data.ConversationRepository
import com.anttech.smsapp.data.MessageRepository
import com.anttech.smsapp.data.local.MessageDirection
import com.anttech.smsapp.data.local.MessageEntity
import com.anttech.smsapp.data.local.MessageStatus
import com.anttech.smsapp.sms.receive.LogTags
import com.anttech.smsapp.sms.send.SendOutcome
import com.anttech.smsapp.sms.send.SendState
import com.anttech.smsapp.ui.TimeFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.util.Locale

data class ThreadUiState(
    val messages: List<MessageBubble> = emptyList(),
    val isReadOnly: Boolean = true,
    val isSending: Boolean = false,
    val lastFailure: ThreadFailure? = null,
    val canSend: Boolean = false,
    val isMuted: Boolean = false,
)

/**
 * The transient failure a thread can surface. Kept as a value rather than a
 * sentence so the wording stays in the (translatable) resources owned by the
 * composable.
 */
enum class ThreadFailure { SEND }

data class MessageBubble(
    val id: Long,
    val body: String,
    val timestampLabel: String,
    val isOutgoing: Boolean,
    val status: MessageStatus,
    val sentAt: Long,
    val deliveredAt: Long? = null,
    val errorCode: Int? = null,
    val simSlot: Int? = null,
    val partCount: Int = 1,
)

class ThreadViewModel(
    private val repository: MessageRepository,
    private val conversationRepository: ConversationRepository,
    private val conversationId: Long,
    private val recipient: String,
    private val isSmsRoleHeld: () -> Boolean,
    private val send: suspend (recipient: String, body: String) -> SendOutcome,
    /**
     * Dismisses this conversation's notification, if one is showing. Injected
     * rather than built from a Context so the ViewModel stays free of framework
     * services and a test can observe the call.
     */
    private val cancelNotification: () -> Unit = {},
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    private val roleHeld = MutableStateFlow(isSmsRoleHeld())
    private val sending = MutableStateFlow(false)
    private val lastFailure = MutableStateFlow<ThreadFailure?>(null)
    private val muted = MutableStateFlow(false)

    /** The stored draft for this conversation, null until the store has spoken. */
    val draft: StateFlow<String?> = repository.observeDraft(conversationId)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = null,
        )

    private val messages: Flow<List<MessageEntity>> = repository.observeMessages(conversationId)

    /**
     * The thread's messages mapped to display rows, once per store emission.
     *
     * Kept out of [uiState]'s transform on purpose. Combining the bubble mapping
     * with the environment inputs (the role, the in-flight send, the mute flag)
     * re-mapped - and re-formatted the timestamp of - every message whenever any
     * of them flipped, so a send turned into a full rebuild of a long thread
     * twice over for a change that touches no message. The bubbles only change
     * when the store does.
     */
    private val bubbles: Flow<List<MessageBubble>> = messages.map { stored ->
        // One zone for the batch: resolving it per message would copy the
        // default TimeZone a message at a time on a long thread.
        // One locale for the batch: resolving it per message would ignore a
        // system language change between emissions.
        val zone = TimeFormat.defaultZone()
        val locale = TimeFormat.defaultLocale()
        stored.map { it.toBubble(zone, locale) }
    }

    val uiState: StateFlow<ThreadUiState> = combine(
        bubbles,
        combine(roleHeld, sending, lastFailure, muted) { role, isSending, failure, mutedConversation ->
            ThreadEnvironment(role, isSending, failure, mutedConversation)
        },
    ) { bubbles, env ->
        ThreadUiState(
            messages = bubbles,
            isReadOnly = !env.roleHeld,
            isSending = env.isSending,
            lastFailure = env.failure,
            // A thread deep-linked from a notification can open before its address
            // resolves. Sending to an empty recipient is unrecoverable, so the
            // composer stays hidden until there is a real address to send to.
            canSend = env.roleHeld && recipient.isNotBlank(),
            isMuted = env.isMuted,
        )
        // Bubbles are built upstream, but the combine and its timestamp
        // formatting would still run on the main thread through viewModelScope.
        // The whole chain is pushed onto a background dispatcher so the screen
        // only ever sees the finished state.
    }.flowOn(dispatcher).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        // Seed the first frame from the role read at construction instead of the
        // read-only default, so opening a thread does not flash the role banner
        // while the messages query warms up.
        initialValue = ThreadUiState(isReadOnly = !roleHeld.value),
    )

    init {
        viewModelScope.launch {
            conversationRepository.markConversationRead(conversationId)
            muted.value = conversationRepository.isMuted(conversationId)
            // Reading the thread is the moment the alert has served its purpose.
            // The store is the source of truth, so a notification left on screen
            // would contradict what the app now shows; dismiss it either way.
            cancelNotification()
        }
        // If a new message arrives while the thread is open, mark it read and
        // cancel the notification immediately so the unread badge and alert do
        // not persist until the user leaves and re-enters.
        viewModelScope.launch {
            repository.observeMessages(conversationId)
                .drop(1) // skip the initial emission that init already handled
                .collect { messages ->
                    if (messages.isNotEmpty()) {
                        conversationRepository.markConversationRead(conversationId)
                        cancelNotification()
                    }
                }
        }
    }

    fun refreshRole() {
        roleHeld.value = isSmsRoleHeld()
    }

    /** Flips the conversation mute flag and persists the new state. */
    fun toggleMuted() {
        val target = !muted.value
        muted.value = target
        viewModelScope.launch {
            conversationRepository.setConversationMuted(conversationId, target)
            muted.value = conversationRepository.isMuted(conversationId)
        }
    }

    fun onDraftChanged(body: String) {
        viewModelScope.launch { repository.saveDraft(conversationId, body) }
    }

    fun onDraftSubmitted(body: String) {
        val trimmed = body.trim()
        if (trimmed.isEmpty() || sending.value || recipient.isBlank()) return

        viewModelScope.launch {
            // Once the text becomes a message there is nothing to restore, so the
            // draft is cleared as the send starts rather than after it resolves.
            repository.saveDraft(conversationId, "")
            sending.value = true
            lastFailure.value = null
            try {
                val outcome = send(recipient, trimmed)
                if (outcome.state == SendState.FAILED) {
                    lastFailure.value = ThreadFailure.SEND
                }
            } catch (cancellation: CancellationException) {
                // Cancellation is not a send failure: swallowing it would leave
                // the coroutine running past the ViewModel's lifetime.
                throw cancellation
            } catch (throwable: Throwable) {
                Log.e(LogTags.STORE, "SMS send failed unexpectedly", throwable)
                lastFailure.value = ThreadFailure.SEND
            } finally {
                sending.value = false
            }
        }
    }

    fun dismissFailure() {
        lastFailure.value = null
    }

    /**
     * Re-sends a failed outgoing message through the normal send path.
     *
     * The old row is removed only once the send has recorded a replacement. A
     * send refused before persistence - role or SEND_SMS loss, bad recipient -
     * returns a failure with no row id, and deleting first would lose the only
     * copy of the text. Keeping the failed bubble in that case also leaves the
     * retry action available for the next attempt.
     */
    fun resendMessage(messageId: Long) {
        viewModelScope.launch {
            val message = repository.getMessage(messageId) ?: return@launch
            if (message.direction != MessageDirection.OUTGOING || message.status != MessageStatus.FAILED) {
                return@launch
            }
            sending.value = true
            lastFailure.value = null
            try {
                val outcome = send(recipient, message.body)
                val replacementId = outcome.rowId
                if (replacementId != null && replacementId != messageId) {
                    repository.deleteMessage(messageId)
                }
                if (outcome.state == SendState.FAILED) {
                    lastFailure.value = ThreadFailure.SEND
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (throwable: Throwable) {
                Log.e(LogTags.STORE, "SMS resend failed unexpectedly", throwable)
                lastFailure.value = ThreadFailure.SEND
            } finally {
                sending.value = false
            }
        }
    }

    /**
     * Deletes a single message. The conversation disappears with its last
     * message, which is what the repository's delete path already enforces.
     */
    fun deleteMessage(messageId: Long) {
        if (!isSmsRoleHeld()) return
        viewModelScope.launch { repository.deleteMessage(messageId) }
    }

    private fun MessageEntity.toBubble(zone: ZoneId, locale: Locale) = MessageBubble(
        id = id,
        body = body,
        timestampLabel = TimeFormat.messageTimestamp(sentAt, zone = zone, locale = locale),
        isOutgoing = direction == MessageDirection.OUTGOING,
        status = status,
        sentAt = sentAt,
        deliveredAt = deliveredAt,
        errorCode = errorCode,
        simSlot = simSlot,
        partCount = partCount,
    )

    companion object {
        private const val STOP_TIMEOUT_MILLIS = 5_000L

        fun factory(
            repository: MessageRepository,
            conversationRepository: ConversationRepository,
            conversationId: Long,
            recipient: String,
            isSmsRoleHeld: () -> Boolean,
            send: suspend (String, String) -> SendOutcome,
            cancelNotification: () -> Unit = {},
        ) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                ThreadViewModel(
                    repository = repository,
                    conversationRepository = conversationRepository,
                    conversationId = conversationId,
                    recipient = recipient,
                    isSmsRoleHeld = isSmsRoleHeld,
                    send = send,
                    cancelNotification = cancelNotification,
                ) as T
        }
    }
}

private data class ThreadEnvironment(
    val roleHeld: Boolean,
    val isSending: Boolean,
    val failure: ThreadFailure?,
    val isMuted: Boolean,
)
