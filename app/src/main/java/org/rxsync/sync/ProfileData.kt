package org.rxsync.sync

import android.content.Context
import java.io.File

/**
 * Рабочие файлы профиля на устройстве, которые больше не нужны после его удаления.
 * Пароли и ключи удаляет [org.rxsync.data.Secrets.remove]; здесь — папка шифрованного
 * архива, кэш списка файлов ведущего, журнал и временные списки файлов.
 */
object ProfileData {

    fun purge(context: Context, profileId: String) {
        try {
            EncryptRunner.workDir(context, profileId).deleteRecursively()
        } catch (ignored: Exception) {
        }
        try {
            LeaderCache.clear(context, profileId)
        } catch (ignored: Exception) {
        }
        try {
            RsyncRunner.logFile(context, profileId).delete()
        } catch (ignored: Exception) {
        }
        try {
            File(context.applicationContext.filesDir, "gone_$profileId.txt").delete()
        } catch (ignored: Exception) {
        }
        try {
            val prefix = "from_${profileId}_"
            for (f in context.applicationContext.filesDir.listFiles() ?: emptyArray()) {
                if (f.name.startsWith(prefix)) f.delete()
            }
        } catch (ignored: Exception) {
        }
    }
}
