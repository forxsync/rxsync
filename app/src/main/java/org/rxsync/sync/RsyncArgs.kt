package org.rxsync.sync

import java.io.File
import org.rxsync.data.Direction
import org.rxsync.data.HostSpec
import org.rxsync.data.Profile
import org.rxsync.data.Protocol
import org.rxsync.ops.TrashRules

/** Чистые вычисления rsync: командная строка, адрес модуля и демона, разбор размеров. */
internal object RsyncArgs {

    fun buildArgs(
        rsyncPath: String,
        profile: Profile,
        source: String,
        target: String,
        extra: List<String> = emptyList(),
        now: Long = System.currentTimeMillis(),
        backupDir: String? = null
    ): List<String> {
        val args = ArrayList<String>()
        args.add(rsyncPath)
        // Служебные опции: прогресс, итоги и 8-битные имена файлов в журнале.
        args.add("--stats")
        // Только progress2: флаги --info передаются и удалённой стороне, а старые серверы
        // (rsync 3.0.x, протокол < 31) не знают --info=del и отвечают «unknown option».
        args.add("--info=progress2")
        args.add("-8")
        // Служебные объекты приложения (корзина, скрытые имена замены) не участвуют
        // в синхронизации и защищены от --delete.
        for (mask in RsyncFilters.AUTO) args.add("--exclude=$mask")
        val opts = if (profile.optionsSet) profile.options else Profile.DEFAULT_OPTIONS
        for (opt in opts) {
            val t = opt.trim()
            if (t.isNotEmpty() && t != "-8") args.add(t)
        }
        // Правила отбора из профиля: порядок — как в списке, первое совпавшее правило главнее.
        args.addAll(RsyncFilters.args(profile.filters))
        // «Резервная папка»: заменяемые и удаляемые файлы rsync уводит в корзину профиля.
        // Путь с «/» (корень корзины) rsync считает от корня модуля или подключения; без него —
        // от папки назначения.
        if (opts.any { it.trim() == "--backup" || it.trim() == "-b" } &&
            opts.none { it.trim().startsWith("--backup-dir") }
        ) {
            val dir = backupDir ?: "${TrashRules.FOLDER}/${TrashRules.dateName(now)}"
            args.add("--backup-dir=$dir")
        }
        if (profile.direction != Direction.LOCAL && profile.protocol != Protocol.SSH) {
            args.add("--port=${profile.port}")
        }
        args.addAll(extra)
        args.add(source)
        args.add(target)
        return args
    }

    /** Путь модуля rsync-демона не может начинаться с «/»: сначала имя модуля (шары), затем папка. */
    fun modulePath(path: String): String = path.trim().trimStart('/')

    /** Префикс «логин@host::» для rsync-демона (IPv6-адрес — в квадратных скобках). */
    fun hostPrefix(profile: Profile): String {
        val user = profile.rsyncUser.trim()
        val prefix = if (user.isEmpty()) "" else "$user@"
        return prefix + HostSpec.rsync(profile.host) + "::"
    }

    /** Строка вывода rsync о том, что папка назначения на сервере не создана, потому что её верхней
     * папки там нет: «mkdir "/a/b" (in mod) failed: No such file or directory». */
    fun mkdirMissing(line: String): Boolean =
        line.contains("mkdir ") && line.contains("failed") &&
            line.contains("No such file or directory")

    fun parseNum(s: String): Long =
        s.replace(",", "").replace(" ", "").trim().toLongOrNull() ?: 0L

    /** "1,234,567" → байты; "10.31G" → байты (двоичные множители, как у rsync); мусор → -1. */
    fun parseSize(token: String): Long {
        val t = token.trim()
        if (t.isEmpty()) return -1L
        var i = 0
        while (i < t.length && (t[i].isDigit() || t[i] == '.' || t[i] == ',')) i++
        val num = t.substring(0, i).replace(",", "").toDoubleOrNull() ?: return -1L
        val unit = t.substring(i).trim().trimEnd('B', 'b').trimEnd('i', 'I')
        val mult = when (unit.firstOrNull()?.uppercaseChar()) {
            'K' -> 1024L
            'M' -> 1024L * 1024
            'G' -> 1024L * 1024 * 1024
            'T' -> 1024L * 1024 * 1024 * 1024
            'P' -> 1024L * 1024 * 1024 * 1024 * 1024
            else -> 1L
        }
        return (num * mult).toLong()
    }

    /** Удаляет из локальной папки файлы, которых нет в списке файлов на сервере. Возвращает число удалённых. */
    fun deleteExtraneous(dir: File, prefix: String, keep: Set<String>): Int {
        val list = dir.listFiles() ?: return 0
        var n = 0
        for (f in list) {
            val rel = if (prefix.isEmpty()) f.name else "$prefix/${f.name}"
            // Ссылка каталога — обычная запись: внутрь не входим (за зеркалом сервера
            // может быть любая папка устройства), удаляется только сама ссылка.
            val link = java.nio.file.Files.isSymbolicLink(f.toPath())
            if (f.isDirectory && !link) {
                n += deleteExtraneous(f, rel, keep)
                if (f.listFiles()?.isEmpty() == true) f.delete()
            } else if ((f.isFile || link) && !keep.contains(rel)) {
                if (f.delete()) n++
            }
        }
        return n
    }
}
