package org.rxsync.sync

import android.content.Context
import java.io.File

/**
 * Исполняемые файлы rsync и rxssh лежат в APK как библиотеки lib/<abi>/librsync.so и
 * librxssh.so: с Android 10 запускать файлы из своей папки данных (filesDir) нельзя.
 * При установке система извлекает их в nativeLibraryDir, откуда запуск разрешён.
 */
object Binaries {

    private const val RSYNC = "rsync"
    private const val RXSSH = "rxssh"

    /** Старые копии из filesDir уже убраны в этом запуске приложения. */
    @Volatile
    private var cleaned = false

    fun rsync(context: Context): File? = nativeLib(context, RSYNC)

    /** Нативный helper rxssh: транспорт rsync через SSH (AF_UNIX + SSH exec). */
    fun sshHelper(context: Context): File? = nativeLib(context, RXSSH)

    private fun nativeLib(context: Context, name: String): File? {
        val app = context.applicationContext
        // Уборка идёт один раз за запуск приложения: rsync и rxssh запрашиваются
        // перед каждым запуском и каждой проверкой, лишний обход папки не нужен.
        if (!cleaned) {
            synchronized(this) {
                if (!cleaned) {
                    cleanupOldExtracted(app)
                    cleaned = true
                }
            }
        }
        val dir = app.applicationInfo.nativeLibraryDir ?: return null
        val f = File(dir, "lib$name.so")
        return if (f.isFile && f.canExecute()) f else null
    }

    /**
     * Прежние версии извлекали rsync и rxssh в filesDir (rsync_<версия>, rxssh_<версия>,
     * rsync, rxssh). Теперь они не нужны: убираем, чтобы не занимать место.
     */
    private fun cleanupOldExtracted(context: Context) {
        val dir = context.filesDir
        for (f in dir.listFiles() ?: emptyArray()) {
            val n = f.name
            if (n == RSYNC || n == RXSSH || n.startsWith(RSYNC + "_") || n.startsWith(RXSSH + "_")) {
                try {
                    f.delete()
                } catch (ignored: Exception) {
                    // Не удалось удалить старую копию — она просто останется на диске.
                }
            }
        }
    }
}
