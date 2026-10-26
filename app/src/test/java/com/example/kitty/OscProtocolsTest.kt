package com.example.kitty

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OscProtocolsTest {

    @Test
    fun `OSC 21337 parses status indicator status-color and detail and clears empty fields`() {
        val buffer = TerminalBuffer(cols = 80, rows = 24)
        val parser = AnsiParser(buffer = buffer)

        parser.processString("\u001b]21337;status=Compiling kernel;indicator=#22C55E;status-color=rgb:3b/82/f6;detail=142/200 targets\u0007")

        val s1 = buffer.oscState.snapshot.value.status21337
        assertTrue(s1.isActive)
        assertEquals("Compiling kernel", s1.status)
        assertEquals("#22C55E", s1.indicatorColorHex)
        assertEquals("#3b82f6", s1.statusColorHex)
        assertEquals("142/200 targets", s1.detail)

        // Clearing status while keeping detail
        parser.processString("\u001b]21337;status=;detail=Done\u0007")
        val s2 = buffer.oscState.snapshot.value.status21337
        assertNull(s2.status)
        assertEquals("Done", s2.detail)
    }

    @Test
    fun `OSC 52 handles write Base64 clear and read query prompt`() {
        val buffer = TerminalBuffer(cols = 80, rows = 24)
        var lastClipboard: String? = null
        val parser = AnsiParser(
            buffer = buffer,
            onOscNotification = { oscCode, _, _, _, clip ->
                if (oscCode == 52) lastClipboard = clip
            }
        )

        val encoded = TerminalOscState.encodeBase64("ssh-ed25519 AAAAC3NzaC1lZDI1NTE5")
        parser.processString("\u001b]52;c;$encoded\u0007")
        assertEquals("ssh-ed25519 AAAAC3NzaC1lZDI1NTE5", lastClipboard)

        // Explicit clear via '!'
        parser.processString("\u001b]52;c;!\u0007")
        assertEquals("", lastClipboard)

        // Remote read request via '?' queues user confirmation prompt
        assertNull(buffer.oscState.snapshot.value.pendingOsc52Read)
        parser.processString("\u001b]52;p;?\u0007")
        val pending = buffer.oscState.snapshot.value.pendingOsc52Read
        assertNotNull(pending)
        assertEquals("p", pending?.selectionTarget)
    }

    @Test
    fun `OSC 88 Terminal Resume Protocol handles query arm and clear`() {
        val buffer = TerminalBuffer(cols = 80, rows = 24)
        var lastResponse: String? = null
        val parser = AnsiParser(
            buffer = buffer,
            onResponseNeeded = { bytes ->
                lastResponse = String(bytes, Charsets.UTF_8)
            }
        )

        parser.processString("\u001b]88;query\u0007")
        assertEquals("\u001b]88;supported;v=1\u001b\\", lastResponse)

        val cmdB64 = TerminalOscState.encodeBase64("tmux attach-session -t dev")
        val cwdB64 = TerminalOscState.encodeBase64("/home/ubuntu/workspace")
        val labelB64 = TerminalOscState.encodeBase64("Dev Tmux")

        parser.processString("\u001b]88;arm;id=s1;cmd=$cmdB64;cwd=$cwdB64;label=$labelB64;ttl=1800\u0007")
        val armed = buffer.oscState.snapshot.value.resumeSpec88
        assertNotNull(armed)
        assertEquals("s1", armed?.id)
        assertEquals("tmux attach-session -t dev", armed?.command)
        assertEquals("/home/ubuntu/workspace", armed?.cwd)
        assertEquals("Dev Tmux", armed?.label)
        assertEquals(1800L, armed?.ttlSeconds)

        parser.processString("\u001b]88;clear;id=s1\u0007")
        assertNull(buffer.oscState.snapshot.value.resumeSpec88)
    }

    @Test
    fun `OSC 1337 iTerm2 handles SetUserVar RemoteHost CurrentDir SetBadgeFormat SetMark ClearScrollback CopyToClipboard and ReportCellSize`() {
        val buffer = TerminalBuffer(cols = 80, rows = 24)
        var cwdUpdated: String? = null
        var lastResponse: String? = null
        var copiedText: String? = null
        val parser = AnsiParser(
            buffer = buffer,
            onCwdChanged = { cwdUpdated = it },
            onOscNotification = { osc, _, _, _, clip ->
                if (osc == 52 && clip != null) copiedText = clip
            },
            onResponseNeeded = { bytes ->
                lastResponse = String(bytes, Charsets.UTF_8)
            }
        )

        parser.processString("\u001b]1337;RemoteHost=alice@prod-api\u0007")
        parser.processString("\u001b]1337;CurrentDir=/srv/app\u0007")
        val branchB64 = TerminalOscState.encodeBase64("feat/osc-codes")
        parser.processString("\u001b]1337;SetUserVar=gitBranch=$branchB64\u0007")
        val badgeFmtB64 = TerminalOscState.encodeBase64("\\(session.username)@\\(session.hostname) [\\(user.gitBranch)]")
        parser.processString("\u001b]1337;SetBadgeFormat=$badgeFmtB64\u0007")

        val snap = buffer.oscState.snapshot.value
        assertEquals("/srv/app", cwdUpdated)
        assertEquals("alice", snap.remoteUser1337)
        assertEquals("prod-api", snap.remoteHost1337)
        assertEquals("feat/osc-codes", snap.userVars1337["gitBranch"])
        assertEquals("alice@prod-api [feat/osc-codes]", snap.resolvedBadge1337)

        // SetMark and ClearScrollback
        parser.processString("\u001b]1337;SetMark\u0007")
        assertEquals(1, buffer.oscState.snapshot.value.marks.size)
        parser.processString("\u001b]1337;ClearScrollback\u0007")
        assertEquals(0, buffer.oscState.snapshot.value.marks.size)

        // CopyToClipboard ... EndCopy
        parser.processString("\u001b]1337;CopyToClipboard=clipboard\u0007Hello iTerm2 Copy\u001b]1337;EndCopy\u0007")
        assertEquals("Hello iTerm2 Copy", copiedText)

        // ReportCellSize
        parser.processString("\u001b]1337;ReportCellSize\u0007")
        assertEquals("\u001b]1337;ReportCellSize=20.0;10.0\u001b\\", lastResponse)
    }

    @Test
    fun `OSC 9 progress bar and OSC 133 semantic prompt lifecycle work accurately`() {
        val buffer = TerminalBuffer(cols = 80, rows = 24)
        val parser = AnsiParser(buffer = buffer)

        parser.processString("\u001b]9;4;1;75\u0007")
        assertEquals(Osc9ProgressMode.NORMAL, buffer.oscState.snapshot.value.progress9.mode)
        assertEquals(75, buffer.oscState.snapshot.value.progress9.progress)

        parser.processString("\u001b]9;4;0\u0007")
        assertEquals(Osc9ProgressMode.HIDDEN, buffer.oscState.snapshot.value.progress9.mode)

        // OSC 133 A -> B -> C -> D;42
        parser.processString("\u001b]133;A\u0007")
        assertEquals(Osc133Phase.PROMPT_START, buffer.oscState.snapshot.value.prompt133.phase)
        parser.processString("\u001b]133;B\u0007")
        assertEquals(Osc133Phase.COMMAND_START, buffer.oscState.snapshot.value.prompt133.phase)
        parser.processString("\u001b]133;C\u0007")
        assertEquals(Osc133Phase.COMMAND_EXECUTING, buffer.oscState.snapshot.value.prompt133.phase)
        parser.processString("\u001b]133;D;42\u0007")
        assertEquals(Osc133Phase.COMMAND_FINISHED, buffer.oscState.snapshot.value.prompt133.phase)
        assertEquals(42, buffer.oscState.snapshot.value.prompt133.lastExitCode)
    }

    @Test
    fun `OSC 7501 Program Status Protocol updates tasks and triggers blocked notification`() {
        val buffer = TerminalBuffer(cols = 80, rows = 24)
        var notifiedCode: Int? = null
        var notifiedTitle: String? = null
        var notifiedBody: String? = null
        val parser = AnsiParser(
            buffer = buffer,
            onOscNotification = { code, title, body, _, _ ->
                notifiedCode = code
                notifiedTitle = title
                notifiedBody = body
            }
        )

        val msgB64 = TerminalOscState.encodeBase64("Approve running cargo test?")
        parser.processString("\u001b]7501;state=blocked:id=rex-1:kind=permission:progress=60:app=Rex:msg=$msgB64\u0007")

        val task = buffer.oscState.snapshot.value.primaryTask7501
        assertNotNull(task)
        assertEquals("rex-1", task?.id)
        assertEquals(Osc7501State.BLOCKED, task?.state)
        assertEquals("permission", task?.kind)
        assertEquals(60, task?.progress)
        assertEquals("Rex", task?.app)
        assertEquals("Approve running cargo test?", task?.message)

        assertEquals(7501, notifiedCode)
        assertTrue(notifiedTitle?.contains("Rex") == true)
        assertEquals("Approve running cargo test?", notifiedBody)

        // Clear all tasks
        parser.processString("\u001b]7501;state=clear\u0007")
        assertTrue(buffer.oscState.snapshot.value.tasks7501.isEmpty())
    }

    @Test
    fun `OSC 3008 UAPI hierarchical context stack pushes and pops nested contexts`() {
        val buffer = TerminalBuffer(cols = 80, rows = 24)
        var lastCwd: String? = null
        val parser = AnsiParser(
            buffer = buffer,
            onCwdChanged = { lastCwd = it }
        )

        parser.processString("\u001b]3008;start=ssh-1;type=remote;user=ubuntu;hostname=node01;cwd=/home/ubuntu\u0007")
        parser.processString("\u001b]3008;start=sudo-2;type=elevate;user=root;hostname=node01;cwd=/etc/systemd;comm=systemctl\u0007")

        val stack = buffer.oscState.snapshot.value.contextStack3008
        assertEquals(2, stack.size)
        assertEquals("elevate", buffer.oscState.snapshot.value.currentContext3008?.type)
        assertEquals("/etc/systemd", lastCwd)

        parser.processString("\u001b]3008;end=sudo-2;exit=0\u0007")
        assertEquals(1, buffer.oscState.snapshot.value.contextStack3008.size)
        assertEquals("remote", buffer.oscState.snapshot.value.currentContext3008?.type)
        assertEquals("sudo-2", buffer.oscState.snapshot.value.lastClosedContext3008?.id)
        assertEquals("0", buffer.oscState.snapshot.value.lastClosedContext3008?.exitCode)
    }

    @Test
    fun `OSC 99 Kitty notification protocol supports query chunked Base64 assembly report and close`() {
        val buffer = TerminalBuffer(cols = 80, rows = 24)
        val responses = mutableListOf<String>()
        var dispatchedTitle: String? = null
        var dispatchedBody: String? = null

        val parser = AnsiParser(
            buffer = buffer,
            onOscNotification = { code, title, body, _, _ ->
                if (code == 99) {
                    dispatchedTitle = title
                    dispatchedBody = body
                }
            },
            onResponseNeeded = { bytes ->
                responses.add(String(bytes, Charsets.UTF_8))
            }
        )

        // 1. Capability query p=?
        parser.processString("\u001b]99;i=q1:p=?;\u001b\\")
        assertTrue(responses.last().startsWith("\u001b]99;i=q1:p=?;p=title,body,close,alive"))

        // 2. Multi-chunk Base64 notification with report action
        val titleB64 = TerminalOscState.encodeBase64("Build Succeeded")
        val bodyB64 = TerminalOscState.encodeBase64("All 48 unit tests passed.")
        parser.processString("\u001b]99;i=n42:d=0:p=title:e=1:a=report:u=2;$titleB64\u001b\\")
        assertNull(dispatchedTitle) // Not done yet (d=0)

        parser.processString("\u001b]99;i=n42:d=1:p=body:e=1;$bodyB64\u001b\\")
        assertEquals("Build Succeeded", dispatchedTitle)
        assertEquals("All 48 unit tests passed.", dispatchedBody)
        assertTrue(responses.contains("\u001b]99;i=n42;\u001b\\"))

        // 3. Close notification with report
        parser.processString("\u001b]99;i=n42:p=close;\u001b\\")
        assertTrue(responses.contains("\u001b]99;i=n42;closed\u001b\\"))
    }

    @Test
    fun `NotificationChannel category routing distinguishes Long-running Task Completion and System OSC Error States`() {
        val longTaskEvent = com.example.ui.terminal.TerminalOscNotification(
            oscCode = 133,
            title = "Command Completed (12s)",
            message = "Shell command finished with exit code 0 after 12s.",
            isTaskCompletion = true
        )
        assertEquals(
            com.example.ui.terminal.OscAlertCategory.LONG_RUNNING_TASK_COMPLETION,
            com.example.ui.terminal.TerminalNotificationManager.resolveAlertCategory(longTaskEvent)
        )
        assertEquals(
            com.example.ui.terminal.TerminalNotificationManager.CHANNEL_LONG_RUNNING_TASK,
            com.example.ui.terminal.TerminalNotificationManager.resolveChannelId(longTaskEvent, fromBackgroundMonitor = true)
        )

        val osc9Completion = com.example.ui.terminal.TerminalOscNotification(
            oscCode = 9,
            title = "Terminal Alert (OSC 9)",
            message = "Cargo build finished successfully"
        )
        assertEquals(
            com.example.ui.terminal.OscAlertCategory.LONG_RUNNING_TASK_COMPLETION,
            com.example.ui.terminal.TerminalNotificationManager.resolveAlertCategory(osc9Completion)
        )

        val osc99Error = com.example.ui.terminal.TerminalOscNotification(
            oscCode = 99,
            title = "Agent Blocked",
            message = "Permission required to modify production config"
        )
        assertEquals(
            com.example.ui.terminal.OscAlertCategory.SYSTEM_OSC_ERROR_STATE,
            com.example.ui.terminal.TerminalNotificationManager.resolveAlertCategory(osc99Error)
        )
        assertEquals(
            com.example.ui.terminal.TerminalNotificationManager.CHANNEL_SYSTEM_OSC_ERROR,
            com.example.ui.terminal.TerminalNotificationManager.resolveChannelId(osc99Error, fromBackgroundMonitor = true)
        )

        val osc777Error = com.example.ui.terminal.TerminalOscNotification(
            oscCode = 777,
            title = "Build Failed",
            message = "Compilation failed with exit 1"
        )
        assertEquals(
            com.example.ui.terminal.OscAlertCategory.SYSTEM_OSC_ERROR_STATE,
            com.example.ui.terminal.TerminalNotificationManager.resolveAlertCategory(osc777Error)
        )
    }

    @Test
    fun `SessionManager triggers POST_NOTIFICATIONS permission check on session initiation and routes background OSC 9 99 777 alerts`() {
        val testScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob())
        val sessionManager = com.example.data.ssh.SessionManager(scope = testScope)

        assertEquals(0L, sessionManager.notificationPermissionPromptTrigger.value)
        val tab = sessionManager.createTestingSession("Prod Server")
        assertTrue(sessionManager.notificationPermissionPromptTrigger.value > 0L)

        com.example.ui.terminal.TerminalNotificationManager.setAppInForeground(false)
        tab.parser.processString("\u001b]777;notify;Deploy Finished;Production rollout completed\u0007")

        val latestHistory = com.example.ui.terminal.TerminalNotificationManager.notificationHistory.value.firstOrNull()
        assertNotNull(latestHistory)
        assertEquals(777, latestHistory?.oscCode)
        assertEquals("Deploy Finished", latestHistory?.title)
        assertEquals("Prod Server", latestHistory?.sessionTitle)
        assertEquals(
            com.example.ui.terminal.TerminalNotificationManager.CHANNEL_LONG_RUNNING_TASK,
            com.example.ui.terminal.TerminalNotificationManager.resolveChannelId(latestHistory!!, fromBackgroundMonitor = true)
        )
        com.example.ui.terminal.TerminalNotificationManager.setAppInForeground(true)
    }
}

