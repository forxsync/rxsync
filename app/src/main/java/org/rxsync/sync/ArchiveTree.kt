package org.rxsync.sync

/** Узел дерева архива, собранного по индексу: папки получаются из путей файлов (пустых папок в
 * индексе нет). [path] — путь от корня архива, у корня пустой; [size] у папки — сумма размеров
 * файлов внутри. */
class ArchiveNode(
    val name: String,
    val path: String,
    val dir: Boolean,
    val size: Long,
    val mtime: Long,
    val children: List<ArchiveNode>
)

/** Дерево и поиск по индексу архива для окна просмотра. Чистые функции, без ввода-вывода. */
object ArchiveTree {

    /** Корень дерева по всем файлам индекса. Файлы с небезопасным путём пропускаются. */
    fun build(entries: List<ArchiveManifest.Entry>): ArchiveNode {
        val root = Builder("", "")
        for (e in entries) {
            if (!ArchivePaths.safeRelative(e.path)) continue
            root.add(e)
        }
        return root.node()
    }

    /** Файлы внутри папки [path] (пусто — весь архив), по возрастанию пути. */
    fun entriesUnder(entries: List<ArchiveManifest.Entry>, path: String): List<ArchiveManifest.Entry> {
        val p = path.trim('/')
        if (p.isEmpty()) return entries.sortedBy { it.path.lowercase() }
        val prefix = "$p/"
        return entries.filter { it.path.startsWith(prefix) }.sortedBy { it.path.lowercase() }
    }

    /** Файлы, в имени которых есть [query] (без учёта регистра), по возрастанию пути. */
    fun search(entries: List<ArchiveManifest.Entry>, query: String): List<ArchiveManifest.Entry> {
        val q = query.trim().trim('/')
        if (q.isEmpty()) return entries.sortedBy { it.path.lowercase() }
        val ql = q.lowercase()
        return entries.filter { it.path.substringAfterLast('/').lowercase().contains(ql) }
            .sortedBy { it.path.lowercase() }
    }

    /** Папка дерева по пути от корня (пусто — корень); null — такой папки нет. */
    fun find(root: ArchiveNode, path: String): ArchiveNode? {
        val p = path.trim('/')
        if (p.isEmpty()) return root
        var cur = root
        for (part in p.split('/')) {
            cur = cur.children.firstOrNull { it.dir && it.name == part } ?: return null
        }
        return cur
    }

    /** Путь без последнего имени — родительская папка («a/b.txt» → «a», «b.txt» → «»). */
    fun parent(path: String): String {
        val cut = path.lastIndexOf('/')
        return if (cut <= 0) "" else path.substring(0, cut)
    }

    private class Builder(val name: String, val path: String) {
        var size = 0L
        var mtime = 0L
        var entry: ArchiveManifest.Entry? = null
        val dirs = HashMap<String, Builder>()
        val files = HashMap<String, Builder>()

        fun add(e: ArchiveManifest.Entry) {
            val parts = e.path.split('/')
            var cur = this
            for (i in 0 until parts.size - 1) {
                val p = parts[i]
                cur = cur.dirs.getOrPut(p) {
                    Builder(p, if (cur.path.isEmpty()) p else cur.path + "/" + p)
                }
            }
            val fname = parts.last()
            // Повтор пути в индексе не учитывается: остаётся первая запись.
            if (cur.files.containsKey(fname)) return
            val file = Builder(fname, e.path)
            file.size = e.size
            file.mtime = e.mtime
            file.entry = e
            cur.files[fname] = file
        }

        fun node(): ArchiveNode {
            val out = ArrayList<ArchiveNode>()
            var total = 0L
            var latest = 0L
            for (d in dirs.values) {
                val n = d.node()
                total += n.size
                if (n.mtime > latest) latest = n.mtime
                out.add(n)
            }
            for (f in files.values) {
                total += f.size
                if (f.mtime > latest) latest = f.mtime
                out.add(ArchiveNode(f.name, f.path, false, f.size, f.mtime, emptyList()))
            }
            out.sortWith { a, b ->
                if (a.dir != b.dir) (if (a.dir) -1 else 1)
                else String.CASE_INSENSITIVE_ORDER.compare(a.name, b.name)
            }
            return ArchiveNode(name, path, true, total, latest, out)
        }
    }
}
