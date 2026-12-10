package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.model.KnownHostEntity
import com.example.data.model.MachineProfileEntity
import com.example.data.model.MacroEntity
import com.example.data.model.SnippetEntity
import com.example.data.model.SshKeyEntity

@Database(
    entities = [
        MachineProfileEntity::class,
        SshKeyEntity::class,
        SnippetEntity::class,
        MacroEntity::class,
        KnownHostEntity::class,
        PromptHistoryEntry::class
    ],
    version = PROMPT_HISTORY_SCHEMA,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun savedSessionDao(): SavedSessionDao
    abstract fun sshHostDao(): SshHostDao
    abstract fun sshKeyDao(): SshKeyDao
    abstract fun snippetDao(): SnippetDao
    abstract fun macroDao(): MacroDao
    abstract fun knownHostDao(): KnownHostDao
    abstract fun promptHistoryStore(): PromptHistoryDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        private fun hasColumn(db: SupportSQLiteDatabase, table: String, column: String): Boolean {
            db.query("PRAGMA table_info(`$table`)").use { cursor ->
                val nameIndex = cursor.getColumnIndex("name")
                if (nameIndex < 0) return false
                while (cursor.moveToNext()) {
                    if (cursor.getString(nameIndex).equals(column, ignoreCase = true)) {
                        return true
                    }
                }
            }
            return false
        }

        private fun addColumnIfMissing(
            db: SupportSQLiteDatabase,
            table: String,
            column: String,
            definitionSql: String
        ) {
            if (!hasColumn(db, table, column)) {
                db.execSQL("ALTER TABLE `$table` ADD COLUMN `$column` $definitionSql")
            }
        }

        /**
         * v1 -> v2: Ensure `ssh_macros` table and `terminalType` on `ssh_hosts` exist.
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ssh_macros` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `shortcutLabel` TEXT NOT NULL,
                        `stepsJson` TEXT NOT NULL,
                        `colorHex` TEXT NOT NULL DEFAULT '#38BDF8',
                        `addedToKeybar` INTEGER NOT NULL DEFAULT 1,
                        `allowRemoteTrigger` INTEGER NOT NULL DEFAULT 0,
                        `createdAt` INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                addColumnIfMissing(
                    db = db,
                    table = "ssh_hosts",
                    column = "terminalType",
                    definitionSql = "TEXT NOT NULL DEFAULT 'xterm-256color'"
                )
            }
        }

        /**
         * v2 -> v3: Ensure `ssh_known_hosts` table exists for TOFU SSH host key verification.
         */
        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ssh_known_hosts` (
                        `host` TEXT NOT NULL,
                        `port` INTEGER NOT NULL,
                        `keyType` TEXT NOT NULL,
                        `fingerprintSha256` TEXT NOT NULL,
                        `fingerprintMd5` TEXT NOT NULL DEFAULT '',
                        `publicKeyBase64` TEXT NOT NULL DEFAULT '',
                        `serverLabel` TEXT NOT NULL DEFAULT '',
                        `trustedAt` INTEGER NOT NULL DEFAULT 0,
                        `lastSeenAt` INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY(`host`, `port`)
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * v3 -> v4: Ensure `saved_sessions` table exists and preserves any existing rows.
         */
        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `saved_sessions` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `host` TEXT NOT NULL,
                        `port` INTEGER NOT NULL,
                        `username` TEXT NOT NULL,
                        `authType` TEXT NOT NULL,
                        `encryptedPassword` TEXT NOT NULL,
                        `privateKeyId` TEXT,
                        `privateKeyAlias` TEXT,
                        `groupTag` TEXT NOT NULL DEFAULT 'Default',
                        `colorHex` TEXT NOT NULL DEFAULT '#3B82F6',
                        `startupCommand` TEXT NOT NULL DEFAULT '',
                        `defaultThemeId` TEXT NOT NULL DEFAULT 'aztec',
                        `isFavorite` INTEGER NOT NULL DEFAULT 0,
                        `lastConnectedAt` INTEGER NOT NULL DEFAULT 0,
                        `createdAt` INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * v4 -> v5: Add `allowRemoteTrigger` to `ssh_macros` (OSC 9;6 security gate) while preserving macros.
         */
        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                addColumnIfMissing(
                    db = db,
                    table = "ssh_macros",
                    column = "allowRemoteTrigger",
                    definitionSql = "INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        val MIGRATION_5_6: Migration = MachineProfileMigration

        val ALL_MIGRATIONS: Array<Migration> = arrayOf(
            MIGRATION_1_2,
            MIGRATION_2_3,
            MIGRATION_3_4,
            MIGRATION_4_5,
            MIGRATION_5_6,
            PromptHistoryMigration
        )

        /**
         * Helper for running sequential migrations from [fromVersion] to [toVersion] on a database.
         */
        fun applyMigrations(db: SupportSQLiteDatabase, fromVersion: Int, toVersion: Int) {
            for (migration in ALL_MIGRATIONS) {
                if (migration.startVersion >= fromVersion && migration.endVersion <= toVersion) {
                    migration.migrate(db)
                }
            }
        }

        fun getDatabase(context: Context): AppDatabase = INSTANCE ?: synchronized(this) {
            val instance = Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "vtneo_database"
            )
                .addMigrations(*ALL_MIGRATIONS)
                .build()
            INSTANCE = instance
            instance
        }
    }
}
