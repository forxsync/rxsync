package org.rxsync.ops

class OpsItem(val path: String, val name: String, val dir: Boolean, val size: Long)

enum class OpsChoice {
    REPLACE,

    REPLACE_ALL,

    MERGE,

    MERGE_ALL,

    SKIP,

    SKIP_ALL
}

/** Ход задания: имя текущего файла, передано байт из [total] (0 — объём неизвестен) и скорость в байтах в секунду. */
class OpsProgress(val name: String, val done: Long, val total: Long, val speed: Long)

class OpsFailure(val path: String, val message: String)

/** Итог задания: сколько объектов сделано и пропущено, где были сбои и было ли задание остановлено
 * (кнопка «Остановить» или конфликт без экрана). */
class OpsSummary(
    val done: Int,
    val skipped: Int,
    val failures: List<OpsFailure>,
    val stopped: Boolean = false
) {

    val complete: Boolean
        get() = done > 0 && failures.isEmpty() && skipped == 0 && !stopped
}

interface OpsEvents {

    fun conflict(dest: String, sourceDir: Boolean, destDir: Boolean, allowMerge: Boolean): OpsChoice

    fun progress(p: OpsProgress)
}
