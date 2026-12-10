package com.example.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

private const val LEGACY_PROFILE_SCHEMA = 5
private const val UNIFIED_PROFILE_SCHEMA = 6

internal object MachineProfileMigration : Migration(LEGACY_PROFILE_SCHEMA, UNIFIED_PROFILE_SCHEMA) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE machine_profiles (
                id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, host TEXT NOT NULL,
                port INTEGER NOT NULL, username TEXT NOT NULL, authType TEXT NOT NULL,
                encryptedPassword TEXT NOT NULL, privateKeyId TEXT, privateKeyAlias TEXT,
                groupTag TEXT NOT NULL DEFAULT 'Default', colorHex TEXT NOT NULL DEFAULT '#3B82F6',
                startupCommand TEXT NOT NULL, defaultThemeId TEXT NOT NULL, isFavorite INTEGER NOT NULL,
                lastConnectedAt INTEGER NOT NULL, createdAt INTEGER NOT NULL,
                keepAliveIntervalSeconds INTEGER NOT NULL, terminalType TEXT NOT NULL,
                transportKind TEXT NOT NULL DEFAULT 'SSH'
            )
            """.trimIndent()
        )
        // Saved profiles own overlapping configuration. The host row supplies terminal options.
        db.execSQL(
            """
            INSERT INTO machine_profiles (
                id, name, host, port, username, authType, encryptedPassword, privateKeyId, privateKeyAlias,
                groupTag, colorHex, startupCommand, defaultThemeId, isFavorite, lastConnectedAt, createdAt,
                keepAliveIntervalSeconds, terminalType
            )
            SELECT s.id, s.name, s.host, s.port, s.username, s.authType, s.encryptedPassword, s.privateKeyId,
                s.privateKeyAlias, s.groupTag, s.colorHex, s.startupCommand, s.defaultThemeId, s.isFavorite,
                MAX(s.lastConnectedAt, COALESCE(h.lastConnectedAt, 0)), s.createdAt,
                COALESCE(h.keepAliveIntervalSeconds, 30), COALESCE(h.terminalType, 'xterm-256color')
            FROM saved_sessions s LEFT JOIN ssh_hosts h ON h.id = s.id
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO machine_profiles (
                id, name, host, port, username, authType, encryptedPassword, privateKeyId,
                startupCommand, defaultThemeId, isFavorite, lastConnectedAt, createdAt,
                keepAliveIntervalSeconds, terminalType
            )
            SELECT h.id, h.label, h.host, h.port, h.username, h.authType, h.encryptedSecret, h.keyId,
                h.startupCommand, h.defaultThemeId, h.isFavorite, h.lastConnectedAt, h.createdAt,
                h.keepAliveIntervalSeconds, h.terminalType
            FROM ssh_hosts h WHERE NOT EXISTS (SELECT 1 FROM saved_sessions s WHERE s.id = h.id)
            """.trimIndent()
        )
        db.execSQL("DROP TABLE saved_sessions")
        db.execSQL("DROP TABLE ssh_hosts")
    }
}
