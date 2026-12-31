package com.visualfilemanager

import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.visualfilemanager.ui.VisualFileManagerApp
import com.visualfilemanager.util.StoragePermissionHelper

class MainActivity : ComponentActivity() {
    private var askedInThisSession = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)

        askedInThisSession = savedInstanceState?.getBoolean(KEY_ASKED_IN_SESSION, false) ?: false

        if (!StoragePermissionHelper.hasStoragePermission(this) && !askedInThisSession) {
            askedInThisSession = true
            StoragePermissionHelper.requestStoragePermission(this)
        }

        val currentVersionName = getCurrentAppVersionName()

        setContent {
            VisualFileManagerApp()
            VisualFileManagerUpdateDialog(
                owner = "ammu461775-create",
                repo = "visual-file-manager",
                currentVersionName = currentVersionName
            )
        }
    }

    private fun getCurrentAppVersionName(): String {
        return try {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(packageName, 0)
            }
            info.versionName ?: "1.0.0"
        } catch (_: Exception) {
            "1.0.0"
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_ASKED_IN_SESSION, askedInThisSession)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
    }

    companion object {
        private const val KEY_ASKED_IN_SESSION = "asked_in_this_session"
    }
}
