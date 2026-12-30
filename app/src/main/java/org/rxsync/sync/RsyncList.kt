package org.rxsync.sync

import org.rxsync.data.Profile

/**
 * Обзор по rsync-демону: разбор вывода `rsync --list-only` и правила путей.
 * Верхний уровень («/») — список модулей демона, ниже — папки и файлы модуля.
 * Без Android — проверяется JVM-тестами; запуск процесса — в [RsyncBrowse].
 */
internal object RsyncList {

    /** Результат одного запроса списка: папки, файлы и текст ошибки (null — успех). */
    class Result(val dirs: List<String>, val files: List<Pair<String, Long>>, val error: String?)

    /** Корень обзора: здесь показываются модули демона. */
    const val ROOT = "/"

    /** Путь для rsync: «/» — корень демона (список модулей), «/модуль/папка» → «модуль/папка». */
    fun remotePath(path: String): String = path.trim().trim('/')

    /**
     * Аргументы одного запроса списка: `rsync --list-only --port=… host::модуль/папка/`.
     * У папки модуля слеш на конце обязателен: без него демон возвращает одну строку
     * о самой папке, а не её содержимое.
     */
    fun args(rsyncPath: String, profile: Profile, path: String): List<String> {
        val args = ArrayList<String>()
        args.add(rsyncPath)
        args.add("--list-only")
        args.add("--port=${profile.port}")
        // Ожидание соединения ограничено: недоступный сервер не держит окно обзора минутами.
        args.add("--contimeout=10")
        val remote = remotePath(path)
        args.add(RsyncArgs.hostPrefix(profile) + if (remote.isEmpty()) "" else "$remote/")
        return args
    }

    /** Имя модуля из строки списка модулей: «имя<TAB>описание» или просто «имя». */
    fun moduleName(line: String): String? {
        val t = line.trim()
        if (t.isEmpty() || t.startsWith("@")) return null
        val name = if (t.contains('\t')) t.substringBefore('\t').trim() else t.substringBefore(' ')
        return name.ifEmpty { null }
    }

    /** Список модулей демона (ответ на запрос корня). */
    fun parseModules(lines: List<String>): List<String> {
        val out = ArrayList<String>()
        for (line in lines) {
            val name = moduleName(line) ?: continue
            out.add(name)
        }
        return out
    }

    /** Содержимое папки модуля: папки и файлы; служебные «.» и «..» пропускаются. */
    fun parseDir(lines: List<String>): Pair<List<String>, List<Pair<String, Long>>> {
        val dirs = ArrayList<String>()
        val files = ArrayList<Pair<String, Long>>()
        for (line in lines) {
            val e = LeaderCache.parseListLine(line) ?: continue
            val name = e.path
            if (name == "." || name == ".." || name.contains('/')) continue
            if (e.isDir) dirs.add(name) else files.add(name to e.size)
        }
        return dirs to files
    }

    /** Родительская папка в обзоре: «/модуль/папка» → «/модуль», «/модуль» → «/». */
    fun parentOf(path: String): String {
        val p = path.trimEnd('/')
        if (p.isEmpty() || p == ROOT) return ROOT
        val cut = p.lastIndexOf('/')
        return if (cut <= 0) ROOT else p.substring(0, cut)
    }

    /** Путь к объекту в открытой папке: у корня «/модуль», иначе «папка/имя». */
    fun join(dir: String, name: String): String =
        if (dir == ROOT || dir.isEmpty()) ROOT + name else dir.trimEnd('/') + "/" + name

    /**
     * Аргументы создания папки: пустая папка [emptyDir] отправляется на модуль по пути [target].
     * Папку создаёт принимающая сторона при передаче (отдельной команды у демона нет).
     */
    fun mkdirArgs(rsyncPath: String, profile: Profile, target: String, emptyDir: String): List<String> {
        val args = ArrayList<String>()
        args.add(rsyncPath)
        args.add("-r")
        args.add("--contimeout=10")
        args.add("--port=${profile.port}")
        args.add(emptyDir.trimEnd('/') + "/")
        args.add(RsyncArgs.hostPrefix(profile) + remotePath(target))
        return args
    }

    /** Отказ из-за режима «только чтение»: демон отвечает «ERROR: module is read only». */
    fun readOnly(message: String?): Boolean =
        message != null && message.contains("read only", ignoreCase = true)

    /** Ошибка из вывода rsync: строка «@ERROR: …» / «ERROR: …» или первая строка при ненулевом коде выхода. */
    fun error(lines: List<String>, exit: Int): String? {
        lines.firstOrNull { it.startsWith("@ERROR") || it.startsWith("ERROR:") }?.let { line ->
            return line.substringAfter("ERROR:").trim().ifEmpty { line.trim() }
        }
        if (exit == 0) return null
        val first = lines.firstOrNull { it.isNotBlank() }?.trim()
        return if (first.isNullOrEmpty()) "exit $exit" else first
    }
}
