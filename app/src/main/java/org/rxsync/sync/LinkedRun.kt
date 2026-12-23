package org.rxsync.sync

import org.rxsync.data.Links
import org.rxsync.data.Profile

/**
 * Запуск связанного (транзитного) профиля после успешного выполнения ведущего.
 *
 * Ведомый запускается вручную ведущим (кнопка ▶), батчем (в составе пары) и по
 * расписанию. Не запускается при ошибке или остановке ведущего, а при «Нет изменений»
 * у ведущего — не запускается, кроме двух случаев: ведомый ещё ни разу не завершался
 * успешно или у него сменился источник/назначение с прошлого успешного запуска.
 */
object LinkedRun {

    /**
     * Отпечаток источника, назначения и режима шифрования ведомого: по нему видно, что
     * назначение сменилось или шифрование включили/выключили после прошлого успешного запуска.
     */
    fun key(follower: Profile): String =
        (Links.sources(follower).firstOrNull() ?: "") + "\n" + follower.destination +
            (if (follower.encrypt) "\nenc" else "")

    /** Нужно ли запускать ведомого после такого итога ведущего. */
    fun shouldRunAfter(context: android.content.Context, leaderOutcome: SyncOutcome, follower: Profile): Boolean {
        if (!follower.active || !follower.runAfterLeader) return false
        if (!leaderOutcome.ok || leaderOutcome.stopped) return false
        if (follower.lastOkRun == 0L) return true
        if (follower.lastOkDest != key(follower)) return true
        // Шифрование включили, а архива на устройстве ещё нет: первый запуск обязателен,
        // даже если у ведущего «Нет изменений».
        if (follower.encrypt && !EncryptRunner.hasLocalIndex(context, follower.id)) return true
        // Включили удаление незашифрованных данных, а они ещё лежат в источнике: ведомый
        // должен отработать, чтобы отправить архив и удалить их.
        if (follower.encrypt && follower.deletePlain && plainLeft(follower)) return true
        // Шифрованный ведомый запускается после ведущего всегда: архив на назначении могли
        // удалить, а локальный индекс об этом не знает. Если архив на месте и не изменился,
        // ведомый сверит индекс и завершится «Нет изменений».
        if (follower.encrypt) return true
        return leaderOutcome.files != 0
    }

    /** Остались ли незашифрованные файлы в источнике ведомого (назначении ведущего). */
    private fun plainLeft(follower: Profile): Boolean {
        for (path in Links.sources(follower)) {
            val dir = java.io.File(path)
            if (dir.isDirectory && containsFile(dir)) return true
        }
        return false
    }

    private fun containsFile(dir: java.io.File): Boolean {
        val list = dir.listFiles() ?: return false
        for (f in list) {
            if (f.isDirectory) {
                if (containsFile(f)) return true
            } else if (f.isFile) return true
        }
        return false
    }
}
