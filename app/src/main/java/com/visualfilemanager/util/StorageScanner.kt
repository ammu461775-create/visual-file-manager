package com.visualfilemanager.util

import com.visualfilemanager.model.FileEntry
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

enum class SortMode(val label: String) {
    NAME_ASC("Name A→Z"),
    NAME_DESC("Name Z→A"),
    SIZE_DESC("Size High→Low"),
    SIZE_ASC("Size Low→High"),
    NUMBER_ASC("Number (1,2,10)")
}

object StorageScanner {

    private data class CachedSize(val bytes: Long, val timestampMs: Long)

    private val sizeCache = ConcurrentHashMap<String, CachedSize>()
    private const val CACHE_TTL_MS = 60_000L

    fun invalidateCache(pathPrefix: String? = null) {
        if (pathPrefix == null) {
            sizeCache.clear()
        } else {
            val normalized = File(pathPrefix).absolutePath
            sizeCache.keys.removeIf { it == normalized || it.startsWith("$normalized/") }
        }
    }

    fun removeEntry(path: String) {
        invalidateCache(path)
    }

    fun listDirectoryFast(
        dir: File,
        showHidden: Boolean,
        sortMode: SortMode = SortMode.NAME_ASC
    ): List<FileEntry> {
        if (!dir.exists() || !dir.isDirectory) return emptyList()

        val rawChildren = dir.listFiles()
            ?.filter { showHidden || !it.name.startsWith(".") }
            ?: emptyList()

        val entries = rawChildren.map { file ->
            val cached = if (file.isDirectory) getCachedSizeIfFresh(file) else null
            FileEntry(
                file = file,
                name = file.name,
                isDirectory = file.isDirectory,
                sizeBytes = cached ?: if (file.isDirectory) 0L else file.length(),
                percentOfParent = 0f
            )
        }

        return sortEntries(recalculatePercentages(entries), sortMode)
    }

    fun computeSizesForEntries(
        entries: List<FileEntry>,
        sortMode: SortMode,
        shouldContinue: () -> Boolean = { true }
    ): List<FileEntry> {
        if (entries.isEmpty()) return emptyList()

        val updated = entries.map { entry ->
            if (!shouldContinue()) return entries
            if (!entry.isDirectory) {
                entry
            } else {
                val size = getFolderSizeCached(entry.file)
                entry.copy(sizeBytes = size)
            }
        }

        return sortEntries(recalculatePercentages(updated), sortMode)
    }

    fun scanDirectory(
        dir: File,
        showHidden: Boolean,
        sortMode: SortMode = SortMode.NAME_ASC
    ): List<FileEntry> {
        val fast = listDirectoryFast(dir, showHidden, sortMode)
        return computeSizesForEntries(fast, sortMode)
    }

    private fun recalculatePercentages(entries: List<FileEntry>): List<FileEntry> {
        val total = entries.sumOf { it.sizeBytes }.coerceAtLeast(1L)
        return entries.map { entry ->
            val pct = ((entry.sizeBytes.toDouble() / total.toDouble()) * 100.0)
                .toFloat()
                .coerceIn(0f, 100f)
            entry.copy(percentOfParent = pct)
        }
    }

    private fun sortEntries(entries: List<FileEntry>, sortMode: SortMode): List<FileEntry> {
        val comparator: Comparator<FileEntry> = when (sortMode) {
            SortMode.NAME_ASC -> compareBy<FileEntry> { !it.isDirectory }
                .thenBy { it.name.lowercase(Locale.ROOT) }
            SortMode.NAME_DESC -> compareBy<FileEntry> { !it.isDirectory }
                .thenByDescending { it.name.lowercase(Locale.ROOT) }
            SortMode.SIZE_DESC -> compareBy<FileEntry> { !it.isDirectory }
                .thenByDescending { it.sizeBytes }
                .thenBy { it.name.lowercase(Locale.ROOT) }
            SortMode.SIZE_ASC -> compareBy<FileEntry> { !it.isDirectory }
                .thenBy { it.sizeBytes }
                .thenBy { it.name.lowercase(Locale.ROOT) }
            SortMode.NUMBER_ASC -> compareBy<FileEntry> { !it.isDirectory }
                .thenComparator { a, b -> compareNatural(a.name, b.name) }
        }
        return entries.sortedWith(comparator)
    }

    private fun getCachedSizeIfFresh(folder: File): Long? {
        if (!folder.exists()) {
            sizeCache.remove(folder.absolutePath)
            return null
        }
        val key = folder.absolutePath
        val now = System.currentTimeMillis()
        val cached = sizeCache[key] ?: return null
        return if (now - cached.timestampMs <= CACHE_TTL_MS) cached.bytes else null
    }

    private fun getFolderSizeCached(folder: File): Long {
        getCachedSizeIfFresh(folder)?.let { return it }
        val computed = computeFolderSizeRecursive(folder, depth = 0, budget = intArrayOf(4000))
        sizeCache[folder.absolutePath] = CachedSize(computed, System.currentTimeMillis())
        return computed
    }

    private fun computeFolderSizeRecursive(folder: File, depth: Int, budget: IntArray): Long {
        if (depth > 10 || budget[0] <= 0) return 0L
        val children = folder.listFiles() ?: return 0L
        var sum = 0L
        for (child in children) {
            if (budget[0] <= 0) break
            budget[0]--
            sum += if (child.isDirectory) {
                computeFolderSizeRecursive(child, depth + 1, budget)
            } else {
                child.length()
            }
        }
        return sum
    }

    private fun compareNatural(a: String, b: String): Int {
        val regex = Regex("(\\d+|\\D+)")
        val tokensA = regex.findAll(a.lowercase(Locale.ROOT)).map { it.value }.toList()
        val tokensB = regex.findAll(b.lowercase(Locale.ROOT)).map { it.value }.toList()
        val n = minOf(tokensA.size, tokensB.size)
        for (i in 0 until n) {
            val ta = tokensA[i]
            val tb = tokensB[i]
            val numA = ta.toBigIntegerOrNull()
            val numB = tb.toBigIntegerOrNull()
            val cmp = if (numA != null && numB != null) {
                numA.compareTo(numB)
            } else {
                ta.compareTo(tb)
            }
            if (cmp != 0) return cmp
        }
        return tokensA.size.compareTo(tokensB.size)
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
