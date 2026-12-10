package com.anttech.smsapp.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ConversationEntity::class,
        MessageEntity::class,
        MessageFtsEntity::class,
        DraftEntity::class,
        ImportStateEntity::class,
        BlockedSenderEntity::class,
    ],
    version = 18,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class SmsDatabase : RoomDatabase() {

    abstract fun conversationDao(): ConversationDao

    abstract fun messageDao(): MessageDao

    abstract fun draftDao(): DraftDao

    abstract fun importStateDao(): ImportStateDao

    abstract fun blockedSenderDao(): BlockedSenderDao

    companion object {
        private const val NAME = "sms.db"

        val MIGRATION_1_2 = SmsMigrations.MIGRATION_1_2
        val MIGRATION_2_3 = SmsMigrations.MIGRATION_2_3
        val MIGRATION_3_4 = SmsMigrations.MIGRATION_3_4
        val MIGRATION_4_5 = SmsMigrations.MIGRATION_4_5
        val MIGRATION_5_6 = SmsMigrations.MIGRATION_5_6
        val MIGRATION_6_7 = SmsMigrations.MIGRATION_6_7
        val MIGRATION_7_8 = SmsMigrations.MIGRATION_7_8
        val MIGRATION_8_9 = SmsMigrations.MIGRATION_8_9
        val MIGRATION_9_10 = SmsMigrations.MIGRATION_9_10
        val MIGRATION_10_11 = SmsMigrations.MIGRATION_10_11
        val MIGRATION_11_12 = SmsMigrations.MIGRATION_11_12
        val MIGRATION_12_13 = SmsMigrations.MIGRATION_12_13
        val MIGRATION_13_14 = SmsMigrations.MIGRATION_13_14
        val MIGRATION_14_15 = SmsMigrations.MIGRATION_14_15
        val MIGRATION_15_16 = SmsMigrations.MIGRATION_15_16
        val MIGRATION_16_17 = SmsMigrations.MIGRATION_16_17
        val MIGRATION_17_18 = SmsMigrations.MIGRATION_17_18

        @Volatile
        private var instance: SmsDatabase? = null

        fun get(context: Context): SmsDatabase =
            instance ?: synchronized(this) {
                instance ?: build(context.applicationContext).also { instance = it }
            }

        private fun build(context: Context): SmsDatabase =
            Room.databaseBuilder(context, SmsDatabase::class.java, NAME)
                .addMigrations(
                    MIGRATION_1_2,
                    MIGRATION_2_3,
                    MIGRATION_3_4,
                    MIGRATION_4_5,
                    MIGRATION_5_6,
                    MIGRATION_6_7,
                    MIGRATION_7_8,
                    MIGRATION_8_9,
                    MIGRATION_9_10,
                    MIGRATION_10_11,
                    MIGRATION_11_12,
                    MIGRATION_12_13,
                    MIGRATION_13_14,
                    MIGRATION_14_15,
                    MIGRATION_15_16,
                    MIGRATION_16_17,
                    MIGRATION_17_18,
                )
                .build()
    }
}
