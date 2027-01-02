package org.rxsync.ops

import org.rxsync.app.R
import org.rxsync.ui.Str

/** Объект в корзине: корень стороны, папка даты, исходный путь и путь в папке даты. */
class TrashEntry(
    val root: String,
    val date: String,
    val orig: String,
    val stored: String,
    val dir: Boolean,
    val size: Long,
    /** Объект из ведомости приложения; false — найден в папке даты без неё (резерв rsync и т. п.). */
    val listed: Boolean = true
) {
    val path: String get() = TrashRules.inTrash(root, date, stored)

    val original: String get() = OpsPath.join(root, orig)

    val name: String get() = OpsPath.name(orig)
}

/** Перенос в корзину и работа с ней на стороне [FileOps]: только переименование, без копирования байтов. */
object TrashOps {

    fun put(
        ops: FileOps,
        root: String,
        items: List<OpsItem>,
        now: Long,
        cancelled: () -> Boolean,
        onFail: (String, Exception) -> Unit,
        onItem: (OpsItem) -> Unit = {},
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
            onItem(it)
            val rel = TrashRules.relative(root, it.path)
            if (rel == null) {
                onFail(it.path, OpsException(Str.get(R.string.trash_fail_outside)))
                continue
            }
            try {
                // Папки пути объекта в корзине создаются до проверки свободного имени: проверять
                // объект в ещё не существующей папке нельзя (FTP-сервер отвечает ошибкой листинга).
                mkdirs(ops, OpsPath.parent(OpsPath.join(dateDir, rel)))
                val stored = freeStored(ops, dateDir, rel)
                val dest = TrashRules.inTrash(root, date, stored)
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

    fun list(ops: FileOps, root: String, cancelled: () -> Boolean = { false }, cap: Long = CAP): List<TrashEntry> {
        val trashDir = OpsPath.join(root, TrashRules.FOLDER)
        val st = ops.stat(trashDir)
        if (st == null || !st.dir) return emptyList()
        val dates = ops.list(trashDir)
        val out = ArrayList<TrashEntry>()
        for (d in dates) {
            if (!d.dir || TrashRules.dateMillis(d.name) == null) continue
            val dateDir = OpsPath.join(trashDir, d.name)
            val list = readList(ops, dateDir)
            val pairs = list ?: try {
                ops.list(dateDir).filter { it.name != TrashRules.LIST }.map { it.name to it.name }
            } catch (e: Exception) {
                emptyList()
            }
            val seen = HashSet<String>()
            for ((orig, stored) in pairs) {
                if (cancelled()) return out
                if (!TrashRules.safe(orig) || !TrashRules.safe(stored)) continue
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
                val size = if (st.dir) sizeOf(ops, p, cap, cancelled) else st.size
                out.add(TrashEntry(root, d.name, orig, stored, st.dir, size, listed = list != null))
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
                if (!TrashRules.safe(e.name)) continue
                val p = OpsPath.join(dateDir, e.name)
                val size = if (e.dir && !e.link) sizeOf(ops, p, cap, cancelled) else e.size
                out.add(TrashEntry(root, d.name, e.name, e.name, e.dir && !e.link, size, listed = false))
            }
        }
        out.sortByDescending { TrashRules.dateMillis(it.date) ?: 0L }
        return out
    }

    fun totalSize(entries: List<TrashEntry>): Long = entries.sumOf { it.size }

    fun restore(ops: FileOps, entry: TrashEntry, replace: Boolean): Boolean {
        val dest = entry.original
        val parent = OpsPath.parent(dest)
        mkdirs(ops, parent)
        val have = ops.stat(dest)
        if (have != null && !replace) return false
        if (have != null && have.dir && entry.dir && !entry.listed) {
            mergeDir(ops, entry.path, dest)
            if (!OpsRemove.tree(ops, entry.path, true, { false }) { _, _ -> }) {
                throw OpsException(Str.get(R.string.ops_err_delete, entry.name))
            }
        } else {
            moveTo(ops, entry.path, dest)
        }
        forget(ops, entry)
        tidy(ops, entry)
        return true
    }

    private fun mergeDir(ops: FileOps, src: String, dest: String) {
        mkdirs(ops, dest)
        for (e in ops.list(src)) {
            val from = OpsPath.join(src, e.name)
            val to = OpsPath.join(dest, e.name)
            val have = ops.stat(to)
            if (e.dir && !e.link && have?.dir == true) mergeDir(ops, from, to) else moveTo(ops, from, to)
        }
    }

    private fun moveTo(ops: FileOps, from: String, dest: String) {
        val parent = OpsPath.parent(dest)
        val have = ops.stat(dest)
        var old: String? = null
        if (have != null) {
            val oldPath = OpsPath.join(parent, OpsReplace.oldName(ops, parent))
            ops.rename(dest, oldPath)
            old = oldPath
        }
        try {
            ops.rename(from, dest)
        } catch (e: Exception) {
            if (old != null) {
                try {
                    ops.rename(old, dest)
                } catch (e2: Exception) {
                    val text = (e.message ?: "").trim().ifEmpty { e.javaClass.simpleName }
                    throw OpsException(Str.get(R.string.ops_err_kept, text, OpsPath.name(old)))
                }
            }
            throw e
        }
        if (old != null) OpsRemove.tree(ops, old, have?.dir == true, { false }) { _, _ -> }
    }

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
        val st = ops.stat(trashDir)
        if (st == null || !st.dir) return 0
        val entries = ops.list(trashDir)
        var n = 0
        for (e in entries) {
            if (cancelled()) return n
            val p = OpsPath.join(trashDir, e.name)
            val isDate = e.dir && TrashRules.dateMillis(e.name) != null
            val count = if (isDate) objectsIn(ops, p) else 1
            if (OpsRemove.tree(ops, p, e.dir && !e.link, cancelled) { _, _ -> }) n += count
        }
        try {
            if (ops.list(trashDir).isEmpty()) ops.delete(trashDir, true)
        } catch (ignored: Exception) {
        }
        return n
    }

    /** Удаляет папки дат старше срока хранения [days] суток. Возвращает число удалённых объектов.
     * Срок считается от конца суток удаления: объект хранится не меньше [days] полных суток. */
    fun expire(ops: FileOps, root: String, days: Int, now: Long, cancelled: () -> Boolean = { false }): Int {
        val trashDir = OpsPath.join(root, TrashRules.FOLDER)
        val st = ops.stat(trashDir)
        if (st == null || !st.dir) return 0
        val dates = ops.list(trashDir)
        val limit = days.toLong() * DAY_MS
        var n = 0
        for (d in dates) {
            if (cancelled()) return n
            if (!d.dir) continue
            val t = TrashRules.dateMillis(d.name) ?: continue
            if (now - (t + DAY_MS) < limit) continue
            val p = OpsPath.join(trashDir, d.name)
            val count = objectsIn(ops, p)
            if (OpsRemove.tree(ops, p, true, cancelled) { _, _ -> }) n += count
        }
        return n
    }

    /** Объекты в папке даты: её верхние элементы без ведомости. */
    private fun objectsIn(ops: FileOps, dateDir: String): Int = try {
        ops.list(dateDir).count { it.name != TrashRules.LIST }
    } catch (e: Exception) {
        1
    }

    fun exists(ops: FileOps, root: String): Boolean = try {
        ops.stat(OpsPath.join(root, TrashRules.FOLDER))?.dir == true
    } catch (e: Exception) {
        false
    }

    private fun freeStored(ops: FileOps, dateDir: String, rel: String): String {
        for (n in 1..MAX_COPIES) {
            val stored = TrashRules.copyPath(rel, n)
            // Сбой связи — ошибка переноса: иначе каждая из 999 проверок заново ждала бы сервер.
            if (ops.stat(OpsPath.join(dateDir, stored)) == null) return stored
        }
        throw OpsException(Str.get(R.string.trash_fail_busy))
    }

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

    private fun sizeOf(ops: FileOps, path: String, cap: Long, cancelled: () -> Boolean): Long {
        var sum = 0L
        val stack = ArrayList<String>()
        stack.add(path)
        var guard = 0
        while (stack.isNotEmpty()) {
            if (cancelled()) return sum
            if (sum >= cap || guard++ > MAX_WALK) return cap
            val p = stack.removeAt(stack.size - 1)
            val entries = try {
                ops.list(p)
            } catch (e: Exception) {
                continue
            }
            for (e in entries) {
                if (cancelled()) return sum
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
