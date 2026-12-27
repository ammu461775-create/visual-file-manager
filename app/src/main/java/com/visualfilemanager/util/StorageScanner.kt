package com.visualfilemanager.util

import com.visualfilemanager.model.FileEntry
import java.io.File
import java.util.Locale

object StorageScanner {

    fun scanDirectory(dir: File, showHidden: Boolean): List<FileEntry> {
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        val children = dir.listFiles()
            ?.filter { showHidden || !it.name.startsWith(".") }
            ?.sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase(Locale.ROOT) })
            ?: emptyList()

        val sizes = children.map { file ->
            if (file.isDirectory) shallowFolderSize(file) else file.length()
        }
        val total = sizes.sum().coerceAtLeast(1L)

        return children.mapIndexed { idx, file ->
            val size = sizes[idx]
            val pct = ((size.toDouble() / total.toDouble()) * 100.0).toFloat().coerceIn(0f, 100f)
            FileEntry(
                file = file,
                name = file.name,
                isDirectory = file.isDirectory,
                sizeBytes = size,
                percentOfParent = pct
            )
        }
    }

    // Fast shallow scan so phone UI doesn't freeze on large SD cards
    private fun shallowFolderSize(folder: File): Long {
        val entries = folder.listFiles() ?: return 0L
        var sum = 0L
        for (entry in entries.take(250)) {
            sum += if (entry.isFile) entry.length() else 0L
        }
        return sum
    }

    fun formatSize(bytes: Long): String {
        val gb = 1024.0 * 1024.0 * 1024.0
        val mb = 1024.0 * 1024.0
        val kb = 1024.0
        return when {
            bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
            bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
            bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
            else -> "$bytes B"
        }
    }
}
