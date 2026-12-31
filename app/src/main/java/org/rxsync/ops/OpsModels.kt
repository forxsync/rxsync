package org.rxsync.ops

/** Объект задания: полный путь, имя и сведения из обзора. */
class OpsItem(val path: String, val name: String, val dir: Boolean, val size: Long)

/** Ответ на вопрос о существующем объекте назначения. */
enum class OpsChoice {
    /** Заменить объект назначения (папку — целиком). */
    REPLACE,

    /** Заменять все следующие объекты назначения без вопроса. */
    REPLACE_ALL,

    /** Слить содержимое папок. */
    MERGE,

    /** Сливать все следующие папки без вопроса. */
    MERGE_ALL,

    /** Пропустить объект. */
    SKIP,

    /** Пропускать все следующие объекты без вопроса. */
    SKIP_ALL
}

/**
 * Ход задания: имя текущего файла, передано байт из [total] (0 — объём неизвестен)
 * и скорость в байтах в секунду.
 */
class OpsProgress(val name: String, val done: Long, val total: Long, val speed: Long)

/** Сбой одного объекта: путь и текст ошибки. */
class OpsFailure(val path: String, val message: String)

/**
 * Итог задания: сколько объектов сделано и пропущено, где были сбои и было ли задание
 * остановлено (кнопка «Остановить» или конфликт без экрана).
 */
class OpsSummary(
    val done: Int,
    val skipped: Int,
    val failures: List<OpsFailure>,
    val stopped: Boolean = false
) {

    /**
     * Задание сделано полностью: хоть что-то сделано, сбоев и пропусков нет и задание не
     * остановлено. По этому признаку «Вырезать → Вставить» очищает буфер; при сбое,
     * пропуске или остановке он остаётся, чтобы перенос можно было повторить.
     */
    val complete: Boolean
        get() = done > 0 && failures.isEmpty() && skipped == 0 && !stopped
}

/** Вопросы и сообщения о ходе во время задания; вызываются из рабочего потока. */
interface OpsEvents {

    /**
     * Объект [dest] уже есть. [sourceDir] — копируется папка, [destDir] — существующий
     * объект назначения тоже папка; [allowMerge] — предлагать ли слияние (при
     * переименовании оно не предлагается). Слияние ([OpsChoice.MERGE]) возможно, только
     * когда оба — папки и слияние разрешено.
     */
    fun conflict(dest: String, sourceDir: Boolean, destDir: Boolean, allowMerge: Boolean): OpsChoice

    /** Ход задания; вызывается не чаще нескольких раз в секунду. */
    fun progress(p: OpsProgress)
}
