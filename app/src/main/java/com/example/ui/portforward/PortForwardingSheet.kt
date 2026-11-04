package com.example.ui.portforward

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.ssh.PortForwardDirection
import com.example.data.ssh.PortForwardValidator
import com.example.data.ssh.SessionManager
import com.example.data.ssh.SessionTab

private data class DevServerPreset(
    val label: String,
    val port: Int,
    val direction: PortForwardDirection = PortForwardDirection.LOCAL
)

private val DEV_SERVER_PRESETS = listOf(
    DevServerPreset("Vite / Next :3000", 3000),
    DevServerPreset("Vite :5173", 5173),
    DevServerPreset("FastAPI / Django :8000", 8000),
    DevServerPreset("HTTP :8080", 8080),
    DevServerPreset("Jupyter :8888", 8888),
    DevServerPreset("Postgres :5432", 5432)
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PortForwardingSheet(
    sessionManager: SessionManager,
    activeTab: SessionTab,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val portForwards by activeTab.portForwards.collectAsState()

    var selectedDirection by remember { mutableStateOf(PortForwardDirection.LOCAL) }
    var bindPortInput by remember { mutableStateOf("3000") }
    var targetHostInput by remember { mutableStateOf("127.0.0.1") }
    var targetPortInput by remember { mutableStateOf("3000") }
    var labelInput by remember { mutableStateOf("") }
    var cliSpecInput by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var previewUrl by remember { mutableStateOf<String?>(null) }
    var webViewReloadTick by remember { mutableIntStateOf(0) }

    val allowedLocalPorts = remember(portForwards) {
        portForwards.filter { it.direction == PortForwardDirection.LOCAL && it.active }
            .map { it.assignedPort }
            .toSet()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = Modifier.testTag("port_forwarding_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.SwapHoriz,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "SSH Port Forwarding (-L / -R)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${activeTab.title} • ${portForwards.size} active forward(s)",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("port_forwarding_close_button")
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close Port Forwarding")
                }
            }

            // Quick Dev Server Presets
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                DEV_SERVER_PRESETS.forEach { preset ->
                    AssistChip(
                        onClick = {
                            selectedDirection = preset.direction
                            bindPortInput = preset.port.toString()
                            targetHostInput = "127.0.0.1"
                            targetPortInput = preset.port.toString()
                            labelInput = preset.label
                            val ruleResult = PortForwardValidator.validateRule(
                                direction = preset.direction,
                                bindHost = "127.0.0.1",
                                bindPort = preset.port,
                                targetHost = "127.0.0.1",
                                targetPort = preset.port
                            )
                            ruleResult.onSuccess { validated ->
                                sessionManager.addPortForward(
                                    tabId = activeTab.id,
                                    rule = validated.copy(label = preset.label)
                                ).onFailure { err ->
                                    errorMessage = err.message
                                }.onSuccess {
                                    errorMessage = null
                                }.let {}
                            }.let {}
                        },
                        label = { Text(preset.label, fontSize = 11.sp) },
                        modifier = Modifier.testTag("port_preset_${preset.port}")
                    )
                }
            }

            // Direction & Rule Builder
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PortForwardDirection.entries.forEach { dir ->
                            FilterChip(
                                selected = selectedDirection == dir,
                                onClick = { selectedDirection = dir },
                                label = { Text(dir.label, fontSize = 12.sp) },
                                modifier = Modifier.testTag("port_direction_${dir.name.lowercase()}")
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        Text(
                            text = if (selectedDirection == PortForwardDirection.LOCAL) {
                                "Android 127.0.0.1 → Remote target"
                            } else {
                                "Remote bind → Android target"
                            },
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = bindPortInput,
                            onValueChange = { bindPortInput = it.filter { ch -> ch.isDigit() } },
                            label = {
                                Text(
                                    if (selectedDirection == PortForwardDirection.LOCAL) "Local Port" else "Remote Port"
                                )
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("port_bind_port_input")
                        )
                        OutlinedTextField(
                            value = targetHostInput,
                            onValueChange = { targetHostInput = it },
                            label = { Text("Target Host") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1.3f)
                                .testTag("port_target_host_input")
                        )
                        OutlinedTextField(
                            value = targetPortInput,
                            onValueChange = { targetPortInput = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Target Port") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("port_target_port_input")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = cliSpecInput,
                            onValueChange = { cliSpecInput = it },
                            label = { Text("Or CLI Spec (-L 3000:localhost:3000)") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("port_cli_spec_input")
                        )
                        Button(
                            onClick = {
                                val result = if (cliSpecInput.isNotBlank()) {
                                    PortForwardValidator.parseSpec(
                                        rawSpec = cliSpecInput,
                                        defaultDirection = selectedDirection,
                                        label = labelInput
                                    )
                                } else {
                                    val bPort = bindPortInput.toIntOrNull() ?: -1
                                    val tPort = targetPortInput.toIntOrNull() ?: -1
                                    PortForwardValidator.validateRule(
                                        direction = selectedDirection,
                                        bindHost = "127.0.0.1",
                                        bindPort = bPort,
                                        targetHost = targetHostInput,
                                        targetPort = tPort
                                    ).map {
                                        it.copy(
                                            label = labelInput.ifBlank {
                                                "${selectedDirection.flag} :$bPort → $targetHostInput:$tPort"
                                            }
                                        )
                                    }
                                }
                                result.onSuccess { rule ->
                                    sessionManager.addPortForward(activeTab.id, rule)
                                        .onSuccess { added ->
                                            errorMessage = null
                                            cliSpecInput = ""
                                            if (added.direction == PortForwardDirection.LOCAL) {
                                                previewUrl = added.localPreviewUrl
                                            }
                                        }
                                        .onFailure { err -> errorMessage = err.message }
                                        .let {}
                                }.onFailure { err ->
                                    errorMessage = err.message
                                }.let {}
                            },
                            modifier = Modifier.testTag("port_add_rule_button")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Forward")
                        }
                    }

                    errorMessage?.let { msg ->
                        Text(
                            text = msg,
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 11.5.sp,
                            modifier = Modifier.testTag("port_forward_error_text")
                        )
                    }
                }
            }

            // Active Port Forwards List
            if (portForwards.isEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No active port forwards for this session. Tap a dev server preset above or add a -L / -R rule.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 200.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(portForwards, key = { it.id }) { rule ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("port_rule_card_${rule.assignedPort}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = rule.label.ifBlank { rule.toCliSpec() },
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = rule.toCliSpec(),
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = Color(0xFF38BDF8)
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    rule.localPreviewUrl?.let { localUrl ->
                                        OutlinedButton(
                                            onClick = { previewUrl = localUrl },
                                            modifier = Modifier.testTag("port_preview_button_${rule.assignedPort}")
                                        ) {
                                            Icon(
                                                Icons.Default.Language,
                                                contentDescription = null,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Preview", fontSize = 11.sp)
                                        }
                                    }
                                    IconButton(
                                        onClick = {
                                            if (previewUrl == rule.localPreviewUrl) {
                                                previewUrl = null
                                            }
                                            sessionManager.removePortForward(activeTab.id, rule.id)
                                        },
                                        modifier = Modifier.testTag("port_remove_button_${rule.assignedPort}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Delete,
                                            contentDescription = "Remove Port Forward",
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Locked-Down In-App Localhost Dev Server Preview
            previewUrl?.let { activeUrl ->
                val isSafeLocalUrl = PortForwardValidator.isAllowedLocalPreviewUrl(activeUrl, allowedLocalPorts)
                HorizontalDivider()
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp)
                        .testTag("localhost_dev_preview_container")
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Language,
                                        contentDescription = null,
                                        tint = Color(0xFF10B981),
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "$activeUrl (Locked to 127.0.0.1)",
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = { webViewReloadTick++ },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Refresh,
                                            contentDescription = "Reload Preview",
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            if (isSafeLocalUrl) {
                                                runCatching {
                                                    context.startActivity(
                                                        Intent(Intent.ACTION_VIEW, Uri.parse(activeUrl)).apply {
                                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                        }
                                                    )
                                                }.let {}
                                            }
                                        },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.OpenInBrowser,
                                            contentDescription = "Open in Browser",
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = { previewUrl = null },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Close,
                                            contentDescription = "Close Preview",
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }

                        if (isSafeLocalUrl) {
                            LockedDownLocalhostWebView(
                                url = activeUrl,
                                allowedPorts = allowedLocalPorts,
                                reloadTick = webViewReloadTick,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Blocked non-localhost preview URL: $activeUrl",
                                    color = MaterialTheme.colorScheme.error,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun LockedDownLocalhostWebView(
    url: String,
    allowedPorts: Set<Int>,
    reloadTick: Int,
    modifier: Modifier = Modifier
) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): Boolean {
                        val target = request?.url?.toString().orEmpty()
                        return !PortForwardValidator.isAllowedLocalPreviewUrl(target, allowedPorts)
                    }
                }
                loadUrl(url)
            }
        },
        update = { webView ->
            if (webView.url != url) {
                webView.loadUrl(url)
            } else if (reloadTick > 0) {
                webView.reload()
            }
        }
    )
}
