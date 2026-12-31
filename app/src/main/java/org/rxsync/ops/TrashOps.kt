package org.rxsync.ops

import android.content.Context
import org.rxsync.app.R
import org.rxsync.data.Access
import org.rxsync.data.Profile
import org.rxsync.data.SshPaths
import org.rxsync.net.SmbPaths
import org.rxsync.ui.Str
import org.rxsync.util.Storage

/** Объект в корзине: корень стороны, папка даты, исходный путь и путь в папке даты. */
class TrashEntry(
    val root: String,
    val date: String,
    val orig: String,
    val stored: String,
    val dir: Boolean,
    val size: Long
) {
    /** Полный путь объекта сейчас. */
    val path: String get() = TrashRules.inTrash(root, date, stored)

    /** Куда вернуть объект. */
    val original: String get() = OpsPath.join(root, orig)

    val name: String get() = OpsPath.name(orig)
}

/** Перенос в корзину и работа с ней на стороне [FileOps]: только переименование, без копирования
 * байтов. Внутри папки даты ведётся список «исходный путь — путь в папке даты». */
object TrashOps {

    /** Переносит [items] в корзину стороны с верхней папкой [root]. Возвращает число перенесённых;
     * сбои — в [onFail], перенесённые — в [onMoved]. */
    fun put(
        ops: FileOps,
        root: String,
        items: List<OpsItem>,
        now: Long,
        cancelled: () -> Boolean,
        onFail: (String, Exception) -> Unit,
        onMoved: (OpsItem) -> Unit
    ): Int {
        if (items.isEmpty()) return 0
        val trashDir = OpsPath.join(root, TrashRules.FOLDER)
        val date = TrashRules.dateName(now)
        val dateDir = OpsPath.join(trashDir, date)
        try {
            val st = ops.stat(trashDir)
            if (st != null && !st.dir) throw OpsException(Str.get(R.string.trash_fail_busy))
            if (st == null) ops.mkdir(trashDir)
            mkdirs(ops, dateDir)
        } catch (e: Exception) {
            for (it in items) onFail(it.path, e)
            return 0
        }
        var done = 0
        for (it in items) {
            if (cancelled()) break
            val rel = TrashRules.relative(root, it.path)
            if (rel == null) {
                onFail(it.path, OpsException(Str.get(R.string.trash_fail_outside)))
                continue
            }
            try {
                val stored = freeStored(ops, dateDir, rel)
                val dest = TrashRules.inTrash(root, date, stored)
                mkdirs(ops, OpsPath.parent(dest))
                ops.rename(it.path, dest)
                record(ops, dateDir, rel, stored)
                onMoved(it)
                done++
            } catch (e: Exception) {
                onFail(it.path, e)
            }
        }
        return done
    }

    /** Содержимое корзины стороны [root]: сначала новые. Размер папок считается с ограничением
     * [cap] — на больших корзинах подсчёт может быть долгим (особенно по FTP). */
    fun list(ops: FileOps, root: String, cancelled: () -> Boolean = { false }, cap: Long = CAP): List<TrashEntry> {
        val trashDir = OpsPath.join(root, TrashRules.FOLDER)
        val dates = try {
            ops.list(trashDir)
        } catch (e: Exception) {
            return emptyList()
        }
        val out = ArrayList<TrashEntry>()
        for (d in dates) {
            if (!d.dir || TrashRules.dateMillis(d.name) == null) continue
            val dateDir = OpsPath.join(trashDir, d.name)
            val pairs = readList(ops, dateDir) ?: try {
                ops.list(dateDir).filter { it.name != TrashRules.LIST }.map { it.name to it.name }
            } catch (e: Exception) {
                emptyList()
            }
            val seen = HashSet<String>()
            for ((orig, stored) in pairs) {
                if (cancelled()) return out
                val p = OpsPath.join(dateDir, stored)
                val st = try {
                    ops.stat(p)
                } catch (e: Exception) {
                    null
                } ?: continue
                var seg = stored
                while (seg.isNotEmpty()) {
                    seen.add(seg)
                    val cut = seg.lastIndexOf('/')
                    seg = if (cut < 0) "" else seg.substring(0, cut)
                }
                val size = if (st.dir) sizeOf(ops, p, cap) else st.size
                out.add(TrashEntry(root, d.name, orig, stored, st.dir, size))
            }
            // Объекты, которых нет в ведомости (её не удалось записать), показываются под своим
            // именем: иначе они лежали бы в корзине невидимыми.
            val extra = try {
                ops.list(dateDir).filter { it.name != TrashRules.LIST && it.name !in seen }
            } catch (e: Exception) {
                emptyList()
            }
            for (e in extra) {
                if (cancelled()) return out
                val p = OpsPath.join(dateDir, e.name)
                val size = if (e.dir && !e.link) sizeOf(ops, p, cap) else e.size
                out.add(TrashEntry(root, d.name, e.name, e.name, e.dir && !e.link, size))
            }
        }
        out.sortByDescending { TrashRules.dateMillis(it.date) ?: 0L }
        return out
    }

