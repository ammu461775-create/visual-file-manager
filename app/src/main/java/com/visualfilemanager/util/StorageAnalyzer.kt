package com.visualfilemanager.util

import android.os.Environment
import android.os.StatFs
import java.io.File
import java.io.RandomAccessFile
import java.util.Locale

data class StorageOverview(
    val totalBytes: Long,
    val usedBytes: Long,
    val usedPercent: Int,
    val largeFiles: List<File>,
    val duplicateGroups: List<List<File>>,
    val recycleBinFiles: List<File>,
    val compressedFiles: List<File>,
    val apkFiles: List<File>,
    val categories: List<CategoryBucket>
)

data class CategoryBucket(
    val name: String,
    val sizeBytes: Long,
    val colorHex: Long,
    val files: List<File>
)

data class ScanProgress(
    val percent: Int = 0,
    val currentPath: String = "Preparing scan...",
    val scannedFiles: Int = 0
)

object StorageAnalyzer {

    private val videoExt = setOf("mp4", "mkv", "avi", "mov", "webm", "3gp")
    private val archiveExt = setOf("zip", "rar", "7z", "tar", "gz")
    private val imageExt = setOf("jpg", "jpeg", "png", "webp", "gif", "heic")
    private val audioExt = setOf("mp3", "wav", "m4a", "flac", "aac", "ogg")
    private val docExt = setOf("pdf", "doc", "docx", "txt", "xlsx", "xls", "ppt", "pptx", "csv", "md")
    private val apkExt = setOf("apk", "xapk", "apks")

    fun getTrashDir(root: File = Environment.getExternalStorageDirectory()): File {
        return File(root, ".VFM_Trash").apply { if (!exists()) mkdirs() }
    }

