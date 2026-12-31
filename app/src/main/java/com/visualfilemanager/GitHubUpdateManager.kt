package com.example.visualfilemanager

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class ReleaseUpdateData(
    val tagName: String,
    val changelogPoints: List<String>,
    val downloadPageUrl: String
)

private fun parseChangelogPoints(body: String): List<String> {
    val points = body.lines()
        .map { it.trim() }
        .filter { it.startsWith("-") || it.startsWith("*") || it.startsWith("•") }
        .map { it.removePrefix("-").removePrefix("*").removePrefix("•").trim() }
        .filter { it.isNotEmpty() }

    if (points.isNotEmpty()) return points
    return body.lines().map { it.trim() }.filter { it.isNotEmpty() }.take(6)
}

private fun normalizeVersionParts(version: String): List<Int> =
    version.removePrefix("v")
        .removePrefix("V")
        .substringBefore("-")
        .split(".")
        .mapNotNull { it.toIntOrNull() }

private fun isNewerRelease(latestTag: String, currentVersion: String): Boolean {
    val latest = normalizeVersionParts(latestTag)
    val current = normalizeVersionParts(currentVersion)
    val maxSize = maxOf(latest.size, current.size)
    for (i in 0 until maxSize) {
        val l = latest.getOrElse(i) { 0 }
        val c = current.getOrElse(i) { 0 }
        if (l > c) return true
        if (l < c) return false
    }
    return false
}

suspend fun fetchLatestGitHubReleasePage(
    owner: String,
    repo: String
): ReleaseUpdateData? = withContext(Dispatchers.IO) {
    val apiUrl = URL("https://api.github.com/repos/$owner/$repo/releases/latest")
    val conn = (apiUrl.openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        setRequestProperty("Accept", "application/vnd.github+json")
        connectTimeout = 8000
        readTimeout = 8000
    }
    try {
        if (conn.responseCode !in 200..299) return@withContext null
        val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        val tagName = json.optString("tag_name", "")
        val htmlUrl = json.optString("html_url", "")
        val bodyText = json.optString("body", "")

        if (tagName.isBlank() || htmlUrl.isBlank()) return@withContext null

        ReleaseUpdateData(
            tagName = tagName,
            changelogPoints = parseChangelogPoints(bodyText),
            downloadPageUrl = htmlUrl
        )
    } catch (_: Exception) {
        null
    } finally {
        conn.disconnect()
    }
}

@Composable
fun VisualFileManagerUpdateDialog(
    owner: String = "ammu461775-create",
    repo: String = "visual-file-manager",
    currentVersionName: String,
    overrideDownloadUrl: String? = null
) {
    val context = LocalContext.current
    var updateData by remember { mutableStateOf<ReleaseUpdateData?>(null) }
    var showDialog by remember { mutableStateOf(false) }

    LaunchedEffect(owner, repo, currentVersionName) {
        val latest = fetchLatestGitHubReleasePage(owner, repo)
        if (latest != null && isNewerRelease(latest.tagName, currentVersionName)) {
            updateData = latest
            showDialog = true
        }
    }

    if (showDialog && updateData != null) {
        val data = updateData!!
        val targetUrl = overrideDownloadUrl?.takeIf { it.isNotBlank() } ?: data.downloadPageUrl

        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text("New version found (${data.tagName})") },
            text = {
                Column {
                    Text("What's updated:")
                    Spacer(modifier = Modifier.height(6.dp))
                    data.changelogPoints.forEach { point ->
                        Text("• $point")
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDialog = false
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                    }
                ) {
                    Text("Download Now")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDialog = false }) {
                    Text("Remind Me Later")
                }
            }
        )
    }
}
