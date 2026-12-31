package org.rxsync.sync

import org.rxsync.data.Profile
import org.rxsync.data.ProfileStore

/** Итог одного запуска синхронизации. */
data class SyncOutcome(
    val ok: Boolean,
    val message: String,
    val files: Int = -1,
    val deleted: Int = 0,
    val bytes: Long = 0,
    val stopped: Boolean = false,
    val plainWarn: Boolean? = null
)

/** Записывает итог запуска в профиль (общее для обычного запуска из приложения и расписания). */
fun Profile.applyOutcome(outcome: SyncOutcome) {
    val now = System.currentTimeMillis()
    lastRun = now
    lastOk = outcome.ok
    lastStopped = outcome.stopped
    if (outcome.ok) {
        lastOkRun = now
        if (linkLeaderId.isNotEmpty()) lastOkDest = LinkedRun.key(this)
    }
    lastFiles = outcome.files
    lastDeleted = outcome.deleted
    lastBytes = outcome.bytes
    lastStatus = outcome.message
    // Предупреждение о незашифрованных данных: шифрованный запуск сам сообщает, остались ли
    // открытые файлы; обычный запуск его снимает, если профиль не шифрует с удалением.
    val warn = outcome.plainWarn
    if (warn != null) plainWarn = warn
    else if (!encrypt || !deletePlain) plainWarn = false
}

fun recordOutcome(profileId: String, outcome: SyncOutcome) {
    ProfileStore.update(profileId) { it.applyOutcome(outcome) }
}
