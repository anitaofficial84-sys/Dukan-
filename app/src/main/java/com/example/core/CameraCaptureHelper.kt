package com.example.core

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID

/**
 * Creates temporary app-cache URIs for full-resolution TakePicture() camera captures
 * without requesting broad external storage permissions.
 */
object CameraCaptureHelper {
    private const val CAPTURE_DIR = "camera_captures"
    private const val STALE_MS = 60 * 60 * 1000L

    fun createTempCaptureUri(context: Context, prefix: String = "cap"): Uri {
        val dir = File(context.cacheDir, CAPTURE_DIR).apply { mkdirs() }
        val cutoff = System.currentTimeMillis() - STALE_MS
        dir.listFiles()?.forEach { f ->
            if (f.lastModified() < cutoff) f.delete()
        }
        val file = File(dir, "${prefix}_${UUID.randomUUID().toString().take(8)}.jpg")
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
    }

    fun deleteTempCaptureUri(context: Context, uri: Uri?) {
        if (uri == null) return
        val name = uri.lastPathSegment ?: return
        val file = File(File(context.cacheDir, CAPTURE_DIR), File(name).name)
        if (file.exists()) {
            file.delete()
        }
    }
}
