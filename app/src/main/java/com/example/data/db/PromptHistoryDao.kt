package com.example.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.core.contracts.PromptHistoryStore
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "prompt_history")
data class PromptHistoryEntry(val prompt: String, @PrimaryKey(autoGenerate = true) val id: Long = 0)

@Dao
abstract class PromptHistoryDao : PromptHistoryStore {
    @Query("SELECT prompt FROM prompt_history ORDER BY id DESC")
    abstract override fun history(): Flow<List<String>>

    @Transaction
    override suspend fun record(prompt: String) {
        val value = prompt.trim()
        if (value.isEmpty()) return
        remove(value)
        insert(PromptHistoryEntry(value))
        prune()
    }

    @Query("DELETE FROM prompt_history WHERE prompt = :prompt")
    protected abstract suspend fun remove(prompt: String)

    @Insert
    protected abstract suspend fun insert(entry: PromptHistoryEntry)

    @Query("DELETE FROM prompt_history WHERE id NOT IN (SELECT id FROM prompt_history ORDER BY id DESC LIMIT 20)")
    protected abstract suspend fun prune()
}

private const val MACHINE_PROFILE_SCHEMA = 6
internal const val PROMPT_HISTORY_SCHEMA = 7

internal object PromptHistoryMigration : Migration(MACHINE_PROFILE_SCHEMA, PROMPT_HISTORY_SCHEMA) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `prompt_history` (`prompt` TEXT NOT NULL, `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL)")
    }
}
