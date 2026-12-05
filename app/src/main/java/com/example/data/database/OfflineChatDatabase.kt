package com.example.data.database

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
    MemoryEntity::class,
    PersonalityEntity::class,
    LocalModelEntity::class,
    ToolConfigEntity::class,
    AgentActionLogEntity::class,
    AuthorizedFolderEntity::class,
    NoteEntity::class,
    DeviceControlOperationEntity::class,
    LearnedPlanTemplateEntity::class,
  ],
  version = 3,
  exportSchema = false,
)
@TypeConverters(RoomConverters::class)
abstract class OfflineChatDatabase : RoomDatabase() {
  abstract fun conversationDao(): ConversationDao
  abstract fun messageDao(): MessageDao
  abstract fun memoryDao(): MemoryDao
  abstract fun personalityDao(): PersonalityDao
  abstract fun localModelDao(): LocalModelDao
  abstract fun toolConfigDao(): ToolConfigDao
  abstract fun agentLogDao(): AgentLogDao
  abstract fun authorizedFolderDao(): AuthorizedFolderDao
  abstract fun noteDao(): NoteDao
  abstract fun deviceControlOperationDao(): DeviceControlOperationDao
  abstract fun learnedPlanTemplateDao(): LearnedPlanTemplateDao

  companion object {
    const val DB_NAME = "offline_chat.db"

    val MIGRATION_1_2 =
      object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
          db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `notes` (
              `id` TEXT NOT NULL,
              `title` TEXT NOT NULL,
              `content` TEXT NOT NULL,
              `tags` TEXT NOT NULL,
              `createdAt` INTEGER NOT NULL,
              `updatedAt` INTEGER NOT NULL,
              PRIMARY KEY(`id`)
            )
            """.trimIndent()
          )
        }
      }

    val MIGRATION_2_3 =
      object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
          db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `device_control_operations` (
              `id` TEXT NOT NULL,
              `sessionId` TEXT NOT NULL,
              `timestamp` INTEGER NOT NULL,
              `userRequest` TEXT NOT NULL,
              `intent` TEXT NOT NULL,
              `toolName` TEXT NOT NULL,
              `actionType` TEXT NOT NULL,
              `parametersJson` TEXT NOT NULL,
              `previousValueJson` TEXT NOT NULL,
              `newValueJson` TEXT NOT NULL,
              `riskLevel` INTEGER NOT NULL,
              `executionSuccess` INTEGER NOT NULL,
              `executionSummary` TEXT NOT NULL,
              `verificationResult` TEXT NOT NULL,
              `verified` INTEGER NOT NULL,
              `rollbackAvailable` INTEGER NOT NULL,
              `rollbackToolName` TEXT NOT NULL,
              `rollbackParametersJson` TEXT NOT NULL,
              `rolledBack` INTEGER NOT NULL,
              `rolledBackAt` INTEGER,
              PRIMARY KEY(`id`)
            )
            """.trimIndent()
          )
          db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_device_control_operations_sessionId` ON `device_control_operations` (`sessionId`)"
          )
          db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_device_control_operations_timestamp` ON `device_control_operations` (`timestamp`)"
          )
          db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `learned_plan_templates` (
              `id` TEXT NOT NULL,
              `normalizedIntent` TEXT NOT NULL,
              `examplePhrases` TEXT NOT NULL,
              `domain` TEXT NOT NULL,
              `planJson` TEXT NOT NULL,
              `successCount` INTEGER NOT NULL,
              `createdAt` INTEGER NOT NULL,
              `lastUsedAt` INTEGER NOT NULL,
              PRIMARY KEY(`id`)
            )
            """.trimIndent()
          )
        }
      }

    @Volatile private var instance: OfflineChatDatabase? = null

    fun getInstance(context: Context): OfflineChatDatabase =
      instance
        ?: synchronized(this) {
          instance
            ?: Room.databaseBuilder(
                context.applicationContext,
                OfflineChatDatabase::class.java,
                DB_NAME,
              )
              .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
              .build()
              .also { instance = it }
        }
  }
}
