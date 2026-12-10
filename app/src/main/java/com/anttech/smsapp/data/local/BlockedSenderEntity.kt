package com.anttech.smsapp.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A sender the user has blocked.
 *
 * Stored by canonical conversation key so the receive path and manual block
 * entry agree on identity regardless of address formatting. [displayAddress]
 * preserves what was shown/entered for the settings list.
 */
@Entity(tableName = "blocked_senders")
data class BlockedSenderEntity(
    @PrimaryKey
    @ColumnInfo(name = "address_key")
    val addressKey: String,
    @ColumnInfo(name = "display_address")
    val displayAddress: String,
    @ColumnInfo(name = "blocked_at")
    val blockedAt: Long = 0L,
)
