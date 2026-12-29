package com.visualfilemanager.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.graphics.drawable.toBitmap
import com.visualfilemanager.data.SmaliInstructionsData
import com.visualfilemanager.model.FileEntry
import com.visualfilemanager.model.ManagerSettings
import com.visualfilemanager.model.PaneMode
import com.visualfilemanager.util.ApkInspectionReport
import com.visualfilemanager.util.FileDetailsInfo
import com.visualfilemanager.util.FileOps
import com.visualfilemanager.util.InstalledApkInfo
import com.visualfilemanager.util.SortMode
import com.visualfilemanager.util.StorageScanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private enum class ApkSortMode(val label: String) {
    NAME("Name"),
    SIZE("Size"),
    PACKAGE("Package")
}

private data class ActivityLogItem(
    val time: String,
    val tag: String,
    val detail: String
)

private data class BadgePalette(
    val container: Color,
    val content: Color
)

private data class HintStepInfo(
    val key: String,
    val title: String,
    val body: String,
    val autoOpenMenu: Boolean = false
)

private fun badgePaletteFor(file: File, badge: String, darkTheme: Boolean): BadgePalette {
    val ext = file.extension.lowercase()
    return when {
        ext in setOf("apk", "apks", "xapk") || badge == "APK" ->
            if (darkTheme) BadgePalette(Color(0xFF143A24), Color(0xFF7CE8A4))
            else BadgePalette(Color(0xFFDFF6E7), Color(0xFF146C3B))
        ext in setOf("zip", "rar", "7z", "tar", "gz", "jar", "obb") ->
            if (darkTheme) BadgePalette(Color(0xFF2D1E47), Color(0xFFD1B3FF))
            else BadgePalette(Color(0xFFEDE4FF), Color(0xFF532A9C))
        ext in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic") ->
            if (darkTheme) BadgePalette(Color(0xFF17324A), Color(0xFF8CCBFF))
            else BadgePalette(Color(0xFFDDF0FF), Color(0xFF13558A))
        ext in setOf("mp4", "mkv", "avi", "mov", "webm", "flv", "3gp", "ts", "m4v") ->
            if (darkTheme) BadgePalette(Color(0xFF432B12), Color(0xFFFFC27A))
            else BadgePalette(Color(0xFFFFECD6), Color(0xFF8A4B08))
        ext in setOf("kt", "java", "py", "js", "html", "css", "json", "xml", "smali", "txt", "md", "log", "csv") ->
            if (darkTheme) BadgePalette(Color(0xFF13383A), Color(0xFF7AE5E8))
            else BadgePalette(Color(0xFFD8F5F6), Color(0xFF0E6166))
        else ->
            if (darkTheme) BadgePalette(Color(0xFF262D35), Color(0xFFD3DCE5))
            else BadgePalette(Color(0xFFE6ECE8), Color(0xFF2F3E35))
    }
}

