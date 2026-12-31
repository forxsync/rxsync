package org.rxsync.sync

import android.content.Context
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.io.Writer
import org.rxsync.app.R
import org.rxsync.data.Diag

/**
 * Журнал запуска rsync: строки пишутся на диск по ходу работы (чтобы его можно было
 * смотреть во время синхронизации), в конце дописывается итог. Ошибки записи не
 * прерывают запуск — только отмечаются в диагностике.
 */
internal class RsyncJournal(private val context: Context, logFile: File) {

    private var writer: Writer? = null

    init {
        try {
            writer = BufferedWriter(OutputStreamWriter(FileOutputStream(logFile, false), "UTF-8"))
        } catch (e: Exception) {
            Diag.warn("RsyncRunner", e)
        }
    }

    fun write(line: String) {
        if (line.isBlank()) return
        try {
            writer?.write(line)
            writer?.write("\n")
            writer?.flush()
        } catch (e: Exception) {
            Diag.warn("RsyncRunner", e)
        }
    }

    /** Итог запуска: при ошибке — её текст, иначе «готово»; журнал закрывается. */
    fun finish(error: String?) {
        try {
            write(
                when {
                    error == null -> context.getString(R.string.rs_done_ok)
                    else -> error
                }
            )
            writer?.close()
        } catch (e: Exception) {
            Diag.warn("RsyncRunner", e)
        }
        writer = null
    }
}
