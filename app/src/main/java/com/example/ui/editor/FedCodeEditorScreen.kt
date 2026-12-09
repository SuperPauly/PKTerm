package com.example.ui.editor

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FindReplace
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ssh.SessionManager
import com.example.data.ssh.SftpClientManager
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FedCodeEditorScreen(
    filePath: String,
    sessionManager: SessionManager,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val activeTab = sessionManager.getActiveTab()

    val fileName = remember(filePath) { filePath.substringAfterLast('/') }
    val fileExtension = remember(fileName) { fileName.substringAfterLast('.', "").lowercase() }
    val sftpManager = remember(activeTab?.id) {
        SftpClientManager { activeTab?.sshClient?.getSession() }
    }

    var editorContent by remember { mutableStateOf(TextFieldValue()) }
    var originalContent by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(true) }
    var isSaving by remember { mutableStateOf(false) }
    var isDirty by remember { mutableStateOf(false) }

    // Search and Replace Bar
    var showSearchReplace by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var replaceQuery by remember { mutableStateOf("") }
    var searchMatchesCount by remember { mutableStateOf(0) }

    // Code Linter Integration (yaml, json, toml, js, ts, html, css, py, go)
    var showLintPanel by remember { mutableStateOf(false) }
    val lintProblems = remember(editorContent.text, fileName) {
        LanguageLinterRegistry.lint(editorContent.text, fileName)
    }

    fun jumpToLine(lineNum: Int) {
        val lines = editorContent.text.lines()
        var offset = 0
        for (i in 0 until (lineNum - 1).coerceAtMost(lines.size - 1)) {
            offset += lines[i].length + 1
        }
        val lineLen = lines.getOrNull(lineNum - 1)?.length ?: 0
        editorContent = editorContent.copy(selection = TextRange(offset, (offset + lineLen).coerceAtMost(editorContent.text.length)))
    }

    // Load file from server
    fun loadFile() {
        scope.launch {
            isLoading = true
            try {
                val session = activeTab?.sshClient?.getSession()
                if (session == null || !session.isConnected) {
                    Toast.makeText(
                        context,
                        "No active SSH session. Connect to a server first.",
                        Toast.LENGTH_SHORT
                    ).show()
                    originalContent = ""
                    editorContent = TextFieldValue("", TextRange(0))
                    return@launch
                }
                val content = sftpManager.readFileContent(filePath)
                originalContent = content
                editorContent = TextFieldValue(content, TextRange(0))
                isDirty = false
            } catch (e: Exception) {
                Toast.makeText(context, "Failed to load: ${e.message}", Toast.LENGTH_SHORT).show()
            } finally {
                isLoading = false
            }
        }
    }

    LaunchedEffect(filePath) {
        loadFile()
    }

    // Save file back to server
    fun saveFile() {
        scope.launch {
            isSaving = true
            try {
                val session = activeTab?.sshClient?.getSession()
                if (session == null || !session.isConnected) {
                    Toast.makeText(
                        context,
                        "No active SSH session. Connect to a server first.",
                        Toast.LENGTH_SHORT
                    ).show()
                    return@launch
                }
                val currentText = editorContent.text
                sftpManager.writeFileContent(filePath, currentText)
                originalContent = currentText
                isDirty = false
                Toast.makeText(context, "Saved $fileName to server", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(context, "Save failed: ${e.message}", Toast.LENGTH_SHORT).show()
            } finally {
                isSaving = false
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (isDirty) "$fileName *" else fileName,
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (isDirty) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = RoundedCornerShape(4.dp)
                            ) {
                                Text(
                                    text = "Modified",
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    // Lint Diagnostics Button
                    Surface(
                        onClick = { showLintPanel = !showLintPanel },
                        color = if (lintProblems.isEmpty()) {
                            Color(
                                0xFF10B981
                            ).copy(alpha = 0.15f)
                        } else {
                            MaterialTheme.colorScheme.errorContainer
                        },
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.padding(end = 4.dp).height(32.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (lintProblems.isEmpty()) Icons.Default.CheckCircle else Icons.Default.Warning,
                                contentDescription = "Lint Status",
                                tint = if (lintProblems.isEmpty()) {
                                    Color(
                                        0xFF10B981
                                    )
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (lintProblems.isEmpty()) "${fileExtension.uppercase()}: 0" else "${lintProblems.size} issues",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (lintProblems.isEmpty()) {
                                    Color(
                                        0xFF10B981
                                    )
                                } else {
                                    MaterialTheme.colorScheme.onErrorContainer
                                }
                            )
                        }
                    }
                    // Search toggle
                    IconButton(onClick = { showSearchReplace = !showSearchReplace }) {
                        Icon(Icons.Default.FindReplace, contentDescription = "Find & Replace")
                    }
                    // Reload
                    IconButton(onClick = { loadFile() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Reload")
                    }
                    // Save Button
                    IconButton(onClick = { saveFile() }, enabled = !isSaving) {
                        if (isSaving) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(
                                Icons.Default.Save,
                                contentDescription = "Save to Server",
                                tint = if (isDirty) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.surface)
        ) {
            // Search & Replace Bar
            if (showSearchReplace) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { q ->
                                    searchQuery = q
                                    if (q.isNotEmpty()) {
                                        searchMatchesCount = q.toRegex().findAll(editorContent.text).count()
                                    } else {
                                        searchMatchesCount = 0
                                    }
                                },
                                placeholder = { Text("Find...", fontSize = 12.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f).height(44.dp)
                            )
                            Text(
                                text = if (searchQuery.isNotEmpty()) "$searchMatchesCount matches" else "",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            IconButton(onClick = { showSearchReplace = false }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Default.Close, contentDescription = "Close search")
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = replaceQuery,
                                onValueChange = { replaceQuery = it },
                                placeholder = { Text("Replace with...", fontSize = 12.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f).height(44.dp)
                            )
                            TextButton(
                                onClick = {
                                    if (searchQuery.isNotEmpty()) {
                                        val replaced = editorContent.text.replace(searchQuery, replaceQuery)
                                        editorContent = TextFieldValue(replaced)
                                        isDirty = true
                                        searchMatchesCount = 0
                                    }
                                }
                            ) {
                                Text("Replace All", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

            // Editor Syntax Touch Bar (Fed-style quick symbols & indentation)
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth().height(40.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Indent / Tab
                    SymbolButton(label = "TAB", onClick = {
                        val text = editorContent.text
                        val sel = editorContent.selection.start
                        val newText = text.substring(0, sel) + "    " + text.substring(sel)
                        editorContent = TextFieldValue(newText, TextRange(sel + 4))
                        isDirty = true
                    })

                    // Common programming symbols
                    val symbols =
                        listOf("{", "}", "[", "]", "(", ")", "<", ">", "=", ":", ";", "\"", "'", "$", "#", "/", "\\", "_")
                    for (sym in symbols) {
                        SymbolButton(label = sym, onClick = {
                            val text = editorContent.text
                            val sel = editorContent.selection.start
                            val newText = text.substring(0, sel) + sym + text.substring(sel)
                            editorContent = TextFieldValue(newText, TextRange(sel + sym.length))
                            isDirty = true
                        })
                    }
                }
            }

            // Linter Diagnostics Panel
            if (showLintPanel) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    tonalElevation = 2.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.BugReport,
                                    contentDescription = null,
                                    tint = if (lintProblems.isEmpty()) {
                                        Color(
                                            0xFF10B981
                                        )
                                    } else {
                                        MaterialTheme.colorScheme.error
                                    },
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Code Linter: ${fileExtension.uppercase()} Syntax Diagnostics",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                )
                            }
                            IconButton(onClick = { showLintPanel = false }, modifier = Modifier.size(24.dp)) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Close linter panel",
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }

                        if (lintProblems.isEmpty()) {
                            Box(
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "✓ No syntax errors found in $fileName",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = Color(0xFF10B981)
                                )
                            }
                        } else {
                            androidx.compose.foundation.lazy.LazyColumn(
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                items(lintProblems) { p ->
                                    Surface(
                                        onClick = { jumpToLine(p.line) },
                                        color = MaterialTheme.colorScheme.surface,
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Surface(
                                                color = if (p.severity == LintSeverity.ERROR) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.tertiaryContainer,
                                                shape = RoundedCornerShape(4.dp)
                                            ) {
                                                Text(
                                                    text = if (p.severity == LintSeverity.ERROR) "ERROR" else "WARN",
                                                    fontSize = 9.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (p.severity == LintSeverity.ERROR) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onTertiaryContainer,
                                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                                )
                                            }
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = "Line ${p.line}:${p.column} - ${p.message}",
                                                fontSize = 11.sp,
                                                fontFamily = FontFamily.Monospace,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (isLoading) {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            } else {
                // Line Numbers + Text Area Row
                val lines = remember(editorContent.text) {
                    editorContent.text.lines()
                }
                val problemLines = remember(lintProblems) {
                    lintProblems.map { it.line }.toSet()
                }
                val scrollState = rememberScrollState()

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(scrollState)
                ) {
                    // Line Numbers Gutter with Lint error dots
                    Column(
                        modifier = Modifier
                            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.End
                    ) {
                        for (i in 1..lines.size) {
                            val hasError = problemLines.contains(i)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (hasError) {
                                    Text(
                                        text = "•",
                                        color = MaterialTheme.colorScheme.error,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(modifier = Modifier.width(2.dp))
                                }
                                Text(
                                    text = "$i",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 13.sp,
                                    color = if (hasError) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                            alpha = 0.5f
                                        )
                                    },
                                    lineHeight = 20.sp
                                )
                            }
                        }
                    }

                    // Code Editor Text Field
                    BasicTextField(
                        value = editorContent,
                        onValueChange = { newText ->
                            if (newText.text != editorContent.text) {
                                isDirty = true
                            }
                            editorContent = newText
                        },
                        textStyle = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                            lineHeight = 20.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
            }

            // Editor Status Bar
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier.fillMaxWidth().height(28.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val lineCount = editorContent.text.lines().size
                    val charCount = editorContent.text.length
                    Text(
                        text = "$lineCount lines, $charCount chars",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Surface(
                        onClick = { showLintPanel = !showLintPanel },
                        color = Color.Transparent
                    ) {
                        Text(
                            text = if (lintProblems.isEmpty()) "✓ ${fileExtension.uppercase()} Clean" else "⚠ ${lintProblems.size} Lint Issues",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (lintProblems.isEmpty()) Color(0xFF10B981) else MaterialTheme.colorScheme.error
                        )
                    }
                    Text(
                        text = "UTF-8 • LF • Fed Remote",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun SymbolButton(label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(4.dp),
        shadowElevation = 1.dp,
        modifier = Modifier.height(28.dp)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium
            )
        }
    }
}
