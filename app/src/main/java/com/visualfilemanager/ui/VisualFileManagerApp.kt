package com.visualfilemanager.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.visualfilemanager.model.FileEntry
import com.visualfilemanager.model.ManagerSettings
import com.visualfilemanager.model.PaneMode
import com.visualfilemanager.util.ApkInspectionReport
import com.visualfilemanager.util.FileOps
import com.visualfilemanager.util.SortMode
import com.visualfilemanager.util.StorageScanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VisualFileManagerApp() {
    val context = LocalContext.current
    var settings by remember { mutableStateOf(ManagerSettings()) }
    var leftPath by remember { mutableStateOf(settings.defaultStorageRoot) }
    var rightPath by remember { mutableStateOf("${settings.defaultStorageRoot}/Download") }
    var activePane by remember { mutableIntStateOf(0) }
    var refreshTrigger by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var sortMode by remember { mutableStateOf(SortMode.NAME_ASC) }
    var showSortMenu by remember { mutableStateOf(false) }

    // Multi-select state
    var multiSelectMode by remember { mutableStateOf(false) }
    var selectedPaths by remember { mutableStateOf(setOf<String>()) }

    var showMenuSheet by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showStoragePermDialog by remember { mutableStateOf(false) }
    var selectedEntry by remember { mutableStateOf<FileEntry?>(null) }
    var editorFile by remember { mutableStateOf<File?>(null) }
    var editorText by remember { mutableStateOf("") }
    var apkReport by remember { mutableStateOf<Pair<File, ApkInspectionReport>?>(null) }
    var hashResult by remember { mutableStateOf<Pair<String, String>?>(null) }
    var renameTarget by remember { mutableStateOf<File?>(null) }
    var renameInput by remember { mutableStateOf("") }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }
    var showBatchRenameDialog by remember { mutableStateOf(false) }
    var batchPrefix by remember { mutableStateOf("VFM_") }
    var statusMessage by remember { mutableStateOf("Ready") }
    var currentTab by remember { mutableIntStateOf(0) } // 0 = Files, 1 = Storage

    var lastBackPressMs by remember { mutableLongStateOf(0L) }
    var exitToast by remember { mutableStateOf<Toast?>(null) }

    var leftItems by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var rightItems by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var isScanningLeft by remember { mutableStateOf(false) }
    var isScanningRight by remember { mutableStateOf(false) }

    LaunchedEffect(leftPath, settings.showHiddenFiles, refreshTrigger, searchQuery, sortMode) {
        isScanningLeft = true
        val query = searchQuery
        val currentSort = sortMode
        val fastEntries = withContext(Dispatchers.IO) {
            StorageScanner.listDirectoryFast(File(leftPath), settings.showHiddenFiles, currentSort)
                .filter { query.isBlank() || it.name.contains(query, ignoreCase = true) }
        }
        if (!isActive) return@LaunchedEffect
        leftItems = fastEntries

        val sizedEntries = withContext(Dispatchers.IO) {
            StorageScanner.computeSizesForEntries(fastEntries, currentSort) { isActive }
        }
        if (!isActive) return@LaunchedEffect
        leftItems = sizedEntries
        isScanningLeft = false
    }

    LaunchedEffect(rightPath, settings.showHiddenFiles, refreshTrigger, searchQuery, sortMode, settings.paneMode) {
        if (settings.paneMode != PaneMode.DUAL && activePane != 1) return@LaunchedEffect
        isScanningRight = true
        val query = searchQuery
        val currentSort = sortMode
        val fastEntries = withContext(Dispatchers.IO) {
            StorageScanner.listDirectoryFast(File(rightPath), settings.showHiddenFiles, currentSort)
                .filter { query.isBlank() || it.name.contains(query, ignoreCase = true) }
        }
        if (!isActive) return@LaunchedEffect
        rightItems = fastEntries

        val sizedEntries = withContext(Dispatchers.IO) {
            StorageScanner.computeSizesForEntries(fastEntries, currentSort) { isActive }
        }
        if (!isActive) return@LaunchedEffect
        rightItems = sizedEntries
        isScanningRight = false
    }

    fun currentDir(): File = File(if (activePane == 0) leftPath else rightPath)
    fun oppositeDir(): File = File(if (activePane == 0) rightPath else leftPath)

    fun toggleSelection(path: String) {
        selectedPaths = if (path in selectedPaths) {
            selectedPaths - path
        } else {
            selectedPaths + path
        }
    }

    fun clearSelection() {
        selectedPaths = emptySet()
        multiSelectMode = false
    }

    fun normalizePath(path: String): String = File(path).absolutePath.trimEnd('/')

    BackHandler(enabled = true) {
        when {
            selectedEntry != null -> selectedEntry = null
            editorFile != null -> editorFile = null
            apkReport != null -> apkReport = null
            hashResult != null -> hashResult = null
            renameTarget != null -> renameTarget = null
            showStoragePermDialog -> showStoragePermDialog = false
            showNewFolderDialog -> showNewFolderDialog = false
            showBatchRenameDialog -> showBatchRenameDialog = false
            showSettingsDialog -> showSettingsDialog = false
            showMenuSheet -> showMenuSheet = false
            showSortMenu -> showSortMenu = false
            multiSelectMode || selectedPaths.isNotEmpty() -> clearSelection()
            currentTab == 1 -> currentTab = 0
            else -> {
                val activePath = if (activePane == 0) leftPath else rightPath
                val activeFile = File(activePath)
                val rootNormalized = normalizePath(settings.defaultStorageRoot)
                val currentNormalized = normalizePath(activePath)
                val parentFile = activeFile.parentFile

                if (currentNormalized != rootNormalized && parentFile != null && parentFile.exists()) {
                    val parentPath = parentFile.absolutePath
                    if (activePane == 0) leftPath = parentPath else rightPath = parentPath
                    statusMessage = "Back to ${parentFile.name.ifEmpty { "/" }}"
                } else {
                    val now = System.currentTimeMillis()
                    if (now - lastBackPressMs <= 2000L) {
                        exitToast?.cancel()
                        (context as? Activity)?.finish()
                    } else {
                        lastBackPressMs = now
                        exitToast?.cancel()
                        val toast = Toast.makeText(
                            context,
                            "Press back again to exit",
                            Toast.LENGTH_SHORT
                        )
                        exitToast = toast
                        toast.show()
                    }
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (currentTab == 0) "Visual File Manager" else "Manage Storage",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { showMenuSheet = true }) {
                        Icon(Icons.Default.Menu, contentDescription = "Menu")
                    }
                },
                actions = {
                    if (currentTab == 0) {
                        IconButton(
                            onClick = {
                                if (multiSelectMode) {
                                    clearSelection()
                                } else {
                                    multiSelectMode = true
                                }
                            }
                        ) {
                            Icon(
                                if (multiSelectMode) Icons.Default.Close else Icons.Default.CheckBox,
                                contentDescription = "Multi-select"
                            )
                        }
                        IconButton(onClick = { showNewFolderDialog = true }) {
                            Icon(Icons.Default.CreateNewFolder, contentDescription = "New Folder")
                        }
                        IconButton(
                            onClick = {
                                val next = if (settings.paneMode == PaneMode.DUAL) PaneMode.SINGLE else PaneMode.DUAL
                                settings = settings.copy(paneMode = next)
                            }
                        ) {
                            Icon(
                                if (settings.paneMode == PaneMode.DUAL) Icons.Default.ViewStream else Icons.Default.VerticalSplit,
                                contentDescription = "Toggle Single/Dual Pane"
                            )
                        }
                    }
                    IconButton(onClick = { showSettingsDialog = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                }
            )
        },
        bottomBar = {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (currentTab == 0 && multiSelectMode && selectedPaths.isNotEmpty()) {
                    Surface(tonalElevation = 4.dp, color = MaterialTheme.colorScheme.secondaryContainer) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "${selectedPaths.size}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                            TextButton(
                                onClick = {
                                    val dest = oppositeDir()
                                    val okCount = selectedPaths.count { FileOps.copyItem(File(it), dest) }
                                    statusMessage = "Copied $okCount/${selectedPaths.size} to ${dest.name}"
                                    StorageScanner.invalidateCache()
                                    refreshTrigger++
                                    clearSelection()
                                }
                            ) { Text("Copy") }
                            TextButton(
                                onClick = {
                                    val dest = oppositeDir()
                                    val okCount = selectedPaths.count { FileOps.moveItem(File(it), dest) }
                                    statusMessage = "Moved $okCount/${selectedPaths.size} to ${dest.name}"
                                    StorageScanner.invalidateCache()
                                    refreshTrigger++
                                    clearSelection()
                                }
                            ) { Text("Move") }
                            TextButton(
                                onClick = {
                                    val destZip = File(oppositeDir(), "archive_${System.currentTimeMillis()}.zip")
                                    val ok = FileOps.zipItems(selectedPaths.map { File(it) }, destZip)
                                    statusMessage = if (ok) "Zipped to ${destZip.name}" else "ZIP failed"
                                    StorageScanner.invalidateCache()
                                    refreshTrigger++
                                    clearSelection()
                                }
                            ) { Text("ZIP") }
                            TextButton(
                                onClick = {
                                    val okCount = selectedPaths.count { FileOps.deleteItem(File(it)) }
                                    statusMessage = "Deleted $okCount/${selectedPaths.size}"
                                    StorageScanner.invalidateCache()
                                    refreshTrigger++
                                    clearSelection()
                                }
                            ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
                Surface(tonalElevation = 2.dp) {
                    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                        Text(statusMessage, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (currentTab == 0 && settings.paneMode == PaneMode.DUAL) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Split:", style = MaterialTheme.typography.labelSmall)
                                Slider(
                                    value = settings.dualSplitRatio,
                                    onValueChange = { settings = settings.copy(dualSplitRatio = it.coerceIn(0.25f, 0.75f)) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
                NavigationBar {
                    NavigationBarItem(
                        selected = currentTab == 0,
                        onClick = { currentTab = 0 },
                        icon = { Icon(Icons.Default.Folder, contentDescription = "Files") },
                        label = { Text("Files") }
                    )
                    NavigationBarItem(
                        selected = currentTab == 1,
                        onClick = { currentTab = 1 },
                        icon = { Icon(Icons.Default.PieChart, contentDescription = "Storage") },
                        label = { Text("Storage") }
                    )
                }
            }
        }
    ) { padding ->
        if (currentTab == 1) {
            Box(modifier = Modifier.fillMaxSize().padding(padding)) {
                StorageHubScreen(onStatus = { statusMessage = it })
            }
        } else {
            Column(modifier = Modifier.fillMaxSize().padding(padding)) {
                if (isScanningLeft || isScanningRight) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.dp))
                }

                // Control Row (Single / Dual / Sort / Storage Perm / Search)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = settings.paneMode == PaneMode.SINGLE,
                        onClick = { settings = settings.copy(paneMode = PaneMode.SINGLE) },
                        label = { Text("Single") }
                    )
                    FilterChip(
                        selected = settings.paneMode == PaneMode.DUAL,
                        onClick = { settings = settings.copy(paneMode = PaneMode.DUAL) },
                        label = { Text("Dual") }
                    )
                    Box {
                        AssistChip(
                            onClick = { showSortMenu = true },
                            label = { Text("Sort") }
                        )
                        DropdownMenu(
                            expanded = showSortMenu,
                            onDismissRequest = { showSortMenu = false }
                        ) {
                            SortMode.entries.forEach { mode ->
                                DropdownMenuItem(
                                    text = { Text(mode.label) },
                                    onClick = {
                                        sortMode = mode
                                        showSortMenu = false
                                    }
                                )
                            }
                        }
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        AssistChip(
                            onClick = { showStoragePermDialog = true },
                            label = { Text("Storage Perm") }
                        )
                    }
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).height(48.dp)
                    )
                }

                if (settings.paneMode == PaneMode.SINGLE) {
                    FilePane(
                        title = if (activePane == 0) "Pane 1" else "Pane 2",
                        currentPath = if (activePane == 0) leftPath else rightPath,
                        items = if (activePane == 0) leftItems else rightItems,
                        showGreenBar = settings.showGreenStorageBar,
                        multiSelectMode = multiSelectMode,
                        selectedPaths = selectedPaths,
                        onToggleSelect = { toggleSelection(it) },
                        onNavigate = { newPath -> if (activePane == 0) leftPath = newPath else rightPath = newPath },
                        onAction = { entry -> selectedEntry = entry },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Row(modifier = Modifier.fillMaxSize()) {
                        FilePane(
                            title = "Left",
                            currentPath = leftPath,
                            items = leftItems,
                            showGreenBar = settings.showGreenStorageBar,
                            multiSelectMode = multiSelectMode,
                            selectedPaths = selectedPaths,
                            onToggleSelect = { activePane = 0; toggleSelection(it) },
                            onNavigate = { leftPath = it; activePane = 0 },
                            onAction = { entry -> activePane = 0; selectedEntry = entry },
                            modifier = Modifier.weight(settings.dualSplitRatio).fillMaxHeight()
                        )
                        VerticalDivider()
                        FilePane(
                            title = "Right",
                            currentPath = rightPath,
                            items = rightItems,
                            showGreenBar = settings.showGreenStorageBar,
                            multiSelectMode = multiSelectMode,
                            selectedPaths = selectedPaths,
                            onToggleSelect = { activePane = 1; toggleSelection(it) },
                            onNavigate = { rightPath = it; activePane = 1 },
                            onAction = { entry -> activePane = 1; selectedEntry = entry },
                            modifier = Modifier.weight((1f - settings.dualSplitRatio).coerceAtLeast(0.25f)).fillMaxHeight()
                        )
                    }
                }
            }
        }
    }

    // Storage Permission Confirmation Dialog
    if (showStoragePermDialog && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        AlertDialog(
            onDismissRequest = { showStoragePermDialog = false },
            title = { Text("All Files Access") },
            text = {
                Text("This opens Android Settings so you can grant All Files Access permission for this app.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showStoragePermDialog = false
                        val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                            data = Uri.parse("package:${context.packageName}")
                        }
                        context.startActivity(intent)
                    }
                ) { Text("Open Settings") }
            },
            dismissButton = {
                TextButton(onClick = { showStoragePermDialog = false }) { Text("Cancel") }
            }
        )
    }

    // File Action Sheet (Copy, Move, Rename, ZIP, Delete, Edit, Inspect APK/ZIP, Hash)
    selectedEntry?.let { entry ->
        val file = entry.file
        val isArchive = file.extension.lowercase() in listOf("apk", "zip", "jar", "obb")
        ModalBottomSheet(onDismissRequest = { selectedEntry = null }) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(entry.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "${StorageScanner.formatSize(entry.sizeBytes)} • ${entry.percentOfParent.toInt()}%",
                    style = MaterialTheme.typography.bodySmall
                )
                HorizontalDivider()
                MenuActionRow("Copy to other pane (${oppositeDir().name})") {
                    val ok = FileOps.copyItem(file, oppositeDir())
                    statusMessage = if (ok) "Copied ${file.name}" else "Copy failed"
                    StorageScanner.invalidateCache()
                    refreshTrigger++
                    selectedEntry = null
                }
                MenuActionRow("Move to other pane (${oppositeDir().name})") {
                    val ok = FileOps.moveItem(file, oppositeDir())
                    statusMessage = if (ok) "Moved ${file.name}" else "Move failed"
                    StorageScanner.invalidateCache()
                    refreshTrigger++
                    selectedEntry = null
                }
                MenuActionRow("Zip to other pane (${oppositeDir().name})") {
                    val destZip = File(oppositeDir(), "${file.nameWithoutExtension}.zip")
                    val ok = FileOps.zipItems(listOf(file), destZip)
                    statusMessage = if (ok) "Zipped to ${destZip.name}" else "ZIP failed"
                    StorageScanner.invalidateCache()
                    refreshTrigger++
                    selectedEntry = null
                }
                MenuActionRow("Rename") {
                    renameTarget = file
                    renameInput = file.name
                    selectedEntry = null
                }
                if (file.isFile) {
                    MenuActionRow("Open in Text / Code Editor") {
                        editorFile = file
                        editorText = FileOps.readTextSafe(file)
                        selectedEntry = null
                    }
                    if (isArchive) {
                        MenuActionRow("Deep Inspect APK / ZIP") {
                            apkReport = file to FileOps.inspectApkOrZip(file)
                            selectedEntry = null
                        }
                        MenuActionRow("Extract Archive to Other Pane") {
                            val outDir = File(oppositeDir(), file.nameWithoutExtension)
                            val ok = FileOps.extractArchive(file, outDir)
                            statusMessage = if (ok) "Extracted to ${outDir.name}" else "Extract failed"
                            StorageScanner.invalidateCache()
                            refreshTrigger++
                            selectedEntry = null
                        }
                    }
                    MenuActionRow("Calculate MD5 / SHA-256") {
                        val md5 = FileOps.computeHash(file, "MD5")
                        val sha = FileOps.computeHash(file, "SHA-256")
                        hashResult = file.name to "MD5: $md5\n\nSHA-256: $sha"
                        selectedEntry = null
                    }
                }
                MenuActionRow("Delete") {
                    val ok = FileOps.deleteItem(file)
                    statusMessage = if (ok) "Deleted ${file.name}" else "Delete failed"
                    StorageScanner.invalidateCache()
                    refreshTrigger++
                    selectedEntry = null
                }
            }
        }
    }

    // Menu Sheet
    if (showMenuSheet) {
        ModalBottomSheet(onDismissRequest = { showMenuSheet = false }) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("File Tools", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                MenuActionRow("Open Manage Storage") {
                    currentTab = 1
                    showMenuSheet = false
                }
                MenuActionRow("New Folder in Active Pane") {
                    currentTab = 0
                    showMenuSheet = false
                    showNewFolderDialog = true
                }
                MenuActionRow("Batch Rename Files in Active Pane") {
                    currentTab = 0
                    showMenuSheet = false
                    showBatchRenameDialog = true
                }
                MenuActionRow("Toggle Multi-Select Mode") {
                    currentTab = 0
                    multiSelectMode = !multiSelectMode
                    if (!multiSelectMode) selectedPaths = emptySet()
                    showMenuSheet = false
                }
                MenuActionRow("Refresh Storage View") {
                    StorageScanner.invalidateCache()
                    refreshTrigger++
                    statusMessage = "Refreshed both panes"
                    showMenuSheet = false
                }
                MenuActionRow("Settings & Pane Controls") {
                    showMenuSheet = false
                    showSettingsDialog = true
                }
            }
        }
    }

    // Built-in Text / Code Editor Dialog
    editorFile?.let { file ->
        AlertDialog(
            onDismissRequest = { editorFile = null },
            title = { Text("Editor: ${file.name}") },
            text = {
                OutlinedTextField(
                    value = editorText,
                    onValueChange = { editorText = it },
                    textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.fillMaxWidth().height(300.dp)
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val ok = FileOps.writeTextSafe(file, editorText)
                    statusMessage = if (ok) "Saved ${file.name}" else "Save failed"
                    StorageScanner.invalidateCache()
                    refreshTrigger++
                    editorFile = null
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { editorFile = null }) { Text("Close") }
            }
        )
    }

    // Deep APK / Archive Inspector Dialog
    apkReport?.let { (file, report) ->
        AlertDialog(
            onDismissRequest = { apkReport = null },
            title = { Text("Inspect: ${file.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Entries: ${report.entryCount}  |  DEX: ${report.dexCount}\n" +
                            "Manifest: ${if (report.hasManifest) "YES" else "NO"}  |  " +
                            "resources.arsc: ${if (report.hasResourcesArsc) "YES" else "NO"}  |  " +
                            "Signed (META-INF): ${if (report.hasSignatureMetaInf) "YES" else "NO"}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace
                    )
                    HorizontalDivider()
                    LazyColumn(modifier = Modifier.height(240.dp)) {
                        items(report.topEntries) { line ->
                            Text(
                                line,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(vertical = 2.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { apkReport = null }) { Text("Close") }
            }
        )
    }

    // Hash Result Dialog
    hashResult?.let { (name, hashes) ->
        AlertDialog(
            onDismissRequest = { hashResult = null },
            title = { Text("Hashes: $name") },
            text = { Text(hashes, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) },
            confirmButton = { TextButton(onClick = { hashResult = null }) { Text("OK") } }
        )
    }

    // Rename Dialog
    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename") },
            text = {
                OutlinedTextField(value = renameInput, onValueChange = { renameInput = it }, singleLine = true)
            },
            confirmButton = {
                TextButton(onClick = {
                    val ok = FileOps.renameItem(target, renameInput)
                    statusMessage = if (ok) "Renamed to $renameInput" else "Rename failed"
                    StorageScanner.invalidateCache()
                    refreshTrigger++
                    renameTarget = null
                }) { Text("Rename") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancel") } }
        )
    }

    // New Folder Dialog
    if (showNewFolderDialog) {
        AlertDialog(
            onDismissRequest = { showNewFolderDialog = false },
            title = { Text("New Folder") },
            text = {
                OutlinedTextField(value = newFolderName, onValueChange = { newFolderName = it }, singleLine = true)
            },
            confirmButton = {
                TextButton(onClick = {
                    val ok = FileOps.createFolder(currentDir(), newFolderName)
                    statusMessage = if (ok) "Created $newFolderName" else "Failed to create folder"
                    newFolderName = ""
                    StorageScanner.invalidateCache()
                    refreshTrigger++
                    showNewFolderDialog = false
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showNewFolderDialog = false }) { Text("Cancel") } }
        )
    }

    // Batch Rename Dialog
    if (showBatchRenameDialog) {
        AlertDialog(
            onDismissRequest = { showBatchRenameDialog = false },
            title = { Text("Batch Rename Prefix") },
            text = {
                OutlinedTextField(value = batchPrefix, onValueChange = { batchPrefix = it }, singleLine = true)
            },
            confirmButton = {
                TextButton(onClick = {
                    val count = FileOps.batchRenamePrefix(currentDir(), batchPrefix)
                    statusMessage = "Renamed $count files"
                    StorageScanner.invalidateCache()
                    refreshTrigger++
                    showBatchRenameDialog = false
                }) { Text("Apply") }
            },
            dismissButton = { TextButton(onClick = { showBatchRenameDialog = false }) { Text("Cancel") } }
        )
    }

    // Settings Dialog
    if (showSettingsDialog) {
        AlertDialog(
            onDismissRequest = { showSettingsDialog = false },
            title = { Text("Visual File Manager Settings") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Green Folder Storage Bar", modifier = Modifier.weight(1f))
                        Switch(
                            checked = settings.showGreenStorageBar,
                            onCheckedChange = { settings = settings.copy(showGreenStorageBar = it) }
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Show Hidden Files", modifier = Modifier.weight(1f))
                        Switch(
                            checked = settings.showHiddenFiles,
                            onCheckedChange = { settings = settings.copy(showHiddenFiles = it) }
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Auto-Sign APK Option", modifier = Modifier.weight(1f))
                        Switch(
                            checked = settings.autoSignApk,
                            onCheckedChange = { settings = settings.copy(autoSignApk = it) }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSettingsDialog = false }) { Text("Save") }
            }
        )
    }
}

@Composable
private fun MenuActionRow(label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.ChevronRight, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(label)
    }
}

@Composable
private fun FilePane(
    title: String,
    currentPath: String,
    items: List<FileEntry>,
    showGreenBar: Boolean,
    multiSelectMode: Boolean,
    selectedPaths: Set<String>,
    onToggleSelect: (String) -> Unit,
    onNavigate: (String) -> Unit,
    onAction: (FileEntry) -> Unit,
    modifier: Modifier = Modifier
) {
    val currentFile = File(currentPath)
    Column(modifier = modifier.padding(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (currentFile.parentFile != null) {
                IconButton(onClick = { onNavigate(currentFile.parentFile!!.absolutePath) }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.ArrowUpward, contentDescription = "Up")
                }
            }
            Text("$title: $currentPath", style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(items, key = { it.file.absolutePath }) { entry ->
                val fillFraction = (entry.percentOfParent / 100f).coerceIn(0f, 1f)
                val isSelected = entry.file.absolutePath in selectedPaths
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        )
                        .clickable {
                            if (multiSelectMode) {
                                onToggleSelect(entry.file.absolutePath)
                            } else if (entry.isDirectory) {
                                onNavigate(entry.file.absolutePath)
                            } else {
                                onAction(entry)
                            }
                        }
                ) {
                    if (entry.isDirectory && showGreenBar && fillFraction > 0f && !isSelected) {
                        Row(modifier = Modifier.matchParentSize()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(fillFraction)
                                    .background(Color(0xFF2E7D32).copy(alpha = 0.35f))
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (multiSelectMode) {
                            Checkbox(
                                checked = isSelected,
                                onCheckedChange = { onToggleSelect(entry.file.absolutePath) },
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        Icon(
                            imageVector = if (entry.isDirectory) Icons.Default.Folder else Icons.Default.InsertDriveFile,
                            contentDescription = null,
                            tint = if (entry.isDirectory) Color(0xFF1B5E20) else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                            Text(
                                text = "${StorageScanner.formatSize(entry.sizeBytes)} • ${entry.percentOfParent.toInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (entry.isDirectory) Color(0xFF1B5E20) else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (entry.isDirectory && !multiSelectMode) {
                            IconButton(onClick = { onAction(entry) }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Default.MoreVert, contentDescription = "Folder Options", modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
