package org.rxsync.sync

import android.content.Context
import java.io.File
import org.rxsync.crypto.TransitCrypto
import org.rxsync.data.Secrets

/**
 * Рабочий индекс архива профиля на устройстве: рабочая папка профиля, наличие индекса,
 * число его записей и список файлов архива для кэша связанного профиля.
 */
internal object EncryptLocalIndex {

    /** Рабочая папка профиля (stage по источникам). */
    fun workDir(context: Context, profileId: String): File =
        File(context.applicationContext.filesDir, "enc/$profileId")

    /** Есть ли на устройстве рабочий индекс архива хотя бы одного источника. */
    fun hasLocalIndex(context: Context, profileId: String): Boolean {
        val stage = File(workDir(context, profileId), "stage")
        val dirs = stage.listFiles() ?: return false
        return dirs.any { File(it, ".rxsync-index").exists() }
    }

    /** Сколько записей в рабочем индексе архива на устройстве (0 — индекса нет или он пуст). */
    fun localIndexEntries(context: Context, profileId: String): Int {
        val key = Secrets.encKey(context, profileId)
        if (key.size != 32) return 0
        try {
            val stage = File(workDir(context, profileId), "stage")
            val dirs = stage.listFiles() ?: return 0
            var n = 0
            for (d in dirs) {
                val f = File(d, ".rxsync-index")
                if (!f.exists()) continue
                val m = ArchiveFs.readIndex(f, key) ?: continue
                n += m.entries.size
            }
            return n
        } catch (e: Exception) {
            return 0
        } finally {
            TransitCrypto.wipe(key)
        }
    }

    /** Файлы из архива на устройстве: путь «папка/путь», размер и время изменения в секундах. */
    fun archivedEntries(context: Context, profileId: String): Map<String, LeaderCache.Item> {
        val key = Secrets.encKey(context, profileId)
        if (key.size != 32) return emptyMap()
        try {
            val stage = File(workDir(context, profileId), "stage")
            val dirs = stage.listFiles() ?: return emptyMap()
            val out = HashMap<String, LeaderCache.Item>()
            for (d in dirs) {
                val f = File(d, ".rxsync-index")
                if (!f.exists()) continue
                val m = ArchiveFs.readIndex(f, key) ?: continue
                val prefix = d.name + "/"
                for (e in m.entries) {
                    val rel = if (e.path.startsWith(prefix)) e.path.substring(prefix.length) else e.path
                    out[rel] = LeaderCache.Item(e.size, e.mtime / 1000)
                }
            }
            return out
        } catch (e: Exception) {
            return emptyMap()
        } finally {
            TransitCrypto.wipe(key)
        }
    }
}
