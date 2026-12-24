package org.rxsync.sync

import java.io.File

/** Запуск внешнего исполняемого файла rsync с общими настройками окружения. */
object RsyncProcess {

    /**
     * Запускает [args]; ошибки и вывод идут в один поток. Рабочая папка — [home],
     * она же задаёт HOME для rsync. [password] передаётся через RSYNC_PASSWORD и
     * сразу стирается из окружения: дочерний процесс уже получил свою копию.
     */
    fun start(args: List<String>, home: File, password: String? = null): Process {
        val pb = ProcessBuilder(args)
        pb.directory(home)
        pb.redirectErrorStream(true)
        pb.environment()["HOME"] = home.absolutePath
        if (!password.isNullOrEmpty()) pb.environment()["RSYNC_PASSWORD"] = password
        val process = pb.start()
        pb.environment().clear()
        return process
    }
}
