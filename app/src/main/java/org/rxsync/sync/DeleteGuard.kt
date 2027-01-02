package org.rxsync.sync

import org.rxsync.data.Profile

/** Предохранитель массового удаления: когда нужен пробный запуск и превышен ли порог. */
internal object DeleteGuard {

    const val DEFAULT_COUNT = 50

    /** Нужна ли проверка: профиль не шифрованный, с удалением лишних файлов, предохранитель включён. */
    fun needed(encrypt: Boolean, hasDelete: Boolean, enabled: Boolean): Boolean =
        !encrypt && hasDelete && enabled

    /** Есть ли в опциях удаление лишних файлов в назначении. */
    fun hasDelete(options: List<String>, optionsSet: Boolean): Boolean {
        val opts = if (optionsSet) options else Profile.DEFAULT_OPTIONS
        return opts.any {
            val t = it.trim()
            t == "--delete" || t.startsWith("--delete-")
        }
    }

    /** Удаляется больше [limit] файлов (порог 0 и меньше — не проверяется). */
    fun over(deleted: Int, limit: Int): Boolean = limit > 0 && deleted > limit
}
