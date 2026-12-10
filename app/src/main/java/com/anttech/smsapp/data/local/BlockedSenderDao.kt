package com.anttech.smsapp.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface BlockedSenderDao {

    /** All blocked senders, newest first, for the settings screen. */
    @Query("SELECT * FROM blocked_senders ORDER BY blocked_at DESC, address_key ASC")
    fun observeAll(): Flow<List<BlockedSenderEntity>>

    /** Canonical keys only, for quick membership checks. */
    @Query("SELECT address_key FROM blocked_senders")
    suspend fun allKeys(): List<String>

    @Query("SELECT EXISTS(SELECT 1 FROM blocked_senders WHERE address_key = :addressKey)")
    suspend fun isBlocked(addressKey: String): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entity: BlockedSenderEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(entities: List<BlockedSenderEntity>)

    @Query("DELETE FROM blocked_senders WHERE address_key = :addressKey")
    suspend fun delete(addressKey: String)

    @Query("SELECT COUNT(*) FROM blocked_senders")
    suspend fun count(): Int
}