    /** Суммарный размер списка, байт. */
    fun totalSize(entries: List<TrashEntry>): Long = entries.sumOf { it.size }

    /** Возвращает объект [entry] на исходное место. [replace] — заменить объект, который уже есть
     * на месте (старый уводится в скрытый резерв и удаляется после возврата). false — место занято
     * и замены не надо. */
    fun restore(ops: FileOps, entry: TrashEntry, replace: Boolean): Boolean {
        val dest = entry.original
        val parent = OpsPath.parent(dest)
        mkdirs(ops, parent)
        val have = ops.stat(dest)
        if (have != null && !replace) return false
        var old: String? = null
        if (have != null) {
            OpsReplace.sweep(ops, parent)
            val oldPath = OpsPath.join(parent, OpsReplace.oldName(ops, parent))
            ops.rename(dest, oldPath)
            old = oldPath
        }
        try {
            ops.rename(entry.path, dest)
        } catch (e: Exception) {
            // Возврат не вышел — старый объект остаётся на месте.
            if (old != null) {
                try {
                    ops.rename(old, dest)
                } catch (ignored: Exception) {
                }
            }
            throw e
        }
        if (old != null) OpsRemove.tree(ops, old, have?.dir == true, { false }) { _, _ -> }
        forget(ops, entry)
        tidy(ops, entry)
        return true
    }

    /** Удаляет объект корзины навсегда. */
    fun remove(ops: FileOps, entry: TrashEntry) {
        if (!OpsRemove.tree(ops, entry.path, entry.dir, { false }) { _, _ -> }) {
            throw OpsException(Str.get(R.string.ops_err_delete, entry.name))
        }
        forget(ops, entry)
        tidy(ops, entry)
    }

    /** Очищает корзину стороны [root]: все папки дат и их содержимое. Возвращает число объектов. */
    fun clear(ops: FileOps, root: String, cancelled: () -> Boolean = { false }): Int {
        val trashDir = OpsPath.join(root, TrashRules.FOLDER)
        val entries = try {
            ops.list(trashDir)
        } catch (e: Exception) {
            return 0
        }
        var n = 0
        for (e in entries) {
            if (cancelled()) return n
            if (OpsRemove.tree(ops, OpsPath.join(trashDir, e.name), e.dir && !e.link, cancelled) { _, _ -> }) n++
        }
        // Пустая папка корзины больше не нужна.
        try {
            if (ops.list(trashDir).isEmpty()) ops.delete(trashDir, true)
        } catch (ignored: Exception) {
        }
        return n
    }

    /** Удаляет папки дат старше срока хранения [days] суток. Возвращает число удалённых объектов. */
    fun expire(ops: FileOps, root: String, days: Int, now: Long, cancelled: () -> Boolean = { false }): Int {
        val trashDir = OpsPath.join(root, TrashRules.FOLDER)
        val dates = try {
            ops.list(trashDir)
        } catch (e: Exception) {
            return 0
        }
        val limit = days.toLong() * DAY_MS
        var n = 0
        for (d in dates) {
            if (cancelled()) return n
            if (!d.dir) continue
            val t = TrashRules.dateMillis(d.name) ?: continue
            if (now - t < limit) continue
            if (OpsRemove.tree(ops, OpsPath.join(trashDir, d.name), true, cancelled) { _, _ -> }) n++
        }
        return n
    }

    /** Есть ли у стороны корзина (папка существует). */
    fun exists(ops: FileOps, root: String): Boolean = try {
        ops.stat(OpsPath.join(root, TrashRules.FOLDER))?.dir == true
    } catch (e: Exception) {
        false
    }

    private fun freeStored(ops: FileOps, dateDir: String, rel: String): String {
        for (n in 1..MAX_COPIES) {
            val stored = TrashRules.copyPath(rel, n)
            val busy = try {
                ops.stat(OpsPath.join(dateDir, stored)) != null
            } catch (e: Exception) {
                true
            }
            if (!busy) return stored
        }
        throw OpsException(Str.get(R.string.trash_fail_busy))
    }

    /** Создаёт папку [dir] со всеми верхними папками, которых ещё нет. */
    private fun mkdirs(ops: FileOps, dir: String) {
        val p = OpsPath.trim(dir)
        if (p == "/" || p.isEmpty()) return
        var cur = ""
        for (part in p.trimStart('/').split('/')) {
            if (part.isEmpty()) continue
            cur = if (cur.isEmpty()) "/$part" else "$cur/$part"
            val st = try {
                ops.stat(cur)
            } catch (e: Exception) {
                null
            }
            if (st != null) {
                if (!st.dir) throw OpsException(Str.get(R.string.ops_err_mkdir, cur))
                continue
            }
            try {
                ops.mkdir(cur)
            } catch (e: Exception) {
                // Папка могла появиться между проверкой и созданием: проверяем ещё раз.
                val again = try {
                    ops.stat(cur)
                } catch (e2: Exception) {
                    null
                }
                if (again == null || !again.dir) throw e
            }
        }
    }

