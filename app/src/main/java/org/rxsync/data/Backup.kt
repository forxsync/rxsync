package org.rxsync.data

import org.rxsync.crypto.KeystoreSecret

/** Ошибка формата резервной копии. Текст показывается пользователю как есть. */
class BackupFormatException(message: String) : Exception(message)

/**
 * Резервная копия настроек приложения и профилей.
 *
 * Внутри — JSON: {"format":"rxsync-backup","version":2,"settings":{...},"profiles":[...],
 * "knownHosts":[...],"sshKeys":[...]}.
 * Версия 1 читается (без knownHosts и sshKeys). Версия 2 добавляет SSH-поля профилей,
 * доверенные ключи серверов и (по отдельной опции) приватные ключи SSH.
 * Пароли rsync/FTP/SSH и парольные фразы попадают в JSON только по запросу и только
 * внутрь зашифрованного файла. Итоги прошлых запусков (last*) в копию не входят.
 *
 * Сборка и разбор JSON — в [BackupFormat], применение копии — в [BackupApply].
 */
object Backup {
    const val FORMAT = "rxsync-backup"
    const val VERSION = 2
    const val EXT_ENCRYPTED = "rxsb"
    const val EXT_PLAIN = "json"
    /** Текст ошибки: не резервная копия или файл повреждён (строка ресурсов на языке приложения). */
    val NOT_BACKUP: String get() = org.rxsync.ui.Str.get(org.rxsync.app.R.string.backup_not_backup)

    /** Настройки приложения из копии. */
    data class Settings(
        val notificationsEnabled: Boolean,
        val notificationsSilent: Boolean,
        val showFiles: Boolean,
        val hideHidden: Boolean,
        val scheduleEnabled: Boolean = false,
        val scheduleRows: String = "",
        val wifiOnly: Boolean = false,
        val wifiSsidOnly: Boolean = false,
        val wifiSsids: String = ""
    )

    /**
     * Профиль из копии вместе с паролями. Пароли и ключ данных — массивы, а не строки:
     * после применения или отказа от импорта их затирает [Data.wipeSecrets]. Пустой
     * массив — пароля нет. Обычный класс, а не data: сравнивать массивы по ссылке
     * бессмысленно.
     */
    class Imported(
        val profile: Profile,
        val rsyncPassword: CharArray,
        val ftpPassword: CharArray,
        val sshPassword: CharArray,
        val rsyncSshPassword: CharArray,
        val encPassword: CharArray,
        /** Ключ данных шифрованного архива в Base64 (как в JSON) или пустой массив. */
        val encKey: CharArray
    )

    /** Ключ SSH из копии: приватный материал в открытом виде (только внутри зашифрованного файла). */
    class ImportedKey(
        val id: String,
        val name: String,
        val type: String,
        val publicKey: String,
        val fingerprint: String,
        val createdAt: Long,
        val privatePem: String,
        val passphrase: CharArray
    )

    data class Data(
        val settings: Settings,
        val profiles: List<Imported>,
        val knownHosts: List<SshKnownHosts.Entry>,
        val sshKeys: List<ImportedKey>
    ) {
        /** Есть ли в копии хоть один пароль. */
        val hasPasswords: Boolean
            get() = profiles.any {
                it.rsyncPassword.isNotEmpty() || it.ftpPassword.isNotEmpty() ||
                    it.sshPassword.isNotEmpty() || it.rsyncSshPassword.isNotEmpty() ||
                    it.encPassword.isNotEmpty() || it.encKey.isNotEmpty()
            } ||
                sshKeys.any { it.passphrase.isNotEmpty() }

        /**
         * Затирает пароли, парольные фразы и ключи копии в памяти. Вызывается, когда копия
         * больше не нужна: после применения ([Backup.apply]) или при отказе от импорта.
         */
        fun wipeSecrets() {
            for (p in profiles) {
                KeystoreSecret.wipe(p.rsyncPassword)
                KeystoreSecret.wipe(p.ftpPassword)
                KeystoreSecret.wipe(p.sshPassword)
                KeystoreSecret.wipe(p.rsyncSshPassword)
                KeystoreSecret.wipe(p.encPassword)
                KeystoreSecret.wipe(p.encKey)
            }
            for (k in sshKeys) KeystoreSecret.wipe(k.passphrase)
        }
    }

    /** Итог импорта: сколько профилей импортировано и у каких не удалось сохранить пароль. */
    data class ApplyResult(val profiles: Int, val passwordFailed: List<String>)

    /** Собирает JSON резервной копии текущих настроек и профилей. */
    fun build(store: BackupStore, includePasswords: Boolean, includeKeys: Boolean, allKeys: Boolean): String =
        BackupFormat.build(store, includePasswords, includeKeys, allKeys)

    /** Разбирает и проверяет JSON резервной копии. Бросает BackupFormatException. */
    fun parse(text: String): Data = BackupFormat.parse(text)

    /**
     * Применяет копию к приложению.
     * replaceProfiles — заменить все профили (иначе добавить к существующим);
     * replaceSettings — заменить настройки приложения (иначе оставить текущие).
     * При добавлении совпадающий по id или имени профиль становится копией:
     * новый id, имя с «Дубль» (или «Дубль 2», …), сразу деактивирован.
     * Связи «ведущий → связанный» из копии переводятся на новые id.
     * Пароли копии затираются в памяти после применения — и при успехе, и при ошибке.
     */
    fun apply(store: BackupStore, data: Data, replaceProfiles: Boolean, replaceSettings: Boolean): ApplyResult {
        try {
            return BackupApply.apply(store, data, replaceProfiles, replaceSettings)
        } finally {
            data.wipeSecrets()
        }
    }
}
