package com.visualfilemanager.util

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Build
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class ApkInspectionReport(
    val entryCount: Int,
    val dexCount: Int,
    val hasManifest: Boolean,
    val hasResourcesArsc: Boolean,
    val hasSignatureMetaInf: Boolean,
    val topEntries: List<String>
)

data class InstalledApkInfo(
    val appName: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val isSystemApp: Boolean,
    val sourceApk: File,
    val splitApks: List<File>,
    val totalBytes: Long,
    val icon: Drawable?
)

data class FileTypeMeta(
    val badge: String,
    val label: String,
    val category: String
)

object FileOps {

    fun fileTypeInfo(file: File): FileTypeMeta {
        if (file.isDirectory) return FileTypeMeta("DIR", "Folder", "Folder")
        return when (file.extension.lowercase()) {
            "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic" -> FileTypeMeta("IMG", "Image", "Images")
            "mp4", "mkv", "avi", "mov", "webm", "flv", "3gp", "ts", "m4v" -> FileTypeMeta("VID", "Video", "Videos")
            "mp3", "wav", "m4a", "aac", "ogg", "flac" -> FileTypeMeta("AUD", "Audio", "Audio")
            "apk", "apks", "xapk" -> FileTypeMeta("APK", "Android App", "APKs")
            "pdf" -> FileTypeMeta("PDF", "PDF Doc", "Documents")
            "doc", "docx", "rtf", "odt" -> FileTypeMeta("DOC", "Document", "Documents")
            "xls", "xlsx", "csv" -> FileTypeMeta("XLS", "Spreadsheet", "Documents")
            "ppt", "pptx" -> FileTypeMeta("PPT", "Presentation", "Documents")
            "txt", "md", "log", "json", "xml", "kt", "java", "py", "js", "html", "css", "smali" ->
                FileTypeMeta(file.extension.uppercase().take(4), "Text/Code", "Documents")
            "zip", "rar", "7z", "tar", "gz", "jar", "obb" -> FileTypeMeta("ZIP", "Archive", "Archives")
            else -> {
                val ext = file.extension.uppercase().take(4).ifBlank { "FILE" }
                FileTypeMeta(ext, "File", "Other")
            }
        }
    }

