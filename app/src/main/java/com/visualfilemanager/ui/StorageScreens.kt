package com.visualfilemanager.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.visualfilemanager.util.FileOps
import com.visualfilemanager.util.ScanProgress
import com.visualfilemanager.util.StorageAnalyzer
import com.visualfilemanager.util.StorageOverview
import com.visualfilemanager.util.StorageScanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private enum class StorageRoute { MANAGE, DETAILS, FILE_LIST }

@Composable
fun StorageHubScreen(
    onStatus: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cached = remember { StorageAnalyzer.getCachedOverview() }
    var route by remember { mutableStateOf(StorageRoute.MANAGE) }
    var overview by remember { mutableStateOf<StorageOverview?>(cached) }
    var isScanning by remember { mutableStateOf(cached == null) }
    var forceRescan by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(ScanProgress()) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var drillTitle by remember { mutableStateOf("") }
    var drillFiles by remember { mutableStateOf<List<File>>(emptyList()) }

    var viewerImage by remember { mutableStateOf<File?>(null) }
    var viewerVideo by remember { mutableStateOf<File?>(null) }
    var actionFile by remember { mutableStateOf<File?>(null) }
    var extractFile by remember { mutableStateOf<File?>(null) }
    var hashInfo by remember { mutableStateOf<Pair<String, String>?>(null) }

    fun pushStatus(msg: String) {
        onStatus(msg)
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
    }

    LaunchedEffect(refreshKey) {
        if (overview != null && !forceRescan) {
            isScanning = false
            return@LaunchedEffect
        }
        isScanning = true
        progress = ScanProgress(0, "Starting scan...", 0)
        val shouldForce = forceRescan
        forceRescan = false
        if (shouldForce) {
            StorageAnalyzer.clearCache()
        }
        overview = withContext(Dispatchers.IO) {
            StorageAnalyzer.analyze(forceRescan = shouldForce) { p ->
                progress = p
            }
        }
        isScanning = false
    }

    fun openStorageFile(file: File) {
        when (file.extension.lowercase()) {
            "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic" -> viewerImage = file
            "mp4", "mkv", "avi", "mov", "webm", "flv", "3gp", "ts", "m4v" -> viewerVideo = file
            "zip", "apk", "apks", "xapk", "jar", "obb", "7z", "rar", "tar", "gz" -> extractFile = file
            "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "rtf", "odt" -> openFileWithExternalApp(context, file)
            else -> actionFile = file
        }
    }

    if (isScanning || overview == null) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    "Scanning storage... ${progress.percent}%",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                LinearProgressIndicator(
                    progress = { (progress.percent / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(6.dp))
                )
                Text(
                    "Files scanned: ${progress.scannedFiles}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    progress.currentPath,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        return
    }

    val data = overview!!

    when (route) {
        StorageRoute.MANAGE -> ManageStorageView(
            data = data,
            onOpenDetails = { route = StorageRoute.DETAILS },
            onOpenList = { title, files ->
                drillTitle = title
                drillFiles = files
                route = StorageRoute.FILE_LIST
            },
            onRefresh = {
                forceRescan = true
                refreshKey++
            }
        )
        StorageRoute.DETAILS -> StorageDetailsView(
            data = data,
            onBack = { route = StorageRoute.MANAGE },
            onOpenCategory = { title, files ->
                drillTitle = title
                drillFiles = files
                route = StorageRoute.FILE_LIST
            }
        )
        StorageRoute.FILE_LIST -> CategoryFilesView(
            title = drillTitle,
            files = drillFiles,
            onBack = { route = StorageRoute.MANAGE },
            onOpenFile = { openStorageFile(it) },
            onMoreActions = { actionFile = it },
            onMoveToTrash = { file ->
                scope.launch {
                    val trashed = withContext(Dispatchers.IO) { StorageAnalyzer.moveToRecycleBin(file) }
                    val ok = trashed != null
                    if (ok && trashed != null) {
                        StorageAnalyzer.onFileMovedToTrash(file, trashed)
                        StorageScanner.invalidateCache()
                        overview = StorageAnalyzer.getCachedOverview()
                    }
                    pushStatus(if (ok) "Moved to Recycle bin: ${file.name}" else "Failed: ${file.name}")
                    drillFiles = drillFiles.filterNot { it.absolutePath == file.absolutePath }
                }
            },
            onDeleteForever = { file ->
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { FileOps.deleteItem(file) }
                    if (ok) {
                        StorageAnalyzer.onFileDeletedForever(file)
                        StorageScanner.invalidateCache()
                        overview = StorageAnalyzer.getCachedOverview()
                    }
                    pushStatus(if (ok) "Deleted: ${file.name}" else "Delete failed")
                    drillFiles = drillFiles.filterNot { it.absolutePath == file.absolutePath }
                }
            }
        )
    }

    viewerImage?.let { ImageViewerDialog(file = it, onDismiss = { viewerImage = null }) }
    viewerVideo?.let { VideoPlayerDialog(file = it, onDismiss = { viewerVideo = null }) }

    extractFile?.let { file ->
        AlertDialog(
            onDismissRequest = { extractFile = null },
            title = { Text("Extract ${file.name}?") },
            text = { Text("Extract archive to a folder beside it?") },
            confirmButton = {
                TextButton(onClick = {
                    val target = file
                    extractFile = null
                    onStatus("Extracting ${target.name}...")
                    scope.launch {
                        val outDir = File(target.parentFile, target.nameWithoutExtension)
                        val ok = withContext(Dispatchers.IO) { FileOps.extractArchive(target, outDir) }
                        StorageScanner.invalidateCache()
                        pushStatus(if (ok) "Extracted to ${outDir.name}" else "Extract failed")
                    }
                }) { Text("Extract Here") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { actionFile = file; extractFile = null }) { Text("More") }
                    TextButton(onClick = { extractFile = null }) { Text("Cancel") }
                }
            }
        )
    }

    actionFile?.let { file ->
        val meta = FileOps.fileTypeInfo(file)
        AlertDialog(
            onDismissRequest = { actionFile = null },
            title = { Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${meta.label} • ${StorageScanner.formatSize(file.length())}", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = {
                        actionFile = null
                        openFileWithExternalApp(context, file)
                    }) { Text("Open with external app") }
                    TextButton(onClick = {
                        actionFile = null
                        scope.launch {
                            val md5 = withContext(Dispatchers.IO) { FileOps.computeHash(file, "MD5") }
                            val sha = withContext(Dispatchers.IO) { FileOps.computeHash(file, "SHA-256") }
                            hashInfo = file.name to "MD5: $md5\n\nSHA-256: $sha"
                        }
                    }) { Text("MD5 / SHA-256") }
                    TextButton(onClick = {
                        actionFile = null
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) { FileOps.deleteItem(file) }
                            if (ok) {
                                StorageAnalyzer.onFileDeletedForever(file)
                                StorageScanner.invalidateCache()
                                overview = StorageAnalyzer.getCachedOverview()
                                drillFiles = drillFiles.filterNot { it.absolutePath == file.absolutePath }
                            }
                            pushStatus(if (ok) "Deleted ${file.name}" else "Delete failed")
                        }
                    }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = { TextButton(onClick = { actionFile = null }) { Text("Close") } }
        )
    }

    hashInfo?.let { (name, hashes) ->
        AlertDialog(
            onDismissRequest = { hashInfo = null },
            title = { Text("Hashes: $name") },
            text = { Text(hashes, style = MaterialTheme.typography.bodySmall) },
            confirmButton = { TextButton(onClick = { hashInfo = null }) { Text("OK") } }
        )
    }
}

