package org.rxsync.sync

import android.content.Context
import java.io.File
import java.util.Calendar
import org.json.JSONObject
import org.rxsync.crypto.KeystoreSecret
import org.rxsync.data.Diag
import org.rxsync.data.Direction
import org.rxsync.data.Links
import org.rxsync.data.Profile
import androidx.core.content.edit

/**
 * Кэш списка файлов ведущего профиля для случая, когда связанный профиль шифрует данные
 * и удаляет незашифрованную копию с устройства. Тогда назначение ведущего пусто, и
 * обычному rsync не с чем сверяться. Кэш хранит пути, размеры и время изменения файлов,
 * которые в прошлый раз оказались в назначении; следующий запуск сверяет с ним список
 * файлов на сервере (rsync --list-only) и забирает только новые и изменившиеся.
 *
 * Кэш лежит в приватной папке приложения в зашифрованном виде (ключ Android Keystore).
 */
object LeaderCache {

    data class Item(val size: Long, val mtimeSec: Long)

    class ListEntry(val isDir: Boolean, val size: Long, val mtimeSec: Long, val path: String)

    /**
     * Отпечаток путей запуска: источники и назначение ведущего, источники и назначение
     * связанного. Если пути поменяли, старый кэш уже не про эту папку — его нельзя брать.
     * Галка удаления открытых данных у связанного тоже входит в отпечаток: при её смене
     * кэш пересобирается заново (из архива или из назначения).
     */
    fun signature(profile: Profile): String {
        val follower = Links.followerOf(profile.id)
        val srcs = Links.sources(profile).joinToString("\n")
        val fol = if (follower == null) "" else
            Links.sources(follower).joinToString("\n") + "\n->" + follower.destination +
                "\n->deletePlain=" + follower.deletePlain
        return srcs + "\n=>\n" + profile.destination + "\n=>\n" + fol
    }

    private fun sigPrefs(context: Context) =
        context.applicationContext.getSharedPreferences("rxsync_leadercache", Context.MODE_PRIVATE)

    private fun saveSignature(context: Context, profileId: String, sig: String) {
        try {
            sigPrefs(context).edit { putString("sig_$profileId", sig) }
        } catch (e: Exception) {
            Diag.warn("LeaderCache", e)
        }
    }

    private fun savedSignature(context: Context, profileId: String): String? {
        return try {
            sigPrefs(context).getString("sig_$profileId", null)
        } catch (e: Exception) {
            null
        }
    }

    /** Кэш нужен: ведущий тянет с сервера, а связанный шифрует и удаляет открытую копию. */
    fun active(context: Context, profile: Profile): Boolean {
        if (profile.encrypt) return false
        if (profile.direction != Direction.FROM_SERVER) return false
        val follower = Links.followerOf(profile.id) ?: return false
        if (!follower.encrypt || !follower.deletePlain) return false
        val opts = if (profile.optionsSet) profile.options else Profile.DEFAULT_OPTIONS
        // Пробный запуск (-n) ничего не качает — кэш по нему не обновляем.
        if (opts.contains("-n")) return false
        // Архив ведомого пуст (например, индекс очистился после сбоя): сверяться с кэшем
        // нельзя, иначе ведущий скажет «Нет изменений» и архив никогда не соберётся заново.
        if (EncryptRunner.localIndexEntries(context, follower.id) == 0) return false
        // Пути поменяли (например, назначение ведущего) или кэша ещё нет (первый запуск,
        // обновление): старый список файлов может быть не про эту папку — кэш сбрасываем.
        // Но назначение ведущего после удаления открытых данных пустое всегда — это нормально,
        // поэтому новый кэш берём из архива связанного профиля: что уже зашифровано, то
        // ведущему качать заново не нужно.
        val sig = signature(profile)
        if (savedSignature(context, profile.id) != sig) {
            clear(context, profile.id)
            val fromArchive = EncryptRunner.archivedEntries(context, follower.id)
            if (fromArchive.isNotEmpty()) save(context, profile.id, fromArchive, profile)
        }
        return true
    }

    private fun file(context: Context, profileId: String) =
        File(context.applicationContext.filesDir, "leadercache_$profileId.json")

    fun load(context: Context, profileId: String): Map<String, Item>? {
        val f = file(context, profileId)
        if (!f.exists()) return null
        return try {
            val sealed = f.readText()
            val chars = KeystoreSecret.open(sealed, "leadercache:" + profileId) ?: return null
            val json = String(chars)
            KeystoreSecret.wipe(chars)
            val o = JSONObject(json)
            val out = HashMap<String, Item>()
            val it = o.keys()
            while (it.hasNext()) {
                val k = it.next()
                val a = o.optJSONArray(k) ?: continue
                out[k] = Item(a.optLong(0), a.optLong(1))
            }
            out
        } catch (e: Exception) {
            null
        }
    }

