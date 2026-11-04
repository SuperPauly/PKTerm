package com.example.kitty

import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteQuery
import com.example.data.agents.AgentRecord
import com.example.data.agents.AgentRecordSource
import com.example.data.agents.AgentRepository
import com.example.data.db.AppDatabase
import com.example.data.security.BiometricKeyGate
import com.example.ui.composer.PromptComposerFormatter
import com.example.ui.review.DiffLineType
import com.example.ui.review.GitReviewParser
import com.example.ui.terminal.AgentNotificationActionReceiver
import com.example.ui.terminal.TerminalNotificationManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Fake in-memory [SupportSQLiteDatabase] recording DDL/DML statements and preserving table schemas
 * and rows across sequential Room migrations (v1 -> v5).
 */
private class FakeMigrationSqliteDatabase(
    initialTableColumns: Map<String, MutableList<String>>,
    initialRows: Map<String, MutableList<Map<String, Any?>>>
) : SupportSQLiteDatabase {
    val tableColumns: MutableMap<String, MutableList<String>> =
        initialTableColumns.mapValues { it.value.toMutableList() }.toMutableMap()
    val tableRows: MutableMap<String, MutableList<MutableMap<String, Any?>>> =
        initialRows.mapValues { (_, rows) -> rows.map { it.toMutableMap() }.toMutableList() }.toMutableMap()
    val executedSql = mutableListOf<String>()

    override fun execSQL(sql: String) {
        executedSql.add(sql)
        val normalized = sql.trim()
        // Parse CREATE TABLE IF NOT EXISTS `tableName` (...)
        val createRegex =
            Regex("""CREATE\s+TABLE\s+IF\s+NOT\s+EXISTS\s+`([^`]+)`\s*\(([\s\S]+)\)""", RegexOption.IGNORE_CASE)
        val createMatch = createRegex.find(normalized)
        if (createMatch != null) {
            val table = createMatch.groupValues[1]
            val body = createMatch.groupValues[2]
            if (!tableColumns.containsKey(table)) {
                val cols = body.lines()
                    .map { it.trim() }
                    .filter { it.startsWith("`") }
                    .map { it.substringAfter("`").substringBefore("`") }
                tableColumns[table] = cols.toMutableList()
                tableRows[table] = tableRows[table] ?: mutableListOf()
            }
            return
        }

        // Parse ALTER TABLE `tableName` ADD COLUMN `colName` ...
        val alterRegex =
            Regex("""ALTER\s+TABLE\s+`([^`]+)`\s+ADD\s+COLUMN\s+`([^`]+)`\s+(.*)""", RegexOption.IGNORE_CASE)
        val alterMatch = alterRegex.find(normalized)
        if (alterMatch != null) {
            val table = alterMatch.groupValues[1]
            val col = alterMatch.groupValues[2]
            val def = alterMatch.groupValues[3]
            val cols = tableColumns.getOrPut(table) { mutableListOf() }
            if (col !in cols) {
                cols.add(col)
                val defaultVal: Any? = when {
                    def.contains("DEFAULT '", ignoreCase = true) ->
                        def.substringAfter("DEFAULT '").substringBefore("'")
                    def.contains("DEFAULT 0", ignoreCase = true) -> 0
                    def.contains("DEFAULT 1", ignoreCase = true) -> 1
                    else -> null
                }
                tableRows[table]?.forEach { row ->
                    row[col] = row[col] ?: defaultVal
                }
            }
        }
    }

    override fun query(query: String): android.database.Cursor {
        val pragmaRegex = Regex("""PRAGMA\s+table_info\(`([^`]+)`\)""", RegexOption.IGNORE_CASE)
        val match = pragmaRegex.find(query)
        val cols = if (match != null) {
            tableColumns[match.groupValues[1]].orEmpty()
        } else {
            emptyList()
        }
        return object : android.database.Cursor {
            private var pos = -1
            override fun getCount(): Int = cols.size
            override fun getPosition(): Int = pos
            override fun move(offset: Int): Boolean = moveToPosition(pos + offset)
            override fun moveToPosition(position: Int): Boolean {
                pos = position
                return pos in cols.indices
            }
            override fun moveToFirst(): Boolean = moveToPosition(0)
            override fun moveToLast(): Boolean = moveToPosition(cols.size - 1)
            override fun moveToNext(): Boolean = moveToPosition(pos + 1)
            override fun moveToPrevious(): Boolean = moveToPosition(pos - 1)
            override fun isFirst(): Boolean = pos == 0 && cols.isNotEmpty()
            override fun isLast(): Boolean = pos == cols.size - 1 && cols.isNotEmpty()
            override fun isBeforeFirst(): Boolean = pos < 0
            override fun isAfterLast(): Boolean = pos >= cols.size
            override fun getColumnIndex(columnName: String): Int =
                if (columnName.equals("name", ignoreCase = true)) 1 else 0
            override fun getColumnIndexOrThrow(columnName: String): Int = getColumnIndex(columnName)
            override fun getColumnName(columnIndex: Int): String = if (columnIndex == 1) "name" else "cid"
            override fun getColumnNames(): Array<String> = arrayOf("cid", "name")
            override fun getColumnCount(): Int = 2
            override fun getBlob(columnIndex: Int): ByteArray = ByteArray(0)
            override fun getString(columnIndex: Int): String = if (columnIndex == 1) cols[pos] else pos.toString()
            override fun copyStringToBuffer(columnIndex: Int, buffer: android.database.CharArrayBuffer?) {}
            override fun getShort(columnIndex: Int): Short = 0
            override fun getInt(columnIndex: Int): Int = pos
            override fun getLong(columnIndex: Int): Long = pos.toLong()
            override fun getFloat(columnIndex: Int): Float = 0f
            override fun getDouble(columnIndex: Int): Double = 0.0
            override fun getType(columnIndex: Int): Int = android.database.Cursor.FIELD_TYPE_STRING
            override fun isNull(columnIndex: Int): Boolean = false
            override fun deactivate() {}
            override fun requery(): Boolean = true
            override fun close() {}
            override fun isClosed(): Boolean = false
            override fun registerContentObserver(observer: android.database.ContentObserver?) {}
            override fun unregisterContentObserver(observer: android.database.ContentObserver?) {}
            override fun registerDataSetObserver(observer: android.database.DataSetObserver?) {}
            override fun unregisterDataSetObserver(observer: android.database.DataSetObserver?) {}
            override fun setNotificationUri(cr: android.content.ContentResolver?, uri: android.net.Uri?) {}
            override fun getNotificationUri(): android.net.Uri? = null
            override fun getWantsAllOnMoveCalls(): Boolean = false
            override fun setExtras(extras: android.os.Bundle?) {}
            override fun getExtras(): android.os.Bundle = android.os.Bundle.EMPTY
            override fun respond(extras: android.os.Bundle?): android.os.Bundle = android.os.Bundle.EMPTY
        }
    }

    override fun compileStatement(sql: String) = throw UnsupportedOperationException()
    override fun beginTransaction() {}
    override fun beginTransactionNonExclusive() {}
    override fun beginTransactionWithListener(transactionListener: android.database.sqlite.SQLiteTransactionListener) {}
    override fun beginTransactionWithListenerNonExclusive(
        transactionListener: android.database.sqlite.SQLiteTransactionListener
    ) {
    }
    override fun endTransaction() {}
    override fun setTransactionSuccessful() {}
    override fun inTransaction(): Boolean = false
    override val isDbLockedByCurrentThread: Boolean = false
    override fun yieldIfContendedSafely(): Boolean = false
    override fun yieldIfContendedSafely(sleepAfterYieldDelayMillis: Long): Boolean = false
    override var version: Int = 1
    override val maximumSize: Long = Long.MAX_VALUE
    override fun setMaximumSize(numBytes: Long): Long = numBytes
    override var pageSize: Long = 4096L
    override fun query(query: String, bindArgs: Array<out Any?>): android.database.Cursor = query(query)
    override fun query(query: SupportSQLiteQuery): android.database.Cursor = query(query.sql)
    override fun query(
        query: SupportSQLiteQuery,
        cancellationSignal: android.os.CancellationSignal?
    ): android.database.Cursor = query(
        query.sql
    )
    override fun insert(table: String, conflictAlgorithm: Int, values: android.content.ContentValues): Long = 1L
    override fun delete(table: String, whereClause: String?, whereArgs: Array<out Any?>?): Int = 0
    override fun update(
        table: String,
        conflictAlgorithm: Int,
        values: android.content.ContentValues,
        whereClause: String?,
        whereArgs: Array<out Any?>?
    ): Int = 0
    override fun execSQL(sql: String, bindArgs: Array<out Any?>) = execSQL(sql)
    override val isReadOnly: Boolean = false
    override val isOpen: Boolean = true
    override fun needUpgrade(newVersion: Int): Boolean = newVersion > version
    override val path: String = ":memory:"
    override fun setLocale(locale: java.util.Locale) {}
    override fun setMaxSqlCacheSize(cacheSize: Int) {}
    override fun setForeignKeyConstraintsEnabled(enabled: Boolean) {}
    override fun enableWriteAheadLogging(): Boolean = true
    override fun disableWriteAheadLogging() {}
    override val isWriteAheadLoggingEnabled: Boolean = true
    override val attachedDbs: List<android.util.Pair<String, String>>? = emptyList()
    override val isDatabaseIntegrityOk: Boolean = true
    override fun close() {}
}

