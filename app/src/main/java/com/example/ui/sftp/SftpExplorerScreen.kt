package com.example.ui.sftp

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.data.ssh.LocalFileItem
import com.example.data.ssh.LocalFileManager
import com.example.data.ssh.SessionManager
import com.example.data.ssh.SftpClientManager
import com.example.data.ssh.SftpItem
import kotlinx.coroutines.launch
import java.io.File
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

enum class ExplorerPaneMode {
    SPLIT,
    LOCAL_ONLY,
    REMOTE_ONLY
}

enum class DragSource {
    LOCAL,
    REMOTE
}

data class DraggedFile(
    val source: DragSource,
    val name: String,
    val fullPath: String,
    val isDirectory: Boolean,
    val sizeFormatted: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SftpExplorerScreen(
    sessionManager: SessionManager,
    onNavigateBack: () -> Unit,
    onOpenFileInEditor: (filePath: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val activeTab = sessionManager.getActiveTab()

    // Explorer Mode
    var paneMode by remember { mutableStateOf(ExplorerPaneMode.SPLIT) }

    // --- LOCAL STORAGE STATE ---
    val localRootDir = remember { LocalFileManager.getRootDirectory(context) }
    var currentLocalDir by remember { mutableStateOf(localRootDir) }
    var localFiles by remember { mutableStateOf<List<LocalFileItem>>(emptyList()) }
    var isLocalLoading by remember { mutableStateOf(false) }

    fun refreshLocalDirectory(dir: File) {
        isLocalLoading = true
        scope.launch {
            try {
                localFiles = LocalFileManager.listDirectory(dir)
            } finally {
                isLocalLoading = false
            }
        }
    }

    LaunchedEffect(currentLocalDir) {
        refreshLocalDirectory(currentLocalDir)
    }

    // --- REMOTE SFTP STATE ---
    var currentRemotePath by remember { mutableStateOf(if (activeTab?.isLocal == true) "/home/kitty" else "/root") }
    var remoteFiles by remember { mutableStateOf<List<SftpItem>>(emptyList()) }
    var isRemoteLoading by remember { mutableStateOf(false) }
    var showHiddenFiles by remember { mutableStateOf(false) }

    val sftpManager = remember(activeTab?.id) {
        SftpClientManager { activeTab?.sshClient?.getSession() }
    }

    fun refreshRemoteDirectory(path: String) {
        scope.launch {
            isRemoteLoading = true
            try {
                if (activeTab?.isLocal == true || activeTab?.sshClient?.getSession() == null) {
                    val virtual = activeTab?.localShell?.virtualFiles ?: emptyMap()
                    val items = mutableListOf<SftpItem>()
                    // Subdirectories and sample remote files in virtual demo
                    items.add(SftpItem("server.py", "$path/server.py", false, 342, "-rw-r--r--", 644, System.currentTimeMillis() / 1000))
                    items.add(SftpItem("welcome.txt", "$path/welcome.txt", false, 480, "-rw-r--r--", 644, System.currentTimeMillis() / 1000))
                    items.add(SftpItem("nginx.conf", "$path/nginx.conf", false, 280, "-rw-r--r--", 644, System.currentTimeMillis() / 1000))
                    items.add(SftpItem("deploy.sh", "$path/deploy.sh", false, 612, "-rwxr-xr-x", 755, System.currentTimeMillis() / 1000))
                    items.add(SftpItem("config.json", "$path/config.json", false, 524, "-rw-r--r--", 644, System.currentTimeMillis() / 1000))
                    items.add(SftpItem("access.log", "$path/access.log", false, 4120, "-rw-r-----", 640, System.currentTimeMillis() / 1000))
                    items.add(SftpItem("docker-compose.yml", "$path/docker-compose.yml", false, 890, "-rw-r--r--", 644, System.currentTimeMillis() / 1000))
                    items.add(SftpItem("logs", "$path/logs", true, 4096, "drwxr-xr-x", 755, System.currentTimeMillis() / 1000))
                    items.add(SftpItem("scripts", "$path/scripts", true, 4096, "drwxr-xr-x", 755, System.currentTimeMillis() / 1000))

                    for ((vPath, content) in virtual) {
                        val vName = vPath.substringAfterLast('/')
                        if (items.none { it.name == vName }) {
                            items.add(SftpItem(vName, vPath, false, content.length.toLong(), "-rw-r--r--", 644, System.currentTimeMillis() / 1000))
                        }
                    }
                    remoteFiles = items.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
                } else {
                    remoteFiles = sftpManager.listDirectory(path)
                }
            } catch (e: Exception) {
                Toast.makeText(context, "SFTP error: ${e.message}", Toast.LENGTH_SHORT).show()
            } finally {
                isRemoteLoading = false
            }
        }
    }

    LaunchedEffect(currentRemotePath) {
        refreshRemoteDirectory(currentRemotePath)
    }

    // --- TRANSFER PROGRESS STATE ---
    var isTransferring by remember { mutableStateOf(false) }
    var transferMessage by remember { mutableStateOf("") }
    var transferProgress by remember { mutableFloatStateOf(0f) }

    // --- DRAG AND DROP STATE ---
    var activeDraggedFile by remember { mutableStateOf<DraggedFile?>(null) }
    var dragGlobalPosition by remember { mutableStateOf(Offset.Zero) }
    var localPaneBounds by remember { mutableStateOf(Rect.Zero) }
    var remotePaneBounds by remember { mutableStateOf(Rect.Zero) }

    val isOverLocalTarget = activeDraggedFile?.source == DragSource.REMOTE && localPaneBounds.contains(dragGlobalPosition)
    val isOverRemoteTarget = activeDraggedFile?.source == DragSource.LOCAL && remotePaneBounds.contains(dragGlobalPosition)

    // Transfer Local File -> Remote Server (Upload)
    fun transferLocalToRemote(localItem: LocalFileItem, targetRemoteDir: String) {
        scope.launch {
            isTransferring = true
            transferMessage = "Transferring '${localItem.name}' ➔ Remote ($targetRemoteDir)..."
            transferProgress = 0f
            try {
                val localFile = File(localItem.path)
                val targetRemotePath = if (targetRemoteDir.endsWith("/")) "$targetRemoteDir${localItem.name}" else "$targetRemoteDir/${localItem.name}"

                if (activeTab?.isLocal == true || activeTab?.sshClient?.getSession() == null) {
                    val content = if (localFile.exists()) localFile.readText(Charsets.UTF_8) else "Local uploaded content"
                    activeTab?.localShell?.virtualFiles?.put(targetRemotePath, content)
                } else {
                    localFile.inputStream().use { stream ->
                        sftpManager.uploadFile(stream, targetRemotePath, localFile.length()) { progress ->
                            transferProgress = progress
                        }
                    }
                }
                Toast.makeText(context, "Uploaded ${localItem.name} to Remote server!", Toast.LENGTH_SHORT).show()
                refreshRemoteDirectory(targetRemoteDir)
            } catch (e: Exception) {
                Toast.makeText(context, "Transfer failed: ${e.message}", Toast.LENGTH_SHORT).show()
            } finally {
                isTransferring = false
            }
        }
    }

    // Transfer Remote File -> Local Storage (Download)
    fun transferRemoteToLocal(remoteItem: SftpItem, targetLocalDirectory: File) {
        scope.launch {
            isTransferring = true
            transferMessage = "Transferring '${remoteItem.name}' ➔ Local (${targetLocalDirectory.name})..."
            transferProgress = 0f
            try {
                val destFile = File(targetLocalDirectory, remoteItem.name)
                if (activeTab?.isLocal == true || activeTab?.sshClient?.getSession() == null) {
                    val content = activeTab?.localShell?.virtualFiles?.get(remoteItem.path)
                        ?: activeTab?.localShell?.virtualFiles?.values?.firstOrNull() ?: "# Downloaded content"
                    destFile.writeText(content, Charsets.UTF_8)
                } else {
                    destFile.outputStream().use { os ->
                        sftpManager.downloadFile(remoteItem.path, os) { progress ->
                            transferProgress = progress
                        }
                    }
                }
                Toast.makeText(context, "Downloaded ${remoteItem.name} to Local Storage!", Toast.LENGTH_SHORT).show()
                refreshLocalDirectory(targetLocalDirectory)
            } catch (e: Exception) {
                Toast.makeText(context, "Transfer failed: ${e.message}", Toast.LENGTH_SHORT).show()
            } finally {
                isTransferring = false
            }
        }
    }

    // --- DIALOG & SHEET STATES ---
    var selectedRemoteItemForActions by remember { mutableStateOf<SftpItem?>(null) }
    var selectedLocalItemForActions by remember { mutableStateOf<LocalFileItem?>(null) }
    var showNewRemoteFolderDialog by remember { mutableStateOf(false) }
    var showNewRemoteFileDialog by remember { mutableStateOf(false) }
    var showNewLocalFolderDialog by remember { mutableStateOf(false) }
    var showNewLocalFileDialog by remember { mutableStateOf(false) }
    var showChmodDialog by remember { mutableStateOf(false) }
    var chmodInput by remember { mutableStateOf("755") }

    // SAF File Picker for Local Device -> Local Storage import
    val localImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                try {
                    val name = uri.lastPathSegment?.substringAfterLast('/') ?: "imported_file"
                    val dest = File(currentLocalDir, name)
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        dest.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                    Toast.makeText(context, "Imported $name to local storage", Toast.LENGTH_SHORT).show()
                    refreshLocalDirectory(currentLocalDir)
                } catch (e: Exception) {
                    Toast.makeText(context, "Import failed: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // SAF Document Creator for Remote to Device Download
    var pendingSafDownloadItem by remember { mutableStateOf<SftpItem?>(null) }
    val safDownloadLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { uri: Uri? ->
        val item = pendingSafDownloadItem
        if (uri != null && item != null) {
            scope.launch {
                isTransferring = true
                transferMessage = "Downloading ${item.name} to external storage..."
                transferProgress = 0f
                try {
                    context.contentResolver.openOutputStream(uri)?.use { os ->
                        if (activeTab?.isLocal == true || activeTab?.sshClient?.getSession() == null) {
                            val content = activeTab?.localShell?.virtualFiles?.get(item.path) ?: "File content"
                            os.write(content.toByteArray(Charsets.UTF_8))
                        } else {
                            sftpManager.downloadFile(item.path, os) { progress ->
                                transferProgress = progress
                            }
                        }
                    }
                    Toast.makeText(context, "Downloaded ${item.name}", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(context, "Download failed: ${e.message}", Toast.LENGTH_SHORT).show()
                } finally {
                    isTransferring = false
                    pendingSafDownloadItem = null
                }
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = "Split-Pane SFTP Explorer",
                                fontWeight = FontWeight.Bold,
                                fontSize = 17.sp
                            )
                            Text(
                                text = "Drag & Drop transfers between Local and Remote",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onNavigateBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        // Refresh both
                        IconButton(onClick = {
                            refreshLocalDirectory(currentLocalDir)
                            refreshRemoteDirectory(currentRemotePath)
                        }) {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh Both")
                        }
                        // Toggle hidden
                        IconButton(onClick = { showHiddenFiles = !showHiddenFiles }) {
                            Icon(
                                if (showHiddenFiles) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                contentDescription = "Toggle Hidden"
                            )
                        }
                    }
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                // Transfer Progress Banner
                AnimatedVisibility(visible = isTransferring) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = transferMessage,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { transferProgress },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                // View Mode Tabs / Switcher
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    TabRow(
                        selectedTabIndex = when (paneMode) {
                            ExplorerPaneMode.SPLIT -> 0
                            ExplorerPaneMode.LOCAL_ONLY -> 1
                            ExplorerPaneMode.REMOTE_ONLY -> 2
                        },
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        contentColor = MaterialTheme.colorScheme.primary
                    ) {
                        Tab(
                            selected = paneMode == ExplorerPaneMode.SPLIT,
                            onClick = { paneMode = ExplorerPaneMode.SPLIT },
                            text = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Split Dual-Pane", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        )
                        Tab(
                            selected = paneMode == ExplorerPaneMode.LOCAL_ONLY,
                            onClick = { paneMode = ExplorerPaneMode.LOCAL_ONLY },
                            text = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.PhoneAndroid, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Local Storage", fontSize = 12.sp)
                                }
                            }
                        )
                        Tab(
                            selected = paneMode == ExplorerPaneMode.REMOTE_ONLY,
                            onClick = { paneMode = ExplorerPaneMode.REMOTE_ONLY },
                            text = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Public, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (activeTab?.isLocal == true) "Sandbox" else activeTab?.title ?: "Remote", fontSize = 12.sp)
                                }
                            }
                        )
                    }
                }

                // Main Explorer Pane(s)
                BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    val isWideScreen = maxWidth >= 600.dp

                    when {
                        paneMode == ExplorerPaneMode.SPLIT -> {
                            if (isWideScreen) {
                                // Side-by-side Dual Pane on Tablets / Landscape
                                Row(modifier = Modifier.fillMaxSize()) {
                                    // Left: Local Pane
                                    LocalExplorerPane(
                                        currentDir = currentLocalDir,
                                        files = localFiles,
                                        isLoading = isLocalLoading,
                                        isDropTargetHovered = isOverLocalTarget,
                                        onNavigateDir = { currentLocalDir = it },
                                        onItemClick = { item ->
                                            if (item.isDirectory) currentLocalDir = File(item.path)
                                            else selectedLocalItemForActions = item
                                        },
                                        onMoreClick = { selectedLocalItemForActions = it },
                                        onTransferToRemote = { item -> transferLocalToRemote(item, currentRemotePath) },
                                        onNewFolder = { showNewLocalFolderDialog = true },
                                        onNewFile = { showNewLocalFileDialog = true },
                                        onImportDeviceFile = { localImportLauncher.launch("*/*") },
                                        onDragStart = { item, offset ->
                                            activeDraggedFile = DraggedFile(
                                                source = DragSource.LOCAL,
                                                name = item.name,
                                                fullPath = item.path,
                                                isDirectory = item.isDirectory,
                                                sizeFormatted = item.formattedSize
                                            )
                                            dragGlobalPosition = offset
                                        },
                                        onDrag = { delta -> dragGlobalPosition += delta },
                                        onDragEnd = {
                                            if (isOverRemoteTarget && activeDraggedFile != null) {
                                                val fileItem = localFiles.find { it.path == activeDraggedFile?.fullPath }
                                                if (fileItem != null) {
                                                    transferLocalToRemote(fileItem, currentRemotePath)
                                                }
                                            }
                                            activeDraggedFile = null
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                            .onGloballyPositioned { coords -> localPaneBounds = coords.boundsInWindow() }
                                    )

                                    // Vertical divider
                                    Box(
                                        modifier = Modifier
                                            .width(2.dp)
                                            .fillMaxHeight()
                                            .background(MaterialTheme.colorScheme.outlineVariant)
                                    )

                                    // Right: Remote Pane
                                    RemoteExplorerPane(
                                        currentPath = currentRemotePath,
                                        files = remoteFiles,
                                        isLoading = isRemoteLoading,
                                        showHiddenFiles = showHiddenFiles,
                                        activeTabTitle = if (activeTab?.isLocal == true) "Sandbox" else activeTab?.title ?: "Remote Host",
                                        isDropTargetHovered = isOverRemoteTarget,
                                        onNavigatePath = { currentRemotePath = it },
                                        onItemClick = { item ->
                                            if (item.isDirectory) currentRemotePath = item.path
                                            else selectedRemoteItemForActions = item
                                        },
                                        onMoreClick = { selectedRemoteItemForActions = it },
                                        onTransferToLocal = { item -> transferRemoteToLocal(item, currentLocalDir) },
                                        onNewFolder = { showNewRemoteFolderDialog = true },
                                        onNewFile = { showNewRemoteFileDialog = true },
                                        onDragStart = { item, offset ->
                                            activeDraggedFile = DraggedFile(
                                                source = DragSource.REMOTE,
                                                name = item.name,
                                                fullPath = item.path,
                                                isDirectory = item.isDirectory,
                                                sizeFormatted = item.formattedSize
                                            )
                                            dragGlobalPosition = offset
                                        },
                                        onDrag = { delta -> dragGlobalPosition += delta },
                                        onDragEnd = {
                                            if (isOverLocalTarget && activeDraggedFile != null) {
                                                val sftpItem = remoteFiles.find { it.path == activeDraggedFile?.fullPath }
                                                if (sftpItem != null) {
                                                    transferRemoteToLocal(sftpItem, currentLocalDir)
                                                }
                                            }
                                            activeDraggedFile = null
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                            .onGloballyPositioned { coords -> remotePaneBounds = coords.boundsInWindow() }
                                    )
                                }
                            } else {
                                // Stacked Split Pane on Mobile Portrait
                                Column(modifier = Modifier.fillMaxSize()) {
                                    // Top half: Local Pane
                                    LocalExplorerPane(
                                        currentDir = currentLocalDir,
                                        files = localFiles,
                                        isLoading = isLocalLoading,
                                        isDropTargetHovered = isOverLocalTarget,
                                        onNavigateDir = { currentLocalDir = it },
                                        onItemClick = { item ->
                                            if (item.isDirectory) currentLocalDir = File(item.path)
                                            else selectedLocalItemForActions = item
                                        },
                                        onMoreClick = { selectedLocalItemForActions = it },
                                        onTransferToRemote = { item -> transferLocalToRemote(item, currentRemotePath) },
                                        onNewFolder = { showNewLocalFolderDialog = true },
                                        onNewFile = { showNewLocalFileDialog = true },
                                        onImportDeviceFile = { localImportLauncher.launch("*/*") },
                                        onDragStart = { item, offset ->
                                            activeDraggedFile = DraggedFile(
                                                source = DragSource.LOCAL,
                                                name = item.name,
                                                fullPath = item.path,
                                                isDirectory = item.isDirectory,
                                                sizeFormatted = item.formattedSize
                                            )
                                            dragGlobalPosition = offset
                                        },
                                        onDrag = { delta -> dragGlobalPosition += delta },
                                        onDragEnd = {
                                            if (isOverRemoteTarget && activeDraggedFile != null) {
                                                val fileItem = localFiles.find { it.path == activeDraggedFile?.fullPath }
                                                if (fileItem != null) {
                                                    transferLocalToRemote(fileItem, currentRemotePath)
                                                }
                                            }
                                            activeDraggedFile = null
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxWidth()
                                            .onGloballyPositioned { coords -> localPaneBounds = coords.boundsInWindow() }
                                    )

                                    // Transfer Zone Divider Bar
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier.fillMaxWidth().height(26.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxSize(),
                                            horizontalArrangement = Arrangement.Center,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(Icons.Default.ArrowDownward, contentDescription = null, modifier = Modifier.size(13.dp), tint = MaterialTheme.colorScheme.primary)
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = "Drag & Drop between Local ↕ Remote",
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Icon(Icons.Default.ArrowUpward, contentDescription = null, modifier = Modifier.size(13.dp), tint = MaterialTheme.colorScheme.primary)
                                        }
                                    }

                                    // Bottom half: Remote Pane
                                    RemoteExplorerPane(
                                        currentPath = currentRemotePath,
                                        files = remoteFiles,
                                        isLoading = isRemoteLoading,
                                        showHiddenFiles = showHiddenFiles,
                                        activeTabTitle = if (activeTab?.isLocal == true) "Sandbox" else activeTab?.title ?: "Remote Host",
                                        isDropTargetHovered = isOverRemoteTarget,
                                        onNavigatePath = { currentRemotePath = it },
                                        onItemClick = { item ->
                                            if (item.isDirectory) currentRemotePath = item.path
                                            else selectedRemoteItemForActions = item
                                        },
                                        onMoreClick = { selectedRemoteItemForActions = it },
                                        onTransferToLocal = { item -> transferRemoteToLocal(item, currentLocalDir) },
                                        onNewFolder = { showNewRemoteFolderDialog = true },
                                        onNewFile = { showNewRemoteFileDialog = true },
                                        onDragStart = { item, offset ->
                                            activeDraggedFile = DraggedFile(
                                                source = DragSource.REMOTE,
                                                name = item.name,
                                                fullPath = item.path,
                                                isDirectory = item.isDirectory,
                                                sizeFormatted = item.formattedSize
                                            )
                                            dragGlobalPosition = offset
                                        },
                                        onDrag = { delta -> dragGlobalPosition += delta },
                                        onDragEnd = {
                                            if (isOverLocalTarget && activeDraggedFile != null) {
                                                val sftpItem = remoteFiles.find { it.path == activeDraggedFile?.fullPath }
                                                if (sftpItem != null) {
                                                    transferRemoteToLocal(sftpItem, currentLocalDir)
                                                }
                                            }
                                            activeDraggedFile = null
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxWidth()
                                            .onGloballyPositioned { coords -> remotePaneBounds = coords.boundsInWindow() }
                                    )
                                }
                            }
                        }

                        paneMode == ExplorerPaneMode.LOCAL_ONLY -> {
                            LocalExplorerPane(
                                currentDir = currentLocalDir,
                                files = localFiles,
                                isLoading = isLocalLoading,
                                isDropTargetHovered = false,
                                onNavigateDir = { currentLocalDir = it },
                                onItemClick = { item ->
                                    if (item.isDirectory) currentLocalDir = File(item.path)
                                    else selectedLocalItemForActions = item
                                },
                                onMoreClick = { selectedLocalItemForActions = it },
                                onTransferToRemote = { item -> transferLocalToRemote(item, currentRemotePath) },
                                onNewFolder = { showNewLocalFolderDialog = true },
                                onNewFile = { showNewLocalFileDialog = true },
                                onImportDeviceFile = { localImportLauncher.launch("*/*") },
                                onDragStart = { _, _ -> },
                                onDrag = { },
                                onDragEnd = { },
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        paneMode == ExplorerPaneMode.REMOTE_ONLY -> {
                            RemoteExplorerPane(
                                currentPath = currentRemotePath,
                                files = remoteFiles,
                                isLoading = isRemoteLoading,
                                showHiddenFiles = showHiddenFiles,
                                activeTabTitle = if (activeTab?.isLocal == true) "Sandbox" else activeTab?.title ?: "Remote Host",
                                isDropTargetHovered = false,
                                onNavigatePath = { currentRemotePath = it },
                                onItemClick = { item ->
                                    if (item.isDirectory) currentRemotePath = item.path
                                    else selectedRemoteItemForActions = item
                                },
                                onMoreClick = { selectedRemoteItemForActions = it },
                                onTransferToLocal = { item -> transferRemoteToLocal(item, currentLocalDir) },
                                onNewFolder = { showNewRemoteFolderDialog = true },
                                onNewFile = { showNewRemoteFileDialog = true },
                                onDragStart = { _, _ -> },
                                onDrag = { },
                                onDragEnd = { },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }
        }

        // --- FLOATING DRAGGED ITEM AVATAR ---
        activeDraggedFile?.let { dragged ->
            val density = LocalDensity.current
            Card(
                elevation = CardDefaults.cardElevation(defaultElevation = 10.dp),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ),
                modifier = Modifier
                    .offset {
                        IntOffset(
                            (dragGlobalPosition.x - with(density) { 60.dp.toPx() }).roundToInt(),
                            (dragGlobalPosition.y - with(density) { 50.dp.toPx() }).roundToInt()
                        )
                    }
                    .zIndex(999f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (dragged.isDirectory) Icons.Default.Folder else Icons.AutoMirrored.Filled.InsertDriveFile,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = dragged.name,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (dragged.source == DragSource.LOCAL) "Drag to Remote to Upload" else "Drag to Local to Download",
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }

    // --- BOTTOM SHEETS AND DIALOGS ---

    // Remote File Actions Bottom Sheet
    selectedRemoteItemForActions?.let { item ->
        ModalBottomSheet(onDismissRequest = { selectedRemoteItemForActions = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 32.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = if (item.isDirectory) Icons.Default.Folder else Icons.AutoMirrored.Filled.InsertDriveFile,
                        contentDescription = null,
                        tint = if (item.isDirectory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = item.name,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Remote • ${item.permissions} • ${item.formattedSize}",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Quick Transfer to Local
                ActionSheetButton(
                    icon = Icons.Default.CloudDownload,
                    label = "Transfer to Local Storage (${currentLocalDir.name})",
                    color = MaterialTheme.colorScheme.primary,
                    onClick = {
                        val target = item
                        selectedRemoteItemForActions = null
                        transferRemoteToLocal(target, currentLocalDir)
                    }
                )

                if (!item.isDirectory) {
                    // Open in Fed Code Editor
                    ActionSheetButton(
                        icon = Icons.Default.Edit,
                        label = "Open in Fed Remote Code Editor",
                        color = MaterialTheme.colorScheme.onSurface,
                        onClick = {
                            selectedRemoteItemForActions = null
                            onOpenFileInEditor(item.path)
                        }
                    )

                    // Export to Android device file via SAF
                    ActionSheetButton(
                        icon = Icons.Default.Download,
                        label = "Export to Android Device Storage (SAF)",
                        color = MaterialTheme.colorScheme.onSurface,
                        onClick = {
                            val target = item
                            selectedRemoteItemForActions = null
                            pendingSafDownloadItem = target
                            safDownloadLauncher.launch(target.name)
                        }
                    )
                }

                // Chmod
                ActionSheetButton(
                    icon = Icons.Default.Security,
                    label = "Change Permissions (${item.permissions})",
                    color = MaterialTheme.colorScheme.onSurface,
                    onClick = {
                        selectedRemoteItemForActions = null
                        showChmodDialog = true
                    }
                )

                // Delete Remote File
                ActionSheetButton(
                    icon = Icons.Default.Delete,
                    label = "Delete Remote File",
                    color = MaterialTheme.colorScheme.error,
                    onClick = {
                        val target = item
                        selectedRemoteItemForActions = null
                        scope.launch {
                            try {
                                if (activeTab?.isLocal == true || activeTab?.sshClient?.getSession() == null) {
                                    activeTab?.localShell?.virtualFiles?.remove(target.path)
                                } else {
                                    sftpManager.delete(target.path, target.isDirectory)
                                }
                                Toast.makeText(context, "Deleted ${target.name}", Toast.LENGTH_SHORT).show()
                                refreshRemoteDirectory(currentRemotePath)
                            } catch (e: Exception) {
                                Toast.makeText(context, "Delete failed: ${e.message}", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                )
            }
        }
    }

    // Local File Actions Bottom Sheet
    selectedLocalItemForActions?.let { item ->
        ModalBottomSheet(onDismissRequest = { selectedLocalItemForActions = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 32.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = if (item.isDirectory) Icons.Default.Folder else Icons.AutoMirrored.Filled.InsertDriveFile,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = item.name,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Local Storage • ${item.formattedSize}",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Upload to Remote Server
                ActionSheetButton(
                    icon = Icons.Default.CloudUpload,
                    label = "Upload to Remote Server ($currentRemotePath)",
                    color = MaterialTheme.colorScheme.primary,
                    onClick = {
                        val target = item
                        selectedLocalItemForActions = null
                        transferLocalToRemote(target, currentRemotePath)
                    }
                )

                // Delete local file
                ActionSheetButton(
                    icon = Icons.Default.Delete,
                    label = "Delete Local File",
                    color = MaterialTheme.colorScheme.error,
                    onClick = {
                        val target = item
                        selectedLocalItemForActions = null
                        LocalFileManager.delete(File(target.path))
                        Toast.makeText(context, "Deleted ${target.name}", Toast.LENGTH_SHORT).show()
                        refreshLocalDirectory(currentLocalDir)
                    }
                )
            }
        }
    }

    // New Remote Folder Dialog
    if (showNewRemoteFolderDialog) {
        var folderName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewRemoteFolderDialog = false },
            title = { Text("Create Remote Directory") },
            text = {
                OutlinedTextField(
                    value = folderName,
                    onValueChange = { folderName = it },
                    label = { Text("Directory Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (folderName.isNotBlank()) {
                            scope.launch {
                                val target = if (currentRemotePath.endsWith("/")) "$currentRemotePath$folderName" else "$currentRemotePath/$folderName"
                                try {
                                    sftpManager.createDirectory(target)
                                    refreshRemoteDirectory(currentRemotePath)
                                } catch (e: Exception) {
                                    Toast.makeText(context, "Failed: ${e.message}", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                        showNewRemoteFolderDialog = false
                    }
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showNewRemoteFolderDialog = false }) { Text("Cancel") }
            }
        )
    }

    // New Remote File Dialog
    if (showNewRemoteFileDialog) {
        var fileName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewRemoteFileDialog = false },
            title = { Text("Create Remote File") },
            text = {
                OutlinedTextField(
                    value = fileName,
                    onValueChange = { fileName = it },
                    label = { Text("File Name (e.g. script.py)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (fileName.isNotBlank()) {
                            val target = if (currentRemotePath.endsWith("/")) "$currentRemotePath$fileName" else "$currentRemotePath/$fileName"
                            scope.launch {
                                try {
                                    if (activeTab?.isLocal == true || activeTab?.sshClient?.getSession() == null) {
                                        activeTab?.localShell?.virtualFiles?.put(target, "# New File\n")
                                    } else {
                                        sftpManager.writeFileContent(target, "")
                                    }
                                    refreshRemoteDirectory(currentRemotePath)
                                    onOpenFileInEditor(target)
                                } catch (e: Exception) {
                                    Toast.makeText(context, "Failed: ${e.message}", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                        showNewRemoteFileDialog = false
                    }
                ) { Text("Create & Edit") }
            },
            dismissButton = {
                TextButton(onClick = { showNewRemoteFileDialog = false }) { Text("Cancel") }
            }
        )
    }

    // New Local Folder Dialog
    if (showNewLocalFolderDialog) {
        var folderName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewLocalFolderDialog = false },
            title = { Text("Create Local Directory") },
            text = {
                OutlinedTextField(
                    value = folderName,
                    onValueChange = { folderName = it },
                    label = { Text("Directory Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (folderName.isNotBlank()) {
                            LocalFileManager.createDirectory(currentLocalDir, folderName)
                            refreshLocalDirectory(currentLocalDir)
                        }
                        showNewLocalFolderDialog = false
                    }
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showNewLocalFolderDialog = false }) { Text("Cancel") }
            }
        )
    }

    // New Local File Dialog
    if (showNewLocalFileDialog) {
        var fileName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewLocalFileDialog = false },
            title = { Text("Create Local File") },
            text = {
                OutlinedTextField(
                    value = fileName,
                    onValueChange = { fileName = it },
                    label = { Text("File Name (e.g. config.json)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (fileName.isNotBlank()) {
                            LocalFileManager.createFile(currentLocalDir, fileName, "# Local file\n")
                            refreshLocalDirectory(currentLocalDir)
                        }
                        showNewLocalFileDialog = false
                    }
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showNewLocalFileDialog = false }) { Text("Cancel") }
            }
        )
    }
}

// -------------------------------------------------------------
// LOCAL EXPLORER PANE COMPONENT
// -------------------------------------------------------------
@Composable
private fun LocalExplorerPane(
    currentDir: File,
    files: List<LocalFileItem>,
    isLoading: Boolean,
    isDropTargetHovered: Boolean,
    onNavigateDir: (File) -> Unit,
    onItemClick: (LocalFileItem) -> Unit,
    onMoreClick: (LocalFileItem) -> Unit,
    onTransferToRemote: (LocalFileItem) -> Unit,
    onNewFolder: () -> Unit,
    onNewFile: () -> Unit,
    onImportDeviceFile: () -> Unit,
    onDragStart: (LocalFileItem, Offset) -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dropBorderColor = if (isDropTargetHovered) MaterialTheme.colorScheme.primary else Color.Transparent

    Column(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surface)
            .border(
                width = if (isDropTargetHovered) 2.dp else 0.dp,
                color = dropBorderColor,
                shape = RoundedCornerShape(8.dp)
            )
    ) {
        // Pane Header
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.PhoneAndroid,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Local Android Storage",
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = "${files.size} items",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Active Drop Target Notification
        if (isDropTargetHovered) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.ArrowDownward,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Drop here to download into '${currentDir.name}'",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }

        // Path Breadcrumbs & Actions
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = currentDir.name.ifEmpty { "Root" },
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val parent = currentDir.parentFile
                    if (parent != null) {
                        PaneChip(".. Parent") { onNavigateDir(parent) }
                    }
                    PaneChip("+ File") { onNewFile() }
                    PaneChip("+ Folder") { onNewFolder() }
                    PaneChip("Import SAF") { onImportDeviceFile() }
                }
            }
        }

        // File List
        if (isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp))
            }
        } else if (files.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Local folder is empty", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 4.dp)
            ) {
                items(files, key = { it.path }) { item ->
                    LocalFileRow(
                        item = item,
                        onClick = { onItemClick(item) },
                        onMoreClick = { onMoreClick(item) },
                        onTransferClick = { onTransferToRemote(item) },
                        onDragStart = { offset -> onDragStart(item, offset) },
                        onDrag = onDrag,
                        onDragEnd = onDragEnd
                    )
                }
            }
        }
    }
}

// -------------------------------------------------------------
// REMOTE EXPLORER PANE COMPONENT
// -------------------------------------------------------------
@Composable
private fun RemoteExplorerPane(
    currentPath: String,
    files: List<SftpItem>,
    isLoading: Boolean,
    showHiddenFiles: Boolean,
    activeTabTitle: String,
    isDropTargetHovered: Boolean,
    onNavigatePath: (String) -> Unit,
    onItemClick: (SftpItem) -> Unit,
    onMoreClick: (SftpItem) -> Unit,
    onTransferToLocal: (SftpItem) -> Unit,
    onNewFolder: () -> Unit,
    onNewFile: () -> Unit,
    onDragStart: (SftpItem, Offset) -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dropBorderColor = if (isDropTargetHovered) MaterialTheme.colorScheme.primary else Color.Transparent

    var remoteSearchQuery by remember { mutableStateOf("") }
    var selectedExtensionFilter by remember { mutableStateOf<String?>(null) }

    val visibleRemote = remember(files, showHiddenFiles) {
        files.filter { showHiddenFiles || !it.name.startsWith(".") }
    }

    val availableExtensions = remember(visibleRemote) {
        visibleRemote
            .filter { !it.isDirectory && it.fileExtension.isNotBlank() }
            .map { it.fileExtension.lowercase() }
            .distinct()
            .sorted()
    }

    val filteredRemote = remember(visibleRemote, remoteSearchQuery, selectedExtensionFilter) {
        val trimmedQuery = remoteSearchQuery.trim()
        visibleRemote.filter { item ->
            val matchesExtensionChip = when (selectedExtensionFilter) {
                null -> true
                "DIR" -> item.isDirectory
                else -> !item.isDirectory && item.fileExtension.equals(selectedExtensionFilter, ignoreCase = true)
            }

            val matchesSearchQuery = if (trimmedQuery.isEmpty()) {
                true
            } else if (trimmedQuery.startsWith("*.")) {
                val extQuery = trimmedQuery.removePrefix("*.").lowercase()
                !item.isDirectory && item.fileExtension.lowercase().contains(extQuery)
            } else if (trimmedQuery.startsWith(".")) {
                val extQuery = trimmedQuery.removePrefix(".").lowercase()
                (!item.isDirectory && item.fileExtension.lowercase().contains(extQuery)) ||
                    item.name.contains(trimmedQuery, ignoreCase = true)
            } else {
                item.name.contains(trimmedQuery, ignoreCase = true) ||
                    (!item.isDirectory && item.fileExtension.equals(trimmedQuery, ignoreCase = true))
            }

            matchesExtensionChip && matchesSearchQuery
        }
    }

    val isFilteringActive = remoteSearchQuery.isNotBlank() || selectedExtensionFilter != null

    Column(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surface)
            .border(
                width = if (isDropTargetHovered) 2.dp else 0.dp,
                color = dropBorderColor,
                shape = RoundedCornerShape(8.dp)
            )
    ) {
        // Pane Header
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.Public,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Remote SFTP: $activeTabTitle",
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = if (isFilteringActive) "${filteredRemote.size} / ${visibleRemote.size} items" else "${visibleRemote.size} items",
                    fontSize = 11.sp,
                    fontWeight = if (isFilteringActive) FontWeight.Bold else FontWeight.Normal,
                    color = if (isFilteringActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Active Drop Target Notification
        if (isDropTargetHovered) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.ArrowDownward,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Drop here to upload into '$currentPath'",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }

        // Remote Breadcrumbs & Actions + Remote Search Bar
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.secondary)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = currentPath,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    PaneChip(".. Parent") {
                        val parent = currentPath.substringBeforeLast('/', "")
                        onNavigatePath(if (parent.isEmpty()) "/" else parent)
                    }
                    PaneChip("Root (/)") { onNavigatePath("/") }
                    PaneChip("Home (~)") { onNavigatePath("/root") }
                    PaneChip("/var/log") { onNavigatePath("/var/log") }
                    PaneChip("+ File") { onNewFile() }
                    PaneChip("+ Folder") { onNewFolder() }
                }

                Spacer(modifier = Modifier.height(6.dp))

                // Search bar to quickly filter remote files by name or extension
                OutlinedTextField(
                    value = remoteSearchQuery,
                    onValueChange = { remoteSearchQuery = it },
                    placeholder = {
                        Text(
                            text = "Filter remote files by name or .ext (e.g. .py, .conf, log)...",
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = "Search Remote Files",
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    trailingIcon = {
                        if (isFilteringActive) {
                            IconButton(
                                onClick = {
                                    remoteSearchQuery = ""
                                    selectedExtensionFilter = null
                                },
                                modifier = Modifier
                                    .size(28.dp)
                                    .testTag("clear_remote_search_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Clear,
                                    contentDescription = "Clear Search Filter",
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                    },
                    singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("remote_file_search_input")
                )

                // Quick extension filter chips
                if (availableExtensions.isNotEmpty() || visibleRemote.any { it.isDirectory }) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = selectedExtensionFilter == null,
                            onClick = { selectedExtensionFilter = null },
                            label = { Text("All", fontSize = 10.sp) },
                            modifier = Modifier.height(24.dp)
                        )
                        if (visibleRemote.any { it.isDirectory }) {
                            FilterChip(
                                selected = selectedExtensionFilter == "DIR",
                                onClick = {
                                    selectedExtensionFilter = if (selectedExtensionFilter == "DIR") null else "DIR"
                                },
                                label = { Text("Folders", fontSize = 10.sp) },
                                modifier = Modifier.height(24.dp)
                            )
                        }
                        for (ext in availableExtensions) {
                            FilterChip(
                                selected = selectedExtensionFilter == ext,
                                onClick = {
                                    selectedExtensionFilter = if (selectedExtensionFilter == ext) null else ext
                                },
                                label = { Text(".$ext", fontSize = 10.sp, fontFamily = FontFamily.Monospace) },
                                modifier = Modifier
                                    .height(24.dp)
                                    .testTag("ext_filter_chip_$ext")
                            )
                        }
                    }
                }
            }
        }

        // File List
        if (isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp))
            }
        } else if (filteredRemote.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (isFilteringActive) {
                            "No remote files match '${remoteSearchQuery.ifEmpty { ".$selectedExtensionFilter" }}'"
                        } else {
                            "Remote directory is empty"
                        },
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (isFilteringActive) {
                        Spacer(modifier = Modifier.height(6.dp))
                        TextButton(
                            onClick = {
                                remoteSearchQuery = ""
                                selectedExtensionFilter = null
                            }
                        ) {
                            Text("Clear Filter", fontSize = 12.sp)
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 4.dp)
            ) {
                items(filteredRemote, key = { it.path }) { item ->
                    RemoteFileRow(
                        item = item,
                        onClick = { onItemClick(item) },
                        onMoreClick = { onMoreClick(item) },
                        onTransferClick = { onTransferToLocal(item) },
                        onDragStart = { offset -> onDragStart(item, offset) },
                        onDrag = onDrag,
                        onDragEnd = onDragEnd
                    )
                }
            }
        }
    }
}