@Composable
private fun ManageStorageView(
    data: StorageOverview,
    onOpenDetails: () -> Unit,
    onOpenList: (String, List<File>) -> Unit,
    onRefresh: () -> Unit
) {
    val dupFiles = data.duplicateGroups.flatten()
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenDetails),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Internal storage", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Icon(Icons.Default.ChevronRight, contentDescription = "Details")
                    }
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text("${data.usedPercent}%", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(6.dp))
                        Text("used", modifier = Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.weight(1f))
                        Text(
                            "${StorageScanner.formatSize(data.usedBytes)} / ${StorageScanner.formatSize(data.totalBytes)}",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(bottom = 6.dp)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(14.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth((data.usedPercent / 100f).coerceIn(0f, 1f))
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(Color(0xFF4CAF50), Color(0xFFFFC107), Color(0xFFFF9800))
                                    )
                                )
                        )
                    }
                }
            }
        }

        item {
            StorageRowCard("Large files (>50 MB)", data.largeFiles.sumOf { it.length() }, Icons.Default.InsertDriveFile) {
                onOpenList("Large files", data.largeFiles)
            }
        }
        item {
            StorageRowCard("Duplicate files (${data.duplicateGroups.size} groups)", dupFiles.sumOf { it.length() }, Icons.Default.FileCopy) {
                onOpenList("Duplicate files", dupFiles)
            }
        }
        item {
            StorageRowCard("Recycle bin", data.recycleBinFiles.sumOf { it.length() }, Icons.Default.Delete) {
                onOpenList("Recycle bin", data.recycleBinFiles)
            }
        }
        item {
            StorageRowCard("Compressed files (${data.compressedFiles.size})", data.compressedFiles.sumOf { it.length() }, Icons.Default.FolderZip) {
                onOpenList("Compressed files", data.compressedFiles)
            }
        }
        item {
            StorageRowCard("Installation files (${data.apkFiles.size})", data.apkFiles.sumOf { it.length() }, Icons.Default.Android) {
                onOpenList("Installation files", data.apkFiles)
            }
        }
        item {
            OutlinedButton(onClick = onRefresh, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Refresh, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Rescan Storage")
            }
        }
    }
}

