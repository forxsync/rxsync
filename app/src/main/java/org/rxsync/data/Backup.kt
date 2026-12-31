package org.rxsync.data

import org.rxsync.crypto.KeystoreSecret

/** Ошибка формата резервной копии. Текст показывается пользователю как есть. */
class BackupFormatException(message: String) : Exception(message)

/** Резервная копия настроек приложения и профилей (JSON, версия 2; версия 1 читается). */
object Backup {
    const val FORMAT = "rxsync-backup"
    const val VERSION = 2
    const val EXT_ENCRYPTED = "rxsb"
    const val EXT_PLAIN = "json"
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

    /** Профиль из копии вместе с паролями. */
    class Imported(
        val profile: Profile,
        val rsyncPassword: CharArray,
        val ftpPassword: CharArray,
        val sshPassword: CharArray,
        val rsyncSshPassword: CharArray,
        val encPassword: CharArray,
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
        val hasPasswords: Boolean
            get() = profiles.any {
                it.rsyncPassword.isNotEmpty() || it.ftpPassword.isNotEmpty() ||
                    it.sshPassword.isNotEmpty() || it.rsyncSshPassword.isNotEmpty() ||
                    it.encPassword.isNotEmpty() || it.encKey.isNotEmpty()
            } ||
                sshKeys.any { it.passphrase.isNotEmpty() }

        /** Затирает пароли, парольные фразы и ключи копии в памяти. Вызывается, когда копия больше
         * не нужна: после применения ([Backup.apply]) или при отказе от импорта. */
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

    fun build(store: BackupStore, includePasswords: Boolean, includeKeys: Boolean, allKeys: Boolean): String =
        BackupFormat.build(store, includePasswords, includeKeys, allKeys)

    /** Разбирает и проверяет JSON резервной копии. Бросает BackupFormatException. */
    fun parse(text: String): Data = BackupFormat.parse(text)

    /** Применяет копию: [replaceProfiles] — заменить профили (иначе добавить, совпадающий
     * становится копией с новым id и деактивирован), [replaceSettings] — заменить настройки. */
    fun apply(store: BackupStore, data: Data, replaceProfiles: Boolean, replaceSettings: Boolean): ApplyResult {
        try {
            return BackupApply.apply(store, data, replaceProfiles, replaceSettings)
        } finally {
            data.wipeSecrets()
        }
    }
}
