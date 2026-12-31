package org.rxsync.net

import android.content.Context
import androidx.core.content.edit

/** Строка состояния SMB последнего подключения: версия протокола и шифр (пусто — без шифрования). */
object SmbTls {

    private const val PREFS = "rxsync_smb"

    class Info(val protocol: String, val cipher: String)

    /** Запоминает протокол и шифр последнего подключения к host:port по профилю. */
    fun remember(context: Context, profileId: String, host: String, port: Int, protocol: String, cipher: String) {
        if (protocol.isEmpty()) return
        val h = SmbPaths.normalizeHost(host)
        prefs(context).edit { putString(profileId, "$h:$port|$protocol|$cipher") }
    }

    /** Протокол и шифр последнего подключения к этому host:port; null — ещё не подключались. */
    fun last(context: Context, profileId: String, host: String, port: Int): Info? {
        val value = prefs(context).getString(profileId, null) ?: return null
        val parts = value.split("|")
        if (parts.size < 3) return null
        if (parts[0] != "${SmbPaths.normalizeHost(host)}:$port") return null
        return Info(parts[1], parts.subList(2, parts.size).joinToString("|"))
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