@Composable
private fun StorageDetailsView(
    data: StorageOverview,
    onBack: () -> Unit,
    onOpenCategory: (String, List<File>) -> Unit
) {
    val totalCat = data.categories.sumOf { it.sizeBytes }.coerceAtLeast(1L)
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") }
                Text("Storage details", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("${data.usedPercent}%", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(6.dp))
                    Text("used", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.weight(1f))
                    Text("${StorageScanner.formatSize(data.usedBytes)} / ${StorageScanner.formatSize(data.totalBytes)}")
                }
                Row(
                    modifier = Modifier.fillMaxWidth().height(16.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    data.categories.forEach { cat ->
                        val weight = (cat.sizeBytes.toFloat() / totalCat.toFloat()).coerceAtLeast(0.01f)
                        Box(modifier = Modifier.fillMaxHeight().weight(weight).background(Color(cat.colorHex)))
                    }
                }
            }
        }
        items(data.categories) { cat ->
            Card(
                modifier = Modifier.fillMaxWidth().clickable { onOpenCategory(cat.name, cat.files) },
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.size(12.dp).clip(CircleShape).background(Color(cat.colorHex)))
                    Spacer(Modifier.width(12.dp))
                    Text(cat.name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Text(StorageScanner.formatSize(cat.sizeBytes), style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.Default.ChevronRight, contentDescription = null)
                }
            }
        }
    }
}

@Composable
private fun CategoryFilesView(
    title: String,
    files: List<File>,
    onBack: () -> Unit,
    onOpenFile: (File) -> Unit,
    onMoreActions: (File) -> Unit,
    onMoveToTrash: (File) -> Unit,
    onDeleteForever: (File) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") }
            Text("$title (${files.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        if (files.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No files found")
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(files, key = { it.absolutePath }) { f ->
                    val meta = remember(f.absolutePath) { FileOps.fileTypeInfo(f) }
                    Card(
                        modifier = Modifier.fillMaxWidth().clickable { onOpenFile(f) },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        shape = RoundedCornerShape(4.dp)
                                    ) {
                                        Text(
                                            text = meta.badge,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                        )
                                    }
                                    Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                                }
                                Text(
                                    "${meta.label} • ${StorageScanner.formatSize(f.length())} • ${f.parent ?: ""}",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { onMoreActions(f) }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "More")
                            }
                            if (title == "Recycle bin") {
                                IconButton(onClick = { onDeleteForever(f) }) {
                                    Icon(Icons.Default.DeleteForever, contentDescription = "Delete Forever")
                                }
                            } else {
                                IconButton(onClick = { onMoveToTrash(f) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Move to Trash")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StorageRowCard(
    title: String,
    sizeBytes: Long,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null)
            Spacer(Modifier.width(12.dp))
            Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Text(StorageScanner.formatSize(sizeBytes), style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.width(4.dp))
            Icon(Icons.Default.ChevronRight, contentDescription = null)
        }
    }
}
