package org.rxsync.util

/**
 * Чистые правила доступа к общей памяти устройства: нужен ли системный запрос
 * «Доступ ко всем файлам», как получить корень общей памяти из пути своей папки
 * приложения и с какой папки начинать обзор. Без Android — проверяются юнит-тестом
 * на JVM.
 */
object StorageRules {

    /** Версия Android, с которой нужен «Доступ ко всем файлам» (Android 11). */
    const val ALL_FILES_SDK = 30

    /** Нужно ли системное разрешение «Доступ ко всем файлам». */
    fun needsAllFiles(sdk: Int): Boolean = sdk >= ALL_FILES_SDK

    /**
     * Корень общей памяти из пути своей папки приложения (…/Android/data/<пакет>/files);
     * пустая строка, если путь не такой.
     */
    fun publicRoot(ownPath: String?): String {
        if (ownPath == null) return ""
        val i = ownPath.indexOf("/Android/data/")
        return if (i > 0) ownPath.substring(0, i) else ""
    }

    /** Верхняя папка обзора: корень общей памяти при доступе, иначе своя папка приложения. */
    fun topDir(root: String, hasAccess: Boolean, appDir: String): String =
        if (root.isNotEmpty() && hasAccess) root else appDir
}
