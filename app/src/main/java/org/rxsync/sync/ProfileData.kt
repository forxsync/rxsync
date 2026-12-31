package org.rxsync.sync

import android.content.Context
import java.io.File
import org.rxsync.data.Diag

/** Рабочие файлы профиля на устройстве, которые больше не нужны после его удаления. */
object ProfileData {

    fun purge(context: Context, profileId: String) {
        try {
            EncryptRunner.workDir(context, profileId).deleteRecursively()
        } catch (e: Exception) {
            Diag.warn("ProfileData", e)
        }
        try {
            LeaderCache.clear(context, profileId)
        } catch (e: Exception) {
            Diag.warn("ProfileData", e)
        }
        try {
            RsyncRunner.logFile(context, profileId).delete()
        } catch (e: Exception) {
            Diag.warn("ProfileData", e)
        }
        try {
            File(context.applicationContext.filesDir, "gone_$profileId.txt").delete()
        } catch (e: Exception) {
            Diag.warn("ProfileData", e)
        }
        try {
            val prefix = "from_${profileId}_"
            for (f in context.applicationContext.filesDir.listFiles() ?: emptyArray()) {
                if (f.name.startsWith(prefix)) f.delete()
            }
        } catch (e: Exception) {
            Diag.warn("ProfileData", e)
        }
    }
}
