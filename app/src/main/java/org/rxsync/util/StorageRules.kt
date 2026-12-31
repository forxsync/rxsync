package org.rxsync.util

/** Чистые правила доступа к общей памяти: нужен ли запрос, корень памяти, стартовая папка. */
object StorageRules {

    const val ALL_FILES_SDK = 30

    fun needsAllFiles(sdk: Int): Boolean = sdk >= ALL_FILES_SDK

    /** Корень общей памяти из пути своей папки приложения (…/Android/data/<пакет>/files); пустая
     * строка, если путь не такой. */
    fun publicRoot(ownPath: String?): String {
        if (ownPath == null) return ""
        val i = ownPath.indexOf("/Android/data/")
        return if (i > 0) ownPath.substring(0, i) else ""
    }

    /** Верхняя папка обзора: корень общей памяти при доступе, иначе своя папка приложения. */
    fun topDir(root: String, hasAccess: Boolean, appDir: String): String =
        if (root.isNotEmpty() && hasAccess) root else appDir
}
