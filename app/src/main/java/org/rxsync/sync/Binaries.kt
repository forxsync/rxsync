package org.rxsync.sync

import android.content.Context
import java.io.File

/**
 * Исполняемые файлы rsync и rxssh лежат в APK как библиотеки lib/<abi>/librsync.so и
 * lib/<abi>/librxssh.so (папка app/src/main/jniLibs). При установке система извлекает их
 * в свою папку нативных библиотек (applicationInfo.nativeLibraryDir), откуда их можно
 * запускать.
 *
 * Так сделано потому, что с Android 10 приложениям с targetSdk 29 и выше запрещено
 * запускать исполняемые файлы из своей папки данных (filesDir): там файл можно записать,
 * но запуск заканчивается ошибкой «Permission denied». Раньше (targetSdk 28) rsync
 * копировался в filesDir и запускался оттуда; на новых версиях Android это больше не
 * работает.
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
