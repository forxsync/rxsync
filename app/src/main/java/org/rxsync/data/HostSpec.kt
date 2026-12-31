package org.rxsync.data

/**
 * Адрес сервера в разных видах. IPv6-литерал rsync понимает только в квадратных
 * скобках: «[2a03::d6]:/путь». Скобки, введённые пользователем, снимаются: сокету,
 * SSH и FTP адрес передаётся без них.
 */
object HostSpec {

    /** Адрес без пробелов по краям и без квадратных скобок: «[::1]» → «::1». */
    fun bare(host: String): String = host.trim().removeSurrounding("[", "]")

    /** Адрес для строки назначения rsync: IPv6-литерал — в квадратных скобках. */
    fun rsync(host: String): String {
        val h = bare(host)
        return if (h.contains(':')) "[$h]" else h
    }
}
