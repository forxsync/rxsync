package org.rxsync.ui

/**
 * Тексты строки статуса восстановления — без Android, чтобы их можно было
 * проверить юнит-тестом на JVM.
 */
object StatusText {

    /**
     * Первая строка статуса: значок хода, процент и, если есть, ход словами
     * («Файл 3 из 10») через разделитель « · ».
     */
    fun head(mark: String, percent: Int, progressText: String): String =
        if (progressText.isEmpty()) "$mark  $percent%"
        else "$mark  $percent% · $progressText"

    /**
     * Полный текст статуса: первая строка [head], а если имя файла не пустое —
     * вторая строка с уже подогнанным по ширине именем [fittedName].
     */
    fun full(head: String, name: String, fittedName: String): String =
        if (name.isEmpty()) head else head + "\n" + fittedName
}
