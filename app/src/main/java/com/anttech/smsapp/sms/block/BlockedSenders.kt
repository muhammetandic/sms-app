package com.anttech.smsapp.sms.block

import android.content.Context
import androidx.core.content.edit
import com.anttech.smsapp.data.local.AddressNormalizer
import com.anttech.smsapp.data.local.BlockedSenderDao
import com.anttech.smsapp.data.local.BlockedSenderEntity
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The set of senders the user has blocked, persisted in Room.
 *
 * Entries are stored in canonical conversation-key form, so an incoming message
 * matches however the carrier happened to format the originating address, and so
 * the same sender cannot be added twice under two spellings. Matching against a
 * blocked entry uses the same identity rule as conversation grouping, so a
 * blocked number is always the number a thread would group it as.
 *
 * [blocks] is kept in memory for the settings screen; writes are applied
 * optimistically and persisted asynchronously. [isBlocked] reads the DAO so a
 * cold-start receive path does not miss a block that has not been collected yet.
 */
class BlockedSenders(
    private val dao: BlockedSenderDao,
    private val scope: CoroutineScope,
    context: Context? = null,
) {

    private val _blocks = MutableStateFlow<Set<String>>(emptySet())
    val blocks: StateFlow<Set<String>> = _blocks.asStateFlow()
    /** All blocked senders as stored, newest first, for the settings screen. */
    private val _all = MutableStateFlow<List<BlockedSenderEntity>>(emptyList())
    val all: StateFlow<List<BlockedSenderEntity>> = _all.asStateFlow()
    private val loaded = AtomicBoolean(false)

    init {
        scope.launch {
            migrateLegacyPrefs(context)
            dao.observeAll().collect { rows ->
                _blocks.value = rows.map { it.addressKey }.toSet()
                _all.value = rows
                loaded.set(true)
            }
        }
    }

    /** Whether an arriving message from [address] should be silenced. */
    suspend fun isBlocked(address: String): Boolean {
        val key = canonical(address)
        // Once loaded, memory is authoritative (includes optimistic add/remove).
        // Before that, fall back to DAO so a cold-start receive path is correct.
        return if (loaded.get()) key in _blocks.value else dao.isBlocked(key)
    }

    /** Blocks the sender; false when the address was empty or already blocked. */
    fun add(address: String): Boolean {
        val key = canonical(address)
        if (key.isEmpty() || key in _blocks.value) return false
        val display = address.trim().ifBlank { key }
        _blocks.value += key
        scope.launch {
            dao.insert(
                BlockedSenderEntity(
                    addressKey = key,
                    displayAddress = display,
                    blockedAt = System.currentTimeMillis(),
                ),
            )
        }
        return true
    }

    fun remove(address: String) {
        val key = canonical(address)
        if (key.isEmpty()) return
        _blocks.value -= key
        scope.launch { dao.delete(key) }
    }

    /**
     * One-time import from the old SharedPreferences store. Keeps existing
     * blocks after upgrade without reading prefs from a Room SQL migration.
     */
    private suspend fun migrateLegacyPrefs(context: Context?) {
        val appContext = context?.applicationContext ?: return
        val preferences = appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
        val legacy = preferences.getStringSet(KEY_BLOCKED, emptySet())?.toSet().orEmpty()
        if (legacy.isEmpty()) return
        if (dao.count() == 0) {
            val now = System.currentTimeMillis()
            dao.insertAll(
                legacy.mapNotNull { raw ->
                    val key = canonical(raw)
                    if (key.isEmpty()) null
                    else BlockedSenderEntity(addressKey = key, displayAddress = raw, blockedAt = now)
                },
            )
        }
        preferences.edit { remove(KEY_BLOCKED) }
    }

    private fun canonical(address: String): String = AddressNormalizer.conversationKey(address)

    private companion object {
        const val PREFERENCES_NAME = "sms_blocks"
        const val KEY_BLOCKED = "blocked_senders"
    }
}
