package com.visualfilemanager.util

import android.os.Environment
import android.os.StatFs
import java.io.File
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

    fun analyze(root: File = Environment.getExternalStorageDirectory()): StorageOverview {
        val stat = StatFs(root.absolutePath)
        val total = stat.totalBytes.coerceAtLeast(1L)
        val free = stat.availableBytes
        val used = (total - free).coerceAtLeast(0L)
        val usedPercent = ((used.toDouble() / total.toDouble()) * 100.0).toInt().coerceIn(0, 100)

        val allFiles = mutableListOf<File>()
        val trashDir = getTrashDir(root)
        val trashFiles = mutableListOf<File>()

        fun walk(dir: File, depth: Int) {
            if (depth > 8) return
            val children = dir.listFiles() ?: return
            for (f in children) {
                if (f.absolutePath.startsWith(trashDir.absolutePath)) {
                    if (f.isFile) trashFiles.add(f)
                    continue
                }
                if (f.isDirectory) {
                    if (!f.name.startsWith("Android") || depth < 2) {
                        walk(f, depth + 1)
                    }
                } else if (f.isFile) {
                    allFiles.add(f)
                }
            }
        }
        walk(root, 0)

        val large = allFiles.filter { it.length() >= 50L * 1024L * 1024L }
            .sortedByDescending { it.length() }

        val bySize = allFiles.filter { it.length() >= 100L * 1024L }
            .groupBy { it.length() }
            .filter { it.value.size > 1 }

        val dupGroups = mutableListOf<List<File>>()
        for ((_, list) in bySize.entries.take(40)) {
            val byHash = list.groupBy { FileOps.computeHash(it, "MD5") }
                .filter { it.value.size > 1 }
            dupGroups.addAll(byHash.values)
        }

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
