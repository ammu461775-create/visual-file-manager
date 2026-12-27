package com.visualfilemanager.util

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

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
                    list.add(if (e.isDirectory) "[DIR] ${e.name}" else "${e.name} (${StorageScanner.formatSize(e.size.coerceAtLeast(0L))})")
                }
                list
            }
        } catch (e: Exception) {
            listOf("Error reading archive: ${e.message}")
        }
    }

    fun extractArchive(archiveFile: File, destDir: File): Boolean {
        if (!destDir.exists()) destDir.mkdirs()
        return try {
            ZipInputStream(FileInputStream(archiveFile)).use { zis ->
                var entry: ZipEntry? = zis.nextEntry
                while (entry != null) {
                    val outFile = File(destDir, entry.name)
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