// -------------------------------------------------------------
// ROWS AND CONTROLS
// -------------------------------------------------------------
@Composable
private fun LocalFileRow(
    item: LocalFileItem,
    onClick: () -> Unit,
    onMoreClick: () -> Unit,
    onTransferClick: () -> Unit,
    onDragStart: (Offset) -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit
) {
    Surface(
        onClick = onClick,
        color = Color.Transparent,
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(item.path) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { offset -> onDragStart(offset) },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        onDrag(dragAmount)
                    },
                    onDragEnd = onDragEnd,
                    onDragCancel = onDragEnd
                )
            }
    ) {
        Row(
            modifier = Modifier
                .padding(vertical = 6.dp, horizontal = 4.dp)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (item.isDirectory) Icons.Default.Folder else getFileIconByExtension(item.fileExtension),
                contentDescription = null,
                tint = if (item.isDirectory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    fontWeight = if (item.isDirectory) FontWeight.SemiBold else FontWeight.Normal,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = item.formattedSize,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Quick Transfer to Remote Button
            IconButton(onClick = onTransferClick, modifier = Modifier.size(28.dp)) {
                Icon(
                    Icons.Default.CloudUpload,
                    contentDescription = "Upload to Remote",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
            }

            IconButton(onClick = onMoreClick, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.MoreVert, contentDescription = "Actions", modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun RemoteFileRow(
    item: SftpItem,
    onClick: () -> Unit,
    onMoreClick: () -> Unit,
    onTransferClick: () -> Unit,
    onDragStart: (Offset) -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit
) {
    Surface(
        onClick = onClick,
        color = Color.Transparent,
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(item.path) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { offset -> onDragStart(offset) },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        onDrag(dragAmount)
                    },
                    onDragEnd = onDragEnd,
                    onDragCancel = onDragEnd
                )
            }
    ) {
        Row(
            modifier = Modifier
                .padding(vertical = 6.dp, horizontal = 4.dp)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (item.isDirectory) Icons.Default.Folder else getFileIconByExtension(item.fileExtension),
                contentDescription = null,
                tint = if (item.isDirectory) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    fontWeight = if (item.isDirectory) FontWeight.SemiBold else FontWeight.Normal,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${item.permissions} • ${item.formattedSize}",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Quick Download to Local Button
            IconButton(onClick = onTransferClick, modifier = Modifier.size(28.dp)) {
                Icon(
                    Icons.Default.CloudDownload,
                    contentDescription = "Download to Local",
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(16.dp)
                )
            }

            IconButton(onClick = onMoreClick, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.MoreVert, contentDescription = "Actions", modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun PaneChip(label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(12.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.height(24.dp)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun ActionSheetButton(
    icon: ImageVector,
    label: String,
    color: Color,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        color = Color.Transparent,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(14.dp))
            Text(text = label, color = color, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        }
    }
}

private fun getFileIconByExtension(ext: String): ImageVector {
    return when (ext.lowercase()) {
        "py", "kt", "js", "ts", "html", "css", "c", "cpp", "go", "rs", "sh" -> Icons.Default.Code
        "txt", "md", "json", "yml", "yaml", "xml", "conf" -> Icons.Default.Description
        else -> Icons.AutoMirrored.Filled.InsertDriveFile
    }
}
