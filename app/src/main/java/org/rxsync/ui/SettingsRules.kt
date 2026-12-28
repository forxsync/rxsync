package org.rxsync.ui

import org.rxsync.data.Backup
import org.rxsync.data.Direction

/**
 * Чистые правила экрана настроек: проверки перед экспортом, имя файла копии,
 * порядок предупреждений импорта, список профилей для общего расписания.
 * Без Android — проверяются юнит-тестом на JVM.
 */
object SettingsRules {

    /** Наименьшая длина пароля шифруемой копии настроек. */
    const val EXPORT_PASS_MIN = 8

    /** Что не так с паролем шифруемой копии (поля «Пароль» и «Повторите»). */
    enum class ExportError { PASS_SHORT, PASS_MISMATCH }

    /** Какой вопрос задать после проверок перед экспортом. */
    enum class ExportStep { NONE, PLAIN_WARN, KEYS_WARN }

    /**
     * Проверка пароля при шифруемом экспорте: короче [EXPORT_PASS_MIN] — ошибка,
     * повтор не совпал — ошибка. Без шифрования пароль не проверяется.
     */
    fun exportError(encrypt: Boolean, pw: String, pw2: String): ExportError? {
        if (!encrypt) return null
        if (pw.length < EXPORT_PASS_MIN) return ExportError.PASS_SHORT
        if (pw2 != pw) return ExportError.PASS_MISMATCH
        return null
    }

    /** Нужен ли выбор папки: папка экспорта ещё не выбрана. */
    fun needsDir(dir: String): Boolean = dir.isEmpty()

    /**
     * Какой вопрос задать перед вводом имени файла: для копии без шифрования —
     * предупреждение, что файл не зашифрован; для шифруемой с ключами SSH — что
     * ключи попадут в копию; иначе сразу имя файла.
     */
    fun exportStep(encrypt: Boolean, exportKeys: Boolean): ExportStep = when {
        !encrypt -> ExportStep.PLAIN_WARN
        exportKeys -> ExportStep.KEYS_WARN
        else -> ExportStep.NONE
    }

    /** Имя файла копии по умолчанию: rxsync-backup-<отметка времени>.<расширение>. */
    fun defaultExportName(encrypted: Boolean, stamp: String): String {
        val ext = if (encrypted) Backup.EXT_ENCRYPTED else Backup.EXT_PLAIN
        return "rxsync-backup-$stamp.$ext"
    }

    /**
     * Итоговое имя файла копии: пустое заменяется на [defaultName], к имени без
     * нужного расширения оно дописывается (если уже есть — не дублируется).
     */
    fun exportFileName(name: String, encrypted: Boolean, defaultName: String): String {
        var n = name.trim().ifEmpty { defaultName }
        val ext = "." + (if (encrypted) Backup.EXT_ENCRYPTED else Backup.EXT_PLAIN)
        if (!n.endsWith(ext)) n += ext
        return n
    }

    /** Предупреждения в окне импорта настроек; текст по коду берёт экран. */
    enum class ImportWarn { PLAIN, PLAIN_REPLACE, NO_PASS, REPLACE, TRUST }

    /**
     * Состав предупреждений окна импорта: копия без шифрования ([ImportWarn.PLAIN] или
     * [ImportWarn.PLAIN_REPLACE]); шифруемая с заменой профилей, но без паролей
     * ([ImportWarn.NO_PASS]); при замене профилей, когда профили уже есть, — что они будут
     * заменены ([ImportWarn.REPLACE]); всегда — что импортировать можно только копию
     * из надёжного источника ([ImportWarn.TRUST]).
     */
    fun importWarnings(
        encrypted: Boolean,
        replace: Boolean,
        hasPasswords: Boolean,
        profileCount: Int,
        haveProfiles: Boolean
    ): List<ImportWarn> {
        val parts = ArrayList<ImportWarn>(5)
        if (!encrypted) {
            parts.add(if (replace) ImportWarn.PLAIN_REPLACE else ImportWarn.PLAIN)
        } else if (replace && !hasPasswords && profileCount > 0) {
            parts.add(ImportWarn.NO_PASS)
        }
        if (replace && haveProfiles) parts.add(ImportWarn.REPLACE)
        parts.add(ImportWarn.TRUST)
        return parts
    }

    /** Имена профилей в кавычках через запятую; профиль без имени — [blank]. */
    fun profileNames(names: List<String>, blank: String): String =
        names.joinToString(", ") { "«" + it.ifBlank { blank } + "»" }

    /** На сервере ли назначение профиля: только при направлении «с устройства на сервер». */
    fun destOnServer(direction: String): Boolean = direction == Direction.TO_SERVER

    /**
     * На сервере ли источник профиля: только у «с сервера на устройство»; у связанного
     * профиля источник — назначение ведущего, оно всегда на устройстве.
     */
    fun sourceOnServer(direction: String, follower: Boolean): Boolean =
        !follower && direction == Direction.FROM_SERVER
}