    fun analyze(
        root: File = Environment.getExternalStorageDirectory(),
        onProgress: (ScanProgress) -> Unit = {}
    ): StorageOverview {
        val stat = StatFs(root.absolutePath)
        val total = stat.totalBytes.coerceAtLeast(1L)
        val free = stat.availableBytes
        val used = (total - free).coerceAtLeast(0L)
        val usedPercent = ((used.toDouble() / total.toDouble()) * 100.0).toInt().coerceIn(0, 100)

        onProgress(ScanProgress(percent = 5, currentPath = root.absolutePath, scannedFiles = 0))

        val allFiles = mutableListOf<File>()
        val trashDir = getTrashDir(root)
        val trashFiles = mutableListOf<File>()

        val topDirs = root.listFiles()?.filter { it.isDirectory } ?: emptyList()
        val totalTop = topDirs.size.coerceAtLeast(1)

        fun walk(dir: File, depth: Int, basePercent: Float, spanPercent: Float) {
            if (depth > 8) return
            val children = dir.listFiles() ?: return
            onProgress(
                ScanProgress(
                    percent = basePercent.toInt().coerceIn(5, 75),
                    currentPath = dir.absolutePath,
                    scannedFiles = allFiles.size
                )
            )
            val subDirs = children.filter { it.isDirectory }
            val step = if (subDirs.isNotEmpty()) spanPercent / subDirs.size else 0f

            for (f in children) {
                if (f.absolutePath.startsWith(trashDir.absolutePath)) {
                    if (f.isFile) trashFiles.add(f)
                    continue
                }
                if (f.isFile) {
                    allFiles.add(f)
                }
            }
            subDirs.forEachIndexed { idx, sub ->
                if (!sub.name.startsWith("Android") || depth < 1) {
                    walk(sub, depth + 1, basePercent + (idx * step), step.coerceAtLeast(0.2f))
                }
            }
        }

        root.listFiles()?.filter { it.isFile }?.let { allFiles.addAll(it) }

        val spanPerTop = 65f / totalTop
        topDirs.forEachIndexed { idx, dir ->
            val start = 8f + (idx * spanPerTop)
            walk(dir, 1, start, spanPerTop)
        }

        onProgress(
            ScanProgress(
                percent = 78,
                currentPath = "Finding large & duplicate files...",
                scannedFiles = allFiles.size
            )
        )

        val large = allFiles.filter { it.length() >= 50L * 1024L * 1024L }
            .sortedByDescending { it.length() }

        val bySize = allFiles.filter { it.length() >= 100L * 1024L }
            .groupBy { it.length() }
            .filter { it.value.size > 1 }

        val dupGroups = mutableListOf<List<File>>()
        val candidateEntries = bySize.entries.take(50)
        candidateEntries.forEachIndexed { index, (_, list) ->
            val sample = list.first()
            onProgress(
                ScanProgress(
                    percent = 78 + (((index + 1).toFloat() / candidateEntries.size.coerceAtLeast(1)) * 12f).toInt(),
                    currentPath = sample.absolutePath,
                    scannedFiles = allFiles.size
                )
            )
            val byEdge = list.groupBy { quickEdgeSignature(it) }.filter { it.value.size > 1 }
            for ((_, edgeList) in byEdge) {
                val byHash = edgeList.groupBy { FileOps.computeHash(it, "MD5") }
                    .filter { it.value.size > 1 }
                dupGroups.addAll(byHash.values)
            }
        }

        onProgress(
            ScanProgress(
                percent = 94,
                currentPath = "Grouping categories...",
                scannedFiles = allFiles.size
            )
        )

        val videos = mutableListOf<File>()
        val archives = mutableListOf<File>()
        val images = mutableListOf<File>()
        val audios = mutableListOf<File>()
        val docs = mutableListOf<File>()
        val apks = mutableListOf<File>()
        val others = mutableListOf<File>()

        for (f in allFiles) {
            when (f.extension.lowercase(Locale.ROOT)) {
                in videoExt -> videos.add(f)
                in archiveExt -> archives.add(f)
                in imageExt -> images.add(f)
                in audioExt -> audios.add(f)
                in docExt -> docs.add(f)
                in apkExt -> apks.add(f)
                else -> others.add(f)
            }
        }

        val categories = listOf(
            CategoryBucket("Videos", videos.sumOf { it.length() }, 0xFF9C27B0, videos.sortedByDescending { it.length() }),
            CategoryBucket("Compressed files", archives.sumOf { it.length() }, 0xFF4CAF50, archives.sortedByDescending { it.length() }),
            CategoryBucket("Images", images.sumOf { it.length() }, 0xFFE91E63, images.sortedByDescending { it.length() }),
            CategoryBucket("Audio files", audios.sumOf { it.length() }, 0xFF3F51B5, audios.sortedByDescending { it.length() }),
            CategoryBucket("Documents", docs.sumOf { it.length() }, 0xFFFF9800, docs.sortedByDescending { it.length() }),
            CategoryBucket("Installation files", apks.sumOf { it.length() }, 0xFF8BC34A, apks.sortedByDescending { it.length() }),
            CategoryBucket("Other files", others.sumOf { it.length() }, 0xFF2196F3, others.sortedByDescending { it.length() }),
            CategoryBucket("Recycle bin", trashFiles.sumOf { it.length() }, 0xFF9E9E9E, trashFiles.sortedByDescending { it.length() })
        )

        onProgress(
            ScanProgress(
                percent = 100,
                currentPath = "Scan complete",
                scannedFiles = allFiles.size
            )
        )

        return StorageOverview(
            totalBytes = total,
            usedBytes = used,
            usedPercent = usedPercent,
            largeFiles = large,
            duplicateGroups = dupGroups,
            recycleBinFiles = trashFiles,
            compressedFiles = archives.sortedByDescending { it.length() },
            apkFiles = apks.sortedByDescending { it.length() },
            categories = categories
        )
    }

    private fun quickEdgeSignature(file: File): String {
        return try {
            val len = file.length()
            RandomAccessFile(file, "r").use { raf ->
                val head = ByteArray(minOf(256L, len).toInt())
                raf.read(head)
                val tail = ByteArray(minOf(256L, len).toInt())
                if (len > 256L) {
                    raf.seek(len - tail.size)
                    raf.read(tail)
                }
                "${head.contentHashCode()}_${tail.contentHashCode()}"
            }
        } catch (_: Exception) {
            file.absolutePath
        }
    }

    fun moveToRecycleBin(file: File): Boolean {
        val trash = getTrashDir()
        val target = File(trash, "${System.currentTimeMillis()}_${file.name}")
        return try {
            file.renameTo(target) || (FileOps.copyItem(file, trash) && file.deleteRecursively())
        } catch (_: Exception) {
            false
        }
    }
}
