package org.rxsync.ops

/**
 * Счёт и сообщения одного задания файловых операций: сделанные и пропущенные объекты,
 * сбои, вопрос о существующем объекте назначения (с ответом «для всех») и строка хода
 * (имя файла, байты, скорость).
 */
internal class OpsReport(private val events: OpsEvents) {

    val failures = ArrayList<OpsFailure>()
    var done = 0
    var skipped = 0

    /** Задание остановлено: сделано не всё, что намечалось. */
    var stopped = false

    /** Ответ «для всех» на вопрос об объекте назначения; null — ещё не было. */
    private var all: OpsChoice? = null

    private var doneBytes = 0L
    private var totalBytes = 0L
    private var started = 0L
    private var reported = 0L

    /** Начало задания; [total] — оценка объёма копирования (0 — неизвестна). */
    fun begin(total: Long) {
        failures.clear()
        done = 0
        skipped = 0
        stopped = false
        all = null
        doneBytes = 0L
        totalBytes = total
        started = System.nanoTime()
        reported = started
    }

    fun summary(): OpsSummary = OpsSummary(done, skipped, failures.toList(), stopped)

    /** Байты переданы: накопление для строки хода. */
    fun addBytes(n: Int) {
        doneBytes += n
    }

    /** Строка состояния не чаще раза в [REPORT_NS]: имя файла, байты и скорость. */
    fun report(name: String) {
        val now = System.nanoTime()
        if (now - reported < REPORT_NS) return
        reported = now
        val sec = (now - started) / 1_000_000_000.0
        val speed = if (sec > 0.2) (doneBytes / sec).toLong() else 0L
        events.progress(OpsProgress(name, doneBytes, totalBytes, speed))
    }

    /** Простое сообщение о текущем объекте (удаление, переименование). */
    fun note(name: String) {
        events.progress(OpsProgress(name, 0L, 0L, 0L))
    }

    /**
     * Ответ на существующий объект назначения. Ответ «для всех» запоминается на задание;
     * «слить для всех» для файлов и разных видов означает «заменить». [allowMerge] — можно
     * ли предлагать слияние папок (при переименовании — нельзя).
     */
    fun ask(dest: String, sourceDir: Boolean, destDir: Boolean, allowMerge: Boolean = true): OpsChoice {
        val memo = all
        val c = memo ?: events.conflict(dest, sourceDir, destDir, allowMerge)
        if (memo == null && (c == OpsChoice.REPLACE_ALL || c == OpsChoice.MERGE_ALL || c == OpsChoice.SKIP_ALL)) {
            all = c
        }
        return when (c) {
            OpsChoice.REPLACE_ALL, OpsChoice.MERGE_ALL ->
                if (c == OpsChoice.MERGE_ALL && sourceDir && destDir && allowMerge) OpsChoice.MERGE
                else OpsChoice.REPLACE
            OpsChoice.SKIP_ALL -> OpsChoice.SKIP
            else -> c
        }
    }

    fun fail(path: String, e: Exception) {
        val text = (e.message ?: "").trim().ifEmpty { e.javaClass.simpleName }
        failures.add(OpsFailure(path, text))
    }

    fun fail(path: String, text: String) {
        failures.add(OpsFailure(path, text))
    }

    companion object {
        private const val REPORT_NS = 150_000_000L
    }
}
