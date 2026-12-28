package org.rxsync.data

import android.content.Context
import org.json.JSONArray
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * Хранилище профилей: один JSON-файл в приватной папке приложения.
 * Запись атомарная: сначала во временный файл, затем rename поверх старого.
 * Все методы потокобезопасны.
 */
object ProfileStore {
    private const val FILE_NAME = "profiles.json"
    private val lock = Any()
    private var file: File? = null
    private val profiles = ArrayList<Profile>()

    fun init(context: Context) {
        Diag.init(context)
        synchronized(lock) {
            if (file != null) return
            file = File(context.applicationContext.filesDir, FILE_NAME)
            loadLocked()
        }
    }

    fun all(): List<Profile> = synchronized(lock) { ArrayList(profiles) }

    fun get(id: String): Profile? = synchronized(lock) { profiles.firstOrNull { it.id == id } }

    fun newId(): String = UUID.randomUUID().toString()

    fun save(profile: Profile) {
        synchronized(lock) {
            val i = profiles.indexOfFirst { it.id == profile.id }
            if (i >= 0) profiles[i] = profile else profiles.add(profile)
            persistLocked()
        }
    }

    /**
     * Атомарно меняет профиль в хранилище: [block] получает актуальную версию профиля
     * (её могли править, пока шла синхронизация) и изменения сразу сохраняются.
     * Возвращает обновлённый профиль или null, если такого id нет.
     */
    fun update(id: String, block: (Profile) -> Unit): Profile? {
        synchronized(lock) {
            val p = profiles.firstOrNull { it.id == id } ?: return null
            block(p)
            persistLocked()
            return p
        }
    }

    fun remove(id: String) {
        synchronized(lock) {
            if (profiles.removeAll { it.id == id }) persistLocked()
        }
    }

    /** Деактивация/активация пары: у ведущего вместе с ним меняется и связанный профиль. */
    fun setActiveWithFollower(profile: Profile, active: Boolean) {
        synchronized(lock) {
            profile.active = active
            for (p in profiles) if (p.linkLeaderId == profile.id) p.active = active
            persistLocked()
        }
    }

    /** Отвязать связанные профили от ведущего (ведущий удаляется или отвязан). */
    fun unlink(leaderId: String) {
        synchronized(lock) {
            var changed = false
            for (p in profiles) if (p.linkLeaderId == leaderId) {
                p.linkLeaderId = ""
                p.lastOkDest = ""
                changed = true
            }
            if (changed) persistLocked()
        }
    }

    /** Связанный профиль без ведущего становится обычным. */
    fun sanitizeLinks() {
        synchronized(lock) {
            val ids = profiles.map { it.id }.toHashSet()
            var changed = false
            for (p in profiles) {
                if (p.linkLeaderId.isNotEmpty() && !ids.contains(p.linkLeaderId)) {
                    p.linkLeaderId = ""
                    p.lastOkDest = ""
                    changed = true
                }
            }
            if (changed) persistLocked()
        }
    }

    /** Вставляет связанный профиль сразу после ведущего. */
    fun insertAfterLeader(leaderId: String, follower: Profile) {
        synchronized(lock) {
            if (profiles.none { it.id == follower.id }) profiles.add(follower)
            val li = profiles.indexOfFirst { it.id == leaderId }
            val fi = profiles.indexOfFirst { it.id == follower.id }
            if (li >= 0 && fi >= 0 && fi != li + 1) {
                val p = profiles.removeAt(fi)
                profiles.add(if (fi < li) li else li + 1, p)
            }
            persistLocked()
        }
    }

    /** Порядок карточек (id) — для синхронизации порядка после перетаскивания. */
    fun orderIds(): List<String> = synchronized(lock) { profiles.map { it.id } }

    /** Все id связанных профилей ведущего [leaderId]. */
    fun followerIds(leaderId: String): List<String> = synchronized(lock) {
        profiles.filter { it.linkLeaderId == leaderId }.map { it.id }
    }

    /** Переставляет профиль с позиции [from] на позицию [to] (порядок карточек = очередь батча). */
    fun move(from: Int, to: Int) {
        synchronized(lock) {
            if (from == to) return
            if (from !in profiles.indices || to !in profiles.indices) return
            val p = profiles.removeAt(from)
            profiles.add(to, p)
            persistLocked()
        }
    }

    /** Восстанавливает порядок по списку id (например, при отмене правки порядка карточек). */
    fun reorder(ids: List<String>) {
        synchronized(lock) {
            val byId = profiles.associateBy { it.id }
            val next = ArrayList<Profile>(profiles.size)
            for (id in ids) byId[id]?.let { next.add(it) }
            for (p in profiles) if (next.none { it.id == p.id }) next.add(p)
            // Связанный профиль всегда сразу под ведущим (между ними одиночных не бывает).
            val ordered = Links.normalizeOrder(next)
            if (ordered.map { it.id } == profiles.map { it.id }) return
            profiles.clear()
            profiles.addAll(ordered)
            persistLocked()
        }
    }

    /** Заменяет весь список профилей (импорт с полной заменой). */
    fun replaceAll(list: List<Profile>) {
        synchronized(lock) {
            profiles.clear()
            profiles.addAll(list)
            persistLocked()
        }
    }

    /** Добавляет профили к существующим (импорт с добавлением). */
    fun addAll(list: List<Profile>) {
        if (list.isEmpty()) return
        synchronized(lock) {
            profiles.addAll(list)
            persistLocked()
        }
    }

    private fun loadLocked() {
        profiles.clear()
        val f = file ?: return
        if (!f.exists()) return
        try {
            val arr = JSONArray(f.readText())
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { profiles.add(Profile.fromJson(it)) }
            }
        } catch (e: Exception) {
            // Битый файл не должен ронять приложение: начинаем с пустого списка,
            // старое содержимое сохраняем рядом для разбора. Прежнюю копию .bad
            // не перезаписываем: первая улика важнее.
            var n = 0
            var bad = File(f.parentFile, FILE_NAME + ".bad")
            while (bad.exists() && n < 9) {
                n++
                bad = File(f.parentFile, FILE_NAME + ".bad.$n")
            }
            if (!bad.exists()) f.renameTo(bad)
        }
    }

    private fun persistLocked() {
        val f = file ?: return
        val arr = JSONArray()
        for (p in profiles) arr.put(p.toJson())
        val bytes = arr.toString().toByteArray(Charsets.UTF_8)
        val tmp = File(f.parentFile, FILE_NAME + ".tmp")
        // Сброс на диск до переименования: иначе после внезапной перезагрузки на месте
        // профилей может остаться пустой или недописанный файл.
        FileOutputStream(tmp).use { out ->
            out.write(bytes)
            out.flush()
            out.fd.sync()
        }
        if (!tmp.renameTo(f)) {
            // На всякий случай: если rename не удался, пишем напрямую.
            FileOutputStream(f).use { out ->
                out.write(bytes)
                out.flush()
                out.fd.sync()
            }
            tmp.delete()
        }
    }
}