class Phase18To21Test {

    @Before
    fun setUp() {
        TerminalNotificationManager.resetDeduplicationState()
        AgentNotificationActionReceiver.clearAllTokens()
        AgentNotificationActionReceiver.testDispatchListener = null
        BiometricKeyGate.lockNow()
    }

    // =========================================================================
    // Phase 18 Tests: Non-destructive Room Migrations & Biometric Key Gate
    // =========================================================================

    @Test
    fun phase18_roomMigrations_preserveExistingHostsKeysAndMacrosAcrossSchemaUpgrades() {
        val db = FakeMigrationSqliteDatabase(
            initialTableColumns = mapOf(
                "ssh_hosts" to mutableListOf("id", "label", "host", "port", "username"),
                "ssh_keys" to mutableListOf("id", "name", "keyType", "publicKey", "encryptedPrivateKey", "fingerprint")
            ),
            initialRows = mapOf(
                "ssh_hosts" to mutableListOf(
                    mapOf("id" to "host-1", "label" to "Prod VPS", "host" to "10.0.0.10", "port" to 22, "username" to "ubuntu")
                ),
                "ssh_keys" to mutableListOf(
                    mapOf("id" to "key-1", "name" to "Prod Ed25519", "keyType" to "ED25519", "publicKey" to "ssh-ed25519 AAAA", "encryptedPrivateKey" to "enc-pem", "fingerprint" to "SHA256:xyz")
                )
            )
        )

        // Apply MIGRATION_1_2 -> adds terminalType to ssh_hosts and creates ssh_macros
        AppDatabase.MIGRATION_1_2.migrate(db)
        assertTrue(db.tableColumns["ssh_hosts"]!!.contains("terminalType"))
        assertTrue(db.tableColumns.containsKey("ssh_macros"))
        assertEquals("xterm-256color", db.tableRows["ssh_hosts"]!!.first()["terminalType"])

        // Insert a v4 macro row (before allowRemoteTrigger column existed)
        db.tableColumns["ssh_macros"] = mutableListOf("id", "name", "shortcutLabel", "stepsJson")
        db.tableRows["ssh_macros"] = mutableListOf(
            mutableMapOf("id" to "macro-1", "name" to "Deploy", "shortcutLabel" to "DPLY", "stepsJson" to "[]")
        )

        // Apply remaining migrations 2 -> 5
        AppDatabase.applyMigrations(db, fromVersion = 2, toVersion = 5)

        // Verify ssh_known_hosts and saved_sessions were created and existing rows in ssh_hosts, ssh_keys, ssh_macros survived intact
        assertTrue(db.tableColumns.containsKey("ssh_known_hosts"))
        assertTrue(db.tableColumns.containsKey("saved_sessions"))
        assertTrue(db.tableColumns["ssh_macros"]!!.contains("allowRemoteTrigger"))

        val preservedHost = db.tableRows["ssh_hosts"]!!.single()
        assertEquals("host-1", preservedHost["id"])
        assertEquals("Prod VPS", preservedHost["label"])

        val preservedKey = db.tableRows["ssh_keys"]!!.single()
        assertEquals("key-1", preservedKey["id"])
        assertEquals("Prod Ed25519", preservedKey["name"])

        val preservedMacro = db.tableRows["ssh_macros"]!!.single()
        assertEquals("macro-1", preservedMacro["id"])
        assertEquals(0, preservedMacro["allowRemoteTrigger"])
    }

