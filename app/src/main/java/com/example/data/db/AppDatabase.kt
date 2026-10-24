package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.data.model.KnownHostEntity
import com.example.data.model.SavedSessionEntity
import com.example.data.model.SshHost
import com.example.data.model.SshKeyEntity
import com.example.data.model.SnippetEntity
import com.example.data.model.MacroEntity

@Database(
    entities = [
        SavedSessionEntity::class,
        SshHost::class,
        SshKeyEntity::class,
        SnippetEntity::class,
        MacroEntity::class,
        KnownHostEntity::class
    ],
    version = 5,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun savedSessionDao(): SavedSessionDao
    abstract fun sshHostDao(): SshHostDao
    abstract fun sshKeyDao(): SshKeyDao
    abstract fun snippetDao(): SnippetDao
    abstract fun macroDao(): MacroDao
    abstract fun knownHostDao(): KnownHostDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "kittyssh_database"
                )
                    .fallbackToDestructiveMigration()
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
