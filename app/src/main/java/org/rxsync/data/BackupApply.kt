package org.rxsync.data

import org.rxsync.crypto.KeystoreSecret

/**
 * Применение разобранной резервной копии ([Backup.Data]) к приложению: настройки,
 * ключи SSH, доверенные ключи серверов и профили с паролями. Пароли копии затирает
 * [Backup.apply] после вызова — и при успехе, и при ошибке.
 */
internal object BackupApply {

    fun apply(
        store: BackupStore,
        data: Backup.Data,
        replaceProfiles: Boolean,
        replaceSettings: Boolean
    ): Backup.ApplyResult {
        if (replaceSettings) store.saveSettings(data.settings)

        val keyMap = importKeys(store, data.sshKeys)

        // Доверенные ключи серверов.
        if (replaceProfiles) {
            store.replaceKnownHosts(data.knownHosts)
        } else {
            store.mergeKnownHosts(data.knownHosts)
        }

        // id профиля из копии → id в хранилище: по этой карте чинятся связи пары.
        val idMap = HashMap<String, String>()
        // Профили, чей пароль не удалось сохранить (профиль импортирован, но без пароля).
        val passFailed = ArrayList<String>()

        if (replaceProfiles) {
            val result = ArrayList<Profile>(data.profiles.size)
            val usedIds = HashSet<String>()
            for (item in data.profiles) {
                var p = remapProfileKeys(item.profile, keyMap)
                val oldId = p.id
                if (p.id.isBlank() || !usedIds.add(p.id)) {
                    val nid = store.newProfileId()
                    usedIds.add(nid)
                    p = p.copy(id = nid)
                }
                if (oldId.isNotEmpty() && oldId != p.id) idMap[oldId] = p.id
                result.add(p)
            }
            val linked = relink(result, idMap)
            applyAllPasswords(store, linked, data.profiles, passFailed)
            // Старые пароли и рабочие файлы убираем только после того, как новые сохранены.
            // Профили с теми же id (обычный случай «Заменить все») не трогаем — иначе стёрли
            // бы только что записанные пароли.
            val newIds = linked.map { it.id }.toHashSet()
            for (old in store.profiles()) {
                if (newIds.contains(old.id)) continue
                store.removeProfileData(old.id)
            }
            store.replaceProfiles(linked)
            store.sanitizeLinks()
            return Backup.ApplyResult(linked.size, passFailed)
        }

        val existing = store.profiles()
        val usedIds = existing.map { it.id }.toHashSet()
        val usedNames = existing.map { it.name }.toHashSet()
        val result = ArrayList<Profile>(data.profiles.size)
        for (item in data.profiles) {
            var p = remapProfileKeys(item.profile, keyMap)
            val oldId = p.id
            val collision = p.id.isBlank() || usedIds.contains(p.id) || usedNames.contains(p.name)
            if (collision) {
                val nid = store.newProfileId()
                p = p.copy(
                    id = nid,
                    name = uniqueName(p.name.ifBlank { org.rxsync.ui.Str.get(org.rxsync.app.R.string.main_profile_base) }, usedNames),
                    active = false
                )
            }
            usedIds.add(p.id)
            usedNames.add(p.name)
            if (oldId.isNotEmpty() && oldId != p.id) idMap[oldId] = p.id
            result.add(p)
        }
        val linked = relink(result, idMap)
        applyAllPasswords(store, linked, data.profiles, passFailed)
        store.addProfiles(linked)
        store.sanitizeLinks()
        return Backup.ApplyResult(linked.size, passFailed)
    }

    /**
     * Ключи SSH: добавляем в локальное хранилище (с перешифровкой под этот Android Keystore).
     * id с другим отпечатком заменяем на новый; профили переводим на новый id.
     */
    private fun importKeys(store: BackupStore, keys: List<Backup.ImportedKey>): Map<String, String> {
        val keyMap = HashMap<String, String>()
        for (k in keys) {
            try {
                val hasPass = k.passphrase.isNotEmpty()
                val kp = SshKeys.parse(k.privatePem, if (hasPass) k.passphrase else null)
                val fp = SshKeys.fingerprint(kp.public)
                val existing = store.findSshKey(fp)
                if (existing != null) {
                    if (k.id.isNotEmpty()) keyMap[k.id] = existing.id
                    if (hasPass) store.setKeyPassphrase(existing.id, k.passphrase)
                    continue
                }
                var newId = k.id
                if (newId.isEmpty() || store.sshKey(newId) != null) {
                    newId = java.util.UUID.randomUUID().toString()
                }
                if (k.id.isNotEmpty()) keyMap[k.id] = newId
                val sealed = store.sealPrivateKey(k.privatePem, newId)
                if (hasPass) store.setKeyPassphrase(newId, k.passphrase)
                store.saveSshKey(
                    SshKey(
                        id = newId,
                        name = k.name.ifBlank { org.rxsync.ui.Str.get(org.rxsync.app.R.string.key_default_name) },
                        type = k.type.ifEmpty { SshKeys.publicLine(kp.public).substringBefore(' ') },
                        publicKey = k.publicKey.ifEmpty { SshKeys.publicLine(kp.public) },
                        fingerprint = fp,
                        createdAt = if (k.createdAt > 0) k.createdAt else System.currentTimeMillis(),
                        sealedPrivate = sealed
                    )
                )
            } catch (e: Exception) {
                // Повреждённый ключ пропускаем: профиль покажет «ключ не найден».
            } finally {
                KeystoreSecret.wipe(k.passphrase)
            }
        }
        return keyMap
    }

