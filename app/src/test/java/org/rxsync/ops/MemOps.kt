package org.rxsync.ops

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.TreeMap
import java.util.TreeSet

/** Драйвер в памяти: дерево папок и файлов с путями «/…». */
internal class MemOps : FileOps {

    val dirs = TreeSet<String>(setOf("/"))
    val files = TreeMap<String, ByteArray>()

    /** Символические ссылки: в списке и stat — link = true, по ссылке не переходим. */
    val links = TreeSet<String>()

    fun link(path: String) {
        dir(OpsPath.parent(path))
        links.add(path)
    }

    /** Файлы, чтение которых даёт сбой (проверка «продолжать со следующего»). */
    val deny = HashSet<String>()

    /** Пары «откуда|куда», переименование которых не удаётся (как на сервере без замены). */
    val denyRename = HashSet<String>()

    /** Файлы, закрытие записи которых даёт сбой (как ответ сервера FTP на закрытие). */
    val closeFail = HashSet<String>()

    /** Закрытие записи временных файлов замены («.rxsync-part-…») даёт сбой. */
    var closeFailPart = false

    /** Переименование поверх существующего объекта не удаётся (сервер без замены). */
    var denyRenameOver = false

    /** Не удаётся переименовать объекты с этих путей (например, увести назначение в резерв). */
    val denyRenameFrom = HashSet<String>()

    /** Не удаётся переименовать временную копию замены («.rxsync-part-…»). */
    var denyRenamePart = false

    /** Проверка временного имени замены даёт сбой (stat бросает исключение). */
    var statFailPart = false

    /** Как у FTP: проверка объекта в несуществующей папке — ошибка листинга, а не «нет объекта». */
    var strictStatParent = false

    /** Не удаётся вернуть объект из скрытого резерва («.rxsync-old-…»). */
    var denyRenameOld = false

    /** Что выполнить после открытия файла на чтение (для проверки остановки). */
    var afterOpen: (() -> Unit)? = null

    /** Что выполнить после закрытия файла на запись (остановка между файлами). */
    var afterWriteClose: (() -> Unit)? = null

    /** Папки, которые запрашивались списком (для проверки обхода). */
    val listed = ArrayList<String>()

    /** Можно ли держать поток чтения и поток записи сразу (у FTP — нет). */
    override var dualStreams: Boolean = true

    /** Сколько потоков открыто сейчас и сколько было открыто больше всего. */
    var openNow = 0
        private set
    var maxOpen = 0
        private set

    private fun opened() {
        openNow++
        if (openNow > maxOpen) maxOpen = openNow
    }

    private fun closed() {
        openNow--
    }

    fun dir(path: String) {
        var p = OpsPath.trim(path)
        while (p != "/") {
            dirs.add(p)
            p = OpsPath.parent(p)
        }
    }

    fun file(path: String, text: String) {
        dir(OpsPath.parent(path))
        files[path] = text.toByteArray()
    }

    override fun list(path: String): List<OpsEntry> {
        val p = OpsPath.trim(path)
        if (!dirs.contains(p)) throw OpsException("нет папки $p")
        listed.add(p)
        val out = ArrayList<OpsEntry>()
        for (d in dirs) if (d != "/" && OpsPath.parent(d) == p) out.add(OpsEntry(OpsPath.name(d), true, -1L))
        for ((f, b) in files) if (OpsPath.parent(f) == p) out.add(OpsEntry(OpsPath.name(f), false, b.size.toLong()))
        for (l in links) if (OpsPath.parent(l) == p) out.add(OpsEntry(OpsPath.name(l), false, 0L, true))
        return out
    }

    override fun stat(path: String): OpsEntry? {
        val p = OpsPath.trim(path)
        if (statFailPart && p.contains(".rxsync-part-")) throw OpsException("сбой проверки $p")
        if (strictStatParent && p != "/" && !dirs.contains(OpsPath.parent(p))) {
            throw OpsException("${OpsPath.parent(p)}: нет такой папки")
        }
        if (links.contains(p)) return OpsEntry(OpsPath.name(p), false, 0L, true)
        if (dirs.contains(p)) return OpsEntry(OpsPath.name(p), true, -1L)
        val b = files[p] ?: return null
        return OpsEntry(OpsPath.name(p), false, b.size.toLong())
    }

