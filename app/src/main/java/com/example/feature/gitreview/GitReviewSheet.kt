package com.example.feature.gitreview

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.contracts.Outcome

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GitReviewSheet(
    shell: GitReviewShell?,
    cwd: String?,
    targetLabel: String,
    onOpenInCodeEditor: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var reviewState by remember(shell, cwd) { mutableStateOf(GitReviewState(loading = true)) }
    var snapshot by remember(shell, cwd) { mutableStateOf(GitReviewSnapshot()) }
    var refreshRequest by remember { mutableIntStateOf(0) }

    LaunchedEffect(shell, cwd, refreshRequest) {
        if (shell == null) {
            reviewState = GitReviewReducer.reduce(reviewState, GitReviewEvent.Failed("Connect to an SSH host to inspect remote git status and unified diffs."))
            return@LaunchedEffect
        }
        reviewState = GitReviewReducer.reduce(reviewState, GitReviewEvent.Refresh)
        val event = when (val result = shell.load(cwd)) {
            is Outcome.Err -> GitReviewEvent.Failed(result.error)
            is Outcome.Ok -> {
                snapshot = result.value
                GitReviewEvent.Loaded
            }
        }
        reviewState = GitReviewReducer.reduce(reviewState, event)
    }

    GitReviewContent(reviewState, snapshot, targetLabel, { refreshRequest++ }, { path ->
        val resolvedPath = when {
            path.isEmpty() -> cwd.orEmpty().ifEmpty { "." }
            !cwd.isNullOrBlank() && !path.startsWith("/") -> "${cwd.trimEnd('/')}/$path"
            else -> path
        }
        onOpenInCodeEditor(resolvedPath)
    }, onDismiss)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GitReviewContent(
    state: GitReviewState,
    snapshot: GitReviewSnapshot,
    targetLabel: String,
    onRefresh: () -> Unit,
    onOpenInCodeEditor: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val errorMessage = state.error
    val statusEntries = snapshot.status
    val diffFiles = snapshot.diff
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF0F172A),
        contentColor = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    Text(
                        text = "Git Review Surface",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = targetLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF38BDF8),
                        fontFamily = FontFamily.Monospace
                    )
                }
                IconButton(
                    onClick = onRefresh,
                    modifier = Modifier.testTag("git_review_refresh_button")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh Git Status", tint = Color.White)
                }
            }

            if (state.loading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = Color(0xFF38BDF8))
                }
            } else if (errorMessage != null) {
                Surface(
                    color = Color(0xFF1E293B),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = errorMessage,
                            color = Color(0xFFF87171),
                            style = MaterialTheme.typography.bodySmall
                        )
                        OutlinedButton(
                            onClick = { onOpenInCodeEditor("") },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Default.Code, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Open Code Editor")
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .testTag("git_review_list"),
                    contentPadding = PaddingValues(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        Text(
                            text = "Working Tree Status (${statusEntries.size} files)",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color(0xFF94A3B8),
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (statusEntries.isEmpty()) {
                        item {
                            Text(
                                text = "Working tree clean — no uncommitted changes.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF10B981)
                            )
                        }
                    } else {
                        items(statusEntries, key = { "status_${it.path}" }) { entry ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Surface(
                                            color = when {
                                                entry.isUntracked -> Color(0xFFF59E0B).copy(alpha = 0.2f)
                                                entry.isStaged -> Color(0xFF10B981).copy(alpha = 0.2f)
                                                else -> Color(0xFF38BDF8).copy(alpha = 0.2f)
                                            },
                                            shape = RoundedCornerShape(4.dp)
                                        ) {
                                            Text(
                                                text = entry.statusCode,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                        Text(
                                            text = entry.path,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 12.sp,
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Button(
                                        onClick = {
                                            onOpenInCodeEditor(entry.path)
                                            onDismiss()
                                        },
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("git_open_editor_${entry.path}")
                                    ) {
                                        Icon(
                                            Icons.Default.Edit,
                                            contentDescription = "Open in Editor",
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Edit", fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }

                    if (diffFiles.isNotEmpty()) {
                        item {
                            Text(
                                text = "Unified Diff Hunks (${diffFiles.size} files)",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFF94A3B8),
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                        items(diffFiles, key = { "diff_${it.displayPath}" }) { file ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = file.displayPath,
                                            color = Color.White,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = "+${file.additionsCount} / -${file.deletionsCount}",
                                            color = Color(0xFF38BDF8),
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp
                                        )
                                    }
                                    file.hunks.forEach { hunk ->
                                        Text(
                                            text = hunk.header,
                                            color = Color(0xFF94A3B8),
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp
                                        )
                                        hunk.lines.take(24).forEach { diffLine ->
                                            val bg = when (diffLine.type) {
                                                DiffLineType.ADDITION -> Color(0xFF064E3B).copy(alpha = 0.6f)
                                                DiffLineType.DELETION -> Color(0xFF7F1D1D).copy(alpha = 0.6f)
                                                DiffLineType.CONTEXT -> Color.Transparent
                                            }
                                            val prefix = when (diffLine.type) {
                                                DiffLineType.ADDITION -> "+"
                                                DiffLineType.DELETION -> "-"
                                                DiffLineType.CONTEXT -> " "
                                            }
                                            Text(
                                                text = "$prefix${diffLine.content}",
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 11.sp,
                                                color = Color(0xFFE2E8F0),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .background(bg)
                                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}