    @Test
    fun phase18_biometricKeyGate_enforcesDeviceAuthAndGraceWindow() {
        // When gate is disabled, access is always authorized
        assertTrue(BiometricKeyGate.isKeyAccessAuthorized(gateEnabled = false, deviceSecure = true, nowMs = 1_000L))

        // When gate is enabled on a secure device and not yet authenticated, access is blocked
        assertFalse(BiometricKeyGate.isKeyAccessAuthorized(gateEnabled = true, deviceSecure = true, nowMs = 1_000L))

        // Record successful authentication at t = 10_000ms
        BiometricKeyGate.recordAuthenticationSuccess(nowMs = 10_000L)
        assertTrue(BiometricKeyGate.isKeyAccessAuthorized(gateEnabled = true, deviceSecure = true, nowMs = 60_000L))

        // After 5-minute grace window expires, access requires re-authentication
        assertFalse(BiometricKeyGate.isKeyAccessAuthorized(gateEnabled = true, deviceSecure = true, nowMs = 400_000L))
    }

    // =========================================================================
    // Phase 19 Tests: AgentRepository Hierarchy, OSC 3008 Fallback & Priority Ordering
    // =========================================================================

    @Test
    fun phase19_agentRepository_buildsParentChildHierarchyAndInheritsAncestorApp() {
        val oscState = TerminalOscState()
        oscState.update7501Task(
            id = "claude",
            stateStr = "working",
            kind = null,
            progress = 40,
            app = "claude-code",
            title = "Refactoring auth module",
            message = "Updating token validator",
            nowMs = 1_000L
        )
        oscState.update7501Task(
            id = "claude/sub-1",
            stateStr = "blocked",
            kind = "permission",
            progress = null,
            app = null, // Should inherit "claude-code" from parent "claude"
            title = "Run bash command",
            message = "Allow ./gradlew test?",
            nowMs = 2_000L
        )

        val records = AgentRepository.buildRecordsForSnapshot(
            tabId = "tab-1",
            tabTitle = "prod-api",
            hostId = "host-1",
            hostLabel = "prod-vps",
            snapshot = oscState.snapshot.value
        )

        assertEquals(2, records.size)
        val parent = records.first { it.id == "claude" }
        val child = records.first { it.id == "claude/sub-1" }

        assertNull(parent.parentId)
        assertEquals(0, parent.depth)
        assertEquals("claude-code", parent.app)

        assertEquals("claude", child.parentId)
        assertEquals(1, child.depth)
        assertEquals("claude-code", child.app)

        val tree = AgentRepository.buildHierarchyTree(records)
        assertEquals(1, tree.size)
        assertEquals("claude", tree.single().record.id)
        assertEquals(1, tree.single().children.size)
        assertEquals("claude/sub-1", tree.single().children.single().record.id)
    }