    /** Пароли импортированных профилей; несохранённые отмечаются именем профиля. */
    private fun applyAllPasswords(
        store: BackupStore,
        linked: List<Profile>,
        items: List<Backup.Imported>,
        passFailed: MutableList<String>
    ) {
        for ((i, p) in linked.withIndex()) {
            try {
                applyPasswords(store, p.id, items[i])
            } catch (e: Exception) {
                passFailed.add(p.name.ifBlank { org.rxsync.ui.Str.get(org.rxsync.app.R.string.main_profile_base) })
            }
        }
    }

    /** Имя для копии: «X Дубль», «X Дубль 2», … — первое свободное. */
    private fun uniqueName(base: String, used: Set<String>): String {
        val dup = org.rxsync.ui.Str.get(org.rxsync.app.R.string.backup_dup)
        var name = "$base $dup"
        var n = 2
        while (used.contains(name)) {
            name = "$base $dup $n"
            n++
        }
        return name
    }

    /**
     * Ведомый из той же копии должен идти за своим ведущим: если ведущему при импорте
     * сменили id, ссылка ведомого переводится на новый id (раньше она оставалась на
     * старом id — пара молча распадалась или привязывалась к чужому профилю).
     */
    private fun relink(list: List<Profile>, idMap: Map<String, String>): List<Profile> {
        if (idMap.isEmpty()) return list
        return list.map { p ->
            val newLeader = idMap[p.linkLeaderId]
            if (newLeader != null && newLeader != p.linkLeaderId) p.copy(linkLeaderId = newLeader) else p
        }
    }

    /** Ключи SSH профиля и его настроек других экранов — на id, под которыми они лежат на устройстве. */
    private fun remapProfileKeys(p: Profile, keyMap: Map<String, String>): Profile {
        var out = p
        if (out.sshKeyId.isNotEmpty() && keyMap.containsKey(out.sshKeyId)) {
            out = out.copy(sshKeyId = keyMap[out.sshKeyId]!!)
        }
        if (out.rsyncSshKeyId.isNotEmpty() && keyMap.containsKey(out.rsyncSshKeyId)) {
            out = out.copy(rsyncSshKeyId = keyMap[out.rsyncSshKeyId]!!)
        }
        return remapSlotKeys(out, keyMap)
    }

    /** Переносит сопоставление импортированных ключей на слоты других направлений и сетей. */
    private fun remapSlotKeys(p: Profile, keyMap: Map<String, String>): Profile {
        if (p.slots.isEmpty() || keyMap.isEmpty()) return p
        var changed = false
        val out = LinkedHashMap<String, ProfileSlot>()
        for ((k, s) in p.slots) {
            val sshId = keyMap[s.sshKeyId]
            val rsshId = keyMap[s.rsyncSshKeyId]
            if (sshId != null || rsshId != null) {
                changed = true
                out[k] = s.copy(
                    sshKeyId = sshId ?: s.sshKeyId,
                    rsyncSshKeyId = rsshId ?: s.rsyncSshKeyId
                )
            } else {
                out[k] = s
            }
        }
        return if (changed) p.copy(slots = out) else p
    }

    private fun applyPasswords(store: BackupStore, profileId: String, item: Backup.Imported) {
        setSecret(store, profileId, item.rsyncPassword, BackupStore.Secret.RSYNC)
        setSecret(store, profileId, item.ftpPassword, BackupStore.Secret.FTP)
        setSecret(store, profileId, item.sshPassword, BackupStore.Secret.SSH)
        setSecret(store, profileId, item.rsyncSshPassword, BackupStore.Secret.RSYNC_SSH)
        // Пароль шифрования архива короче 8 знаков не сохраняем; ключ данных без
        // действительного пароля тоже не сохраняем — иначе профиль «шифрует» без пароля
        // и каждый запуск падает с «Не задан пароль шифрования».
        val encPassOk = item.encPassword.size >= 8
        if (encPassOk) {
            setSecret(store, profileId, item.encPassword, BackupStore.Secret.ENC)
        }
        if (encPassOk && item.encKey.isNotEmpty()) {
            // Ключ в Base64 — переводим в байты без промежуточной строки.
            val raw = ByteArray(item.encKey.size) { item.encKey[it].code.toByte() }
            try {
                val key = java.util.Base64.getDecoder().decode(raw)
                if (key.size == 32) store.setEncKey(profileId, key)
                org.rxsync.crypto.TransitCrypto.wipe(key)
            } catch (e: Exception) {
                Diag.warn("Backup", e)
            } finally {
                org.rxsync.crypto.TransitCrypto.wipe(raw)
            }
        }
    }

    private fun setSecret(store: BackupStore, profileId: String, value: CharArray, kind: BackupStore.Secret) {
        if (value.isEmpty()) return
        store.setSecret(profileId, kind, value)
    }
}
