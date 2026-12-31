package org.rxsync.sync

import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.InputStreamReader

/** Запуск внешнего исполняемого файла rsync с общими настройками окружения. */
object RsyncProcess {

    fun start(args: List<String>, home: File, password: String? = null): Process {
        val pb = ProcessBuilder(args)
        pb.directory(home)
        pb.redirectErrorStream(true)
        pb.environment()["HOME"] = home.absolutePath
        // Локаль с UTF-8: иначе rsync считает имена файлов «недопустимыми» и пишет
        // в журнал октальные коды вида \#203 вместо русских букв.
        pb.environment()["LANG"] = "C.UTF-8"
        pb.environment()["LC_ALL"] = "C.UTF-8"
        if (!password.isNullOrEmpty()) pb.environment()["RSYNC_PASSWORD"] = password
        val process = pb.start()
        pb.environment().clear()
        return process
    }

    /** Читает строки вывода процесса до его конца и отдаёт их [onLine]. */
    fun readLines(process: Process, isStopped: () -> Boolean, onLine: (String) -> Unit) {
        BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
            while (true) {
                val line = try {
                    reader.readLine()
                } catch (e: IOException) {
                    if (isStopped()) null else throw e
                } ?: break
                onLine(line)
            }
        }
    }
}