    private fun readList(ops: FileOps, dateDir: String): List<Pair<String, String>>? = try {
        val p = OpsPath.join(dateDir, TrashRules.LIST)
        val st = ops.stat(p)
        if (st == null || st.dir) null
        else ops.openRead(p).use { TrashRules.parseList(it.readBytes().toString(Charsets.UTF_8)) }
    } catch (e: Exception) {
        null
    }

    private fun writeList(ops: FileOps, dateDir: String, entries: List<Pair<String, String>>) {
        ops.openWrite(OpsPath.join(dateDir, TrashRules.LIST)).use {
            it.write(TrashRules.renderList(entries).toByteArray(Charsets.UTF_8))
        }
    }

    private fun record(ops: FileOps, dateDir: String, orig: String, stored: String) {
        // Ведомость — не главное: если её не удалось записать, объект всё равно в корзине.
        try {
            val list = readList(ops, dateDir)?.toMutableList() ?: ArrayList()
            list.add(orig to stored)
            writeList(ops, dateDir, list)
        } catch (ignored: Exception) {
        }
    }

    /** Убирает объект из списка папки даты. */
    private fun forget(ops: FileOps, entry: TrashEntry) {
        val dateDir = OpsPath.join(OpsPath.join(entry.root, TrashRules.FOLDER), entry.date)
        val list = readList(ops, dateDir)?.toMutableList() ?: return
        if (list.removeAll { it.first == entry.orig && it.second == entry.stored }) {
            try {
                writeList(ops, dateDir, list)
            } catch (ignored: Exception) {
            }
        }
    }

    /** Убирает опустевшие папки пути внутри папки даты, затем пустую папку даты со списком. */
    private fun tidy(ops: FileOps, entry: TrashEntry) {
        val dateDir = OpsPath.join(OpsPath.join(entry.root, TrashRules.FOLDER), entry.date)
        try {
            var cur = OpsPath.parent(entry.path)
            while (cur != dateDir && OpsPath.isInside(cur, dateDir)) {
                if (ops.list(cur).isNotEmpty()) break
                ops.delete(cur, true)
                cur = OpsPath.parent(cur)
            }
        } catch (ignored: Exception) {
        }
        try {
            val left = ops.list(dateDir).filter { it.name != TrashRules.LIST }
            if (left.isNotEmpty()) return
            val list = OpsPath.join(dateDir, TrashRules.LIST)
            if (ops.stat(list) != null) ops.delete(list, false)
            ops.delete(dateDir, true)
        } catch (ignored: Exception) {
        }
    }

    private fun sizeOf(ops: FileOps, path: String, cap: Long): Long {
        var sum = 0L
        val stack = ArrayList<String>()
        stack.add(path)
        var guard = 0
        while (stack.isNotEmpty()) {
            if (sum >= cap || guard++ > MAX_WALK) return cap
            val p = stack.removeAt(stack.size - 1)
            val entries = try {
                ops.list(p)
            } catch (e: Exception) {
                continue
            }
            for (e in entries) {
                val child = OpsPath.join(p, e.name)
                if (e.dir && !e.link) stack.add(child) else sum += e.size
                if (sum >= cap) return cap
            }
        }
        return sum
    }

    private const val DAY_MS = 24L * 60 * 60 * 1000
    private const val CAP = 4L * 1024 * 1024 * 1024
    private const val MAX_COPIES = 999
    private const val MAX_WALK = 20000
}

/** Где лежит корзина стороны профиля: на устройстве — в верхней папке общей памяти, на сервере — в
 * корне модуля или корня профиля, у SMB — в корне общей папки (шары). */
object TrashSite {

    /** Верхняя папка стороны для объекта с путём [serverPath] (путь на сервере, у SFTP — с корнем). */
    fun rootOf(app: Context, profile: Profile, local: Boolean, serverPath: String): String = when {
        local -> Storage.topDir(app)
        profile.access == Access.SFTP -> SshPaths.normalize(profile.sshRoot)
        profile.access == Access.SMB -> SmbPaths.ROOT + SmbPaths.shareOf(serverPath)
        else -> "/"
    }

    /** Все верхние папки стороны, где может лежать корзина. У SMB корзина у каждой доступной общей
     * папки своя, поэтому список шар берётся у сервера. */
    fun rootsOf(app: Context, profile: Profile, local: Boolean, ops: FileOps): List<String> = when {
        local -> listOf(Storage.topDir(app))
        profile.access == Access.SFTP -> listOf(SshPaths.normalize(profile.sshRoot))
        profile.access == Access.SMB -> try {
            ops.list(SmbPaths.ROOT).filter { it.dir }.map { SmbPaths.ROOT + it.name }
        } catch (e: Exception) {
            emptyList()
        }
        else -> listOf("/")
    }
}
