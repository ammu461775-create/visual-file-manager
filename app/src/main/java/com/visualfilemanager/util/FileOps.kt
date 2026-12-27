package com.visualfilemanager.util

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

object FileOps {

    fun copyItem(src: File, destDir: File): Boolean {
        if (!src.exists() || !destDir.isDirectory) return false
        val target = File(destDir, src.name)
        return try {
            if (src.isDirectory) src.copyRecursively(target, overwrite = true)
            else src.copyTo(target, overwrite = true)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun moveItem(src: File, destDir: File): Boolean {
        if (!copyItem(src, destDir)) return false
        return try {
            src.deleteRecursively()
        } catch (_: Exception) {
            false
        }
    }

    fun renameItem(src: File, newName: String): Boolean {
        if (newName.isBlank()) return false
        val dest = File(src.parentFile, newName)
        return try {
            src.renameTo(dest)
        } catch (_: Exception) {
            false
        }
    }

    fun deleteItem(target: File): Boolean {
        return try {
            target.deleteRecursively()
        } catch (_: Exception) {
            false
        }
    }

    fun createFolder(parentDir: File, name: String): Boolean {
        if (name.isBlank()) return false
        return try {
            File(parentDir, name).mkdirs()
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
                        FileInputStream(file).use { fis -> fis.copyTo(zos) }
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
        if (!destDir.exists()) destDir.mkdirs()
        val canonicalDest = destDir.canonicalPath
        return try {
            ZipInputStream(FileInputStream(archiveFile)).use { zis ->
                var entry: ZipEntry? = zis.nextEntry
                while (entry != null) {
                    val outFile = File(destDir, entry.name)
                    if (!outFile.canonicalPath.startsWith(canonicalDest + File.separator) && outFile.canonicalPath != canonicalDest) {
                        zis.closeEntry()
                        entry = zis.nextEntry
                        continue
                    }
                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        FileOutputStream(outFile).use { fos ->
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
            FileInputStream(file).use { fis ->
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
        var count = 0
        dir.listFiles()?.forEach { file ->
            if (file.isFile && !file.name.startsWith(prefix)) {
                val target = File(dir, "$prefix${file.name}")
                if (file.renameTo(target)) count++
            }
        }
        return count
    }

    fun readTextSafe(file: File): String {
        return try {
            if (file.length() > 1024 * 1024) "File too large (>1 MB) for built-in editor."
            else file.readText(Charsets.UTF_8)
        } catch (e: Exception) {
            "Error reading file: ${e.message}"
        }
    }

    fun writeTextSafe(file: File, content: String): Boolean {
        return try {
            file.writeText(content, Charsets.UTF_8)
            true
        } catch (_: Exception) {
            false
        }
    }
}
