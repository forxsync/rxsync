package org.rxsync.util

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.app.ActivityCompat
import java.io.File
import androidx.core.net.toUri

/** Доступ к общей памяти: на Android 11+ нужно «Доступ ко всем файлам», иначе своя папка. */
object Storage {

    fun needsAllFiles(): Boolean = StorageRules.needsAllFiles(Build.VERSION.SDK_INT)

    fun hasAccess(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return Environment.isExternalStorageManager()
        }
        val read = ctx.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE)
        val write = ctx.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        return read == PackageManager.PERMISSION_GRANTED && write == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("UsableSpace")
    fun freeBytes(dir: File): Long = dir.usableSpace

    fun appDir(ctx: Context): File = ctx.getExternalFilesDir(null) ?: ctx.filesDir

    fun publicRoot(ctx: Context): String =
        StorageRules.publicRoot(ctx.getExternalFilesDir(null)?.absolutePath)

    /** Верхняя папка обзора: корень общей памяти при доступе, иначе своя папка приложения. */
    fun topDir(ctx: Context): String =
        StorageRules.topDir(publicRoot(ctx), hasAccess(ctx), appDir(ctx).absolutePath)

    fun startDir(ctx: Context): String = topDir(ctx)

    fun requestLegacy(activity: Activity, requestCode: Int) {
        ActivityCompat.requestPermissions(
            activity,
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE),
            requestCode
        )
    }

    fun openAllFilesSettings(activity: Activity): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        val candidates = arrayOf(
            Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                ("package:" + activity.packageName).toUri()
            ),
            Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
        )
        for (intent in candidates) {
            try {
                activity.startActivity(intent)
                return true
            } catch (ignored: Exception) {
                // Это действие на устройстве недоступно — пробуем следующее.
            }
        }
        return false
    }
}