    @Test
    fun phase19_agentRepository_fallsBackToOsc3008ContextsWhen7501IsAbsent() {
        val snapshot = OscSessionSnapshot(
            tasks7501 = emptyMap(),
            contextStack3008 = listOf(
                Osc3008ContextEntry(
                    id = "ctx-container",
                    type = "container",
                    hostname = "builder-01",
                    cwd = "/workspace",
                    comm = "podman",
                    startedAtMs = 1_000L
                ),
                Osc3008ContextEntry(
                    id = "ctx-cmd",
                    type = "command",
                    cwd = "/workspace/app",
                    comm = "cargo test",
                    startedAtMs = 2_000L
                )
            )
        )

        val records = AgentRepository.buildRecordsForSnapshot(
            tabId = "tab-2",
            tabTitle = "builder",
            hostId = "host-2",
            hostLabel = "build-box",
            snapshot = snapshot
        )

        assertEquals(2, records.size)
        val outer = records[0]
        val inner = records[1]

        assertEquals(AgentRecordSource.OSC_3008_FALLBACK, outer.source)
        assertEquals("ctx-container", outer.id)
        assertNull(outer.parentId)
        assertEquals(0, outer.depth)

        assertEquals("ctx-container/ctx-cmd", inner.id)
        assertEquals("ctx-container", inner.parentId)
        assertEquals(1, inner.depth)
        assertEquals(Osc7501State.WORKING, inner.state)
        assertEquals("/workspace/app", inner.cwd)
    }

