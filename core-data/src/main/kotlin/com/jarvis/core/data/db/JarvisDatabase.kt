package com.jarvis.core.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.jarvis.core.data.db.dao.*
import com.jarvis.core.data.db.entity.*

@Database(
    entities = [
        ConversationMessageEntity::class,
        MemoryEntity::class,
        KnowledgeEntityRow::class,
        KnowledgeRelationRow::class,
        WorkflowEntity::class,
        WorkflowRevisionEntity::class,
        ExecutionCheckpointEntity::class,
        ProviderConfigEntity::class,
        ProductivityTaskEntity::class,
        GoalEntity::class,
        DiaryEntity::class,
        PairedRemoteDeviceEntity::class,
        ActivityLogEntity::class
    ],
    version = 2,
    exportSchema = true
)
abstract class JarvisDatabase : RoomDatabase() {
    abstract fun conversationDao(): ConversationDao
    abstract fun memoryDao(): MemoryDao
    abstract fun knowledgeGraphDao(): KnowledgeGraphDao
    abstract fun workflowDao(): WorkflowDao
    abstract fun providerConfigDao(): ProviderConfigDao
    abstract fun productivityDao(): ProductivityDao
    abstract fun remoteDeviceDao(): RemoteDeviceDao
    abstract fun activityLogDao(): ActivityLogDao

    companion object {
        const val DB_NAME = "jarvis_assistant.db"

        /**
         * Tested schema migration from v1 -> v2 adding execution_checkpoints
         * and lastIp column on paired_remote_devices.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `execution_checkpoints` (
                        `runId` TEXT NOT NULL,
                        `workflowId` TEXT NOT NULL,
                        `currentIteration` INTEGER NOT NULL,
                        `currentStepIndex` INTEGER NOT NULL,
                        `completedStepsCount` INTEGER NOT NULL,
                        `lastActionFingerprint` TEXT NOT NULL,
                        `timestampMs` INTEGER NOT NULL,
                        PRIMARY KEY(`runId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "ALTER TABLE `paired_remote_devices` ADD COLUMN `lastIp` TEXT NOT NULL DEFAULT ''"
                )
            }
        }

        fun create(context: Context): JarvisDatabase =
            Room.databaseBuilder(context.applicationContext, JarvisDatabase::class.java, DB_NAME)
                .addMigrations(MIGRATION_1_2)
                .build()

        fun createInMemory(context: Context): JarvisDatabase =
            Room.inMemoryDatabaseBuilder(context.applicationContext, JarvisDatabase::class.java)
                .allowMainThreadQueries()
                .build()
    }
}
