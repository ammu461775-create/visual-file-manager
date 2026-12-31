package com.example.visualfilemanager

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

fun installApkFile(context: Context, apkFile: File) {
    if (!apkFile.exists()) {
        Toast.makeText(context, "APK file not found", Toast.LENGTH_SHORT).show()
        return
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
        !context.packageManager.canRequestPackageInstalls()
    ) {
        val settingsIntent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(settingsIntent)
        Toast.makeText(
            context,
            "Allow 'Install unknown apps' and tap the APK again",
            Toast.LENGTH_LONG
        ).show()
        return
    }

    val authority = "${context.packageName}.fileprovider"
    val apkUri: Uri = FileProvider.getUriForFile(context, authority, apkFile)

    val installIntent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(apkUri, "application/vnd.android.package-archive")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(installIntent)
}
