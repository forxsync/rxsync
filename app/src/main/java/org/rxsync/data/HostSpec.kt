package org.rxsync.data

object HostSpec {

    fun bare(host: String): String = host.trim().removeSurrounding("[", "]")

    fun rsync(host: String): String {
        val h = bare(host)
        return if (h.contains(':')) "[$h]" else h
    }
}
