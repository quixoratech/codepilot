package com.codepilot.ai.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ProjectEntity::class,
        ChatSessionEntity::class,
        ChatMessageEntity::class,
        AgentProfileEntity::class,
        EditorTabEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class CodePilotDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
    abstract fun chatSessionDao(): ChatSessionDao
    abstract fun chatMessageDao(): ChatMessageDao
    abstract fun agentProfileDao(): AgentProfileDao
    abstract fun editorTabDao(): EditorTabDao

    companion object {
        @Volatile
        private var instance: CodePilotDatabase? = null

        fun getInstance(context: Context): CodePilotDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    CodePilotDatabase::class.java,
                    "codepilot.db"
                ).build().also { instance = it }
            }
    }
}