    @Test
    fun phase19_agentRepository_ordersBlockedThenUnseenErrorThenUnseenDoneThenWorkingThenIdle() {
        val shuffled = listOf(
            AgentRecord(
                tabId = "t1",
                tabTitle = "T1",
                id = "idle-1",
                state = Osc7501State.IDLE,
                seen = false,
                updatedAtMs = 500L
            ),
            AgentRecord(
                tabId = "t1",
                tabTitle = "T1",
                id = "working-1",
                state = Osc7501State.WORKING,
                seen = false,
                updatedAtMs = 600L
            ),
            AgentRecord(
                tabId = "t1",
                tabTitle = "T1",
                id = "done-seen",
                state = Osc7501State.DONE,
                seen = true,
                updatedAtMs = 900L
            ),
            AgentRecord(
                tabId = "t1",
                tabTitle = "T1",
                id = "done-unseen",
                state = Osc7501State.DONE,
                seen = false,
                updatedAtMs = 700L
            ),
            AgentRecord(
                tabId = "t1",
                tabTitle = "T1",
                id = "blocked-1",
                state = Osc7501State.BLOCKED,
                kind = "permission",
                seen = false,
                updatedAtMs = 100L
            ),
            AgentRecord(
                tabId = "t1",
                tabTitle = "T1",
                id = "error-unseen",
                state = Osc7501State.ERROR,
                seen = false,
                updatedAtMs = 400L
            )
        )

        val sorted = AgentRepository.sortAgentRecords(shuffled)
        assertEquals(
            listOf("blocked-1", "error-unseen", "done-unseen", "working-1", "idle-1", "done-seen"),
            sorted.map { it.id }
        )
    }

    // =========================================================================
    // Phase 20 Tests: ADE Notifications ("Needs you", "Finished") & Action Receiver
    // =========================================================================