    fun copyItem(src: File, destDir: File): Boolean {
        if (!src.exists() || !destDir.isDirectory) return false
        val target = File(destDir, src.name)
        return try {
            if (src.canonicalPath == target.canonicalPath) return true
            if (src.isDirectory) src.copyRecursively(target, overwrite = true)
            else src.copyTo(target, overwrite = true)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun moveItem(src: File, destDir: File): Boolean {
        if (!src.exists() || !destDir.isDirectory) return false
        val target = File(destDir, src.name)
        return try {
            if (src.canonicalPath == target.canonicalPath) return true
            if (src.renameTo(target)) return true
            if (!copyItem(src, destDir)) return false
            src.deleteRecursively()
        } catch (_: Exception) {
            false
        }
    }

    fun renameItem(src: File, newName: String): Boolean {
        val clean = newName.trim()
        if (clean.isEmpty() || clean == "." || clean == "..") return false
        val parent = src.parentFile ?: return false
        val dest = File(parent, clean)
        return try {
            if (src.canonicalPath == dest.canonicalPath) return true
            src.renameTo(dest)
        } catch (_: Exception) {
            false
        }
    }

    fun deleteItem(target: File): Boolean {
        return try {
            if (!target.exists()) true else target.deleteRecursively()
        } catch (_: Exception) {
            false
        }
    }

    fun createFolder(parentDir: File, name: String): Boolean {
        val clean = name.trim()
        if (clean.isEmpty() || !parentDir.exists()) return false
        return try {
            val dir = File(parentDir, clean)
            dir.exists() || dir.mkdirs()
        } catch (_: Exception) {
            false
        }
    }

    fun listArchiveEntries(archiveFile: File): List<String> {
        return try {
            ZipFile(archiveFile).use { zip ->
                val list = mutableListOf<String>()
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val e = entries.nextElement()
                    list.add(
                        if (e.isDirectory) "[DIR] ${e.name}"
                        else "${e.name} (${StorageScanner.formatSize(e.size.coerceAtLeast(0L))})"
                    )
                }
                list
            }
        } catch (e: Exception) {
            listOf("Error reading archive: ${e.message}")
        }
    }

    fun inspectApkOrZip(file: File): ApkInspectionReport {
        var entryCount = 0
        var dexCount = 0
        var hasManifest = false
        var hasResources = false
        var hasMetaInf = false
        val entries = mutableListOf<String>()

        try {
            ZipInputStream(BufferedInputStream(FileInputStream(file))).use { zis ->
                var entry: ZipEntry? = zis.nextEntry
                while (entry != null) {
                    val name = entry.name
                    entryCount++
                    if (name.endsWith(".dex")) dexCount++
                    if (name == "AndroidManifest.xml") hasManifest = true
                    if (name == "resources.arsc") hasResources = true
                    if (
                        name.startsWith("META-INF/") &&
                        (name.endsWith(".RSA") || name.endsWith(".DSA") || name.endsWith(".EC") || name.endsWith(".SF"))
                    ) {
                        hasMetaInf = true
                    }
                    if (entries.size < 150) {
                        val sizeLabel = if (entry.isDirectory) "DIR" else StorageScanner.formatSize(entry.size.coerceAtLeast(0L))
                        entries.add("$name  ($sizeLabel)")
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        } catch (e: Exception) {
            entries.add("Error reading archive: ${e.message}")
        }

        return ApkInspectionReport(
            entryCount = entryCount,
            dexCount = dexCount,
            hasManifest = hasManifest,
            hasResourcesArsc = hasResources,
            hasSignatureMetaInf = hasMetaInf,
            topEntries = entries
        )
    }

    fun zipItems(sources: List<File>, destZip: File): Boolean {
        if (sources.isEmpty()) return false
        return try {
            destZip.parentFile?.mkdirs()
            val canonicalDest = destZip.canonicalPath
            ZipOutputStream(BufferedOutputStream(FileOutputStream(destZip))).use { zos ->
                fun addFile(file: File, basePath: String) {
                    if (!file.exists() || file.canonicalPath == canonicalDest) return
                    val entryName = if (basePath.isEmpty()) file.name else "$basePath/${file.name}"
                    if (file.isDirectory) {
                        zos.putNextEntry(ZipEntry("$entryName/"))
                        zos.closeEntry()
                        file.listFiles()?.forEach { addFile(it, entryName) }
                    } else {
                        zos.putNextEntry(ZipEntry(entryName))
                        BufferedInputStream(FileInputStream(file)).use { fis -> fis.copyTo(zos) }
                        zos.closeEntry()
                    }
                }
                sources.forEach { addFile(it, "") }
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun extractArchive(archiveFile: File, destDir: File): Boolean {
        if (!archiveFile.exists() || !archiveFile.isFile) return false
        if (!destDir.exists()) destDir.mkdirs()
        val canonicalDest = destDir.canonicalPath
        val prefix = if (canonicalDest.endsWith(File.separator)) canonicalDest else canonicalDest + File.separator
        return try {
            ZipInputStream(BufferedInputStream(FileInputStream(archiveFile))).use { zis ->
                var entry: ZipEntry? = zis.nextEntry
                while (entry != null) {
                    val safeName = entry.name.replace('\\', '/')
                    val outFile = File(destDir, safeName)
                    val canonicalOut = outFile.canonicalPath
                    if (!canonicalOut.startsWith(prefix) && canonicalOut != canonicalDest) {
                        zis.closeEntry()
                        entry = zis.nextEntry
                        continue
                    }
                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        BufferedOutputStream(FileOutputStream(outFile)).use { fos ->
                            zis.copyTo(fos)
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun computeHash(file: File, algorithm: String): String {
        return try {
            val digest = MessageDigest.getInstance(algorithm)
            BufferedInputStream(FileInputStream(file)).use { fis ->
                val buffer = ByteArray(8192)
                var read = fis.read(buffer)
                while (read != -1) {
                    digest.update(buffer, 0, read)
                    read = fis.read(buffer)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        } catch (e: Exception) {
            "Error: ${e.message}"
        }
    }

    fun batchRenamePrefix(dir: File, prefix: String): Int {
        if (prefix.isBlank() || !dir.isDirectory) return 0
        var count = 0
        dir.listFiles()?.forEach { file ->
            if (file.isFile && !file.name.startsWith(prefix)) {
                val target = File(dir, "$prefix${file.name}")
                if (!target.exists() && file.renameTo(target)) count++
            }
        }
        return count
    }

    fun readTextSafe(file: File): String {
        return try {
            if (!file.exists() || !file.isFile) return ""
            if (file.length() > 1024 * 1024) "File too large (>1 MB) for built-in editor."
            else file.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: Exception) {
            "Error reading file: ${e.message}"
        }
    }

    fun writeTextSafe(file: File, content: String, createBackup: Boolean = false): Boolean {
        return try {
            file.parentFile?.mkdirs()
            if (createBackup && file.exists()) {
                val bak = File(file.parentFile, "${file.name}.bak")
                file.copyTo(bak, overwrite = true)
            }
            val tmp = File(file.parentFile, ".${file.name}.tmp")
            tmp.bufferedWriter(Charsets.UTF_8).use { it.write(content) }
            if (file.exists() && !tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun listInstalledApks(context: Context): List<InstalledApkInfo> {
        val pm = context.packageManager
        val apps = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledApplications(0)
            }
        } catch (_: Exception) {
            emptyList()
        }

        return apps.mapNotNull { app ->
            val src = File(app.sourceDir ?: return@mapNotNull null)
            if (!src.exists()) return@mapNotNull null

            val splits = app.splitSourceDirs
                ?.mapNotNull { path -> File(path).takeIf { it.exists() } }
                ?: emptyList()

            val pkgInfo = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(app.packageName, PackageManager.PackageInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(app.packageName, 0)
                }
            } catch (_: Exception) {
                null
            }

            val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pkgInfo?.longVersionCode ?: 0L
            } else {
                @Suppress("DEPRECATION")
                pkgInfo?.versionCode?.toLong() ?: 0L
            }

            val isSystem = (app.flags and ApplicationInfo.FLAG_SYSTEM) != 0 ||
                (app.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0

            val totalBytes = src.length() + splits.sumOf { it.length() }

            InstalledApkInfo(
                appName = pm.getApplicationLabel(app).toString(),
                packageName = app.packageName,
                versionName = pkgInfo?.versionName ?: "1.0",
                versionCode = versionCode,
                isSystemApp = isSystem,
                sourceApk = src,
                splitApks = splits,
                totalBytes = totalBytes,
                icon = try { pm.getApplicationIcon(app) } catch (_: Exception) { null }
            )
        }.sortedBy { it.appName.lowercase() }
    }

    fun extractApk(
        apkInfo: InstalledApkInfo,
        destDir: File,
        namePattern: String,
        includeSplits: Boolean = true
    ): Result<File> {
        return try {
            destDir.mkdirs()
            val safeAppName = apkInfo.appName.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
            val baseName = namePattern
                .replace("{A}", safeAppName.ifBlank { apkInfo.packageName })
                .replace("{P}", apkInfo.packageName)
                .replace("{V}", apkInfo.versionName)
                .replace("{C}", apkInfo.versionCode.toString())
                .ifBlank { apkInfo.packageName }

            val outApk = File(destDir, "$baseName.apk")
            apkInfo.sourceApk.copyTo(outApk, overwrite = true)

            if (includeSplits && apkInfo.splitApks.isNotEmpty()) {
                val splitFolder = File(destDir, "${baseName}_splits")
                splitFolder.mkdirs()
                apkInfo.splitApks.forEach { split ->
                    split.copyTo(File(splitFolder, split.name), overwrite = true)
                }
            }
            Result.success(outApk)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