    fun save(context: Context, profileId: String, map: Map<String, Item>, profile: Profile? = null) {
        try {
            val o = JSONObject()
            for ((k, v) in map) {
                o.put(k, org.json.JSONArray().put(v.size).put(v.mtimeSec))
            }
            val chars = o.toString().toCharArray()
            val sealed = KeystoreSecret.seal(chars, "leadercache:" + profileId)
            KeystoreSecret.wipe(chars)
            val f = file(context, profileId)
            val part = File(f.parentFile, f.name + ".part")
            part.writeText(sealed)
            if (!part.renameTo(f)) {
                f.delete()
                part.renameTo(f)
            }
            if (profile != null) saveSignature(context, profileId, signature(profile))
        } catch (e: Exception) {
            Diag.warn("LeaderCache", e)
        }
    }

    /** Сохраняет список файлов, реально лежащих сейчас в назначении (после полной синхронизации). */
    fun saveWalk(context: Context, profileId: String, names: List<String>, destination: String, profile: Profile? = null) {
        val map = HashMap<String, Item>()
        for (name in names) {
            val dir = File(destination, name)
            if (!dir.isDirectory) continue
            walk(dir, name, map)
        }
        save(context, profileId, map, profile)
    }

    private fun walk(dir: File, prefix: String, out: MutableMap<String, Item>) {
        val list = dir.listFiles() ?: return
        for (f in list) {
            if (f.isDirectory) walk(f, prefix + "/" + f.name, out)
            else if (f.isFile) out[prefix + "/" + f.name] = Item(f.length(), f.lastModified() / 1000)
        }
    }

    fun clear(context: Context, profileId: String) {
        try {
            val f = file(context, profileId)
            f.delete()
            File(f.parentFile, f.name + ".part").delete()
            sigPrefs(context).edit { remove("sig_$profileId") }
        } catch (e: Exception) {
            Diag.warn("LeaderCache", e)
        }
    }

    /** Файл-сигнал ведущего: ключи файлов, пропавших с сервера (в том же виде, что в кэше: «папка/путь»). */
    private fun goneFile(context: Context, leaderId: String) =
        File(context.applicationContext.filesDir, "gone_$leaderId.txt")

    /**
     * Ведущий после успешной сверки: файлы, которые были в кэше, но пропали с сервера, —
     * это удаление пользователем. Список копится до следующего успешного запуска связанного
     * профиля; если файл снова появился на сервере, из списка он убирается.
     */
    fun recordGone(context: Context, leaderId: String, prevKeys: Set<String>, nowKeys: Set<String>) {
        try {
            val gone = prevKeys - nowKeys
            val f = goneFile(context, leaderId)
            val pending = HashSet<String>()
            if (f.exists()) for (line in f.readLines()) if (line.isNotEmpty()) pending.add(line)
            val old = HashSet(pending)
            pending.addAll(gone)
            pending.removeAll(nowKeys)
            if (pending == old && f.exists()) return
            if (pending.isEmpty()) {
                f.delete()
                return
            }
            val part = File(f.parentFile, f.name + ".part")
            part.writeText(pending.joinToString("\n") + "\n")
            if (!part.renameTo(f)) {
                f.delete()
                part.renameTo(f)
            }
        } catch (e: Exception) {
            Diag.warn("LeaderCache", e)
        }
    }

    /** Файлы, пропавшие с сервера (сигнал ведущего для связанного профиля). */
    fun pendingGone(context: Context, leaderId: String): Set<String> {
        val f = goneFile(context, leaderId)
        if (!f.exists()) return emptySet()
        return try {
            f.readLines().filter { it.isNotEmpty() }.toHashSet()
        } catch (e: Exception) {
            emptySet()
        }
    }

    /** Сигнал обработан успешным запуском связанного профиля. */
    fun clearGone(context: Context, leaderId: String) {
        try {
            goneFile(context, leaderId).delete()
        } catch (e: Exception) {
            Diag.warn("LeaderCache", e)
        }
    }

    private val linePattern = Regex(
        "^([dlcbps-])([rwxsStT-]{9})\\s+([\\d.,]+)\\s+(\\d{4})/(\\d{2})/(\\d{2})\\s+(\\d{2}):(\\d{2}):(\\d{2})\\s+(.*)$"
    )

    /**
     * Разбор строки вывода `rsync --list-only -r`: «-rw-r--r-- 1,234 2026/12/19 10:00:00 name».
     * Возвращает null для строк, которые не удалось разобрать.
     */
    fun parseListLine(line: String): ListEntry? {
        val m = linePattern.matchEntire(line) ?: return null
        val type = m.groupValues[1]
        val isDir = type == "d"
        val size = m.groupValues[3].replace(",", "").replace(".", "").toLongOrNull() ?: return null
        val cal = Calendar.getInstance()
        cal.set(
            m.groupValues[4].toInt(), m.groupValues[5].toInt() - 1, m.groupValues[6].toInt(),
            m.groupValues[7].toInt(), m.groupValues[8].toInt(), m.groupValues[9].toInt()
        )
        cal.set(Calendar.MILLISECOND, 0)
        val path = m.groupValues[10]
        return ListEntry(isDir, size, cal.timeInMillis / 1000, path)
    }
}