    @Test
    fun phase20_blockedTransitionWhileUnfocused_buildsNeedsYouNotificationAndSuppressesDuplicates() {
        val blockedRecord = AgentRecord(
            tabId = "session-42",
            tabTitle = "claude-dev",
            hostId = "vps-prod",
            hostLabel = "Prod VPS",
            id = "claude/sub-1",
            parentId = "claude",
            depth = 1,
            state = Osc7501State.BLOCKED,
            kind = "permission",
            app = "claude",
            title = "Execute bash command",
            message = "rm -rf build/tmp",
            updatedAtMs = 5_000L
        )

        // First transition while unfocused -> builds Needs you notification targeting session-42
        val spec = TerminalNotificationManager.buildAdeNotificationSpecForTransition(
            record = blockedRecord,
            isTabFocused = false,
            nowMs = 5_000L
        )
        assertNotNull(spec)
        assertEquals(TerminalNotificationManager.CHANNEL_ADE_NEEDS_YOU, spec!!.channelId)
        assertEquals("Needs you", spec.channelLabel)
        assertEquals("session-42", spec.sessionId)
        assertEquals("claude/sub-1", spec.agentId)
        assertTrue(spec.hasApproveAction)
        assertTrue(spec.hasDenyAction)
        assertTrue(spec.hasInlineReplyAction)
        assertTrue(spec.authenticationRequiredOnApprove)
        assertNotNull(spec.actionToken)

        // Duplicate re-report of the identical state/payload is suppressed
        val duplicateSpec = TerminalNotificationManager.buildAdeNotificationSpecForTransition(
            record = blockedRecord,
            isTabFocused = false,
            nowMs = 5_500L
        )
        assertNull(duplicateSpec)

        // Legacy OSC 9 / 777 / 99 notifications on the same tab are deduplicated while OSC 7501 is active
        assertTrue(
            TerminalNotificationManager.shouldSuppressLegacyOscNotification(
                oscCode = 9,
                tabId = "session-42",
                nowMs = 6_000L
            )
        )
        assertTrue(
            TerminalNotificationManager.shouldSuppressLegacyOscNotification(
                oscCode = 777,
                tabId = "session-42",
                nowMs = 6_000L
            )
        )
        assertFalse(
            TerminalNotificationManager.shouldSuppressLegacyOscNotification(
                oscCode = 9,
                tabId = "other-tab",
                nowMs = 6_000L
            )
        )
    }

    @Test
    fun phase20_agentNotificationActionReceiver_dispatchesOnlyToMatchingSessionIdAndValidToken() {
        val dispatchedEvents = mutableListOf<Triple<String, String, String>>()
        AgentNotificationActionReceiver.testDispatchListener = { sessionId, agentId, payload ->
            dispatchedEvents.add(Triple(sessionId, agentId, payload))
        }

        val token = AgentNotificationActionReceiver.issueActionToken(
            sessionId = "session-alpha",
            agentId = "claude",
            nowMs = 10_000L
        )

        // 1. Mismatched sessionId with valid token must be rejected
        assertFalse(
            AgentNotificationActionReceiver.handleActionPayload(
                action = AgentNotificationActionReceiver.ACTION_AGENT_APPROVE,
                sessionId = "session-beta",
                agentId = "claude",
                token = token,
                nowMs = 10_500L
            )
        )
        assertTrue(dispatchedEvents.isEmpty())

        // 2. Exact matching sessionId + agentId + token dispatches "y\r"
        assertTrue(
            AgentNotificationActionReceiver.handleActionPayload(
                action = AgentNotificationActionReceiver.ACTION_AGENT_APPROVE,
                sessionId = "session-alpha",
                agentId = "claude",
                token = token,
                nowMs = 11_000L
            )
        )
        assertEquals(1, dispatchedEvents.size)
        assertEquals(Triple("session-alpha", "claude", "y\r"), dispatchedEvents.single())

        // 3. Replaying the already-consumed token must be rejected
        assertFalse(
            AgentNotificationActionReceiver.handleActionPayload(
                action = AgentNotificationActionReceiver.ACTION_AGENT_APPROVE,
                sessionId = "session-alpha",
                agentId = "claude",
                token = token,
                nowMs = 11_500L
            )
        )
        assertEquals(1, dispatchedEvents.size)
    }

    // =========================================================================
    // Phase 21 Tests: Bracketed Paste Prompt Composer & Git Status/Diff Parser
    // =========================================================================

