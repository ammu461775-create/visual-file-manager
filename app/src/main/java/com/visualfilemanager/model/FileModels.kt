package com.visualfilemanager.model

import java.io.File

data class FileEntry(
    val file: File,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val percentOfParent: Float,
    val lastModified: Long = 0L
)

enum class PaneMode {
    SINGLE,
    DUAL
}

data class ManagerSettings(
    val paneMode: PaneMode = PaneMode.DUAL,
    val dualSplitRatio: Float = 0.5f,
    val showHiddenFiles: Boolean = false,
    val showGreenStorageBar: Boolean = true,
    val autoSignApk: Boolean = true,
    val rootModeRequested: Boolean = false,
    val defaultStorageRoot: String = "/storage/emulated/0",
    val leftStartupPath: String = "/storage/emulated/0",
    val rightStartupPath: String = "/storage/emulated/0/Download",
    val darkTheme: Boolean = false,
    val apkExportPath: String = "/storage/emulated/0/VisualFileManager/apks",
    val apkNamePattern: String = "{A}_{V}",
    val createBackupOnSave: Boolean = true,
    val showTerminalTip: Boolean = true
)
