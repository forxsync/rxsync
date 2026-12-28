package org.rxsync.sync

import org.rxsync.data.Profile

/**
 * Чистые вычисления шифрованного архива и восстановления: опции rsync, разбор хода,
 * ключ кэша ведущего. Без Android — проверяется JVM-тестами.
 */
internal object ArchiveArgs {

    /** Строка хода из rsync `--info=progress2`: файл, процент, скорость, оставшееся время. */
    data class Progress(val file: String, val percent: Int, val speed: String, val eta: String)

    private val progressPattern = Regex(
        "^\\s*(\\S+)\\s+(\\d{1,3})%\\s+(\\S+)\\s+(\\d+:\\d+:\\d+).*$"
    )

    /**
     * Опции rsync для записи в архив. [keepDelete] — оставить ли `--delete` из настроек
     * профиля (удаление устаревших объектов архива); [isSsh] — rsync через SSH;
     * [helperCmd] — команда вспомогательного файла rxssh для `-e`.
     */
    fun encryptBaseArgs(
        profile: Profile,
        isSsh: Boolean,
        helperCmd: String?,
        keepDelete: Boolean
    ): ArrayList<String> {
        val opts = (if (profile.optionsSet) profile.options else Profile.DEFAULT_OPTIONS)
            .filter { it.isNotBlank() && it != "-8" && it != "-n" && (keepDelete || it != "--delete") }
        val args = ArrayList<String>()
        args.add("--stats")
        args.add("--info=progress2")
        args.add("-8")
        for (o in opts) args.add(o)
        if (args.none { it == "-r" || it == "-a" || it == "--recursive" }) args.add("-r")
        if (args.none { it == "-t" || it == "-a" || it == "--times" }) args.add("-t")
        if (isSsh) {
            args.add("-e")
            args.add(helperCmd ?: "")
            val remotePath = profile.sshRsyncPath.trim()
            if (remotePath.isNotEmpty() && remotePath != "rsync") args.add("--rsync-path=$remotePath")
        } else if (profile.direction == org.rxsync.data.Direction.TO_SERVER) {
            args.add("--port=${profile.port}")
        }
        return args
    }

    /** Опции rsync для чтения архива: без удаления, пробного запуска и проверки по контрольной сумме. */
    fun restoreBaseArgs(
        profile: Profile,
        local: Boolean,
        isSsh: Boolean,
        helperCmd: String?
    ): ArrayList<String> {
        val args = ArrayList<String>()
        args.add("-8")
        val opts = if (profile.optionsSet) profile.options else Profile.DEFAULT_OPTIONS
        for (o in opts) {
            val t = o.trim()
            if (t.isEmpty() || t == "-8" || t == "-n" || t == "--delete" || t == "-c" ||
                t == "--stats" || t.startsWith("--info=")
            ) continue
            args.add(t)
        }
        if (args.none { it == "-t" || it == "-a" || it == "--times" }) args.add("-t")
        if (!local) {
            if (isSsh) {
                args.add("-e")
                args.add(helperCmd ?: "")
                val rp = profile.sshRsyncPath.trim()
                if (rp.isNotEmpty() && rp != "rsync") args.add("--rsync-path=$rp")
            } else {
                args.add("--port=${profile.port}")
            }
        }
        return args
    }

    /** Включено ли удаление устаревших объектов архива (`--delete` в опциях профиля). */
    fun allowDelete(profile: Profile): Boolean {
        val opts = if (profile.optionsSet) profile.options else Profile.DEFAULT_OPTIONS
        return opts.contains("--delete")
    }

    /** Ключ записи архива так, как его считает кэш ведущего: без имени папки-источника. */
    fun cacheKey(path: String, entryPrefix: String): String =
        if (path.startsWith(entryPrefix)) path.substring(entryPrefix.length) else path

    /** Разбор строки хода rsync `--info=progress2`; не строка хода — null. */
    fun parseProgress(line: String): Progress? {
        val m = progressPattern.matchEntire(line) ?: return null
        val pct = m.groupValues[2].toIntOrNull() ?: return null
        // Строка сервера «200%» — не ход: процент только 0–100.
        if (pct !in 0..100) return null
        return Progress(m.groupValues[1], pct, m.groupValues[3], m.groupValues[4])
    }
}