    @Test
    fun phase21_promptComposer_wrapsMultiLineInBracketedPasteAndSanitizesEmbeddedEndSequences() {
        val maliciousMultiLine = "Line 1: inspect code\r\nInjected \u001b[201~ breakout attempt\nLine 3: finish"
        val formatted = PromptComposerFormatter.formatBracketedPastePayload(
            rawPrompt = maliciousMultiLine,
            appendSubmitCr = true
        )

        assertTrue(formatted.startsWith("\u001b[200~"))
        assertTrue(formatted.endsWith("\u001b[201~\r"))

        // Strip outer envelope and verify no inner \u001b[201~ or \r\n survived
        val inner = formatted
            .removePrefix("\u001b[200~")
            .removeSuffix("\u001b[201~\r")
        assertFalse(inner.contains("\u001b[201~"))
        assertFalse(inner.contains("\r"))
        assertEquals("Line 1: inspect code\nInjected  breakout attempt\nLine 3: finish", inner)
    }

    @Test
    fun phase21_gitReviewParser_parsesPorcelainStatusAndUnifiedDiffHunks() {
        val porcelain = """
            M  app/src/main/Main.kt
             M README.md
            R  old/Name.kt -> new/Name.kt
            ?? untracked.txt
        """.trimIndent()

        val statusList = GitReviewParser.parsePorcelainStatus(porcelain)
        assertEquals(4, statusList.size)

        assertEquals('M', statusList[0].indexStatus)
        assertEquals(' ', statusList[0].workTreeStatus)
        assertEquals("app/src/main/Main.kt", statusList[0].path)
        assertTrue(statusList[0].isStaged)

        assertEquals(' ', statusList[1].indexStatus)
        assertEquals('M', statusList[1].workTreeStatus)
        assertEquals("README.md", statusList[1].path)
        assertTrue(statusList[1].isModifiedInWorkTree)

        assertEquals('R', statusList[2].indexStatus)
        assertEquals("new/Name.kt", statusList[2].path)
        assertEquals("old/Name.kt", statusList[2].originalPath)

        assertTrue(statusList[3].isUntracked)
        assertEquals("untracked.txt", statusList[3].path)

        val rawDiff = """
            diff --git a/app/src/main/Main.kt b/app/src/main/Main.kt
            index 1234567..89abcdef 100644
            --- a/app/src/main/Main.kt
            +++ b/app/src/main/Main.kt
            @@ -10,4 +10,5 @@ fun main() {
             val a = 1
            -val b = 2
            +val b = 20
            +val c = 30
             println(a + b)
        """.trimIndent()

        val diffFiles = GitReviewParser.parseUnifiedDiff(rawDiff)
        assertEquals(1, diffFiles.size)
        val diffFile = diffFiles.single()
        assertEquals("app/src/main/Main.kt", diffFile.displayPath)
        assertEquals(2, diffFile.additionsCount)
        assertEquals(1, diffFile.deletionsCount)

        val hunk = diffFile.hunks.single()
        assertEquals(10, hunk.oldStart)
        assertEquals(4, hunk.oldCount)
        assertEquals(10, hunk.newStart)
        assertEquals(5, hunk.newCount)
        assertEquals(5, hunk.lines.size)

        assertEquals(DiffLineType.CONTEXT, hunk.lines[0].type)
        assertEquals(10, hunk.lines[0].oldLineNumber)
        assertEquals(10, hunk.lines[0].newLineNumber)

        assertEquals(DiffLineType.DELETION, hunk.lines[1].type)
        assertEquals("val b = 2", hunk.lines[1].content)
        assertEquals(11, hunk.lines[1].oldLineNumber)
        assertNull(hunk.lines[1].newLineNumber)

        assertEquals(DiffLineType.ADDITION, hunk.lines[2].type)
        assertEquals("val b = 20", hunk.lines[2].content)
        assertNull(hunk.lines[2].oldLineNumber)
        assertEquals(11, hunk.lines[2].newLineNumber)

        assertEquals(DiffLineType.ADDITION, hunk.lines[3].type)
        assertEquals("val c = 30", hunk.lines[3].content)
        assertEquals(12, hunk.lines[3].newLineNumber)
    }
}
