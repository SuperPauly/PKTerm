package com.example.kitty

import androidx.compose.ui.graphics.Color
import com.example.data.agents.AgentRepository
import com.example.data.model.SshHost
import com.example.data.ssh.PortForwardDirection
import com.example.data.ssh.PortForwardValidator
import com.example.data.ssh.SessionManager
import com.example.data.ssh.SshClientManager
import com.example.theme.RainglowThemes
import com.example.ui.terminal.ScrollbackSearchEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase22GoldenAndFeaturesTest {

    @Test
    fun `golden byte stream replay CSI SGR 24bit TrueColor undercurl and DEC special graphics`() {
        val buffer = TerminalBuffer(cols = 40, rows = 10, maxScrollback = 100)
        val responses = mutableListOf<String>()
        val parser = AnsiParser(
            buffer = buffer,
            theme = RainglowThemes.Aztec,
            onResponseNeeded = { bytes -> responses.add(String(bytes, Charsets.UTF_8)) }
        )

        // Replay golden CSI + SGR + DEC Special Graphics stream:
        // 1. Move to row 1 col 1, draw top box border in DEC Special Graphics: lqqqqk (┌────┐)
        // 2. Move to row 2 col 1, set 24-bit fg #38BDF8, bold, curly undercurl (4:3) with color #EF4444, print "ADE_OK"
        // 3. Query cursor position (CSI 6 n)
        val goldenStream = buildString {
            append("\u001b[1;1H")
            append("\u001b(0lqqqqk\u001b(B")
            append("\u001b[2;1H")
            append("\u001b[1;38;2;56;189;248;4:3;58:2::239:68:68mADE_OK\u001b[0m")
            append("\u001b[6n")
        }
        parser.processString(goldenStream)

        val row0 = buffer.getVisiblePrimitiveRow(0).getRowText(buffer.cols)
        assertEquals("┌────┐", row0)

        val row1 = buffer.getVisiblePrimitiveRow(1).getRowText(buffer.cols)
        assertEquals("ADE_OK", row1)

        val cellA = buffer.getCell(1, 0)
        assertEquals('A', cellA.char)
        assertTrue(cellA.isBold)
        assertTrue(cellA.isUndercurl)
        assertEquals(Color(56, 189, 248), cellA.fgColor)
        assertEquals(Color(239, 68, 68), cellA.underlineColor)

        // Cursor is at row 2 (1-based), col 7 (1-based) after "ADE_OK"
        assertTrue(responses.contains("\u001b[2;7R"))
    }

    @Test
    fun `golden byte stream replay resize reflow wraps and unwraps logical lines with wide CJK and emoji`() {
        val buffer = TerminalBuffer(cols = 20, rows = 6, maxScrollback = 100)
        val parser = AnsiParser(buffer = buffer, theme = RainglowThemes.Aztec)

        // Write a 16-column line containing ASCII + CJK ("Agent: 你好世界!")
        parser.processString("Agent: 你好世界!\r\nPrompt> ")

        // Shrink terminal width from 20 cols to 10 cols -> "Agent: 你好世界!" wraps across 2 physical rows
        buffer.resize(newCols = 10, newRows = 6)
        val fullAfterShrink = buildString {
            for (r in 0 until buffer.rows) {
                append(buffer.getVisiblePrimitiveRow(r).getRowText(buffer.cols))
            }
        }
        assertTrue(fullAfterShrink.contains("Agent: 你好世界!"))
        assertTrue(fullAfterShrink.contains("Prompt>"))

        // Expand back to 20 cols -> logical line unwraps cleanly back onto a single row
        buffer.resize(newCols = 20, newRows = 6)
        val unwrappedRow0 = buffer.getVisiblePrimitiveRow(0).getRowText(buffer.cols)
        assertEquals("Agent: 你好世界!", unwrappedRow0)
    }

    @Test
    fun `golden byte stream replay full ADE OSC protocol sequence 7501 3008 133 9 52 88 and DEC 2034`() {
        val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        val sessionManager = SessionManager(scope)
        val tab = sessionManager.createTestingSession("prod-ade")
        val replies = mutableListOf<String>()
        tab.parser = AnsiParser(
            buffer = tab.buffer,
            theme = tab.theme,
            onResponseNeeded = { replies.add(String(it, Charsets.UTF_8)) }
        )

        val titleWorkingB64 = TerminalOscState.encodeBase64("Refactoring SSH")
        val titleBlockedB64 = TerminalOscState.encodeBase64("Run gradle test")
        val msgBlockedB64 = TerminalOscState.encodeBase64("Allow ./gradlew test?")

        val adeGoldenStream = buildString {
            // 1. Enable DEC Mode 2034 (SBQUERY) + query OSC 7501 capabilities
            append("\u001b[?2034h")
            append("\u001b]7501;?\u0007")
            // 2. Report working directory via OSC 7 and git branch via OSC 1337 SetUserVar
            append("\u001b]7;file://prod-box/workspace/vtneo\u0007")
            // 3. Start OSC 3008 context + OSC 133 command prompt & execution
            append("\u001b]3008;start=ctx-root;type=agent;user=dev;hostname=prod-box;cwd=/workspace/vtneo\u001b\\")
            append("\u001b]133;A\u0007$ ")
            append("\u001b]133;B\u0007claude --fix\r\n")
            append("\u001b]133;C;cmdline=claude --fix\u0007")
            // 4. Parent agent working, sub-agent blocked on permission via OSC 7501 v0.4 (colon-delimited, Base64 title/msg)
            append("\u001b]7501;state=working:id=claude:app=claude-code:title=$titleWorkingB64:progress=60\u0007")
            append(
                "\u001b]7501;state=blocked:id=claude/sub-bash:kind=permission:title=$titleBlockedB64:msg=$msgBlockedB64\u0007"
            )
            // 5. ConEmu OSC 9;4 progress bar + OSC 88 session resume spec + OSC 52 clipboard read request
            append("\u001b]9;4;1;60\u0007")
            append("\u001b]88;arm;id=tmux-ade;cmd=tmux attach -t ade;cwd=/workspace/vtneo;label=ADE Tmux\u0007")
            append("\u001b]52;c;?\u0007")
        }

        tab.parser.processString(adeGoldenStream)

        val snap = tab.buffer.oscState.snapshot.value
        assertTrue(snap.sbqueryEnabled)
        assertTrue(replies.any { it.startsWith("\u001bP>2034;1b") })
        assertTrue(replies.any { it.startsWith("\u001b]7501;?:states=idle,working,done,blocked,error") })
        assertEquals(60, snap.progress9.progress)
        assertNotNull(snap.resumeSpec88)
        assertEquals("tmux attach -t ade", snap.resumeSpec88?.command)
        assertNotNull(snap.pendingOsc52Read)

        // Verify AgentRepository builds parent + child tree with inherited app="claude-code"
        val records = AgentRepository.buildCrossTabRecords(listOf(tab))
        assertEquals(2, records.size)
        // Blocked sub-agent must be ordered first
        assertEquals("claude/sub-bash", records[0].id)
        assertEquals(Osc7501State.BLOCKED, records[0].state)
        assertEquals("claude-code", records[0].app)
        assertEquals("Run gradle test", records[0].title)
        assertEquals("Allow ./gradlew test?", records[0].message)
        assertEquals("/workspace/vtneo", records[0].cwd)
        assertEquals("claude --fix", records[0].lastCommand)

        val tree = AgentRepository.buildHierarchyTree(records)
        assertEquals(1, tree.size)
        assertEquals("claude", tree[0].record.id)
        assertEquals(1, tree[0].children.size)
        assertEquals("claude/sub-bash", tree[0].children[0].record.id)
    }

    @Test
    fun `port forwarding validator parses CLI specs manages rules and locks down localhost preview URLs`() {
        val localRule = PortForwardValidator.parseSpec("-L 3000:localhost:3000", label = "Next.js").getOrThrow()
        assertEquals(PortForwardDirection.LOCAL, localRule.direction)
        assertEquals("127.0.0.1", localRule.bindHost)
        assertEquals(3000, localRule.bindPort)
        assertEquals("localhost", localRule.targetHost)
        assertEquals(3000, localRule.targetPort)
        assertEquals("http://127.0.0.1:3000/", localRule.localPreviewUrl)

        val remoteRule = PortForwardValidator.parseSpec("-R 0.0.0.0:9090:127.0.0.1:8080").getOrThrow()
        assertEquals(PortForwardDirection.REMOTE, remoteRule.direction)
        assertEquals("0.0.0.0", remoteRule.bindHost)
        assertEquals(9090, remoteRule.bindPort)
        assertEquals("127.0.0.1", remoteRule.targetHost)
        assertEquals(8080, remoteRule.targetPort)
        assertNull(remoteRule.localPreviewUrl)

        // Locked-down preview URL validation
        val allowedPorts = setOf(3000, 5173)
        assertTrue(PortForwardValidator.isAllowedLocalPreviewUrl("http://127.0.0.1:3000/api/health", allowedPorts))
        assertTrue(PortForwardValidator.isAllowedLocalPreviewUrl("http://localhost:5173/", allowedPorts))
        assertFalse(PortForwardValidator.isAllowedLocalPreviewUrl("http://127.0.0.1:9999/", allowedPorts))
        assertFalse(PortForwardValidator.isAllowedLocalPreviewUrl("https://evil.example.com:3000/", allowedPorts))
        assertFalse(PortForwardValidator.isAllowedLocalPreviewUrl("file:///sdcard/secret.txt", allowedPorts))
        assertFalse(PortForwardValidator.isAllowedLocalPreviewUrl("javascript:alert(1)", allowedPorts))

        // Verify SshClientManager and SessionManager port forwarding lifecycle
        val client = SshClientManager(
            hostConfig = SshHost(label = "dev", host = "10.0.0.5", port = 22, username = "root"),
            onDataReceived = { _, _ -> },
            onStatusChanged = { _, _ -> }
        )
        val added = client.addPortForward(localRule).getOrThrow()
        assertEquals(1, client.getPortForwards().size)
        assertEquals(3000, added.assignedPort)
        assertTrue(client.removePortForward(added.id))
        assertTrue(client.getPortForwards().isEmpty())
    }

    @Test
    fun `scrollback search engine finds substring and regex matches across scrollback and visible screen`() {
        val buffer = TerminalBuffer(cols = 40, rows = 4, maxScrollback = 100)
        val parser = AnsiParser(buffer = buffer, theme = RainglowThemes.Aztec)

        // Write 8 lines so lines 0..3 scroll into scrollback and lines 4..7 remain on visible screen
        for (i in 1..8) {
            val tag = if (i % 2 == 0) "ERROR_CODE_${i * 10}" else "INFO_OK_$i"
            parser.processString("Line $i: $tag\r\n")
        }

        // Substring search (case-insensitive)
        val subMatches = ScrollbackSearchEngine.search(
            buffer = buffer,
            query = "error_code_",
            isRegex = false,
            ignoreCase = true
        )
        assertEquals(4, subMatches.size)
        assertTrue(subMatches[0].lineText.contains("ERROR_CODE_20"))
        assertTrue(subMatches[3].lineText.contains("ERROR_CODE_80"))

        // Regex search matching digits
        val regexMatches = ScrollbackSearchEngine.search(
            buffer = buffer,
            query = "ERROR_CODE_\\d+",
            isRegex = true,
            ignoreCase = false
        )
        assertEquals(4, regexMatches.size)
        assertEquals("Line 2: ERROR_CODE_20", regexMatches[0].lineText)

        // Jump to oldest match in scrollback and verify scrollOffset moves up into scrollback
        buffer.scrollToAbsoluteRow(regexMatches[0].absoluteRow.toInt())
        assertTrue(buffer.scrollOffset > 0)
    }

    @Test
    fun `reconnection manager handles brief network interruption and restores working directory`() {
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)
        val manager = com.example.data.ssh.SshReconnectionManager(scope = scope, fastRetryDelayMs = 500L)
        val host = SshHost(label = "Prod VPS", host = "10.0.0.50", port = 22, username = "ubuntu")
        val tab = com.example.data.ssh.SessionTab(
            title = "Prod VPS",
            host = host,
            theme = RainglowThemes.Aztec
        )
        tab.parser = AnsiParser(buffer = tab.buffer, theme = tab.theme)

        // Simulate shell reporting current working directory via OSC 1337
        tab.parser.processString("\u001b]1337;CurrentDir=/home/ubuntu/workspace/app\u0007")

        // Verify unexpected disconnect detection when socket drops without clean exit 0
        assertTrue(
            manager.shouldAutoReconnect(
                tab = tab,
                newStatus = com.example.data.ssh.SshConnectionStatus.DISCONNECTED,
                exitCode = null,
                userInitiatedClose = false
            )
        )
        // Clean exit 0 should NOT auto-reconnect
        assertEquals(
            false,
            manager.shouldAutoReconnect(
                tab = tab,
                newStatus = com.example.data.ssh.SshConnectionStatus.DISCONNECTED,
                exitCode = 0,
                userInitiatedClose = false
            )
        )

        var scheduledDelayMs = -1L
        val snap = manager.onUnexpectedSessionDisconnect(tab, "Connection reset by peer") { _, delay ->
            scheduledDelayMs = delay
        }
        assertEquals(com.example.data.ssh.ReconnectPhase.SCHEDULED_RETRY, snap.phase)
        assertEquals(500L, scheduledDelayMs)

        // Simulate brief network loss & restoration on Cellular
        manager.onNetworkLost(listOf(tab)) {}
        assertEquals(com.example.data.ssh.ReconnectPhase.WAITING_FOR_NETWORK, tab.reconnectController.snapshot.phase)

        var triggeredFromNetworkRestore = false
        manager.onNetworkAvailable(
            transport = com.example.data.ssh.MobileNetworkTransport.CELLULAR,
            networkHandle = 42L,
            tabs = listOf(tab),
            onTriggerReconnect = { _, delay ->
                triggeredFromNetworkRestore = true
                scheduledDelayMs = delay
            },
            onRefresh = {}
        )
        assertTrue(triggeredFromNetworkRestore)
        assertEquals(500L, scheduledDelayMs)

        // Verify post-reconnect command restores the pre-disconnect working directory
        val restoreCmd = manager.resolvePostReconnectCommand(tab)
        assertEquals("cd '/home/ubuntu/workspace/app'\r", restoreCmd)

        manager.onSessionRestored(tab)
        assertEquals(1, manager.state.value.totalRestoredSessions)
        tab.closeResources()
    }

    @Test
    fun `keystore manager envelope validation identifies valid IV and ciphertext format`() {
        val samplePem = "-----BEGIN OPENSSH PRIVATE KEY-----\nb3BlbnNzaC1rZXktdjEAAAAABG5vbmU=\n-----END OPENSSH PRIVATE KEY-----"
        val envelope = com.example.data.security.KeystoreManager.encrypt(samplePem)
        assertTrue(com.example.data.security.KeystoreManager.isKeystoreEncryptedEnvelope(envelope))
        assertEquals(samplePem, com.example.data.security.KeystoreManager.decrypt(envelope))
        val preview = com.example.data.security.KeystoreManager.formatEncryptedEnvelopePreview(envelope)
        assertTrue(preview.contains("AES-256-GCM"))
    }

    @Test
    fun `real time theme switching remaps existing ANSI and TUI TrueColor cells to selected theme such as Tron`() {
        val initialTheme = RainglowThemes.Aztec
        val tronTheme = RainglowThemes.Tron
        assertEquals("Tron", tronTheme.name)

        val buffer = TerminalBuffer(cols = 60, rows = 6, maxScrollback = 50)
        val parser = AnsiParser(buffer = buffer, theme = initialTheme)

        // 1. Emit ANSI 16-color text + TUI 256-color/TrueColor text (like OpenCode / tmux)
        // Row 0: ANSI green (\e[32m) and ANSI bright red (\e[91m)
        // Row 1: TUI TrueColor near-white fg (\e[38;2;248;250;252m) on dark gray bg (\e[48;2;15;20;25m)
        // Row 2: TUI muted gray comment (\e[38;2;100;116;139m)
        parser.processString("\u001b[32m+ 4 commands\u001b[0m \u001b[91mError: HTTP 502\u001b[0m\r\n")
        parser.processString(
            "\u001b[38;2;248;250;252;48;2;15;20;25mAdded lib/speech-debug.aar to .gitignore\u001b[0m\r\n"
        )
        parser.processString("\u001b[38;2;100;116;139mBuild . oneprovider/gpt-6-sol . 1m 19s\u001b[0m")

        // Verify initial row 0 cell 0 has Aztec ANSI 2 (green)
        val initialPalette = com.example.theme.ThemeRenderPalette(initialTheme)
        val row0Before = buffer.getVisiblePrimitiveRow(0)
        assertEquals(initialPalette.ansiArgb[2], row0Before.fgArgb[0])

        // 2. Switch theme in real time to "Tron"
        parser.updateTheme(tronTheme)
        buffer.applyThemeChange(initialTheme, tronTheme)

        // Verify existing ANSI cells were remapped in-place to Tron's ANSI palette
        val tronPalette = com.example.theme.ThemeRenderPalette(tronTheme)
        val row0After = buffer.getVisiblePrimitiveRow(0)
        assertEquals(tronPalette.ansiArgb[2], row0After.fgArgb[0])

        // Verify ThemeRenderPalette harmonizes TUI TrueColor near-white text & dark background to Tron's blue/cyan palette
        val row1After = buffer.getVisiblePrimitiveRow(1)
        val renderedTuiFg = tronPalette.resolveCellFg(row1After.fgArgb[0])
        val renderedTuiBg = tronPalette.resolveCellBg(row1After.bgArgb[0])
        assertTrue(renderedTuiFg != row1After.fgArgb[0])
        assertEquals(tronPalette.bgArgb, renderedTuiBg)

        // Verify muted gray TUI status line harmonizes to Tron's muted palette color
        val row2After = buffer.getVisiblePrimitiveRow(2)
        val renderedMutedFg = tronPalette.resolveCellFg(row2After.fgArgb[0])
        assertTrue(renderedMutedFg != row2After.fgArgb[0])
    }

    @Test
    fun `shortcuts yml round trip serialization, ANSI keycode resolution, and context filtering work accurately`() {
        val defaultEntries = com.example.data.shortcuts.ShortcutsYamlManager.defaultShortcuts
        assertTrue(defaultEntries.isNotEmpty())

        // 1. Add a custom snippet with autoExecute=false and custom shortcut
        val customSnippet = com.example.data.shortcuts.ShortcutEntry(
            id = "custom_review_prompt",
            name = "Custom AI Prompt Snippet",
            description = "Insert prompt without pressing Enter",
            category = com.example.data.shortcuts.PaletteCategory.IN_SERVER,
            shortcut = "Ctrl+Shift+Y",
            type = com.example.data.shortcuts.ShortcutPayloadType.SNIPPET,
            output = "Explain the performance bottleneck in main.rs",
            autoExecute = false,
            pinToKeybar = true,
            terminalOnly = true
        )
        val allEntries = defaultEntries + customSnippet

        // 2. Serialize to shortcuts.yml and verify ANSI keycodes reference catalog + shortcuts section
        val yamlText = com.example.data.shortcuts.ShortcutsYamlManager.serializeToYaml(allEntries)
        assertTrue(yamlText.contains("ansi_keycodes:"))
        assertTrue(yamlText.contains("code_id: \"TMUX_SPLIT_RIGHT\""))
        assertTrue(yamlText.contains("shortcuts:"))
        assertTrue(yamlText.contains("name: \"Custom AI Prompt Snippet\""))
        assertTrue(yamlText.contains("auto_execute: false"))

        // 3. Parse back from YAML and verify round-trip fidelity
        val parsedEntries = com.example.data.shortcuts.ShortcutsYamlManager.parseFromYaml(yamlText)
        assertEquals(allEntries.size, parsedEntries.size)
        val restoredCustom = parsedEntries.first { it.id == "custom_review_prompt" }
        assertEquals("Custom AI Prompt Snippet", restoredCustom.name)
        assertEquals("Ctrl+Shift+Y", restoredCustom.shortcut)
        assertEquals(com.example.data.shortcuts.ShortcutPayloadType.SNIPPET, restoredCustom.type)
        assertEquals(com.example.data.shortcuts.PaletteCategory.IN_SERVER, restoredCustom.resolvedScope)
        assertEquals("Explain the performance bottleneck in main.rs", restoredCustom.output)
        assertFalse(restoredCustom.autoExecute)
        assertTrue(restoredCustom.pinToKeybar)
        assertTrue(restoredCustom.terminalOnly)

        // Verify mutually exclusive scope: Action -> IN_APP, ANSI/Snippet -> IN_SERVER
        assertTrue(
            parsedEntries.all { entry ->
                if (entry.type == com.example.data.shortcuts.ShortcutPayloadType.ACTION) {
                    entry.resolvedScope == com.example.data.shortcuts.PaletteCategory.IN_APP
                } else {
                    entry.resolvedScope == com.example.data.shortcuts.PaletteCategory.IN_SERVER
                }
            }
        )

        // 4. Verify ANSI keycode resolution (both symbolic catalog ID and raw escaped sequence)
        val splitRightBytes = com.example.data.shortcuts.ShortcutsYamlManager.resolveAnsiPayloadBytes(
            "TMUX_SPLIT_RIGHT"
        )
        org.junit.Assert.assertArrayEquals(byteArrayOf(0x02, '%'.code.toByte()), splitRightBytes)

        val rawEscBytes = com.example.data.shortcuts.ShortcutsYamlManager.resolveAnsiPayloadBytes("\\x1b[A")
        org.junit.Assert.assertArrayEquals("\u001b[A".toByteArray(Charsets.UTF_8), rawEscBytes)

        // 5. Verify context-aware filtering: when terminal is NOT open, In-Server commands are hidden,
        // while global In-App actions (like Open Settings, New Local Terminal) remain visible
        val visibleWhenTerminalClosed = parsedEntries.filter { it.isVisibleInContext(isTerminalOpen = false) }
        assertTrue(
            visibleWhenTerminalClosed.any { it.output == com.example.data.shortcuts.InAppActionId.NEW_TERMINAL.actionId }
        )
        assertTrue(
            visibleWhenTerminalClosed.any { it.output == com.example.data.shortcuts.InAppActionId.OPEN_SETTINGS.actionId }
        )
        assertTrue(
            visibleWhenTerminalClosed.all { it.resolvedScope == com.example.data.shortcuts.PaletteCategory.IN_APP }
        )

        // 6. Verify plain-text search & keyboard chord matching
        val splitMatches = parsedEntries.filter { it.matchesSearch("split") }
        assertTrue(splitMatches.any { it.name == "Split Right" })
        assertTrue(splitMatches.any { it.name == "Split Down" })

        val matchedByChord = com.example.data.shortcuts.ShortcutsYamlManager.findMatchingShortcutByKeyChord(
            key = androidx.compose.ui.input.key.Key.R,
            ctrl = true,
            alt = false,
            shift = false,
            isTerminalOpen = true,
            entries = parsedEntries
        )
        assertEquals("Split Right", matchedByChord?.name)
    }
}
