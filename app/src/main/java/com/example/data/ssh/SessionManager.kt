package com.example.data.ssh

import com.example.data.model.SshHost
import com.example.kitty.AnsiParser
import com.example.kitty.KittyProtocol
import com.example.kitty.TerminalBuffer
import com.example.theme.RainglowTheme
import com.example.theme.RainglowThemes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

data class SessionTab(
    val id: String = UUID.randomUUID().toString(),
    var title: String,
    val host: SshHost? = null,
    var theme: RainglowTheme,
    val buffer: TerminalBuffer = TerminalBuffer(),
    var status: SshConnectionStatus = SshConnectionStatus.IDLE,
    var hasUnreadOutput: Boolean = false,
    var isLocal: Boolean = false
) {
    var sshClient: SshClientManager? = null
    var localShell: LocalDemoShell? = null
    lateinit var parser: AnsiParser

    var isLoggingEnabled: Boolean = true
    val transcriptEntries = java.util.Collections.synchronizedList(mutableListOf<TranscriptEntry>())
    val sessionStartTime: Long = System.currentTimeMillis()

    fun appendTranscript(rawText: String) {
        if (!isLoggingEnabled) return
        val clean = TranscriptManager.stripAnsi(rawText)
        if (clean.isEmpty()) return
        val lines = clean.split("\n")
        val now = System.currentTimeMillis()
        for (line in lines) {
            val trimmed = line.trimEnd()
            if (trimmed.isNotEmpty()) {
                synchronized(transcriptEntries) {
                    if (transcriptEntries.size >= 10000) {
                        transcriptEntries.removeAt(0)
                    }
                    transcriptEntries.add(TranscriptEntry(now, trimmed))
                }
            }
        }
    }

    fun clearTranscript() {
        synchronized(transcriptEntries) {
            transcriptEntries.clear()
        }
    }

    fun getTranscriptSnapshot(): List<TranscriptEntry> {
        synchronized(transcriptEntries) {
            return ArrayList(transcriptEntries)
        }
    }
}

class SessionManager(private val scope: CoroutineScope) {
    private val _tabs = MutableStateFlow<List<SessionTab>>(emptyList())
    val tabs = _tabs.asStateFlow()

    private val _activeTabId = MutableStateFlow<String>("")
    val activeTabId = _activeTabId.asStateFlow()

    init {
        // Create initial local demo tab
        createLocalSession("Local Terminal", RainglowThemes.Aztec)
    }

    fun getActiveTab(): SessionTab? {
        val id = _activeTabId.value
        return _tabs.value.find { it.id == id } ?: _tabs.value.firstOrNull()
    }

    fun selectTab(tabId: String) {
        _activeTabId.value = tabId
        _tabs.value.find { it.id == tabId }?.hasUnreadOutput = false
    }

    fun createLocalSession(title: String, theme: RainglowTheme = RainglowThemes.Aztec): SessionTab {
        val tab = SessionTab(
            title = title,
            theme = theme,
            status = SshConnectionStatus.CONNECTED,
            isLocal = true
        )

        tab.parser = AnsiParser(
            buffer = tab.buffer,
            theme = theme,
            onTitleChanged = { newTitle ->
                if (newTitle.isNotEmpty()) {
                    tab.title = newTitle
                    refreshTabs()
                }
            },
            onResponseNeeded = { responseBytes ->
                tab.localShell?.handleInput(String(responseBytes, Charsets.UTF_8))
            }
        )

        val shell = LocalDemoShell(
            onOutput = { text ->
                tab.parser.processString(text)
                tab.appendTranscript(text)
                if (_activeTabId.value != tab.id) {
                    tab.hasUnreadOutput = true
                }
                refreshTabs()
            },
            currentTheme = { tab.theme }
        )
        tab.localShell = shell
        shell.start()

        _tabs.value = _tabs.value + tab
        _activeTabId.value = tab.id
        return tab
    }

    fun connectToHost(
        host: SshHost,
        privateKeyPem: String? = null,
        theme: RainglowTheme = RainglowThemes.getThemeById(host.defaultThemeId)
    ): SessionTab {
        val tab = SessionTab(
            title = host.label.ifEmpty { host.host },
            host = host,
            theme = theme,
            status = SshConnectionStatus.CONNECTING,
            isLocal = false
        )

        tab.parser = AnsiParser(
            buffer = tab.buffer,
            theme = theme,
            onTitleChanged = { newTitle ->
                if (newTitle.isNotEmpty()) {
                    tab.title = newTitle
                    refreshTabs()
                }
            },
            onResponseNeeded = { responseBytes ->
                tab.sshClient?.sendBytes(responseBytes)
            }
        )

        val client = SshClientManager(
            hostConfig = host,
            privateKeyPem = privateKeyPem,
            onDataReceived = { data, length ->
                tab.parser.processBytes(data, length)
                val text = String(data, 0, length, Charsets.UTF_8)
                tab.appendTranscript(text)
                if (_activeTabId.value != tab.id) {
                    tab.hasUnreadOutput = true
                }
                refreshTabs()
            },
            onStatusChanged = { newStatus, errorMsg ->
                tab.status = newStatus
                if (errorMsg != null) {
                    tab.parser.processString("\r\n\u001b[1;31m[Error: $errorMsg]\u001b[0m\r\n")
                    tab.appendTranscript("[Error: $errorMsg]")
                }
                refreshTabs()
            }
        )
        tab.sshClient = client

        scope.launch(Dispatchers.IO) {
            client.connect(tab.buffer.cols, tab.buffer.rows)
        }

        _tabs.value = _tabs.value + tab
        _activeTabId.value = tab.id
        return tab
    }

    fun sendTextToActiveTab(text: String) {
        val tab = getActiveTab() ?: return
        if (tab.isLocal) {
            tab.localShell?.handleInput(text)
        } else {
            tab.sshClient?.sendText(text)
        }
    }

    fun sendKeyToActiveTab(
        unicodeKey: Int,
        shift: Boolean = false,
        alt: Boolean = false,
        ctrl: Boolean = false
    ) {
        val tab = getActiveTab() ?: return
        val encodedBytes = KittyProtocol.encodeKeyEvent(
            unicodeKey = unicodeKey,
            shift = shift,
            alt = alt,
            ctrl = ctrl,
            keyboardState = tab.buffer.keyboardState
        )
        if (tab.isLocal) {
            tab.localShell?.handleInput(String(encodedBytes, Charsets.UTF_8))
        } else {
            tab.sshClient?.sendBytes(encodedBytes)
        }
    }

    fun closeTab(tabId: String) {
        val tab = _tabs.value.find { it.id == tabId } ?: return
        tab.sshClient?.disconnect()

        val updated = _tabs.value.filter { it.id != tabId }
        _tabs.value = updated

        if (_activeTabId.value == tabId) {
            _activeTabId.value = updated.lastOrNull()?.id ?: ""
        }

        // Keep at least one tab open
        if (updated.isEmpty()) {
            createLocalSession("Local Terminal", RainglowThemes.Aztec)
        }
    }

    fun setTabTheme(tabId: String, theme: RainglowTheme) {
        val tab = _tabs.value.find { it.id == tabId } ?: return
        tab.theme = theme
        tab.parser.theme = theme
        tab.buffer.markAllDirty()
        refreshTabs()
    }

    fun renameTab(tabId: String, newTitle: String) {
        val tab = _tabs.value.find { it.id == tabId } ?: return
        tab.title = newTitle
        refreshTabs()
    }

    private fun refreshTabs() {
        _tabs.value = _tabs.value.toList()
    }
}