    override fun mkdir(path: String) {
        val p = OpsPath.trim(path)
        if (dirs.contains(p) || files.containsKey(p)) throw OpsException("уже есть $p")
        dir(p)
    }

    override fun delete(path: String, dir: Boolean) {
        val p = OpsPath.trim(path)
        if (!dir && links.remove(p)) return
        if (dir) {
            if (!dirs.remove(p)) throw OpsException("нет папки $p")
        } else if (files.remove(p) == null) {
            throw OpsException("нет файла $p")
        }
    }

    override fun rename(from: String, to: String) {
        val f = OpsPath.trim(from)
        val t = OpsPath.trim(to)
        if (denyRename.contains("$f|$t")) throw OpsException("не переименовать $f")
        if (denyRenameFrom.contains(f)) throw OpsException("не переименовать $f")
        if (denyRenamePart && f.contains(".rxsync-part-")) throw OpsException("не переименовать $f")
        if (denyRenameOld && f.contains(".rxsync-old-")) throw OpsException("не вернуть $f")
        if (denyRenameOver && (files.containsKey(t) || dirs.contains(t) || links.contains(t))) {
            throw OpsException("занято $t")
        }
        val b = files.remove(f)
        if (b != null) {
            if (dirs.contains(t)) {
                files[f] = b
                throw OpsException("есть папка $t")
            }
            files[t] = b
            return
        }
        if (!dirs.contains(f)) throw OpsException("нет $f")
        // Как на обычной файловой системе: папка не заменяет файл или непустую папку,
        // пустая папка назначения заменяется.
        if (files.containsKey(t) || links.contains(t)) throw OpsException("есть файл $t")
        if (dirs.contains(t)) {
            val busy = dirs.any { it != t && it.startsWith("$t/") } ||
                files.keys.any { it.startsWith("$t/") } ||
                links.any { it.startsWith("$t/") }
            if (busy) throw OpsException("папка $t не пуста")
            dirs.remove(t)
        }
        if (dirs.any { it.startsWith("$f/") } && t.startsWith("$f/")) throw OpsException("внутрь себя")
        val moved = dirs.filter { it == f || it.startsWith("$f/") }
        for (d in moved) dirs.remove(d)
        for (d in moved) dirs.add(t + d.substring(f.length))
        val keys = files.keys.filter { it.startsWith("$f/") }
        val saved = keys.map { it to files.remove(it)!! }
        for ((k, v) in saved) files[t + k.substring(f.length)] = v
    }

    override fun openRead(path: String): InputStream {
        if (deny.contains(path)) throw OpsException("нет доступа: $path")
        val b = files[path] ?: throw OpsException("нет файла $path")
        afterOpen?.invoke()
        opened()
        return object : ByteArrayInputStream(b) {
            override fun close() {
                super.close()
                closed()
            }
        }
    }

    override fun openWrite(path: String): OutputStream = object : ByteArrayOutputStream() {
        init {
            opened()
        }

        override fun close() {
            super.close()
            files[path] = toByteArray()
            closed()
            afterWriteClose?.invoke()
            if (closeFail.contains(path) || (closeFailPart && path.contains(".rxsync-part-"))) {
                throw OpsException("сбой закрытия: $path")
            }
        }
    }

    fun text(path: String): String? = files[path]?.toString(Charsets.UTF_8)
}

/** Ответы и ход задания для проверок. */
internal class TestEvents(var answer: (String) -> OpsChoice) : OpsEvents {
    val conflicts = ArrayList<String>()
    val allows = ArrayList<Boolean>()
    val progress = ArrayList<OpsProgress>()

    override fun conflict(dest: String, sourceDir: Boolean, destDir: Boolean, allowMerge: Boolean): OpsChoice {
        conflicts.add(dest)
        allows.add(allowMerge)
        return answer(dest)
    }

    override fun progress(p: OpsProgress) {
        progress.add(p)
    }
}
