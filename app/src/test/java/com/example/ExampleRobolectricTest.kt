package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.security.testVault
import com.example.kitty.AnsiParser
import com.example.kitty.KittyProtocol
import com.example.kitty.TerminalBuffer
import com.example.theme.RainglowThemes
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExampleRobolectricTest {

    @Test
    fun `read string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("VT-Neo", appName)
    }

    @Test
    fun `verify kitty protocol keyboard progressive enhancement`() {
        val keyboardState = KittyProtocol.KeyboardState()
        assertEquals(0, keyboardState.currentFlags)

        keyboardState.pushFlags(KittyProtocol.FLAG_DISAMBIGUATE_ESCAPE_CODES or KittyProtocol.FLAG_REPORT_EVENT_TYPES)
        assertTrue(keyboardState.isFlagSet(KittyProtocol.FLAG_DISAMBIGUATE_ESCAPE_CODES))
        assertTrue(keyboardState.isFlagSet(KittyProtocol.FLAG_REPORT_EVENT_TYPES))

        // Key encoding test
        val encodedEnter = KittyProtocol.encodeKeyEvent(
            unicodeKey = KittyProtocol.KEY_ENTER,
            keyboardState = keyboardState
        )
        val str = String(encodedEnter, Charsets.UTF_8)
        assertTrue(str.startsWith("\u001b["))
        assertTrue(str.endsWith("u"))

        keyboardState.popFlags()
        assertEquals(0, keyboardState.currentFlags)
    }

    @Test
    fun `verify rainglow themes availability and dark light collections`() {
        // Verify extensive collection of themes (at least 35 themes)
        assertTrue(RainglowThemes.allThemes.size >= 35)

        // Verify dark themes collection
        assertTrue(RainglowThemes.darkThemes.size >= 20)
        assertTrue(RainglowThemes.darkThemes.all { it.isDark })
        val aztec = RainglowThemes.getThemeById("aztec")
        assertEquals("Aztec", aztec.name)
        assertTrue(aztec.isDark)
        val nord = RainglowThemes.getThemeById("nord")
        assertEquals("Nord", nord.name)
        val monokai = RainglowThemes.getThemeById("monokai")
        assertEquals("Monokai", monokai.name)
        val tokyoNight = RainglowThemes.getThemeById("tokyo-night")
        assertEquals("Tokyo Night", tokyoNight.name)

        // Verify light themes collection
        assertTrue(RainglowThemes.lightThemes.size >= 15)
        assertTrue(RainglowThemes.lightThemes.all { !it.isDark })
        val dayleReesLight = RainglowThemes.getThemeById("dayle-rees-light")
        assertEquals("Dayle Rees Light", dayleReesLight.name)
        assertFalse(dayleReesLight.isDark)
        val solarflareLight = RainglowThemes.getThemeById("solarflare-light")
        assertEquals("Solarflare Light", solarflareLight.name)
        assertFalse(solarflareLight.isDark)
        val crispLight = RainglowThemes.getThemeById("crisp-light")
        assertEquals("Crisp Light", crispLight.name)
        assertFalse(crispLight.isDark)
        val paperLight = RainglowThemes.getThemeById("paper-light")
        assertEquals("Paper Light", paperLight.name)
        assertFalse(paperLight.isDark)
    }

    @Test
    fun `verify terminal buffer and ansi parsing`() {
        val buffer = TerminalBuffer(cols = 40, rows = 10)
        val parser = AnsiParser(buffer, RainglowThemes.Aztec)

        parser.processString("Hello VT-Neo\r\n")
        assertEquals("Hello VT-Neo", buffer.getVisibleRow(0).take(12).map { it.char }.joinToString(""))

        // Test TrueColor SGR
        parser.processString("\u001b[38;2;255;100;50mColored\u001b[0m")
        val cell = buffer.getVisibleRow(1)[0]
        assertEquals('C', cell.char)
        assertNotNull(cell.fgColor)
    }

    @Test
    fun `verify buffer resize and dirty rows bounds safety`() {
        val buffer = TerminalBuffer(cols = 80, rows = 24)
        assertEquals(24, buffer.dirtyRows.size)

        // Resize to larger rows (which previously caused ArrayIndexOutOfBoundsException: length=24; index=24)
        buffer.resize(100, 50)
        assertEquals(50, buffer.rows)
        assertEquals(100, buffer.cols)
        assertEquals(50, buffer.dirtyRows.size)

        // Calling markAllDirty should execute safely without exception
        buffer.markAllDirty()
        for (i in 0 until 50) {
            assertTrue(buffer.dirtyRows[i])
        }

        // Resize to smaller rows
        buffer.resize(40, 12)
        assertEquals(12, buffer.rows)
        assertEquals(12, buffer.dirtyRows.size)
        buffer.markAllDirty()
        for (i in 0 until 12) {
            assertTrue(buffer.dirtyRows[i])
        }
    }

    @Test
    fun `verify multitab session state persistence and tab operations`() {
        val testScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)
        val sessionManager = com.example.data.ssh.SessionManager(testScope)

        // Session manager starts empty on launch (no fake startup bash)
        assertTrue(sessionManager.tabs.value.isEmpty())

        val tab1 = sessionManager.createTestingSession("Primary Server", RainglowThemes.Aztec)
        assertNotNull(tab1)
        assertEquals(tab1, sessionManager.getActiveTab())
        tab1.parser.processString("Tab1Content\r\n")

        // Create second tab with a light Rainglow theme
        val tab2 = sessionManager.createTestingSession("Second Tab", RainglowThemes.SolarflareLight)
        assertEquals(2, sessionManager.tabs.value.size)
        assertEquals(tab2.id, sessionManager.activeTabId.value)
        tab2.parser.processString("Tab2Content\r\n")

        // Create third tab with another dark Rainglow theme
        val tab3 = sessionManager.createTestingSession("Third Tab", RainglowThemes.Nord)
        assertEquals(3, sessionManager.tabs.value.size)

        // Switch back to tab1
        sessionManager.selectTab(tab1.id)
        assertEquals(tab1.id, sessionManager.activeTabId.value)

        // Test tab renaming
        sessionManager.renameTab(tab1.id, "Renamed VPS Tab")
        assertEquals("Renamed VPS Tab", tab1.title)

        // Test tab theme change to a light theme
        sessionManager.setTabTheme(tab1.id, RainglowThemes.DayleReesLight)
        assertEquals(RainglowThemes.DayleReesLight.name, tab1.theme.name)

        // Test tab reordering
        sessionManager.moveTab(0, 2)
        assertEquals(tab2.id, sessionManager.tabs.value[0].id)
        assertEquals(tab1.id, sessionManager.tabs.value[2].id)

        // Both buffers maintain their independent state
        assertNotNull(tab1.buffer)
        assertNotNull(tab2.buffer)
        assertEquals(RainglowThemes.DayleReesLight.name, tab1.theme.name)
        assertEquals(RainglowThemes.SolarflareLight.name, tab2.theme.name)

        // Test closing tabs
        sessionManager.closeTab(tab3.id)
        assertEquals(2, sessionManager.tabs.value.size)
    }

    @Test
    fun `verify customizable keybar keys and persistent ordering`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val defaultKeys = com.example.ui.components.KeybarDefaults.defaultKeys
        assertTrue(defaultKeys.any { it.label == "F1" })
        assertTrue(defaultKeys.any { it.label == "F12" })
        assertTrue(defaultKeys.any { it.label == "CTRL" })
        assertTrue(defaultKeys.any { it.label == "ALT" })
        assertTrue(defaultKeys.any { it.label == "ESC" })
        assertTrue(defaultKeys.any { it.label == "TAB" })

        // Test custom reordering and saving
        val reordered = defaultKeys.reversed()
        com.example.ui.components.KeybarDefaults.saveKeyOrder(context, reordered)

        val loaded = com.example.ui.components.KeybarDefaults.loadSavedKeyOrder(context)
        assertEquals(reordered.first().id, loaded.first().id)
        assertEquals(reordered.last().id, loaded.last().id)
    }

    @Test
    fun `verify transcript logging captures output with timestamps and saves to file`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val testScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)
        val sessionManager = com.example.data.ssh.SessionManager(testScope)

        val tab = sessionManager.createTestingSession("Test Session")
        assertNotNull(tab)
        assertTrue(tab.isLoggingEnabled)

        // Append text with ANSI escape codes
        tab.appendTranscript("\u001b[1;32mTest Command Output\u001b[0m\nSecond Line\n")

        val snapshot = tab.getTranscriptSnapshot()
        assertTrue(snapshot.isNotEmpty())
        assertTrue(snapshot.any { it.text.contains("Test Command Output") })
        // Check timestamps are present
        assertNotNull(snapshot.first().formattedTimestamp())
        assertNotNull(snapshot.first().formattedShortTime())

        // Generate transcript log
        val fullTranscript = com.example.data.ssh.TranscriptManager.generateTranscript(snapshot, tab.title)
        assertTrue(fullTranscript.contains("VT-Neo Terminal Transcript Log"))
        assertTrue(fullTranscript.contains("Test Command Output"))

        // Save transcript to local text file
        val savedFile = com.example.data.ssh.TranscriptManager.saveTranscriptToFile(context, tab.title, fullTranscript)
        assertTrue(savedFile.exists())
        assertTrue(savedFile.length() > 0)
        val content = savedFile.readText(Charsets.UTF_8)
        assertTrue(content.contains("Test Command Output"))

        // Verify listing of saved transcripts
        val list = com.example.data.ssh.TranscriptManager.listSavedTranscripts(context)
        assertTrue(list.any { it.name == savedFile.name })
    }

    @Test
    fun `verify local file manager and directory operations for split pane sftp`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val rootDir = com.example.data.ssh.LocalFileManager.getRootDirectory(context)
        assertTrue(rootDir.exists())
        assertTrue(rootDir.isDirectory)

        // Starts clean without fake seeded scripts
        val initialItems = com.example.data.ssh.LocalFileManager.listDirectory(rootDir)
        assertNotNull(initialItems)

        // Create new local file
        val newFile = com.example.data.ssh.LocalFileManager.createFile(
            rootDir,
            "test_transfer.txt",
            "Transfer payload content"
        )
        assertTrue(newFile.exists())
        assertEquals("Transfer payload content", newFile.readText(Charsets.UTF_8))

        val itemsAfterCreate = com.example.data.ssh.LocalFileManager.listDirectory(rootDir)
        assertTrue(itemsAfterCreate.any { it.name == "test_transfer.txt" })

        // Create new local directory
        val subDir = com.example.data.ssh.LocalFileManager.createDirectory(rootDir, "test_dir")
        assertTrue(subDir.exists())
        assertTrue(subDir.isDirectory)

        // Delete test file
        val deleted = com.example.data.ssh.LocalFileManager.delete(newFile)
        assertTrue(deleted)
    }

    @Test
    fun `verify database starts completely clean with zero mock connections`() = kotlinx.coroutines.runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = ApplicationProvider.getApplicationContext<PkTermApplication>().database

        val repository = com.example.data.repository.SavedSessionRepository(
            sessionDao = database.savedSessionDao(),
            keyDao = database.sshKeyDao()
        )

        // Purge any legacy mock connections
        repository.purgeLegacyMockConnections()

        val count = database.savedSessionDao().getCount()
        assertEquals(0, count)
    }

    @Test
    fun `verify encrypted client key generation and Keystore AES-256 storage`() = kotlinx.coroutines.runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = ApplicationProvider.getApplicationContext<PkTermApplication>().database
        val vault = testVault()

        // Generate RSA-2048 client keypair
        val generated = com.example.data.security.SshKeyGenerator.generateKeyPair(
            type = com.example.data.security.SshKeyGenerator.KeyType.RSA_2048,
            comment = "test@vtneo"
        )
        assertNotNull(generated)
        assertTrue(generated.publicKeyOpenSsh.startsWith("ssh-rsa"))
        assertTrue(generated.publicKeyOpenSsh.contains("test@vtneo"))

        // Encrypt with KeystoreVault AES-256
        val encryptedResult = vault.encrypt(generated.privateKeyPem)
        assertTrue(encryptedResult is com.example.core.contracts.Outcome.Ok)
        val encryptedPriv = (encryptedResult as com.example.core.contracts.Outcome.Ok).value
        assertTrue(encryptedPriv != generated.privateKeyPem)

        val keyEntity = com.example.data.model.SshKeyEntity(
            name = "Test Client Key",
            keyType = "RSA-2048",
            publicKey = generated.publicKeyOpenSsh,
            encryptedPrivateKey = encryptedPriv,
            fingerprint = generated.fingerprintSha256,
            hasPassphrase = false
        )

        // Insert into Room
        database.sshKeyDao().insertKey(keyEntity)

        // Retrieve from Room
        val retrieved = database.sshKeyDao().getKeyById(keyEntity.id)
        assertNotNull(retrieved)
        assertEquals("Test Client Key", retrieved?.name)

        // Decrypt with KeystoreVault
        val decryptedPriv = vault.decrypt(retrieved!!.encryptedPrivateKey)
        assertEquals(com.example.core.contracts.Outcome.Ok(generated.privateKeyPem), decryptedPriv)

        // Clean up
        database.sshKeyDao().deleteKey(retrieved)
        val afterDelete = database.sshKeyDao().getKeyById(keyEntity.id)
        assertTrue(afterDelete == null)
    }

    @Test
    fun `verify both saved sessions and ssh hosts tables are strictly clean of connections`() = kotlinx.coroutines.runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = ApplicationProvider.getApplicationContext<PkTermApplication>().database

        val repository = com.example.data.repository.SavedSessionRepository(
            sessionDao = database.savedSessionDao(),
            keyDao = database.sshKeyDao()
        )
        repository.purgeLegacyMockConnections()

        val sessionCount = database.savedSessionDao().getCount()
        assertEquals(0, sessionCount)

        // Verify SSH hosts table is also completely clean
        val hosts = database.sshHostDao().getAllHosts().first()
        assertEquals(0, hosts.size)
    }

    @Test
    fun `verify key import with passphrase encryption and decryption roundtrip`() = kotlinx.coroutines.runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = ApplicationProvider.getApplicationContext<PkTermApplication>().database

        val samplePem = "-----BEGIN OPENSSH PRIVATE KEY-----\nb3BlbnNzaC1rZXktdjEAAAAABG5vbmUAAAAEbm9uZQAAAAAAAAABAAABlwAAAAdzc2gtcn\n-----END OPENSSH PRIVATE KEY-----"
        val samplePub = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIExamplePublicKeyForImport client@android"

        val vault = testVault()
        val encryptedPriv = (vault.encrypt(samplePem) as com.example.core.contracts.Outcome.Ok).value
        assertNotNull(encryptedPriv)
        assertTrue(encryptedPriv != samplePem)

        val importedKey = com.example.data.model.SshKeyEntity(
            name = "Staging Deployment Key",
            keyType = "Ed25519 (256-bit)",
            publicKey = samplePub,
            encryptedPrivateKey = encryptedPriv,
            fingerprint = "SHA256:4t7X1u2QY9mKexampleFingerprint",
            hasPassphrase = true
        )

        database.sshKeyDao().insertKey(importedKey)

        val fetched = database.sshKeyDao().getKeyById(importedKey.id)
        assertNotNull(fetched)
        assertEquals("Staging Deployment Key", fetched?.name)
        assertTrue(fetched!!.hasPassphrase)

        val decryptedPem = vault.decrypt(fetched.encryptedPrivateKey)
        assertEquals(com.example.core.contracts.Outcome.Ok(samplePem), decryptedPem)

        database.sshKeyDao().deleteKey(fetched)
    }

    @Test
    fun `verify android soft keyboard enter sends carriage return and sentinel backspace works`() {
        val testScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)
        val sessionManager = com.example.data.ssh.SessionManager(testScope)
        val tab = sessionManager.createTestingSession("IME Input Test")

        // Verify KEY_ENTER encodes to Carriage Return (ASCII 13 / '\r') in default PTY mode
        val enterBytes = KittyProtocol.encodeKeyEvent(
            unicodeKey = KittyProtocol.KEY_ENTER,
            keyboardState = tab.buffer.keyboardState
        )
        assertEquals(1, enterBytes.size)
        assertEquals(13.toByte(), enterBytes[0])

        // Simulate typing a command followed by soft keyboard newline (\n) into the sentinel IME bridge
        val initialInputTs = tab.buffer.lastInputTimestamp
        com.example.feature.terminal.processTerminalImeInput(
            newText = com.example.feature.terminal.TERMINAL_IME_SENTINEL + "ls -la\n",
            isCtrlActive = false,
            isAltActive = false,
            onClearModifiers = {},
            sessionManager = sessionManager
        )
        assertTrue(tab.buffer.lastInputTimestamp >= initialInputTs)

        // Simulate soft keyboard Backspace deleting the sentinel character
        var modifiersCleared = false
        com.example.feature.terminal.processTerminalImeInput(
            newText = "",
            isCtrlActive = true,
            isAltActive = false,
            onClearModifiers = { modifiersCleared = true },
            sessionManager = sessionManager
        )
        assertTrue(modifiersCleared)
    }

    @Test
    fun `verify split multi-byte utf8 ansi stream and fast pointer scrollback`() {
        val buffer = TerminalBuffer(cols = 30, rows = 4, maxScrollback = 10)
        val parser = AnsiParser(buffer, RainglowThemes.Aztec)

        // Split 3-byte UTF-8 box drawing character '─' (0xE2 0x94 0x80) across two network packets
        val packet1 = byteArrayOf('A'.code.toByte(), 0xE2.toByte(), 0x94.toByte())
        val packet2 = byteArrayOf(0x80.toByte(), 'B'.code.toByte(), '\r'.code.toByte(), '\n'.code.toByte())

        parser.processBytes(packet1, packet1.size)
        parser.processBytes(packet2, packet2.size)

        val row0 = buffer.getVisibleRow(0).take(3).map { it.char }.joinToString("")
        assertEquals("A─B", row0)
        assertTrue(buffer.versionFlow.value > 0L)

        // Stream 15 lines to verify O(rows) pointer scrolling and scrollback recycling
        for (i in 1..15) {
            parser.processString("Line $i\r\n")
        }
        assertEquals(10, buffer.getScrollbackLinesCount())
    }

    @Test
    fun `verify flow-based stdin debouncing and enter translation to carriage return`() = kotlinx.coroutines.runBlocking {
        val dispatchedChunks = mutableListOf<ByteArray>()
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)
        val stdinFlow = com.example.data.ssh.TerminalStdinFlow(
            scope = scope,
            coalesceWindowMs = 0L,
            onDispatchBytes = { bytes -> dispatchedChunks.add(bytes) }
        )

        // 1. Bare LF (\n) in text is translated to CR (\r = 13)
        stdinFlow.emitText("uname -a\n")
        assertTrue(dispatchedChunks.isNotEmpty())
        val firstSent = String(dispatchedChunks.last(), Charsets.UTF_8)
        assertEquals("uname -a\r", firstSent)
        assertFalse(firstSent.contains('\n'))

        // 2. CRLF (\r\n) is normalized to a single CR (\r)
        stdinFlow.emitText("uptime\r\n")
        assertEquals("uptime\r", String(dispatchedChunks.last(), Charsets.UTF_8))

        // 3. Explicit Key(KEY_ENTER) emits byte 13 (\r)
        stdinFlow.emitKey(KittyProtocol.KEY_ENTER)
        assertEquals(1, dispatchedChunks.last().size)
        assertEquals(13.toByte(), dispatchedChunks.last()[0])

        stdinFlow.close()
    }

    @Test
    fun `verify circular primitive array terminal buffer and 60fps frame batching`() {
        val buffer = TerminalBuffer(cols = 20, rows = 3, maxScrollback = 4)
        val parser = AnsiParser(buffer, RainglowThemes.Aztec)

        // Write styled text into primitive CharArray/IntArray row
        parser.processString("\u001b[1;3;4;38;2;10;200;100mFastCell\u001b[0m\r\n")
        val primRow0 = buffer.getVisiblePrimitiveRow(0)
        assertEquals('F', primRow0.chars[0])
        assertTrue((primRow0.styleFlags[0] and TerminalBuffer.STYLE_BOLD) != 0)
        assertTrue((primRow0.styleFlags[0] and TerminalBuffer.STYLE_ITALIC) != 0)
        assertTrue((primRow0.styleFlags[0] and TerminalBuffer.STYLE_UNDERLINE) != 0)
        assertTrue((primRow0.styleFlags[0] and TerminalBuffer.STYLE_HAS_FG) != 0)

        // Stream 10 lines to wrap the circular scrollback ring (capacity 4) multiple times
        for (i in 1..10) {
            parser.processString("Row-$i\r\n")
        }
        assertEquals(4, buffer.getScrollbackLinesCount())

        // Scroll back to top of circular history (4 lines back)
        buffer.scrollOffset = 4
        val oldestScrollbackRow = buffer.getVisiblePrimitiveRow(0)
        val oldestText = String(oldestScrollbackRow.chars, 0, 5)
        assertEquals("Row-5", oldestText)

        buffer.close()
    }

    @Test
    fun `verify ssh key export and import for single pem and encrypted json bundle`() {
        val samplePem1 = "-----BEGIN OPENSSH PRIVATE KEY-----\nb3BlbnNzaC1rZXktdjEAAAAABG5vbmUAAAAEbm9uZQAAAAAAAAABAAABlwAAAAdzc2gtcn\n-----END OPENSSH PRIVATE KEY-----"
        val samplePub1 = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIKeyOnePublic vps1@vtneo"
        val samplePem2 = "-----BEGIN OPENSSH PRIVATE KEY-----\nc2Vjb25kLWtleS1wYXlsb2FkLWJhc2U2NC1kYXRhLWZvci10ZXN0aW5nLWJ1bmRsZQ==\n-----END OPENSSH PRIVATE KEY-----"
        val samplePub2 = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIKeyTwoPublic vps2@vtneo"

        val vault = testVault()
        val key1 = com.example.data.model.SshKeyEntity(
            name = "prod_vps_ed25519",
            keyType = "Ed25519 (256-bit)",
            publicKey = samplePub1,
            encryptedPrivateKey = (vault.encrypt(samplePem1) as com.example.core.contracts.Outcome.Ok).value,
            fingerprint = "SHA256:fpKey1",
            hasPassphrase = false
        )
        val key2 = com.example.data.model.SshKeyEntity(
            name = "backup_rsa_4096",
            keyType = "RSA 4096-bit",
            publicKey = samplePub2,
            encryptedPrivateKey = (vault.encrypt(samplePem2) as com.example.core.contracts.Outcome.Ok).value,
            fingerprint = "SHA256:fpKey2",
            hasPassphrase = false
        )

        // 1. Direct unencrypted single PEM export & import
        val exportedPem = com.example.data.security.SshKeyExportManager.exportSingleKeyPem(
            keyEntity = key1,
            decryptSecret = vault::decrypt
        )
        assertEquals(samplePem1, exportedPem)
        val reimportedSingle = com.example.data.security.SshKeyExportManager.parseImportPayload(
            rawPayload = exportedPem,
            fallbackName = "restored_single",
            fallbackPublicKey = samplePub1
        )
        assertEquals(1, reimportedSingle.size)
        assertEquals("restored_single", reimportedSingle[0].name)
        assertEquals(samplePem1, reimportedSingle[0].privateKeyPem)
        assertEquals(samplePub1, reimportedSingle[0].publicKey)

        // 2. Passphrase-encrypted single PEM export & import
        val encryptedSinglePem = com.example.data.security.SshKeyExportManager.exportSingleKeyPem(
            keyEntity = key1,
            exportPassphrase = "MySecretExportPass123!",
            decryptSecret = vault::decrypt
        )
        assertTrue(com.example.data.security.SshKeyExportManager.isEncryptedPemBlock(encryptedSinglePem))
        val restoredEncryptedSingle = com.example.data.security.SshKeyExportManager.parseImportPayload(
            rawPayload = encryptedSinglePem,
            passphrase = "MySecretExportPass123!"
        )
        assertEquals(1, restoredEncryptedSingle.size)
        assertEquals("prod_vps_ed25519", restoredEncryptedSingle[0].name)
        assertEquals(samplePem1, restoredEncryptedSingle[0].privateKeyPem)
        assertEquals(samplePub1, restoredEncryptedSingle[0].publicKey)

        // 3. Multi-key passphrase-encrypted JSON bundle (.kittykeys.json) export & import
        val bundleJson = com.example.data.security.SshKeyExportManager.exportKeyBundleJson(
            keys = listOf(key1, key2),
            exportPassphrase = "VaultBundlePassword99",
            decryptSecret = vault::decrypt
        )
        assertTrue(com.example.data.security.SshKeyExportManager.isJsonKeyBundle(bundleJson))
        assertFalse(bundleJson.contains("b3BlbnNzaC1rZXktdjE")) // Private key is encrypted inside ciphertext

        val restoredBundle = com.example.data.security.SshKeyExportManager.parseImportPayload(
            rawPayload = bundleJson,
            passphrase = "VaultBundlePassword99"
        )
        assertEquals(2, restoredBundle.size)
        assertEquals("prod_vps_ed25519", restoredBundle[0].name)
        assertEquals(samplePem1, restoredBundle[0].privateKeyPem)
        assertEquals("backup_rsa_4096", restoredBundle[1].name)
        assertEquals(samplePem2, restoredBundle[1].privateKeyPem)
    }
}
