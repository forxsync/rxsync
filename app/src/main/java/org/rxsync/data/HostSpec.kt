package org.rxsync.data

/** Адрес сервера в разных видах. */
object HostSpec {

    /** Адрес без пробелов по краям и без квадратных скобок: «[::1]» → «::1». */
    fun bare(host: String): String = host.trim().removeSurrounding("[", "]")

    /** Адрес для строки назначения rsync: IPv6-литерал — в квадратных скобках. */
    fun rsync(host: String): String {
        val h = bare(host)
        return if (h.contains(':')) "[$h]" else h
    }
}