private fun searchRecursiveEntries(
    rootDir: File,
    query: String,
    showHidden: Boolean,
    sortMode: SortMode,
    maxDepth: Int = 5,
    maxResults: Int = 250,
    isActiveCheck: () -> Boolean
): List<FileEntry> {
    if (!rootDir.exists() || !rootDir.isDirectory) return emptyList()
    val q = query.trim()
    if (q.isEmpty()) return emptyList()

    val matchedFiles = ArrayList<File>(64)
    val queue = ArrayDeque<Pair<File, Int>>()
    queue.add(rootDir to 0)

    while (queue.isNotEmpty() && isActiveCheck() && matchedFiles.size < maxResults) {
        val (dir, depth) = queue.removeFirst()
        val children = dir.listFiles() ?: continue
        for (child in children) {
            if (!isActiveCheck()) break
            if (!showHidden && child.name.startsWith(".")) continue
            if (child.name.contains(q, ignoreCase = true)) {
                matchedFiles.add(child)
                if (matchedFiles.size >= maxResults) break
            }
            if (child.isDirectory && depth < maxDepth) {
                queue.add(child to (depth + 1))
            }
        }
    }

    val parentSize = matchedFiles.sumOf { if (it.isFile) it.length() else 0L }.coerceAtLeast(1L)
    val entries = matchedFiles.map { file ->
        val sizeBytes = if (file.isFile) file.length() else 0L
        val pct = if (file.isFile) ((sizeBytes.toDouble() / parentSize.toDouble()) * 100.0).toFloat() else 0f
        FileEntry(
            file = file,
            name = file.name,
            isDirectory = file.isDirectory,
            sizeBytes = sizeBytes,
            percentOfParent = pct.coerceIn(0f, 100f),
            lastModified = file.lastModified()
        )
    }

    return when (sortMode) {
        SortMode.NAME_ASC -> entries.sortedWith(compareBy<FileEntry> { !it.isDirectory }.thenBy { it.name.lowercase() })
        SortMode.NAME_DESC -> entries.sortedWith(compareBy<FileEntry> { !it.isDirectory }.thenByDescending { it.name.lowercase() })
        SortMode.SIZE_DESC -> entries.sortedByDescending { it.sizeBytes }
        SortMode.SIZE_ASC -> entries.sortedBy { it.sizeBytes }
        SortMode.NUMBER_ASC -> entries.sortedWith(compareBy<FileEntry> { !it.isDirectory }.thenBy { it.name.lowercase() })
        else -> entries.sortedByDescending { it.lastModified }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VisualFileManagerApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val prefs = remember { context.getSharedPreferences("vfm_prefs", Context.MODE_PRIVATE) }
    val initialDarkTheme = remember { prefs.getBoolean("dark_theme", false) }
    val initialGreenBar = remember { prefs.getBoolean("green_storage_bar", false) }
    val initialHintsSeen = remember { prefs.getBoolean("hints_seen", false) }

    var settings by remember {
        mutableStateOf(
            ManagerSettings(
                darkTheme = initialDarkTheme,
                showGreenStorageBar = initialGreenBar
            )
        )
    }
    var leftStartupPath by remember { mutableStateOf(settings.defaultStorageRoot) }
    var rightStartupPath by remember { mutableStateOf("${settings.defaultStorageRoot}/Download") }

    var leftPath by remember { mutableStateOf(settings.defaultStorageRoot) }
    var rightPath by remember { mutableStateOf("${settings.defaultStorageRoot}/Download") }
    var activePane by remember { mutableIntStateOf(0) }
    var refreshTrigger by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var leftSortMode by remember { mutableStateOf(SortMode.NAME_ASC) }
    var rightSortMode by remember { mutableStateOf(SortMode.NAME_ASC) }
    var showSortSheet by remember { mutableStateOf(false) }
    var sortTargetPane by remember { mutableIntStateOf(0) }

    var themeOrigin by remember { mutableStateOf(Offset.Zero) }
    var waterDropKey by remember { mutableIntStateOf(0) }
    var waterDropColor by remember { mutableStateOf(Color.White) }

    var showFeatureHints by remember { mutableStateOf(!initialHintsSeen) }
    var hintStep by remember { mutableIntStateOf(0) }
    val hintBounds = remember { mutableStateMapOf<String, Rect>() }
    val featureHints = remember {
        listOf(
            HintStepInfo(
                key = "menu",
                title = "Menu (☰)",
                body = "Tap Menu to open Extract APK, Text Editor, Terminal, Activity Record, and Smali guide.\nThe menu sheet opens automatically here so you can explore every tool.",
                autoOpenMenu = true
            ),
            HintStepInfo(
                key = "theme",
                title = "Theme Toggle",
                body = "Switch between Light and Dark theme with a smooth ripple transition.\nYour theme choice is saved automatically across app restarts."
            ),
            HintStepInfo(
                key = "multiselect",
                title = "Multi-Select (☑)",
                body = "Select multiple files or folders to Copy, Move, ZIP, or Delete in one batch.\nActions target the opposite pane when using Dual mode."
            ),
            HintStepInfo(
                key = "split",
                title = "Single / Dual & Split",
                body = "Toggle Single or Dual panes and drag the split slider to resize both panels.\nScrolling or tapping an inactive pane focuses it right away."
            ),
            HintStepInfo(
                key = "refresh",
                title = "Quick Refresh (Swipe + Tap)",
                body = "Pull down OR tap the refresh icon in any pane header to refresh directory contents.\nCache invalidates automatically so new and renamed files appear fast."
            ),
            HintStepInfo(
                key = "settings",
                title = "Settings & APK Patterns",
                body = "Configure startup paths, storage permissions, APK export directory, and naming rules like {A}_{V}.\nTap the info icon inside Settings to inspect all supported placeholders."
            )
        )
    }

    var multiSelectMode by remember { mutableStateOf(false) }
    var selectedPaths by remember { mutableStateOf(setOf<String>()) }

    var showMenuSheet by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showApkPatternInfoDialog by remember { mutableStateOf(false) }
    var showStoragePermDialog by remember { mutableStateOf(false) }
    var selectedEntry by remember { mutableStateOf<FileEntry?>(null) }
    var detailsTarget by remember { mutableStateOf<FileDetailsInfo?>(null) }

    var imageViewerFile by remember { mutableStateOf<File?>(null) }
    var videoPlayerFile by remember { mutableStateOf<File?>(null) }
    var archiveExtractTarget by remember { mutableStateOf<FileEntry?>(null) }

    var isEditorOpen by remember { mutableStateOf(false) }
    var editorFile by remember { mutableStateOf<File?>(null) }
    var editorValue by remember { mutableStateOf(TextFieldValue("")) }
    var editorOriginalText by remember { mutableStateOf("") }
    var undoStack by remember { mutableStateOf(listOf<String>()) }
    var redoStack by remember { mutableStateOf(listOf<String>()) }
    var editorWordWrap by remember { mutableStateOf(true) }
    var editorReadOnly by remember { mutableStateOf(false) }
    var editorShowLineNumbers by remember { mutableStateOf(true) }
    var editorFontSize by remember { mutableIntStateOf(15) }
    var editorCharset by remember { mutableStateOf("UTF-8") }
    var editorLinebreak by remember { mutableStateOf("Unix-like (LF)") }
    var showEditorSearch by remember { mutableStateOf(false) }
    var editorSearchQuery by remember { mutableStateOf("") }
    var showJumpLineDialog by remember { mutableStateOf(false) }
    var jumpLineInput by remember { mutableStateOf("1") }
    var showSaveAsDialog by remember { mutableStateOf(false) }
    var saveAsNameInput by remember { mutableStateOf("untitled.txt") }
    var showEditorInfoDialog by remember { mutableStateOf(false) }
    var showEditorStatsDialog by remember { mutableStateOf(false) }
    var showEditorPrefsDialog by remember { mutableStateOf(false) }
    var editorDoubleConfirmExit by remember { mutableStateOf(false) }
    var editorLineActionSheet by remember { mutableStateOf(false) }

    var showExtractApkDialog by remember { mutableStateOf(false) }
    var showTerminalDialog by remember { mutableStateOf(false) }
    var showTerminalTipDialog by remember { mutableStateOf(false) }
    var showActivityRecordDialog by remember { mutableStateOf(false) }
    var activityLogs by remember { mutableStateOf(listOf<ActivityLogItem>()) }
    var showSmaliDialog by remember { mutableStateOf(false) }

    var apkReport by remember { mutableStateOf<Pair<File, ApkInspectionReport>?>(null) }
    var hashResult by remember { mutableStateOf<Pair<String, String>?>(null) }
    var renameTarget by remember { mutableStateOf<File?>(null) }
    var renameInput by remember { mutableStateOf("") }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }
    var showBatchRenameDialog by remember { mutableStateOf(false) }
    var batchPrefix by remember { mutableStateOf("VFM_") }
    var statusMessage by remember { mutableStateOf("Ready") }
    var currentTab by remember { mutableIntStateOf(0) }

    var lastBackPressMs by remember { mutableLongStateOf(0L) }
    var exitToast by remember { mutableStateOf<Toast?>(null) }

    var leftItems by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var rightItems by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var isScanningLeft by remember { mutableStateOf(false) }
    var isScanningRight by remember { mutableStateOf(false) }

    fun persistDarkTheme(enabled: Boolean) {
        prefs.edit().putBoolean("dark_theme", enabled).apply()
    }

    fun persistGreenBar(enabled: Boolean) {
        prefs.edit().putBoolean("green_storage_bar", enabled).apply()
    }

    fun completeHintsTour() {
        showFeatureHints = false
        hintStep = 0
        showMenuSheet = false
        prefs.edit().putBoolean("hints_seen", true).apply()
    }

    LaunchedEffect(showFeatureHints, hintStep, currentTab, isEditorOpen, showSettingsDialog) {
        val activeHint = currentTab == 0 && showFeatureHints && !isEditorOpen && !showSettingsDialog
        if (!activeHint) {
            return@LaunchedEffect
        }
        val step = featureHints[hintStep.coerceIn(0, featureHints.lastIndex)]
        showMenuSheet = step.autoOpenMenu
    }

    fun recordActivity(tag: String, detail: String) {
        val stamp = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        activityLogs = (listOf(ActivityLogItem(stamp, tag, detail)) + activityLogs).take(120)
    }

    fun normalizePath(path: String): String = File(path).absolutePath.trimEnd('/').ifEmpty { "/" }

    fun copyPathToClipboard(path: String, label: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, path))
        Toast.makeText(context, "Copied $label path", Toast.LENGTH_SHORT).show()
        statusMessage = "Copied: $path"
        recordActivity("CopyPath", path)
    }

    fun showStatusAndToast(tag: String, msg: String, duration: Int = Toast.LENGTH_SHORT) {
        statusMessage = msg
        recordActivity(tag, msg)
        Toast.makeText(context, msg, duration).show()
    }

    fun triggerPaneRefresh(paneLabel: String) {
        StorageScanner.invalidateCache()
        refreshTrigger++
        statusMessage = "Refreshed $paneLabel"
        recordActivity("Refresh", paneLabel)
    }

    fun openFileInEditor(file: File?) {
        val initial = if (file != null && file.exists()) FileOps.readTextSafe(file) else ""
        editorFile = file
        editorValue = TextFieldValue(initial, TextRange(0))
        editorOriginalText = initial
        editorCharset = "UTF-8"
        editorLinebreak = if (initial.contains("\r\n")) "Windows (CRLF)" else "Unix-like (LF)"
        undoStack = emptyList()
        redoStack = emptyList()
        editorReadOnly = false
        showEditorSearch = false
        editorSearchQuery = ""
        editorLineActionSheet = false
        showEditorInfoDialog = false
        showEditorStatsDialog = false
        isEditorOpen = true
        recordActivity("Editor", "Opened ${file?.name ?: "untitled"}")
    }

    fun handleOpenFile(entry: FileEntry) {
        val file = entry.file
        when (file.extension.lowercase()) {
            "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic" -> {
                imageViewerFile = file
                recordActivity("Image", "Opened ${file.name}")
            }
            "mp4", "mkv", "avi", "mov", "webm", "flv", "3gp", "ts", "m4v" -> {
                videoPlayerFile = file
                recordActivity("Video", "Playing ${file.name}")
            }
            "zip", "apk", "apks", "xapk", "jar", "obb", "7z", "rar", "tar", "gz" -> {
                archiveExtractTarget = entry
                recordActivity("Archive", "Prompted extract for ${file.name}")
            }
            "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "rtf", "odt" -> {
                openFileWithExternalApp(context, file)
                recordActivity("Doc", "Opened ${file.name}")
            }
            "txt", "md", "log", "json", "xml", "kt", "java", "py", "js", "html", "css", "smali", "csv" -> {
                openFileInEditor(file)
            }
            else -> {
                selectedEntry = entry
            }
        }
    }

    fun closeEditor() {
        isEditorOpen = false
        editorFile = null
        showEditorSearch = false
        editorLineActionSheet = false
        showEditorInfoDialog = false
        showEditorStatsDialog = false
    }

    LaunchedEffect(Unit) {
        val root = File(settings.defaultStorageRoot)
        val leftStart = File(leftStartupPath).takeIf { it.exists() && it.isDirectory } ?: root
        val rightStart = File(rightStartupPath).takeIf { it.exists() && it.isDirectory } ?: root
        leftPath = leftStart.absolutePath
        rightPath = rightStart.absolutePath
        recordActivity("App", "Visual File Manager started")
    }

    // Left pane scanner (recursive search when searchQuery is non-blank)
    LaunchedEffect(leftPath, settings.showHiddenFiles, refreshTrigger, searchQuery, leftSortMode) {
        isScanningLeft = true
        val query = searchQuery.trim()
        val currentSort = leftSortMode
        val rootSearchDir = File(settings.defaultStorageRoot).takeIf { it.exists() } ?: File(leftPath)

        val fastEntries = withContext(Dispatchers.IO) {
            if (query.isNotEmpty()) {
                searchRecursiveEntries(
                    rootDir = rootSearchDir,
                    query = query,
                    showHidden = settings.showHiddenFiles,
                    sortMode = currentSort,
                    isActiveCheck = { isActive }
                )
            } else {
                StorageScanner.listDirectoryFast(File(leftPath), settings.showHiddenFiles, currentSort)
            }
        }
        if (!isActive) return@LaunchedEffect
        leftItems = fastEntries

        if (query.isEmpty()) {
            val sizedEntries = withContext(Dispatchers.IO) {
                StorageScanner.computeSizesForEntries(fastEntries, currentSort) { isActive }
            }
            if (!isActive) return@LaunchedEffect
            leftItems = sizedEntries
        }
        isScanningLeft = false
    }

    // Right pane scanner (recursive search when searchQuery is non-blank)
    LaunchedEffect(rightPath, settings.showHiddenFiles, refreshTrigger, searchQuery, rightSortMode, settings.paneMode) {
        if (settings.paneMode != PaneMode.DUAL && activePane != 1) return@LaunchedEffect
        isScanningRight = true
        val query = searchQuery.trim()
        val currentSort = rightSortMode
        val rootSearchDir = File(settings.defaultStorageRoot).takeIf { it.exists() } ?: File(rightPath)

        val fastEntries = withContext(Dispatchers.IO) {
            if (query.isNotEmpty()) {
                searchRecursiveEntries(
                    rootDir = rootSearchDir,
                    query = query,
                    showHidden = settings.showHiddenFiles,
                    sortMode = currentSort,
                    isActiveCheck = { isActive }
                )
            } else {
                StorageScanner.listDirectoryFast(File(rightPath), settings.showHiddenFiles, currentSort)
            }
        }
        if (!isActive) return@LaunchedEffect
        rightItems = fastEntries

        if (query.isEmpty()) {
            val sizedEntries = withContext(Dispatchers.IO) {
                StorageScanner.computeSizesForEntries(fastEntries, currentSort) { isActive }
            }
            if (!isActive) return@LaunchedEffect
            rightItems = sizedEntries
        }
        isScanningRight = false
    }

    fun currentDir(): File = File(if (activePane == 0) leftPath else rightPath)
    fun oppositeDir(): File = File(if (activePane == 0) rightPath else leftPath)

    fun toggleSelection(path: String) {
        selectedPaths = if (path in selectedPaths) selectedPaths - path else selectedPaths + path
    }

    fun clearSelection() {
        selectedPaths = emptySet()
        multiSelectMode = false
    }

    BackHandler(enabled = true) {
        when {
            showFeatureHints -> completeHintsTour()
            imageViewerFile != null -> imageViewerFile = null
            videoPlayerFile != null -> videoPlayerFile = null
            archiveExtractTarget != null -> archiveExtractTarget = null
            detailsTarget != null -> detailsTarget = null
            showEditorPrefsDialog -> showEditorPrefsDialog = false
            showEditorStatsDialog -> showEditorStatsDialog = false
            showEditorInfoDialog -> showEditorInfoDialog = false
            showSaveAsDialog -> showSaveAsDialog = false
            showJumpLineDialog -> showJumpLineDialog = false
            isEditorOpen -> closeEditor()
            showSmaliDialog -> showSmaliDialog = false
            showActivityRecordDialog -> showActivityRecordDialog = false
            showTerminalTipDialog -> showTerminalTipDialog = false
            showTerminalDialog -> showTerminalDialog = false
            showExtractApkDialog -> showExtractApkDialog = false
            selectedEntry != null -> selectedEntry = null
            apkReport != null -> apkReport = null
            hashResult != null -> hashResult = null
            renameTarget != null -> renameTarget = null
            showStoragePermDialog -> showStoragePermDialog = false
            showNewFolderDialog -> showNewFolderDialog = false
            showBatchRenameDialog -> showBatchRenameDialog = false
            showApkPatternInfoDialog -> showApkPatternInfoDialog = false
            showSettingsDialog -> showSettingsDialog = false
            showMenuSheet -> showMenuSheet = false
            showSortSheet -> showSortSheet = false
            multiSelectMode || selectedPaths.isNotEmpty() -> clearSelection()
            currentTab == 1 -> currentTab = 0
            else -> {
                val activePath = if (activePane == 0) leftPath else rightPath
                val activeFile = File(activePath)
                val rootNormalized = normalizePath(settings.defaultStorageRoot)
                val currentNormalized = normalizePath(activePath)
                val parentFile = activeFile.parentFile

                if (currentNormalized != rootNormalized && currentNormalized != "/" && parentFile != null && parentFile.exists()) {
                    val parentNorm = normalizePath(parentFile.absolutePath)
                    val targetPath = if (parentNorm == "/" && rootNormalized != "/") settings.defaultStorageRoot else parentFile.absolutePath
                    if (activePane == 0) leftPath = targetPath else rightPath = targetPath
                    statusMessage = "Back to ${File(targetPath).name.ifEmpty { "Home" }}"
                    recordActivity("Nav", "Back -> $targetPath")
                } else {
                    val now = System.currentTimeMillis()
                    if (now - lastBackPressMs <= 2000L) {
                        exitToast?.cancel()
                        (context as? Activity)?.finish()
                    } else {
                        lastBackPressMs = now
                        exitToast?.cancel()
                        val toast = Toast.makeText(context, "Press back again to exit", Toast.LENGTH_SHORT)
                        exitToast = toast
                        toast.show()
                    }
                }
            }
        }
    }

    val colorScheme = if (settings.darkTheme) {
        darkColorScheme(
            primary = Color(0xFF66BB6A),
            secondaryContainer = Color(0xFF1B5E20),
            background = Color(0xFF101316),
            onBackground = Color(0xFFE6EDF3),
            surface = Color(0xFF161A1E),
            onSurface = Color(0xFFE6EDF3),
            surfaceVariant = Color(0xFF22282E),
            onSurfaceVariant = Color(0xFFB8C4CE),
            surfaceContainerLowest = Color(0xFF0C0F12),
            surfaceContainerLow = Color(0xFF14181C),
            surfaceContainer = Color(0xFF1A1F24),
            surfaceContainerHigh = Color(0xFF21272D),
            surfaceContainerHighest = Color(0xFF2A3138)
        )
    } else {
        lightColorScheme(
            primary = Color(0xFF2E7D32),
            secondaryContainer = Color(0xFFC8E6C9),
            surfaceContainerHigh = Color(0xFFF3F6F4)
        )
    }

    val dialogContainer = colorScheme.surfaceContainerHigh
    val fullScreenDialogProps = remember {
        DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    }

    MaterialTheme(colorScheme = colorScheme) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val rootWidthPx = with(LocalDensity.current) { maxWidth.toPx() }
            val rootHeightPx = with(LocalDensity.current) { maxHeight.toPx() }

            Scaffold(
                topBar = {
                    TopAppBar(
                        title = {
                            if (currentTab == 0) {
                                Column(verticalArrangement = Arrangement.Center) {
                                    Text(
                                        text = "Visual File",
                                        fontSize = 14.sp,
                                        lineHeight = 15.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "Manager",
                                        fontSize = 13.sp,
                                        lineHeight = 14.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            } else {
                                Text(
                                    text = "Storage",
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        },
                        navigationIcon = {
                            IconButton(
                                onClick = { showMenuSheet = true },
                                modifier = Modifier.onGloballyPositioned { hintBounds["menu"] = it.boundsInRoot() }
                            ) {
                                Icon(Icons.Default.Menu, contentDescription = "Menu")
                            }
                        },
                        actions = {
                            IconButton(
                                modifier = Modifier.onGloballyPositioned { coords ->
                                    hintBounds["theme"] = coords.boundsInRoot()
                                    val pos = coords.positionInRoot()
                                    themeOrigin = Offset(
                                        x = pos.x + coords.size.width / 2f,
                                        y = pos.y + coords.size.height / 2f
                                    )
                                },
                                onClick = {
                                    val nextDark = !settings.darkTheme
                                    waterDropColor = if (nextDark) Color(0xFF121212) else Color(0xFFFFFDE7)
                                    waterDropKey++
                                    settings = settings.copy(darkTheme = nextDark)
                                    persistDarkTheme(nextDark)
                                    statusMessage = if (nextDark) "Dark theme enabled" else "Light theme enabled"
                                    recordActivity("Theme", if (nextDark) "Switched to Dark" else "Switched to Light")
                                }
                            ) {
                                Icon(
                                    imageVector = if (settings.darkTheme) Icons.Default.LightMode else Icons.Default.DarkMode,
                                    contentDescription = "Toggle Theme"
                                )
                            }

                            if (currentTab == 0) {
                                IconButton(
                                    modifier = Modifier.onGloballyPositioned { hintBounds["multiselect"] = it.boundsInRoot() },
                                    onClick = {
                                        if (multiSelectMode) clearSelection() else multiSelectMode = true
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
                            IconButton(
                                modifier = Modifier.onGloballyPositioned { hintBounds["settings"] = it.boundsInRoot() },
                                onClick = { showSettingsDialog = true }
                            ) {
                                Icon(Icons.Default.Settings, contentDescription = "Settings")
                            }
                        }
                    )
                },
                bottomBar = {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        if (currentTab == 0 && multiSelectMode) {
                            val activeItems = if (activePane == 0) leftItems else rightItems
                            val allSelected = activeItems.isNotEmpty() && activeItems.all { it.file.absolutePath in selectedPaths }
                            Surface(tonalElevation = 4.dp, color = colorScheme.secondaryContainer) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = colorScheme.primary.copy(alpha = 0.18f)
                                    ) {
                                        Text(
                                            "${selectedPaths.size} sel",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                    TextButton(
                                        onClick = {
                                            selectedPaths = if (allSelected) emptySet()
                                            else activeItems.map { it.file.absolutePath }.toSet()
                                        }
                                    ) { Text(if (allSelected) "None" else "All") }
                                    if (selectedPaths.isNotEmpty()) {
                                        TextButton(
                                            onClick = {
                                                val dest = oppositeDir()
                                                val paths = selectedPaths.toList()
                                                clearSelection()
                                                scope.launch {
                                                    val okCount = withContext(Dispatchers.IO) {
                                                        paths.count { FileOps.copyItem(File(it), dest) }
                                                    }
                                                    showStatusAndToast("Copy", "Copied $okCount/${paths.size} to ${dest.name}")
                                                    StorageScanner.invalidateCache()
                                                    refreshTrigger++
                                                }
                                            }
                                        ) { Text("Copy") }
                                        TextButton(
                                            onClick = {
                                                val dest = oppositeDir()
                                                val paths = selectedPaths.toList()
                                                clearSelection()
                                                scope.launch {
                                                    val okCount = withContext(Dispatchers.IO) {
                                                        paths.count { FileOps.moveItem(File(it), dest) }
                                                    }
                                                    showStatusAndToast("Move", "Moved $okCount/${paths.size} to ${dest.name}")
                                                    StorageScanner.invalidateCache()
                                                    refreshTrigger++
                                                }
                                            }
                                        ) { Text("Move") }
                                        TextButton(
                                            onClick = {
                                                val destZip = File(oppositeDir(), "archive_${System.currentTimeMillis()}.zip")
                                                val files = selectedPaths.map { File(it) }
                                                clearSelection()
                                                scope.launch {
                                                    val ok = withContext(Dispatchers.IO) { FileOps.zipItems(files, destZip) }
                                                    showStatusAndToast("ZIP", if (ok) "Zipped to ${destZip.name}" else "ZIP failed")
                                                    StorageScanner.invalidateCache()
                                                    refreshTrigger++
                                                }
                                            }
                                        ) { Text("ZIP") }
                                        TextButton(
                                            onClick = {
                                                val paths = selectedPaths.toList()
                                                clearSelection()
                                                scope.launch {
                                                    val okCount = withContext(Dispatchers.IO) {
                                                        paths.count { FileOps.deleteItem(File(it)) }
                                                    }
                                                    showStatusAndToast("Delete", "Deleted $okCount/${paths.size}")
                                                    StorageScanner.invalidateCache()
                                                    refreshTrigger++
                                                }
                                            }
                                        ) { Text("Delete", color = colorScheme.error) }
                                    }
                                }
                            }
                        }
                        Surface(
                            tonalElevation = 2.dp,
                            color = colorScheme.surfaceContainerLow
                        ) {
                            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(colorScheme.primary)
                                    )
                                    Text(
                                        statusMessage,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (searchQuery.isNotBlank()) {
                                        val count = if (activePane == 0) leftItems.size else rightItems.size
                                        Text(
                                            "$count matches",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colorScheme.primary
                                        )
                                    }
                                }
                                if (currentTab == 0 && settings.paneMode == PaneMode.DUAL) {
                                    val splitPct = (settings.dualSplitRatio * 100f).roundToInt()
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.onGloballyPositioned { hintBounds["split"] = it.boundsInRoot() }
                                    ) {
                                        Text("Split $splitPct%", style = MaterialTheme.typography.labelSmall)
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
                                onClick = { currentTab = 0; recordActivity("Tab", "Files") },
                                icon = { Icon(Icons.Default.Folder, contentDescription = "Files") },
                                label = { Text("Files") }
                            )
                            NavigationBarItem(
                                selected = currentTab == 1,
                                onClick = { currentTab = 1; recordActivity("Tab", "Storage") },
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

                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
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
                            IconButton(
                                onClick = {
                                    sortTargetPane = activePane
                                    showSortSheet = true
                                },
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(colorScheme.surfaceContainerHigh)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.FilterList,
                                    contentDescription = "Sort / Filter panels",
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Search,
                                        contentDescription = "Search",
                                        modifier = Modifier.size(18.dp),
                                        tint = colorScheme.onSurfaceVariant
                                    )
                                },
                                placeholder = { Text("Search", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                trailingIcon = {
                                    if (searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { searchQuery = "" }, modifier = Modifier.size(28.dp)) {
                                            Icon(Icons.Default.Clear, contentDescription = "Clear search", modifier = Modifier.size(16.dp))
                                        }
                                    }
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f).height(48.dp)
                            )
                        }

                        if (settings.paneMode == PaneMode.SINGLE) {
                            val singleTitle = if (activePane == 0) "Pane 1" else "Pane 2"
                            val singlePath = if (activePane == 0) leftPath else rightPath
                            FilePane(
                                title = singleTitle,
                                currentPath = singlePath,
                                rootPath = settings.defaultStorageRoot,
                                items = if (activePane == 0) leftItems else rightItems,
                                isRefreshing = if (activePane == 0) isScanningLeft else isScanningRight,
                                onRefresh = { triggerPaneRefresh(singleTitle) },
                                showGreenBar = settings.showGreenStorageBar,
                                darkTheme = settings.darkTheme,
                                isActivePane = true,
                                requireFirstTapFocus = false,
                                onFocusPane = { activePane = if (activePane == 0) 0 else 1 },
                                searchQuery = searchQuery,
                                onClearSearch = { searchQuery = "" },
                                multiSelectMode = multiSelectMode,
                                selectedPaths = selectedPaths,
                                onToggleSelect = { toggleSelection(it) },
                                onNavigate = { newPath ->
                                    if (activePane == 0) leftPath = newPath else rightPath = newPath
                                    recordActivity("Nav", newPath)
                                },
                                onCopyPath = { p -> copyPathToClipboard(p, singleTitle) },
                                onOpenFile = { entry -> handleOpenFile(entry) },
                                onAction = { entry -> selectedEntry = entry },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .onGloballyPositioned { hintBounds["refresh"] = it.boundsInRoot() }
                            )
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                FilePane(
                                    title = "Left",
                                    currentPath = leftPath,
                                    rootPath = settings.defaultStorageRoot,
                                    items = leftItems,
                                    isRefreshing = isScanningLeft,
                                    onRefresh = { triggerPaneRefresh("Left") },
                                    showGreenBar = settings.showGreenStorageBar,
                                    darkTheme = settings.darkTheme,
                                    isActivePane = activePane == 0,
                                    requireFirstTapFocus = true,
                                    onFocusPane = { activePane = 0 },
                                    searchQuery = searchQuery,
                                    onClearSearch = { searchQuery = "" },
                                    multiSelectMode = multiSelectMode,
                                    selectedPaths = selectedPaths,
                                    onToggleSelect = { activePane = 0; toggleSelection(it) },
                                    onNavigate = { leftPath = it; activePane = 0; recordActivity("Nav", "L -> $it") },
                                    onCopyPath = { p -> copyPathToClipboard(p, "Left") },
                                    onOpenFile = { entry -> activePane = 0; handleOpenFile(entry) },
                                    onAction = { entry -> activePane = 0; selectedEntry = entry },
                                    modifier = Modifier
                                        .weight(settings.dualSplitRatio)
                                        .fillMaxHeight()
                                        .onGloballyPositioned { hintBounds["refresh"] = it.boundsInRoot() }
                                )
                                FilePane(
                                    title = "Right",
                                    currentPath = rightPath,
                                    rootPath = settings.defaultStorageRoot,
                                    items = rightItems,
                                    isRefreshing = isScanningRight,
                                    onRefresh = { triggerPaneRefresh("Right") },
                                    showGreenBar = settings.showGreenStorageBar,
                                    darkTheme = settings.darkTheme,
                                    isActivePane = activePane == 1,
                                    requireFirstTapFocus = true,
                                    onFocusPane = { activePane = 1 },
                                    searchQuery = searchQuery,
                                    onClearSearch = { searchQuery = "" },
                                    multiSelectMode = multiSelectMode,
                                    selectedPaths = selectedPaths,
                                    onToggleSelect = { activePane = 1; toggleSelection(it) },
                                    onNavigate = { rightPath = it; activePane = 1; recordActivity("Nav", "R -> $it") },
                                    onCopyPath = { p -> copyPathToClipboard(p, "Right") },
                                    onOpenFile = { entry -> activePane = 1; handleOpenFile(entry) },
                                    onAction = { entry -> activePane = 1; selectedEntry = entry },
                                    modifier = Modifier.weight((1f - settings.dualSplitRatio).coerceAtLeast(0.25f)).fillMaxHeight()
                                )
                            }
                        }
                    }
                }
            }

            WaterDropThemeOverlay(
                triggerKey = waterDropKey,
                origin = themeOrigin,
                flashColor = waterDropColor,
                onFinished = { waterDropKey = 0 }
            )

            if (currentTab == 0 && showFeatureHints && !isEditorOpen && !showSettingsDialog) {
                val hint = featureHints[hintStep.coerceIn(0, featureHints.lastIndex)]
                val targetRect = hintBounds[hint.key]
                AnchoredFeatureHintOverlay(
                    stepIndex = hintStep,
                    totalSteps = featureHints.size,
                    title = hint.title,
                    body = hint.body,
                    targetRect = targetRect,
                    rootWidthPx = rootWidthPx,
                    rootHeightPx = rootHeightPx,
                    cardColor = dialogContainer,
                    accentColor = colorScheme.primary,
                    onSkip = { completeHintsTour() },
                    onNext = {
                        if (hintStep < featureHints.lastIndex) hintStep++
                        else completeHintsTour()
                    }
                )
            }
        }

        if (showSortSheet) {
            ModalBottomSheet(
                containerColor = dialogContainer,
                onDismissRequest = { showSortSheet = false }
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Sort / Filter by Panel", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = sortTargetPane == 0,
                            onClick = { sortTargetPane = 0; activePane = 0 },
                            label = { Text("Left (${leftSortMode.label})") }
                        )
                        if (settings.paneMode == PaneMode.DUAL) {
                            FilterChip(
                                selected = sortTargetPane == 1,
                                onClick = { sortTargetPane = 1; activePane = 1 },
                                label = { Text("Right (${rightSortMode.label})") }
                            )
                        }
                    }
                    HorizontalDivider()
                    val activeSort = if (sortTargetPane == 0) leftSortMode else rightSortMode
                    SortMode.entries.forEach { mode ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    if (sortTargetPane == 0) leftSortMode = mode else rightSortMode = mode
                                    showSortSheet = false
                                }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(mode.label, style = MaterialTheme.typography.bodyMedium)
                            if (mode == activeSort) {
                                Icon(Icons.Default.Check, contentDescription = null, tint = colorScheme.primary)
                            }
                        }
                    }
                }
            }
        }

        imageViewerFile?.let { file ->
            ImageViewerDialog(file = file, onDismiss = { imageViewerFile = null })
        }
        videoPlayerFile?.let { file ->
            VideoPlayerDialog(file = file, onDismiss = { videoPlayerFile = null })
        }

        archiveExtractTarget?.let { entry ->
            AlertDialog(
                containerColor = dialogContainer,
                onDismissRequest = { archiveExtractTarget = null },
                title = { Text("Extract ${entry.name}?") },
                text = { Text("Target pane: ${oppositeDir().absolutePath}") },
                confirmButton = {
                    TextButton(onClick = {
                        val targetEntry = entry
                        val outDir = File(targetEntry.file.parentFile, targetEntry.file.nameWithoutExtension)
                        archiveExtractTarget = null
                        statusMessage = "Extracting ${targetEntry.name}..."
                        Toast.makeText(context, "Extracting to ${outDir.parentFile?.name ?: "here"}...", Toast.LENGTH_SHORT).show()
                        scope.launch {
                            val resultMsg = try {
                                val ok = withContext(Dispatchers.IO) {
                                    outDir.mkdirs()
                                    FileOps.extractArchive(targetEntry.file, outDir)
                                }
                                if (ok) "Extracted: ${outDir.absolutePath}" else "ERR: Extract failed"
                            } catch (e: Exception) {
                                "ERR: ${e.javaClass.simpleName}: ${e.message}"
                            }
                            showStatusAndToast("Extract", resultMsg, Toast.LENGTH_LONG)
                            StorageScanner.invalidateCache()
                            refreshTrigger++
                        }
                    }) { Text("Extract Here") }
                },
                dismissButton = {
                    Row {
                        TextButton(onClick = {
                            val targetEntry = entry
                            val destBase = oppositeDir()
                            val outDir = File(destBase, targetEntry.file.nameWithoutExtension)
                            archiveExtractTarget = null
                            statusMessage = "Extracting to ${destBase.name}..."
                            Toast.makeText(context, "Extracting to ${destBase.name}...", Toast.LENGTH_SHORT).show()
                            scope.launch {
                                val resultMsg = try {
                                    val ok = withContext(Dispatchers.IO) {
                                        destBase.mkdirs()
                                        FileOps.extractArchive(targetEntry.file, outDir)
                                    }
                                    if (ok) "Extracted: ${outDir.absolutePath}" else "ERR: Extract failed"
                                } catch (e: Exception) {
                                    "ERR: ${e.javaClass.simpleName}: ${e.message}"
                                }
                                showStatusAndToast("Extract", resultMsg, Toast.LENGTH_LONG)
                                StorageScanner.invalidateCache()
                                refreshTrigger++
                            }
                        }) { Text("Other Pane") }
                        TextButton(onClick = {
                            selectedEntry = entry
                            archiveExtractTarget = null
                        }) { Text("More") }
                        TextButton(onClick = { archiveExtractTarget = null }) { Text("Cancel") }
                    }
                }
            )
        }

        if (showStoragePermDialog && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            AlertDialog(
                containerColor = dialogContainer,
                onDismissRequest = { showStoragePermDialog = false },
                title = { Text("All Files Access") },
                text = { Text("This opens Android Settings so you can grant All Files Access permission for this app.") },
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
                dismissButton = { TextButton(onClick = { showStoragePermDialog = false }) { Text("Cancel") } }
            )
        }

        selectedEntry?.let { entry ->
            val file = entry.file
            val isArchive = file.extension.lowercase() in listOf("apk", "zip", "jar", "obb")
            val meta = FileOps.fileTypeInfo(file)
            ModalBottomSheet(
                containerColor = dialogContainer,
                onDismissRequest = { selectedEntry = null }
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(entry.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("${meta.label} (${meta.badge}) • ${StorageScanner.formatSize(entry.sizeBytes)} • ${entry.percentOfParent.toInt()}%", style = MaterialTheme.typography.bodySmall)
                    HorizontalDivider()
                    MenuActionRow("Copy to other pane (${oppositeDir().name})") {
                        val dest = oppositeDir()
                        selectedEntry = null
                        statusMessage = "Copying ${file.name}..."
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) { FileOps.copyItem(file, dest) }
                            showStatusAndToast("Copy", if (ok) "Copied ${file.name}" else "Copy failed")
                            StorageScanner.invalidateCache(); refreshTrigger++
                        }
                    }
                    MenuActionRow("Move to other pane (${oppositeDir().name})") {
                        val dest = oppositeDir()
                        selectedEntry = null
                        statusMessage = "Moving ${file.name}..."
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) { FileOps.moveItem(file, dest) }
                            showStatusAndToast("Move", if (ok) "Moved ${file.name}" else "Move failed")
                            StorageScanner.invalidateCache(); refreshTrigger++
                        }
                    }
                    MenuActionRow("Zip to other pane (${oppositeDir().name})") {
                        val destZip = File(oppositeDir(), "${file.nameWithoutExtension}.zip")
                        selectedEntry = null
                        statusMessage = "Zipping ${file.name}..."
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) { FileOps.zipItems(listOf(file), destZip) }
                            showStatusAndToast("ZIP", if (ok) "Zipped to ${destZip.name}" else "ZIP failed")
                            StorageScanner.invalidateCache(); refreshTrigger++
                        }
                    }
                    MenuActionRow("Rename") {
                        renameTarget = file; renameInput = file.name; selectedEntry = null
                    }
                    MenuActionRow("Details") {
                        selectedEntry = null
                        statusMessage = "Reading details for ${file.name}..."
                        scope.launch {
                            val info = withContext(Dispatchers.IO) { StorageScanner.inspectFileDetails(file) }
                            detailsTarget = info
                            statusMessage = "Ready"
                        }
                    }
                    if (file.isFile) {
                        MenuActionRow("Open in Text / Code Editor") {
                            openFileInEditor(file)
                            selectedEntry = null
                        }
                        if (isArchive) {
                            MenuActionRow("Deep Inspect APK / ZIP") {
                                selectedEntry = null
                                statusMessage = "Inspecting ${file.name}..."
                                scope.launch {
                                    val report = withContext(Dispatchers.IO) { FileOps.inspectApkOrZip(file) }
                                    apkReport = file to report
                                    statusMessage = "Ready"
                                }
                            }
                            MenuActionRow("Extract Archive to Other Pane") {
                                val destBase = oppositeDir()
                                val outDir = File(destBase, file.nameWithoutExtension)
                                selectedEntry = null
                                statusMessage = "Extracting ${file.name}..."
                                scope.launch {
                                    val resultMsg = try {
                                        val ok = withContext(Dispatchers.IO) {
                                            destBase.mkdirs()
                                            FileOps.extractArchive(file, outDir)
                                        }
                                        if (ok) "Extracted: ${outDir.absolutePath}" else "ERR: Extract failed"
                                    } catch (e: Exception) {
                                        "ERR: ${e.javaClass.simpleName}: ${e.message}"
                                    }
                                    showStatusAndToast("Extract", resultMsg, Toast.LENGTH_LONG)
                                    StorageScanner.invalidateCache(); refreshTrigger++
                                }
                            }
                        }
                        MenuActionRow("Calculate MD5 / SHA-256") {
                            selectedEntry = null
                            statusMessage = "Calculating hashes..."
                            scope.launch {
                                val res = withContext(Dispatchers.IO) {
                                    val md5 = FileOps.computeHash(file, "MD5")
                                    val sha = FileOps.computeHash(file, "SHA-256")
                                    "MD5: $md5\n\nSHA-256: $sha"
                                }
                                hashResult = file.name to res
                                statusMessage = "Ready"
                            }
                        }
                    }
                    MenuActionRow("Delete") {
                        selectedEntry = null
                        statusMessage = "Deleting ${file.name}..."
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) { FileOps.deleteItem(file) }
                            showStatusAndToast("Delete", if (ok) "Deleted ${file.name}" else "Delete failed")
                            StorageScanner.invalidateCache(); refreshTrigger++
                        }
                    }
                }
            }
        }

        detailsTarget?.let { info ->
            val summaryText = buildString {
                appendLine("Name: ${info.name}")
                appendLine("Type: ${info.typeLabel}")
                if (info.typeLabel == "Folder") {
                    appendLine("File count: ${info.fileCount}")
                    appendLine("Folder count: ${info.folderCount}")
                }
                appendLine("Size: ${StorageScanner.formatSize(info.sizeBytes)} (${info.sizeBytes}B)")
                appendLine("Last modification: ${info.lastModifiedFormatted}")
                appendLine("Permissions: ${info.permissionsLabel}")
                appendLine("FS path: ${info.path}")
                append("FS type: ${info.fsType}")
            }
            AlertDialog(
                containerColor = dialogContainer,
                onDismissRequest = { detailsTarget = null },
                title = { Text("File information") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(info.name, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                        Text("General information", color = colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            DetailInfoRow("Type", info.typeLabel)
                            if (info.typeLabel == "Folder") {
                                DetailInfoRow("File count", info.fileCount.toString())
                                DetailInfoRow("Folder count", info.folderCount.toString())
                            }
                            DetailInfoRow("Size", "${StorageScanner.formatSize(info.sizeBytes)} (${info.sizeBytes}B)")
                            DetailInfoRow("Last modification", info.lastModifiedFormatted)
                            DetailInfoRow("Permissions", info.permissionsLabel)
                            DetailInfoRow("FS path", info.path)
                            DetailInfoRow("FS type", info.fsType)
                        }
                        if (info.isPartialScan) {
                            Text(
                                "Note: Scan stopped at entry budget; total may be larger.",
                                style = MaterialTheme.typography.labelSmall,
                                color = colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { detailsTarget = null }) { Text("OK") }
                },
                dismissButton = {
                    TextButton(onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("File information", summaryText))
                        Toast.makeText(context, "Copied details", Toast.LENGTH_SHORT).show()
                    }) { Text("Copy") }
                }
            )
        }

        if (showMenuSheet) {
            ModalBottomSheet(
                containerColor = dialogContainer,
                onDismissRequest = {
                    if (showFeatureHints && hintStep == 0) {
                        hintStep = 1
                    } else {
                        showMenuSheet = false
                    }
                }
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("File Tools", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    MenuActionRow("Extract APK (User / System)") {
                        showFeatureHints = false
                        showMenuSheet = false
                        showExtractApkDialog = true
                        recordActivity("Tools", "Opened Extract APK")
                    }
                    MenuActionRow("Text Editor (New / Untitled)") {
                        showFeatureHints = false
                        showMenuSheet = false
                        openFileInEditor(null)
                    }
                    MenuActionRow("Terminal Simulator") {
                        showFeatureHints = false
                        showMenuSheet = false
                        if (settings.showTerminalTip) showTerminalTipDialog = true else showTerminalDialog = true
                        recordActivity("Tools", "Opened Terminal Simulator")
                    }
                    MenuActionRow("Activity Record") {
                        showFeatureHints = false
                        showMenuSheet = false
                        showActivityRecordDialog = true
                    }
                    MenuActionRow("Smali Instructions") {
                        showFeatureHints = false
                        showMenuSheet = false
                        showSmaliDialog = true
                        recordActivity("Tools", "Opened Smali Instructions")
                    }
                    HorizontalDivider()
                    MenuActionRow("Open Manage Storage") { currentTab = 1; showMenuSheet = false }
                    MenuActionRow("New Folder in Active Pane") { currentTab = 0; showMenuSheet = false; showNewFolderDialog = true }
                    MenuActionRow("Batch Rename Files in Active Pane") { currentTab = 0; showMenuSheet = false; showBatchRenameDialog = true }
                    MenuActionRow("Refresh Storage View") {
                        StorageScanner.invalidateCache(); refreshTrigger++; statusMessage = "Refreshed both panes"; showMenuSheet = false
                    }
                    MenuActionRow("Preferences / Settings") { showMenuSheet = false; showSettingsDialog = true }
                }
            }
        }

        if (showExtractApkDialog) {
            ExtractApkDialog(
                darkTheme = settings.darkTheme,
                dialogContainer = dialogContainer,
                dialogProps = fullScreenDialogProps,
                initialExportPath = settings.apkExportPath,
                initialNamePattern = settings.apkNamePattern,
                onSavePreferences = { newPath, newPattern ->
                    settings = settings.copy(apkExportPath = newPath, apkNamePattern = newPattern)
                },
                onStatus = { msg ->
                    showStatusAndToast("ExtractAPK", msg, Toast.LENGTH_LONG)
                    StorageScanner.invalidateCache()
                    refreshTrigger++
                },
                onDismiss = { showExtractApkDialog = false }
            )
        }

        // Editor & remaining dialogs (unchanged)
        if (isEditorOpen) {
            val fileName = editorFile?.name ?: "untitled"
            val isDirty = editorValue.text != editorOriginalText
            val lines = remember(editorValue.text) { editorValue.text.split('\n') }
            val lineCount = lines.size
            val safeCursor = editorValue.selection.start.coerceIn(0, editorValue.text.length)
            val cursorLine = editorValue.text.take(safeCursor).count { it == '\n' } + 1

            val editorScrollState = rememberScrollState()
            var showFastScrollbar by remember { mutableStateOf(false) }

            LaunchedEffect(editorScrollState.value, editorScrollState.isScrollInProgress) {
                if (editorScrollState.isScrollInProgress) {
                    showFastScrollbar = true
                } else if (showFastScrollbar) {
                    delay(1400L)
                    showFastScrollbar = false
                }
            }

            var editorMenuExpanded by remember { mutableStateOf(false) }
            var fileSubMenuExpanded by remember { mutableStateOf(false) }

            fun mutateEditor(transform: (String) -> String) {
                if (editorReadOnly) return
                val updated = transform(editorValue.text)
                if (updated != editorValue.text) {
                    undoStack = (undoStack + editorValue.text).takeLast(50)
                    redoStack = emptyList()
                    editorValue = TextFieldValue(updated, TextRange(updated.length.coerceAtMost(safeCursor)))
                }
            }

            fun currentLineRange(): IntRange {
                val text = editorValue.text
                val start = text.lastIndexOf('\n', (safeCursor - 1).coerceAtLeast(0)).let { if (it < 0) 0 else it + 1 }
                val end = text.indexOf('\n', safeCursor).let { if (it < 0) text.length else it }
                return start..end
            }

            Dialog(
                onDismissRequest = {
                    if (editorDoubleConfirmExit && isDirty) {
                        Toast.makeText(context, "Unsaved changes — press Close again", Toast.LENGTH_SHORT).show()
                        editorDoubleConfirmExit = false
                    } else {
                        closeEditor()
                    }
                },
                properties = fullScreenDialogProps
            ) {
                val editorBg = if (settings.darkTheme) Color(0xFF121518) else Color.White
                val gutterBg = if (settings.darkTheme) Color(0xFF1B2025) else Color(0xFFECECEC)
                val activeStripBg = if (settings.darkTheme) Color(0xFF2B2A14).copy(alpha = 0.7f) else Color(0xFFFFF8C5)
                val editorTextColor = if (settings.darkTheme) Color(0xFFE6EDF3) else Color(0xFF1A1A1A)

                Surface(color = colorScheme.background, modifier = Modifier.fillMaxSize()) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        TopAppBar(
                            title = {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (isDirty) "$fileName *" else fileName,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .weight(1f, fill = false)
                                            .clickable { showEditorInfoDialog = true }
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "$cursorLine:$lineCount $editorCharset",
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            },
                            navigationIcon = {
                                IconButton(onClick = { closeEditor() }) {
                                    Icon(Icons.Default.Close, contentDescription = "Close Editor")
                                }
                            },
                            actions = {
                                IconButton(
                                    enabled = undoStack.isNotEmpty() && !editorReadOnly,
                                    onClick = {
                                        val prev = undoStack.last()
                                        undoStack = undoStack.dropLast(1)
                                        redoStack = redoStack + editorValue.text
                                        editorValue = TextFieldValue(prev, TextRange(prev.length))
                                    }
                                ) { Icon(Icons.Default.Undo, contentDescription = "Undo") }

                                IconButton(
                                    enabled = redoStack.isNotEmpty() && !editorReadOnly,
                                    onClick = {
                                        val next = redoStack.last()
                                        redoStack = redoStack.dropLast(1)
                                        undoStack = undoStack + editorValue.text
                                        editorValue = TextFieldValue(next, TextRange(next.length))
                                    }
                                ) { Icon(Icons.Default.Redo, contentDescription = "Redo") }

                                IconButton(
                                    onClick = {
                                        val target = editorFile ?: File(currentDir(), "untitled_${System.currentTimeMillis()}.txt")
                                        val ok = FileOps.writeTextSafe(target, editorValue.text, settings.createBackupOnSave)
                                        editorFile = target
                                        editorOriginalText = editorValue.text
                                        showStatusAndToast("Editor", if (ok) "Saved ${target.name}" else "Save failed")
                                        StorageScanner.invalidateCache(); refreshTrigger++
                                    }
                                ) { Icon(Icons.Default.Save, contentDescription = "Save") }

                                IconButton(onClick = { editorLineActionSheet = true }) {
                                    Icon(Icons.Default.Edit, contentDescription = "Line Tools")
                                }

                                Box {
                                    IconButton(onClick = { editorMenuExpanded = true }) {
                                        Icon(Icons.Default.MoreVert, contentDescription = "Editor Menu")
                                    }
                                    DropdownMenu(
                                        expanded = editorMenuExpanded,
                                        onDismissRequest = { editorMenuExpanded = false; fileSubMenuExpanded = false },
                                        containerColor = dialogContainer
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("File ▸", color = colorScheme.onSurface) },
                                            onClick = { fileSubMenuExpanded = !fileSubMenuExpanded }
                                        )
                                        if (fileSubMenuExpanded) {
                                            DropdownMenuItem(
                                                text = { Text("  Info", color = colorScheme.onSurface) },
                                                onClick = {
                                                    showEditorInfoDialog = true
                                                    editorMenuExpanded = false; fileSubMenuExpanded = false
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("  Save as", color = colorScheme.onSurface) },
                                                onClick = {
                                                    saveAsNameInput = editorFile?.name ?: "untitled.txt"
                                                    showSaveAsDialog = true
                                                    editorMenuExpanded = false; fileSubMenuExpanded = false
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("  Reload file", color = colorScheme.onSurface) },
                                                onClick = {
                                                    editorFile?.let { openFileInEditor(it) }
                                                    editorMenuExpanded = false; fileSubMenuExpanded = false
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("  Statistics", color = colorScheme.onSurface) },
                                                onClick = {
                                                    showEditorStatsDialog = true
                                                    editorMenuExpanded = false; fileSubMenuExpanded = false
                                                }
                                            )
                                        }
                                        DropdownMenuItem(
                                            text = { Text("Search", color = colorScheme.onSurface) },
                                            onClick = { showEditorSearch = !showEditorSearch; editorMenuExpanded = false }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Jump to line", color = colorScheme.onSurface) },
                                            onClick = { jumpLineInput = cursorLine.toString(); showJumpLineDialog = true; editorMenuExpanded = false }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Word wrap (${if (editorWordWrap) "ON" else "OFF"})", color = colorScheme.onSurface) },
                                            onClick = { editorWordWrap = !editorWordWrap; editorMenuExpanded = false }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Read-only mode (${if (editorReadOnly) "ON" else "OFF"})", color = colorScheme.onSurface) },
                                            onClick = { editorReadOnly = !editorReadOnly; editorMenuExpanded = false }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Preferences", color = colorScheme.onSurface) },
                                            onClick = { showEditorPrefsDialog = true; editorMenuExpanded = false }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Close file", color = colorScheme.onSurface) },
                                            onClick = { editorMenuExpanded = false; closeEditor() }
                                        )
                                    }
                                }
                            }
                        )

                        if (showEditorSearch) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = editorSearchQuery,
                                    onValueChange = { q ->
                                        editorSearchQuery = q
                                        if (q.isNotEmpty()) {
                                            val idx = editorValue.text.indexOf(q, ignoreCase = true)
                                            if (idx >= 0) {
                                                editorValue = editorValue.copy(selection = TextRange(idx, idx + q.length))
                                            }
                                        }
                                    },
                                    placeholder = { Text("Find in file") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = {
                                    val q = editorSearchQuery
                                    if (q.isNotEmpty()) {
                                        val start = editorValue.selection.end.coerceIn(0, editorValue.text.length)
                                        val idx = editorValue.text.indexOf(q, startIndex = start, ignoreCase = true).let {
                                            if (it >= 0) it else editorValue.text.indexOf(q, ignoreCase = true)
                                        }
                                        if (idx >= 0) {
                                            editorValue = editorValue.copy(selection = TextRange(idx, idx + q.length))
                                        }
                                    }
                                }) { Text("Next") }
                            }
                        }

                        BoxWithConstraints(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .background(editorBg)
                        ) {
                            val viewportHeight = maxHeight
                            val lineHeightSp = (editorFontSize * 1.35f).sp
                            val lineHeightDp = with(LocalDensity.current) { lineHeightSp.toDp() }
                            val activeStripOffsetDp = ((cursorLine - 1).coerceAtLeast(0) * lineHeightDp.value).dp

                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(editorScrollState)
                            ) {
                                if (editorShowLineNumbers) {
                                    Column(
                                        modifier = Modifier
                                            .width(42.dp)
                                            .heightIn(min = viewportHeight)
                                            .background(gutterBg)
                                            .padding(top = 6.dp, bottom = 24.dp),
                                        horizontalAlignment = Alignment.End
                                    ) {
                                        for (idx in 0 until lineCount) {
                                            Text(
                                                text = "${idx + 1}",
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontSize = (editorFontSize - 3).sp,
                                                    lineHeight = lineHeightSp
                                                ),
                                                fontFamily = FontFamily.Monospace,
                                                color = if (idx + 1 == cursorLine) Color(0xFF66BB6A) else Color(0xFF8E99A4),
                                                modifier = Modifier.padding(end = 8.dp)
                                            )
                                        }
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = viewportHeight)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .offset(y = activeStripOffsetDp + 6.dp)
                                            .height(lineHeightDp)
                                            .background(activeStripBg)
                                    )

                                    BasicTextField(
                                        value = editorValue,
                                        readOnly = editorReadOnly,
                                        onValueChange = { newVal ->
                                            if (newVal.text != editorValue.text) {
                                                undoStack = (undoStack + editorValue.text).takeLast(50)
                                                redoStack = emptyList()
                                            }
                                            editorValue = newVal
                                        },
                                        singleLine = !editorWordWrap,
                                        cursorBrush = SolidColor(colorScheme.primary),
                                        textStyle = LocalTextStyle.current.copy(
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = editorFontSize.sp,
                                            lineHeight = lineHeightSp,
                                            color = editorTextColor
                                        ),
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(start = 8.dp, end = 20.dp, top = 6.dp, bottom = 24.dp)
                                    )
                                }
                            }

                            val maxScroll = editorScrollState.maxValue
                            if (maxScroll > 0 && showFastScrollbar) {
                                BoxWithConstraints(
                                    modifier = Modifier
                                        .align(Alignment.CenterEnd)
                                        .fillMaxHeight()
                                        .width(24.dp)
                                        .padding(vertical = 8.dp, horizontal = 4.dp)
                                ) {
                                    val density = LocalDensity.current
                                    val trackHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
                                    val thumbHeightDp = 56.dp
                                    val thumbHeightPx = with(density) { thumbHeightDp.toPx() }
                                    val travelPx = (trackHeightPx - thumbHeightPx).coerceAtLeast(1f)
                                    val fraction = (editorScrollState.value.toFloat() / maxScroll.toFloat()).coerceIn(0f, 1f)
                                    val thumbOffsetDp = with(density) { (fraction * travelPx).toDp() }

                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .offset(y = thumbOffsetDp)
                                            .width(8.dp)
                                            .height(thumbHeightDp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(Color(0xFF9E9E9E).copy(alpha = 0.78f))
                                            .pointerInput(maxScroll, travelPx) {
                                                var accumPx = fraction * travelPx
                                                detectVerticalDragGestures(
                                                    onDragStart = { showFastScrollbar = true },
                                                    onDragEnd = { },
                                                    onVerticalDrag = { change, dragAmount ->
                                                        change.consume()
                                                        accumPx = (accumPx + dragAmount).coerceIn(0f, travelPx)
                                                        val target = ((accumPx / travelPx) * maxScroll).toInt()
                                                        scope.launch { editorScrollState.scrollTo(target) }
                                                    }
                                                )
                                            }
                                    )
                                }
                            }
                        }

                        val symbols = listOf("→", "/", "+", "-", "*", "=", "<", ">", "{", "}", ";", "\"")
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(colorScheme.surfaceVariant)
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            symbols.forEach { sym ->
                                TextButton(
                                    enabled = !editorReadOnly,
                                    onClick = {
                                        val insert = if (sym == "→") "    " else sym
                                        val start = editorValue.selection.start.coerceIn(0, editorValue.text.length)
                                        val end = editorValue.selection.end.coerceIn(start, editorValue.text.length)
                                        val updated = editorValue.text.replaceRange(start, end, insert)
                                        undoStack = (undoStack + editorValue.text).takeLast(50)
                                        editorValue = TextFieldValue(updated, TextRange(start + insert.length))
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Text(sym, fontFamily = FontFamily.Monospace)
                                }
                            }
                        }
                    }
                }
            }

            if (editorLineActionSheet) {
                ModalBottomSheet(
                    containerColor = dialogContainer,
                    onDismissRequest = { editorLineActionSheet = false }
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Line & Text Tools", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        MenuActionRow("Duplicate line") {
                            val range = currentLineRange()
                            val line = editorValue.text.substring(range)
                            mutateEditor { it.replaceRange(range.last + 1, range.last + 1, "\n$line") }
                            editorLineActionSheet = false
                        }
                        MenuActionRow("Delete line") {
                            val range = currentLineRange()
                            mutateEditor { text ->
                                val start = if (range.first > 0) range.first - 1 else 0
                                val end = (range.last + 1).coerceAtMost(text.length)
                                text.removeRange(start, end)
                            }
                            editorLineActionSheet = false
                        }
                        MenuActionRow("Empty line") {
                            val range = currentLineRange()
                            mutateEditor { it.replaceRange(range, "") }
                            editorLineActionSheet = false
                        }
                        MenuActionRow("Convert to UPPERCASE") {
                            mutateEditor { it.uppercase(Locale.getDefault()) }
                            editorLineActionSheet = false
                        }
                        MenuActionRow("Convert to lowercase") {
                            mutateEditor { it.lowercase(Locale.getDefault()) }
                            editorLineActionSheet = false
                        }
                        MenuActionRow("Increase Indent (+4 spaces)") {
                            val range = currentLineRange()
                            mutateEditor { it.replaceRange(range.first, range.first, "    ") }
                            editorLineActionSheet = false
                        }
                        MenuActionRow("Decrease Indent (-4 spaces)") {
                            val range = currentLineRange()
                            mutateEditor { text ->
                                val line = text.substring(range)
                                val trimmed = line.removePrefix("    ").removePrefix("\t")
                                text.replaceRange(range, trimmed)
                            }
                            editorLineActionSheet = false
                        }
                    }
                }
            }
        }

        if (showEditorInfoDialog) {
            AlertDialog(
                containerColor = dialogContainer,
                onDismissRequest = { showEditorInfoDialog = false },
                title = { Text(editorFile?.name ?: "untitled") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Path", style = MaterialTheme.typography.labelSmall, color = colorScheme.primary)
                        Text(editorFile?.absolutePath ?: "untitled")
                        Text("Charset", style = MaterialTheme.typography.labelSmall, color = colorScheme.primary)
                        Text(editorCharset)
                        Text("Linebreak", style = MaterialTheme.typography.labelSmall, color = colorScheme.primary)
                        Text(editorLinebreak)
                    }
                },
                confirmButton = { TextButton(onClick = { showEditorInfoDialog = false }) { Text("CLOSE") } },
                dismissButton = {
                    TextButton(onClick = { showEditorInfoDialog = false; showEditorStatsDialog = true }) { Text("STATISTICS") }
                }
            )
        }

        if (showEditorStatsDialog) {
            val text = editorValue.text
            val byteCount = text.toByteArray(Charsets.UTF_8).size
            val charCount = text.length
            val wordCount = text.trim().takeIf { it.isNotEmpty() }?.split(Regex("\\s+"))?.size ?: 0
            val chineseCount = text.count { ch ->
                Character.UnicodeBlock.of(ch) in listOf(
                    Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS,
                    Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A,
                    Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS
                )
            }
            val lineCountStat = text.split('\n').size

            AlertDialog(
                containerColor = dialogContainer,
                onDismissRequest = { showEditorStatsDialog = false },
                title = { Text("Statistics") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                        Text("Byte count: $byteCount")
                        Text("Character count: $charCount")
                        Text("Word count : $wordCount")
                        Text("Chinese count : $chineseCount")
                        Text("Line count : $lineCountStat")
                    }
                },
                confirmButton = { TextButton(onClick = { showEditorStatsDialog = false }) { Text("CLOSE") } }
            )
        }

        if (showSaveAsDialog) {
            AlertDialog(
                containerColor = dialogContainer,
                onDismissRequest = { showSaveAsDialog = false },
                title = { Text("Save as") },
                text = { OutlinedTextField(value = saveAsNameInput, onValueChange = { saveAsNameInput = it }, singleLine = true) },
                confirmButton = {
                    TextButton(onClick = {
                        val clean = saveAsNameInput.ifBlank { "untitled.txt" }
                        val target = File(currentDir(), clean)
                        val ok = FileOps.writeTextSafe(target, editorValue.text, settings.createBackupOnSave)
                        editorFile = target
                        editorOriginalText = editorValue.text
                        showStatusAndToast("Editor", if (ok) "Saved as ${target.name}" else "Save as failed")
                        StorageScanner.invalidateCache(); refreshTrigger++
                        showSaveAsDialog = false
                    }) { Text("Save") }
                },
                dismissButton = { TextButton(onClick = { showSaveAsDialog = false }) { Text("Cancel") } }
            )
        }

        if (showEditorPrefsDialog) {
            AlertDialog(
                containerColor = dialogContainer,
                onDismissRequest = { showEditorPrefsDialog = false },
                title = { Text("Editor Preferences") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Show line numbers", modifier = Modifier.weight(1f))
                            Switch(checked = editorShowLineNumbers, onCheckedChange = { editorShowLineNumbers = it })
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Word wrap", modifier = Modifier.weight(1f))
                            Switch(checked = editorWordWrap, onCheckedChange = { editorWordWrap = it })
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Double confirm before exit", modifier = Modifier.weight(1f))
                            Switch(checked = editorDoubleConfirmExit, onCheckedChange = { editorDoubleConfirmExit = it })
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Font size: ${editorFontSize}sp", modifier = Modifier.weight(1f))
                            TextButton(onClick = { editorFontSize = (editorFontSize - 1).coerceIn(11, 24) }) { Text("-") }
                            TextButton(onClick = { editorFontSize = (editorFontSize + 1).coerceIn(11, 24) }) { Text("+") }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { showEditorPrefsDialog = false }) { Text("Done") } }
            )
        }

        if (showJumpLineDialog) {
            AlertDialog(
                containerColor = dialogContainer,
                onDismissRequest = { showJumpLineDialog = false },
                title = { Text("Jump to line") },
                text = {
                    OutlinedTextField(
                        value = jumpLineInput,
                        onValueChange = { jumpLineInput = it.filter(Char::isDigit) },
                        singleLine = true
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        val targetLine = (jumpLineInput.toIntOrNull() ?: 1).coerceAtLeast(1)
                        val lines = editorValue.text.split('\n')
                        val lineIdx = (targetLine - 1).coerceAtMost((lines.size - 1).coerceAtLeast(0))
                        val offset = lines.take(lineIdx).sumOf { it.length + 1 }
                        editorValue = editorValue.copy(selection = TextRange(offset))
                        showJumpLineDialog = false
                    }) { Text("Go") }
                },
                dismissButton = { TextButton(onClick = { showJumpLineDialog = false }) { Text("Cancel") } }
            )
        }

        if (showTerminalTipDialog) {
            AlertDialog(
                containerColor = dialogContainer,
                onDismissRequest = { showTerminalTipDialog = false; showTerminalDialog = true },
                title = { Text("Tip") },
                text = {
                    Text(
                        "Due to system limitations, execution permission in app data directories is restricted without root. " +
                            "Basic shell commands (ls, pwd, id, echo) can still run in storage context."
                    )
                },
                confirmButton = { TextButton(onClick = { showTerminalTipDialog = false; showTerminalDialog = true }) { Text("CLOSE") } },
                dismissButton = {
                    TextButton(onClick = {
                        settings = settings.copy(showTerminalTip = false)
                        showTerminalTipDialog = false
                        showTerminalDialog = true
                    }) { Text("NEVER SHOW") }
                }
            )
        }

        if (showTerminalDialog) {
            TerminalSimulatorDialog(
                dialogProps = fullScreenDialogProps,
                initialDir = currentDir(),
                onStatus = { msg -> statusMessage = msg; recordActivity("Terminal", msg) },
                onDismiss = { showTerminalDialog = false }
            )
        }

        if (showActivityRecordDialog) {
            var showMoreInfo by remember { mutableStateOf(false) }
            AlertDialog(
                containerColor = dialogContainer,
                onDismissRequest = { showActivityRecordDialog = false },
                title = { Text("Activity Record") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (showMoreInfo) {
                            Text(
                                "In-app session events are logged automatically. System-wide recording requires enabling an AccessibilityService in Android Settings.",
                                style = MaterialTheme.typography.bodySmall
                            )
                            HorizontalDivider()
                        }
                        LazyColumn(modifier = Modifier.height(220.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            items(activityLogs) { item ->
                                Text(
                                    "[${item.time}] ${item.tag}: ${item.detail}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        showActivityRecordDialog = false
                        Toast.makeText(context, "Please click [ Activity Record ]", Toast.LENGTH_SHORT).show()
                        try {
                            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        } catch (_: Exception) {
                            statusMessage = "Unable to open Accessibility Settings"
                        }
                    }) { Text("START SERVICE") }
                },
                dismissButton = {
                    Row {
                        TextButton(onClick = { showMoreInfo = !showMoreInfo }) { Text("MORE") }
                        TextButton(onClick = { showActivityRecordDialog = false }) { Text("CLOSE") }
                    }
                }
            )
        }

        if (showSmaliDialog) {
            var query by remember { mutableStateOf("") }
            val filtered = remember(query) {
                if (query.isBlank()) SmaliInstructionsData.items
                else SmaliInstructionsData.items.filter {
                    it.opcode.contains(query, ignoreCase = true) ||
                        it.category.contains(query, ignoreCase = true) ||
                        it.description.contains(query, ignoreCase = true)
                }
            }
            AlertDialog(
                containerColor = dialogContainer,
                onDismissRequest = { showSmaliDialog = false },
                title = { Text("Smali Instructions") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = { Text("Search opcode (e.g. invoke, const)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        LazyColumn(modifier = Modifier.height(300.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(filtered) { item ->
                                Surface(
                                    color = colorScheme.surfaceContainer,
                                    tonalElevation = 2.dp,
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(8.dp)) {
                                        Text("${item.opcode}  •  ${item.category}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                                        Text(item.syntax, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
                                        Text(item.example, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall, color = colorScheme.primary)
                                        Text(item.description, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { showSmaliDialog = false }) { Text("Close") } }
            )
        }

        apkReport?.let { (file, report) ->
            AlertDialog(
                containerColor = dialogContainer,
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
                                Text(line, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 2.dp))
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { apkReport = null }) { Text("Close") } }
            )
        }

        hashResult?.let { (name, hashes) ->
            AlertDialog(
                containerColor = dialogContainer,
                onDismissRequest = { hashResult = null },
                title = { Text("Hashes: $name") },
                text = { Text(hashes, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) },
                confirmButton = { TextButton(onClick = { hashResult = null }) { Text("OK") } }
            )
        }

        renameTarget?.let { target ->
            AlertDialog(
                containerColor = dialogContainer,
                onDismissRequest = { renameTarget = null },
                title = { Text("Rename") },
                text = { OutlinedTextField(value = renameInput, onValueChange = { renameInput = it }, singleLine = true) },
                confirmButton = {
                    TextButton(onClick = {
                        val ok = FileOps.renameItem(target, renameInput)
                        showStatusAndToast("Rename", if (ok) "Renamed to $renameInput" else "Rename failed")
                        StorageScanner.invalidateCache(); refreshTrigger++; renameTarget = null
                    }) { Text("Rename") }
                },
                dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancel") } }
            )
        }

        if (showNewFolderDialog) {
            AlertDialog(
                containerColor = dialogContainer,
                onDismissRequest = { showNewFolderDialog = false },
                title = { Text("New Folder") },
                text = { OutlinedTextField(value = newFolderName, onValueChange = { newFolderName = it }, singleLine = true) },
                confirmButton = {
                    TextButton(onClick = {
                        val ok = FileOps.createFolder(currentDir(), newFolderName)
                        showStatusAndToast("Folder", if (ok) "Created $newFolderName" else "Failed to create folder")
                        newFolderName = ""; StorageScanner.invalidateCache(); refreshTrigger++; showNewFolderDialog = false
                    }) { Text("Create") }
                },
                dismissButton = { TextButton(onClick = { showNewFolderDialog = false }) { Text("Cancel") } }
            )
        }

        if (showBatchRenameDialog) {
            AlertDialog(
                containerColor = dialogContainer,
                onDismissRequest = { showBatchRenameDialog = false },
                title = { Text("Batch Rename Prefix") },
                text = { OutlinedTextField(value = batchPrefix, onValueChange = { batchPrefix = it }, singleLine = true) },
                confirmButton = {
                    TextButton(onClick = {
                        val count = FileOps.batchRenamePrefix(currentDir(), batchPrefix)
                        showStatusAndToast("BatchRename", "Renamed $count files")
                        StorageScanner.invalidateCache(); refreshTrigger++; showBatchRenameDialog = false
                    }) { Text("Apply") }
                },
                dismissButton = { TextButton(onClick = { showBatchRenameDialog = false }) { Text("Cancel") } }
            )
        }

        if (showApkPatternInfoDialog) {
            AlertDialog(
                containerColor = dialogContainer,
                onDismissRequest = { showApkPatternInfoDialog = false },
                title = { Text("APK Name Pattern") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Exported .apk file names use this pattern during APK extraction.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("• {A} — Application name (e.g. MyApp)", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                            Text("• {P} — Package name (e.g. com.example.app)", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                            Text("• {V} — Version name (e.g. 1.0)", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                            Text("• {C} — Version code (e.g. 1)", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                        }
                        HorizontalDivider()
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Examples:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = colorScheme.primary)
                            Text("• {A}_{V} → MyApp_1.0.apk", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                            Text("• {A}_{V}_v{C} → MyApp_1.0_v1.apk", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                            Text("• {P}_{V} → com.example.app_1.0.apk", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showApkPatternInfoDialog = false }) { Text("Close") }
                }
            )
        }

        if (showSettingsDialog) {
            var exportPathDraft by remember(settings.apkExportPath) { mutableStateOf(settings.apkExportPath) }
            var patternDraft by remember(settings.apkNamePattern) { mutableStateOf(settings.apkNamePattern) }
            var pathSelectionExpanded by remember { mutableStateOf(false) }
            var leftStartupDraft by remember(leftStartupPath) { mutableStateOf(leftStartupPath) }
            var rightStartupDraft by remember(rightStartupPath) { mutableStateOf(rightStartupPath) }

            val root = settings.defaultStorageRoot
            val presets = listOf(
                "Home" to root,
                "Download" to "$root/Download",
                "Documents" to "$root/Documents",
                "DCIM" to "$root/DCIM"
            )

            AlertDialog(
                containerColor = dialogContainer,
                onDismissRequest = { showSettingsDialog = false },
                title = { Text("Preferences / Settings") },
                text = {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            item {
                                OutlinedButton(
                                    onClick = {
                                        showSettingsDialog = false
                                        showStoragePermDialog = true
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Storage Permission (All Files Access)")
                                }
                            }
                        }
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Dark Theme", modifier = Modifier.weight(1f))
                                Switch(
                                    checked = settings.darkTheme,
                                    onCheckedChange = { enabled ->
                                        settings = settings.copy(darkTheme = enabled)
                                        persistDarkTheme(enabled)
                                    }
                                )
                            }
                        }
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Green Folder Storage Bar", modifier = Modifier.weight(1f))
                                Switch(
                                    checked = settings.showGreenStorageBar,
                                    onCheckedChange = { enabled ->
                                        settings = settings.copy(showGreenStorageBar = enabled)
                                        persistGreenBar(enabled)
                                    }
                                )
                            }
                        }
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Show Hidden Files", modifier = Modifier.weight(1f))
                                Switch(checked = settings.showHiddenFiles, onCheckedChange = { settings = settings.copy(showHiddenFiles = it) })
                            }
                        }
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Backup .bak on Save", modifier = Modifier.weight(1f))
                                Switch(checked = settings.createBackupOnSave, onCheckedChange = { settings = settings.copy(createBackupOnSave = it) })
                            }
                        }
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Auto-Sign APK Option", modifier = Modifier.weight(1f))
                                Switch(checked = settings.autoSignApk, onCheckedChange = { settings = settings.copy(autoSignApk = it) })
                            }
                        }
                        item {
                            OutlinedButton(
                                onClick = {
                                    prefs.edit().putBoolean("hints_seen", false).apply()
                                    hintStep = 0
                                    showFeatureHints = true
                                    currentTab = 0
                                    showSettingsDialog = false
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Replay Feature Hints")
                            }
                        }
                        item {
                            HorizontalDivider()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { pathSelectionExpanded = !pathSelectionExpanded }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Path selection", fontWeight = FontWeight.SemiBold, color = colorScheme.primary)
                                    Text("Startup path - left & right window", style = MaterialTheme.typography.labelSmall, color = colorScheme.onSurfaceVariant)
                                }
                                Icon(
                                    imageVector = if (pathSelectionExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = null
                                )
                            }
                            if (pathSelectionExpanded) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 6.dp)) {
                                    OutlinedTextField(
                                        value = leftStartupDraft,
                                        onValueChange = { leftStartupDraft = it },
                                        label = { Text("Startup path - left window") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                                        presets.forEach { (label, path) ->
                                            AssistChip(onClick = { leftStartupDraft = path }, label = { Text("L: $label") })
                                        }
                                    }
                                    OutlinedTextField(
                                        value = rightStartupDraft,
                                        onValueChange = { rightStartupDraft = it },
                                        label = { Text("Startup path - right window") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                                        presets.forEach { (label, path) ->
                                            AssistChip(onClick = { rightStartupDraft = path }, label = { Text("R: $label") })
                                        }
                                    }
                                }
                            }
                            HorizontalDivider()
                        }
                        item {
                            OutlinedTextField(
                                value = exportPathDraft,
                                onValueChange = { exportPathDraft = it },
                                label = { Text("APK Export Path") },
                                maxLines = 2,
                                trailingIcon = {
                                    if (exportPathDraft.isNotEmpty()) {
                                        IconButton(onClick = { exportPathDraft = "" }) {
                                            Icon(Icons.Default.Clear, contentDescription = "Clear path")
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        item {
                            OutlinedTextField(
                                value = patternDraft,
                                onValueChange = { patternDraft = it },
                                label = { Text("APK Name Pattern ({A}_{V})") },
                                singleLine = true,
                                trailingIcon = {
                                    IconButton(onClick = { showApkPatternInfoDialog = true }) {
                                        Icon(
                                            imageVector = Icons.Outlined.Info,
                                            contentDescription = "APK Name Pattern Info",
                                            tint = colorScheme.primary
                                        )
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                            val previewName = patternDraft
                                .replace("{A}", "MyApp")
                                .replace("{P}", "com.example.app")
                                .replace("{V}", "1.0")
                                .replace("{C}", "1")
                                .ifBlank { "MyApp_1.0" }
                            Text(
                                "Preview: $previewName.apk",
                                style = MaterialTheme.typography.labelSmall,
                                color = colorScheme.primary,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        val cleanLeft = leftStartupDraft.ifBlank { settings.defaultStorageRoot }
                        val cleanRight = rightStartupDraft.ifBlank { settings.defaultStorageRoot }
                        leftStartupPath = cleanLeft
                        rightStartupPath = cleanRight
                        if (File(cleanLeft).exists()) leftPath = cleanLeft
                        if (File(cleanRight).exists()) rightPath = cleanRight
                        settings = settings.copy(
                            apkExportPath = exportPathDraft.ifBlank { settings.apkExportPath },
                            apkNamePattern = patternDraft.ifBlank { "{A}_{V}" }
                        )
                        persistDarkTheme(settings.darkTheme)
                        persistGreenBar(settings.showGreenStorageBar)
                        showSettingsDialog = false
                    }) { Text("Save") }
                },
                dismissButton = { TextButton(onClick = { showSettingsDialog = false }) { Text("Cancel") } }
            )
        }
    }
}

@Composable
private fun AnchoredFeatureHintOverlay(
    stepIndex: Int,
    totalSteps: Int,
    title: String,
    body: String,
    targetRect: Rect?,
    rootWidthPx: Float,
    rootHeightPx: Float,
    cardColor: Color,
    accentColor: Color,
    onSkip: () -> Unit,
    onNext: () -> Unit
) {
    val density = LocalDensity.current
    val marginPx = with(density) { 16.dp.toPx() }
    val arrowHeightPx = with(density) { 12.dp.toPx() }
    val estimatedCardHeightPx = with(density) { 215.dp.toPx() }

    val rect = targetRect ?: Rect(marginPx, marginPx * 3f, marginPx * 4f, marginPx * 6f)
    val placeBelow = (rect.bottom + arrowHeightPx + estimatedCardHeightPx + marginPx) < rootHeightPx

    val cardTopPx = if (placeBelow) {
        (rect.bottom + arrowHeightPx).coerceIn(marginPx, (rootHeightPx - estimatedCardHeightPx - marginPx).coerceAtLeast(marginPx))
    } else {
        (rect.top - arrowHeightPx - estimatedCardHeightPx).coerceIn(marginPx, (rootHeightPx - estimatedCardHeightPx - marginPx).coerceAtLeast(marginPx))
    }

    val anchorCenterX = rect.center.x.coerceIn(marginPx * 2f, (rootWidthPx - marginPx * 2f).coerceAtLeast(marginPx * 2f))

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.52f))
            .clickable(enabled = false, onClick = {})
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val arrowHalf = 10.dp.toPx()
            val path = Path()
            if (placeBelow) {
                val tipY = cardTopPx - arrowHeightPx + 1f
                path.moveTo(anchorCenterX, tipY)
                path.lineTo(anchorCenterX - arrowHalf, cardTopPx + 1f)
                path.lineTo(anchorCenterX + arrowHalf, cardTopPx + 1f)
            } else {
                val cardBottomPx = cardTopPx + estimatedCardHeightPx
                val tipY = cardBottomPx + arrowHeightPx - 1f
                path.moveTo(anchorCenterX, tipY)
                path.lineTo(anchorCenterX - arrowHalf, cardBottomPx - 1f)
                path.lineTo(anchorCenterX + arrowHalf, cardBottomPx - 1f)
            }
            path.close()
            drawPath(path = path, color = cardColor)
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = cardColor,
            tonalElevation = 8.dp,
            shadowElevation = 12.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .offset(y = with(density) { cardTopPx.toDp() })
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = null,
                        tint = accentColor
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = "${stepIndex + 1}/$totalSteps",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodyMedium,
                    lineHeight = 20.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onSkip) { Text("Skip") }
                    Spacer(Modifier.width(6.dp))
                    Button(onClick = onNext) {
                        Text(if (stepIndex < totalSteps - 1) "Next" else "Got it")
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = "$label:",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(126.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.weight(1f)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExtractApkDialog(
    darkTheme: Boolean,
    dialogContainer: Color,
    dialogProps: DialogProperties,
    initialExportPath: String,
    initialNamePattern: String,
    onSavePreferences: (String, String) -> Unit,
    onStatus: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var tabIndex by remember { mutableIntStateOf(0) }
    var allApps by remember { mutableStateOf<List<InstalledApkInfo>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var apkSort by remember { mutableStateOf(ApkSortMode.NAME) }
    var selectedPackages by remember { mutableStateOf(setOf<String>()) }
    var overflowOpen by remember { mutableStateOf(false) }
    var prefsOpen by remember { mutableStateOf(false) }
    var exportPath by remember { mutableStateOf(initialExportPath) }
    var namePattern by remember { mutableStateOf(initialNamePattern) }

    LaunchedEffect(Unit) {
        isLoading = true
        allApps = withContext(Dispatchers.IO) { FileOps.listInstalledApks(context) }
        isLoading = false
    }

    val filteredApps = remember(allApps, tabIndex, query, apkSort) {
        val isSysTab = tabIndex == 1
        allApps
            .filter { it.isSystemApp == isSysTab }
            .filter {
                query.isBlank() ||
                    it.appName.contains(query, ignoreCase = true) ||
                    it.packageName.contains(query, ignoreCase = true)
            }
            .let { list ->
                when (apkSort) {
                    ApkSortMode.NAME -> list.sortedBy { it.appName.lowercase() }
                    ApkSortMode.SIZE -> list.sortedByDescending { it.totalBytes }
                    ApkSortMode.PACKAGE -> list.sortedBy { it.packageName.lowercase() }
                }
            }
    }

    fun extractList(targets: List<InstalledApkInfo>) {
        if (targets.isEmpty()) return
        scope.launch {
            val dest = File(exportPath)
            val okCount = withContext(Dispatchers.IO) {
                targets.count { FileOps.extractApk(it, dest, namePattern, includeSplits = true).isSuccess }
            }
            onStatus("Extracted $okCount/${targets.size} APK(s) to ${dest.absolutePath}")
            selectedPackages = emptySet()
        }
    }

    val scheme = if (darkTheme) {
        darkColorScheme(
            primary = Color(0xFF66BB6A),
            secondaryContainer = Color(0xFF1B5E20),
            surface = Color(0xFF161A1E),
            onSurface = Color(0xFFE6EDF3),
            background = Color(0xFF101316),
            onBackground = Color(0xFFE6EDF3),
            surfaceContainerHigh = Color(0xFF232930)
        )
    } else {
        lightColorScheme(
            primary = Color(0xFF2E7D32),
            secondaryContainer = Color(0xFFC8E6C9),
            surfaceContainerHigh = Color(0xFFF3F6F4)
        )
    }

    MaterialTheme(colorScheme = scheme) {
        Dialog(onDismissRequest = onDismiss, properties = dialogProps) {
            Surface(color = scheme.background, modifier = Modifier.fillMaxSize()) {
                Column(modifier = Modifier.fillMaxSize()) {
                    TopAppBar(
                        title = {
                            if (searchOpen) {
                                OutlinedTextField(
                                    value = query,
                                    onValueChange = { query = it },
                                    placeholder = { Text("Search app / package") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else {
                                Text("Extract APK", maxLines = 1, softWrap = false)
                            }
                        },
                        navigationIcon = {
                            IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, contentDescription = "Back") }
                        },
                        actions = {
                            IconButton(onClick = { searchOpen = !searchOpen; if (!searchOpen) query = "" }) {
                                Icon(if (searchOpen) Icons.Default.Close else Icons.Default.Search, contentDescription = "Search")
                            }
                            Box {
                                IconButton(onClick = { overflowOpen = true }) {
                                    Icon(Icons.Default.MoreVert, contentDescription = "More")
                                }
                                DropdownMenu(
                                    expanded = overflowOpen,
                                    onDismissRequest = { overflowOpen = false },
                                    containerColor = scheme.surfaceContainerHigh
                                ) {
                                    CompositionLocalProvider(LocalContentColor provides scheme.onSurface) {
                                        DropdownMenuItem(
                                            text = { Text("Sort (${apkSort.label})", color = scheme.onSurface) },
                                            onClick = {
                                                apkSort = when (apkSort) {
                                                    ApkSortMode.NAME -> ApkSortMode.SIZE
                                                    ApkSortMode.SIZE -> ApkSortMode.PACKAGE
                                                    ApkSortMode.PACKAGE -> ApkSortMode.NAME
                                                }
                                                overflowOpen = false
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Select all", color = scheme.onSurface) },
                                            onClick = {
                                                selectedPackages = filteredApps.map { it.packageName }.toSet()
                                                overflowOpen = false
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Preferences", color = scheme.onSurface) },
                                            onClick = { overflowOpen = false; prefsOpen = true }
                                        )
                                    }
                                }
                            }
                        }
                    )

                    TabRow(selectedTabIndex = tabIndex) {
                        Tab(selected = tabIndex == 0, onClick = { tabIndex = 0 }, text = { Text("USER APP") })
                        Tab(selected = tabIndex == 1, onClick = { tabIndex = 1 }, text = { Text("SYSTEM APP") })
                    }

                    if (selectedPackages.isNotEmpty()) {
                        Surface(color = scheme.secondaryContainer) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("${selectedPackages.size} selected", fontWeight = FontWeight.Bold)
                                Row {
                                    TextButton(onClick = { selectedPackages = emptySet() }) { Text("Clear") }
                                    Button(onClick = {
                                        val chosen = allApps.filter { it.packageName in selectedPackages }
                                        extractList(chosen)
                                    }) { Text("Extract") }
                                }
                            }
                        }
                    }

                    if (isLoading) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize().padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(filteredApps, key = { it.packageName }) { app ->
                                val checked = app.packageName in selectedPackages
                                Surface(
                                    color = scheme.surface,
                                    tonalElevation = 1.dp,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            selectedPackages = if (checked) selectedPackages - app.packageName else selectedPackages + app.packageName
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        val bmp = remember(app.packageName) {
                                            app.icon?.toBitmap(96, 96)?.asImageBitmap()
                                        }
                                        if (bmp != null) {
                                            Image(bitmap = bmp, contentDescription = null, modifier = Modifier.size(44.dp))
                                        } else {
                                            Icon(Icons.Default.Android, contentDescription = null, modifier = Modifier.size(44.dp))
                                        }
                                        Spacer(Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(app.appName, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            val splitTag = if (app.splitApks.isNotEmpty()) {
                                                " SPLIT+${StorageScanner.formatSize(app.splitApks.sumOf { it.length() })}"
                                            } else ""
                                            Text(
                                                "${app.versionName}  ${StorageScanner.formatSize(app.sourceApk.length())}$splitTag",
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                            Text(app.packageName, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        Checkbox(
                                            checked = checked,
                                            onCheckedChange = {
                                                selectedPackages = if (checked) selectedPackages - app.packageName else selectedPackages + app.packageName
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (prefsOpen) {
            AlertDialog(
                containerColor = dialogContainer,
                onDismissRequest = { prefsOpen = false },
                title = { Text("Preferences") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = exportPath,
                            onValueChange = { exportPath = it },
                            label = { Text("APK storage path") },
                            maxLines = 2,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = namePattern,
                            onValueChange = { namePattern = it },
                            label = { Text("Name pattern") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            "{A} Application name\n{P} Package name\n{V} Version name\n{C} Version code",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        val cleanPath = exportPath.ifBlank { "/storage/emulated/0/VisualFileManager/apks" }
                        val cleanPattern = namePattern.ifBlank { "{A}_{V}" }
                        exportPath = cleanPath
                        namePattern = cleanPattern
                        onSavePreferences(cleanPath, cleanPattern)
                        prefsOpen = false
                    }) { Text("OK") }
                },
                dismissButton = { TextButton(onClick = { prefsOpen = false }) { Text("CANCEL") } }
            )
        }
    }
}

@Composable
private fun TerminalSimulatorDialog(
    dialogProps: DialogProperties,
    initialDir: File,
    onStatus: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var workingDir by remember { mutableStateOf(initialDir.takeIf { it.exists() } ?: File("/storage/emulated/0")) }
    var commandInput by remember { mutableStateOf("") }
    var lines by remember { mutableStateOf(listOf(":${workingDir.absolutePath} $ ")) }

    fun runCommand(cmd: String) {
        val trimmed = cmd.trim()
        if (trimmed.isEmpty()) return
        commandInput = ""

        if (trimmed == "clear") {
            lines = listOf(":${workingDir.absolutePath} $ ")
            return
        }

        if (trimmed.startsWith("cd ")) {
            val targetRaw = trimmed.removePrefix("cd ").trim()
            val nextDir = if (targetRaw.startsWith("/")) File(targetRaw) else File(workingDir, targetRaw)
            if (nextDir.exists() && nextDir.isDirectory) {
                workingDir = nextDir
                lines = lines + ":${workingDir.absolutePath} $ $trimmed"
            } else {
                lines = lines + ":${workingDir.absolutePath} $ $trimmed" + "cd: $targetRaw: No such directory"
            }
            return
        }

        scope.launch {
            val output = withContext(Dispatchers.IO) {
                try {
                    val proc = ProcessBuilder("/system/bin/sh", "-c", trimmed)
                        .directory(workingDir.takeIf { it.isDirectory } ?: File("/storage/emulated/0"))
                        .redirectErrorStream(true)
                        .start()
                    val text = proc.inputStream.bufferedReader().readText().trimEnd()
                    proc.waitFor()
                    text.ifEmpty { "(exit ${proc.exitValue()})" }
                } catch (e: Exception) {
                    "Error: ${e.message}"
                }
            }
            lines = (lines + ":${workingDir.absolutePath} $ $trimmed" + output.lines()).takeLast(250)
            onStatus("Shell: $trimmed")
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = dialogProps) {
        Surface(color = Color.Black, modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize().padding(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        ":${workingDir.absolutePath} $",
                        color = Color(0xFFE0E0E0),
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onDismiss) { Text("EXIT", color = Color(0xFF66BB6A)) }
                }

                LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    items(lines) { line ->
                        Text(line, color = Color(0xFFECEFF1), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = commandInput,
                        onValueChange = { commandInput = it },
                        placeholder = { Text("ls, pwd, id...", color = Color.Gray) },
                        singleLine = true,
                        textStyle = LocalTextStyle.current.copy(color = Color.White, fontFamily = FontFamily.Monospace),
                        modifier = Modifier.weight(1f)
                    )
                    Button(onClick = { runCommand(commandInput) }) { Text("Run") }
                }

                val extraKeys = listOf("Esc", "Tab", "Ctrl", "Alt", "▲", "▼", "◀", "▶", "/")
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    extraKeys.forEach { key ->
                        TextButton(
                            onClick = {
                                when (key) {
                                    "Esc" -> commandInput = ""
                                    "Tab" -> commandInput += "  "
                                    "Ctrl" -> if (commandInput.isBlank()) commandInput = "ls -la"
                                    "Alt" -> if (commandInput.isBlank()) commandInput = "pwd"
                                    "▲" -> commandInput = "ls -la"
                                    "▼" -> commandInput = "pwd"
                                    "◀" -> commandInput = "cd .."
                                    "▶" -> runCommand(commandInput)
                                    else -> commandInput += key
                                }
                            }
                        ) {
                            Text(key, color = Color(0xFFB0BEC5), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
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
    rootPath: String,
    items: List<FileEntry>,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    showGreenBar: Boolean,
    darkTheme: Boolean,
    isActivePane: Boolean,
    requireFirstTapFocus: Boolean,
    onFocusPane: () -> Unit,
    searchQuery: String,
    onClearSearch: () -> Unit,
    multiSelectMode: Boolean,
    selectedPaths: Set<String>,
    onToggleSelect: (String) -> Unit,
    onNavigate: (String) -> Unit,
    onCopyPath: (String) -> Unit,
    onOpenFile: (FileEntry) -> Unit,
    onAction: (FileEntry) -> Unit,
    modifier: Modifier = Modifier
) {
    val currentFile = File(currentPath)
    val currentNorm = currentFile.absolutePath.trimEnd('/').ifEmpty { "/" }
    val rootNorm = File(rootPath).absolutePath.trimEnd('/').ifEmpty { "/" }
    val canGoUp = currentNorm != rootNorm && currentNorm != "/" && currentFile.parentFile != null
    val folderLabel = currentFile.name.ifEmpty { "/" }

    var pullDistancePx by remember { mutableFloatStateOf(0f) }
    val refreshThresholdPx = with(LocalDensity.current) { 28.dp.toPx() }
    val refreshReady = pullDistancePx >= refreshThresholdPx

    val paneHeaderBg = if (isActivePane) {
        MaterialTheme.colorScheme.primary.copy(alpha = if (darkTheme) 0.14f else 0.09f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val paneContainerColor = if (isActivePane) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.85f)
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = paneContainerColor,
        tonalElevation = if (isActivePane) 3.dp else 0.dp,
        shadowElevation = if (isActivePane) 6.dp else 0.dp,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(6.dp)
        ) {
            Surface(
                color = paneHeaderBg,
                shape = RoundedCornerShape(9.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onFocusPane() }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (canGoUp) {
                        IconButton(
                            onClick = {
                                onFocusPane()
                                val parent = currentFile.parentFile!!
                                val parentNorm = parent.absolutePath.trimEnd('/').ifEmpty { "/" }
                                val target = if (parentNorm == "/" && rootNorm != "/") rootPath else parent.absolutePath
                                onNavigate(target)
                            },
                            modifier = Modifier.size(30.dp)
                        ) {
                            Icon(Icons.Default.ArrowUpward, contentDescription = "Up", modifier = Modifier.size(18.dp))
                        }
                    } else {
                        IconButton(
                            onClick = { onFocusPane(); onNavigate(rootPath) },
                            modifier = Modifier.size(30.dp)
                        ) {
                            Icon(Icons.Default.Home, contentDescription = "Home", modifier = Modifier.size(18.dp))
                        }
                    }
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            if (isActivePane) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary)
                                )
                            }
                            Text(
                                text = "$title • $folderLabel",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = currentPath,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = { onFocusPane(); onRefresh() },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Quick refresh",
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    IconButton(
                        onClick = { onFocusPane(); onCopyPath(currentPath) },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = "Copy path",
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(6.dp))

            val listState = rememberLazyListState()
            val canPullToRefresh = listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(currentPath, canPullToRefresh) {
                        detectVerticalDragGestures(
                            onDragEnd = {
                                if ((refreshReady || pullDistancePx > 8f) && !isRefreshing) {
                                    onFocusPane()
                                    onRefresh()
                                }
                                pullDistancePx = 0f
                            },
                            onDragCancel = { pullDistancePx = 0f },
                            onVerticalDrag = { change, dragAmount ->
                                if (canPullToRefresh && (dragAmount > 0f || pullDistancePx > 0f)) {
                                    change.consume()
                                    pullDistancePx = (pullDistancePx + dragAmount * 0.65f).coerceIn(0f, refreshThresholdPx * 1.6f)
                                }
                            }
                        )
                    }
            ) {
                if (pullDistancePx > 8f || isRefreshing) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        shadowElevation = 4.dp,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            Text(
                                text = if (isRefreshing) "Refreshing..." else if (refreshReady) "Release to refresh" else "Pull to refresh",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }

                if (items.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable { onFocusPane() }
                            .padding(16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = if (searchQuery.isNotBlank()) Icons.Default.SearchOff else Icons.Default.FolderOpen,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(32.dp)
                            )
                            Text(
                                text = if (searchQuery.isNotBlank()) "No matches for \"$searchQuery\"" else "Folder is empty",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (searchQuery.isNotBlank()) {
                                TextButton(onClick = onClearSearch) { Text("Clear search") }
                            }
                        }
                    }
                } else {
                    LaunchedEffect(listState.isScrollInProgress, isActivePane) {
                        if (listState.isScrollInProgress && !isActivePane) {
                            onFocusPane()
                        }
                    }

                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(top = if (isRefreshing || pullDistancePx > 16f) 34.dp else 0.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        items(items, key = { it.file.absolutePath }) { entry ->
                            val fillFraction = (entry.percentOfParent / 100f).coerceIn(0f, 1f)
                            val isSelected = entry.file.absolutePath in selectedPaths
                            val meta = remember(entry.file.absolutePath) { FileOps.fileTypeInfo(entry.file) }
                            val badgePalette = remember(entry.file.absolutePath, meta.badge, darkTheme) {
                                badgePaletteFor(entry.file, meta.badge, darkTheme)
                            }
                            val cardBorder = if (isSelected) {
                                BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                            } else {
                                BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                            }

                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                border = cardBorder,
                                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                else MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        if (requireFirstTapFocus && !isActivePane) {
                                            onFocusPane()
                                            return@clickable
                                        }
                                        if (multiSelectMode) onToggleSelect(entry.file.absolutePath)
                                        else if (entry.isDirectory) onNavigate(entry.file.absolutePath)
                                        else onOpenFile(entry)
                                    }
                            ) {
                                Box(modifier = Modifier.fillMaxWidth()) {
                                    if (entry.isDirectory && showGreenBar && fillFraction > 0f && !isSelected) {
                                        Box(
                                            modifier = Modifier
                                                .matchParentSize()
                                                .fillMaxWidth(fillFraction)
                                                .background(
                                                    Brush.horizontalGradient(
                                                        colors = listOf(
                                                            Color(0xFF2E7D32).copy(alpha = if (darkTheme) 0.28f else 0.18f),
                                                            Color(0xFF66BB6A).copy(alpha = 0.04f)
                                                        )
                                                    )
                                                )
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 9.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (multiSelectMode) {
                                            Checkbox(
                                                checked = isSelected,
                                                onCheckedChange = {
                                                    if (requireFirstTapFocus && !isActivePane) {
                                                        onFocusPane()
                                                    } else {
                                                        onToggleSelect(entry.file.absolutePath)
                                                    }
                                                },
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Spacer(Modifier.width(7.dp))
                                        }
                                        Icon(
                                            imageVector = if (entry.isDirectory) Icons.Default.Folder else Icons.Default.InsertDriveFile,
                                            contentDescription = null,
                                            tint = if (entry.isDirectory) Color(0xFF43A047) else MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                if (!entry.isDirectory) {
                                                    Surface(
                                                        color = badgePalette.container,
                                                        shape = RoundedCornerShape(5.dp)
                                                    ) {
                                                        Text(
                                                            text = meta.badge,
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontWeight = FontWeight.Bold,
                                                            color = badgePalette.content,
                                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                        )
                                                    }
                                                }
                                                Text(
                                                    entry.name,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    fontWeight = if (entry.isDirectory) FontWeight.Medium else FontWeight.Normal,
                                                    style = MaterialTheme.typography.bodySmall
                                                )
                                            }
                                            Spacer(Modifier.height(2.dp))
                                            Text(
                                                text = "${meta.label} • ${StorageScanner.formatSize(entry.sizeBytes)} • ${entry.percentOfParent.toInt()}%",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (entry.isDirectory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (!multiSelectMode) {
                                            IconButton(
                                                onClick = { onFocusPane(); onAction(entry) },
                                                modifier = Modifier.size(28.dp)
                                            ) {
                                                Icon(Icons.Default.MoreVert, contentDescription = "Options", modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
