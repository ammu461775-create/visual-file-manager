package com.visualfilemanager.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.visualfilemanager.model.FileEntry
import com.visualfilemanager.model.ManagerSettings
import com.visualfilemanager.model.PaneMode
import com.visualfilemanager.util.StorageScanner
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VisualFileManagerApp() {
    val context = LocalContext.current
    var settings by remember { mutableStateOf(ManagerSettings()) }
    var leftPath by remember { mutableStateOf(settings.defaultStorageRoot) }
    var rightPath by remember { mutableStateOf("${settings.defaultStorageRoot}/Download") }
    var activePane by remember { mutableIntStateOf(0) }
    var showMenuSheet by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf("Ready - MT Manager style layout") }

    val leftItems = remember(leftPath, settings.showHiddenFiles) {
        StorageScanner.scanDirectory(File(leftPath), settings.showHiddenFiles)
    }
    val rightItems = remember(rightPath, settings.showHiddenFiles) {
        StorageScanner.scanDirectory(File(rightPath), settings.showHiddenFiles)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Visual File Manager", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = { showMenuSheet = true }) {
                        Icon(Icons.Default.Menu, contentDescription = "MT Menu")
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            val nextMode = if (settings.paneMode == PaneMode.DUAL) PaneMode.SINGLE else PaneMode.DUAL
                            settings = settings.copy(paneMode = nextMode)
                        }
                    ) {
                        Icon(
                            imageVector = if (settings.paneMode == PaneMode.DUAL) Icons.Default.ViewStream else Icons.Default.VerticalSplit,
                            contentDescription = "Toggle Single/Dual Pane"
                        )
                    }
                    IconButton(onClick = { showSettingsDialog = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 2.dp) {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Text(statusMessage, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                    if (settings.paneMode == PaneMode.DUAL) {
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
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = settings.paneMode == PaneMode.SINGLE,
                    onClick = { settings = settings.copy(paneMode = PaneMode.SINGLE) },
                    label = { Text("Single Pane") }
                )
                FilterChip(
                    selected = settings.paneMode == PaneMode.DUAL,
                    onClick = { settings = settings.copy(paneMode = PaneMode.DUAL) },
                    label = { Text("Dual Pane") }
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    AssistChip(
                        onClick = {
                            val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                                data = Uri.parse("package:${context.packageName}")
                            }
                            context.startActivity(intent)
                        },
                        label = { Text("All Files") }
                    )
                }
            }

            if (settings.paneMode == PaneMode.SINGLE) {
                FilePane(
                    title = if (activePane == 0) "Pane 1" else "Pane 2",
                    currentPath = if (activePane == 0) leftPath else rightPath,
                    items = if (activePane == 0) leftItems else rightItems,
                    showGreenBar = settings.showGreenStorageBar,
                    onNavigate = { newPath ->
                        if (activePane == 0) leftPath = newPath else rightPath = newPath
                    },
                    onAction = { entry ->
                        statusMessage = "Selected: ${entry.name} (${StorageScanner.formatSize(entry.sizeBytes)})"
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Row(modifier = Modifier.fillMaxSize()) {
                    FilePane(
                        title = "Left Pane",
                        currentPath = leftPath,
                        items = leftItems,
                        showGreenBar = settings.showGreenStorageBar,
                        onNavigate = { leftPath = it; activePane = 0 },
                        onAction = { entry ->
                            activePane = 0
                            statusMessage = "L: ${entry.name} (${StorageScanner.formatSize(entry.sizeBytes)})"
                        },
                        modifier = Modifier.weight(settings.dualSplitRatio).fillMaxHeight()
                    )
                    VerticalDivider()
                    FilePane(
                        title = "Right Pane",
                        currentPath = rightPath,
                        items = rightItems,
                        showGreenBar = settings.showGreenStorageBar,
                        onNavigate = { rightPath = it; activePane = 1 },
                        onAction = { entry ->
                            activePane = 1
                            statusMessage = "R: ${entry.name} (${StorageScanner.formatSize(entry.sizeBytes)})"
                        },
                        modifier = Modifier.weight((1f - settings.dualSplitRatio).coerceAtLeast(0.25f)).fillMaxHeight()
                    )
                }
            }
        }
    }

    if (showMenuSheet) {
        ModalBottomSheet(onDismissRequest = { showMenuSheet = false }) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("MT Manager Menu", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                MenuActionRow("APK Tools (Manifest / DEX / Sign Placeholder)") {
                    statusMessage = "APK Tools module queued for full Smali/ARSC integration"
                    showMenuSheet = false
                }
                MenuActionRow("Batch Rename & Hash Check") {
                    statusMessage = "Batch Rename ready"
                    showMenuSheet = false
                }
                MenuActionRow("Archive Extractor (ZIP / APK / JAR)") {
                    statusMessage = "Archive tool ready"
                    showMenuSheet = false
                }
                MenuActionRow("Settings & Pane Controls") {
                    showMenuSheet = false
                    showSettingsDialog = true
                }
            }
        }
    }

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
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                        .clickable {
                            if (entry.isDirectory) onNavigate(entry.file.absolutePath) else onAction(entry)
                        }
                ) {
                    if (entry.isDirectory && showGreenBar) {
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .fillMaxWidth(fillFraction)
                                .background(Color(0xFF2E7D32).copy(alpha = 0.35f))
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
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
                    }
                }
            }
        }
    }
}
