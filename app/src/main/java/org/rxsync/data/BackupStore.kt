package org.rxsync.data

/**
 * Хранилища, которые читает и меняет резервная копия: настройки, профили, секреты,
 * доверенные ключи серверов и ключи SSH. Логика экспорта и импорта ([Backup]) работает
 * только через этот интерфейс: на устройстве его реализует [AndroidBackupStore],
 * в тестах — подделка в памяти.
 */
interface BackupStore {

    /** Вид секрета профиля. */
    enum class Secret {
        RSYNC, FTP, SSH, RSYNC_SSH, ENC
    }

    // Настройки приложения
    fun settings(): Backup.Settings
    fun saveSettings(s: Backup.Settings)

    // Профили
    fun newProfileId(): String
    fun profiles(): List<Profile>
    fun replaceProfiles(list: List<Profile>)
    fun addProfiles(list: List<Profile>)
    fun sanitizeLinks()

    // Секреты профиля
    fun secret(profileId: String, kind: Secret): CharArray
    fun setSecret(profileId: String, kind: Secret, value: CharArray)
    fun encKey(profileId: String): ByteArray
    fun setEncKey(profileId: String, key: ByteArray)

    /** Удаляет секреты профиля и его рабочие файлы (при импорте с заменой всех профилей). */
    fun removeProfileData(profileId: String)

    // Парольные фразы ключей SSH
    fun keyPassphrase(keyId: String): CharArray
    fun setKeyPassphrase(keyId: String, value: CharArray)

    // Доверенные ключи серверов
    fun knownHosts(): List<SshKnownHosts.Entry>
    fun replaceKnownHosts(list: List<SshKnownHosts.Entry>)
    fun mergeKnownHosts(list: List<SshKnownHosts.Entry>)

    // Ключи SSH
    fun sshKeys(): List<SshKey>
    fun sshKey(id: String): SshKey?
    fun findSshKey(fingerprint: String): SshKey?
    fun saveSshKey(key: SshKey)

    /** Приватный ключ в открытом виде; null — не расшифровался. */
    fun privateKeyPem(key: SshKey): String?

    /** Зашифровать приватный ключ локальным ключом устройства для хранения. */
    fun sealPrivateKey(pem: String, keyId: String): String
}
