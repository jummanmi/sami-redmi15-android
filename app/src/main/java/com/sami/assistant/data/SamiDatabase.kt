package com.sami.assistant.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        TaskEntity::class,
        NoteEntity::class,
        MemoryEntity::class,
        ConversationEntity::class,
        AgentRunEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class SamiDatabase : RoomDatabase() {
    abstract fun taskDao(): TaskDao
    abstract fun noteDao(): NoteDao
    abstract fun memoryDao(): MemoryDao
    abstract fun conversationDao(): ConversationDao
    abstract fun agentRunDao(): AgentRunDao

    companion object {
        @Volatile
        private var INSTANCE: SamiDatabase? = null

        fun getInstance(context: Context): SamiDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SamiDatabase::class.java,
                    "sami_assistant.db"
                ).build().also { INSTANCE = it }
            }
    }
}
