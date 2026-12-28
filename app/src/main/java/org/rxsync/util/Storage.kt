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

/**
 * Доступ к папкам в общей памяти устройства.
 *
 * На Android 11 и новее обычные разрешения на память не дают доступа к папкам в общей
 * памяти (Download, Documents и другим), а rsync работает с обычными путями файловой
 * системы. Поэтому на этих версиях Rxsync просит системное разрешение «Доступ ко всем
 * файлам» (MANAGE_EXTERNAL_STORAGE). Пока его нет, доступна только своя папка приложения
 * Android/data/org.rxsync.app/files. На Android 10 и ниже действуют прежние разрешения
 * READ_EXTERNAL_STORAGE и WRITE_EXTERNAL_STORAGE.
 */
object Storage {

    /** Нужно ли системное разрешение «Доступ ко всем файлам» (Android 11 и новее). */
    fun needsAllFiles(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    /** Есть ли доступ к папкам в общей памяти. */
    fun hasAccess(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return Environment.isExternalStorageManager()
        }
        val read = ctx.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE)
        val write = ctx.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        return read == PackageManager.PERMISSION_GRANTED && write == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Свободное место на разделе папки [dir]. Намеренно getUsableSpace, а не
     * StorageManager.getAllocatableBytes: тот учитывает очищаемый кэш других приложений
     * и завышает оценку, а перед записью нужна оценка снизу.
     */
    @SuppressLint("UsableSpace")
    fun freeBytes(dir: File): Long = dir.usableSpace

    /** Своя папка приложения на общей памяти: доступна всегда, без разрешений. */
    fun appDir(ctx: Context): File = ctx.getExternalFilesDir(null) ?: ctx.filesDir

    /**
     * Корень общей памяти (например, /storage/emulated/0). Берётся из пути своей папки
     * приложения: …/Android/data/<пакет>/files. Если система свою папку не дала — пустая
     * строка.
     */
    fun publicRoot(ctx: Context): String {
        val own = ctx.getExternalFilesDir(null)?.absolutePath ?: return ""
        val i = own.indexOf("/Android/data/")
        return if (i > 0) own.substring(0, i) else ""
    }

    /** Верхняя папка обзора: корень общей памяти при доступе, иначе своя папка приложения. */
    fun topDir(ctx: Context): String {
        val root = publicRoot(ctx)
        return if (root.isNotEmpty() && hasAccess(ctx)) root else appDir(ctx).absolutePath
    }

    /** Начальная папка обзора и путей по умолчанию — то же, что [topDir]. */
    fun startDir(ctx: Context): String = topDir(ctx)

    /**
     * Android 8–10: запрос обычных разрешений на память (чтение и запись). На Android 11+
     * не используется — там свой экран [openAllFilesSettings].
     */
    fun requestLegacy(activity: Activity, requestCode: Int) {
        ActivityCompat.requestPermissions(
            activity,
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE),
            requestCode
        )
    }

    /** Открывает системный экран «Доступ ко всем файлам» для Rxsync (Android 11+). */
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
