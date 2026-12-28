package org.rxsync.data

import org.json.JSONArray
import org.json.JSONObject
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
 */
object Backup {
    const val FORMAT = "rxsync-backup"
    const val VERSION = 2
    const val EXT_ENCRYPTED = "rxsb"
    const val EXT_PLAIN = "json"
    /** Текст ошибки: не резервная копия или файл повреждён (строка ресурсов на языке приложения). */
    val NOT_BACKUP: String get() = org.rxsync.ui.Str.get(org.rxsync.app.R.string.backup_not_backup)

    private val RUNTIME_KEYS = arrayOf(
        "lastStatus", "lastRun", "lastOk", "lastStopped", "lastOkRun",
        "lastFiles", "lastDeleted", "lastBytes",
        "lastOkDest", "plainWarn", "plainDeleted"
    )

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

    /** Собирает JSON резервной копии текущих настроек и профилей. */
    fun build(store: BackupStore, includePasswords: Boolean, includeKeys: Boolean, allKeys: Boolean): String {
        val root = JSONObject()
        root.put("format", FORMAT)
        root.put("version", VERSION)
        root.put("createdAt", System.currentTimeMillis())

        val st = store.settings()
        val s = JSONObject()
        s.put("notificationsEnabled", st.notificationsEnabled)
        s.put("notificationsSilent", st.notificationsSilent)
        s.put("showFiles", st.showFiles)
        s.put("hideHidden", st.hideHidden)
        s.put("scheduleEnabled", st.scheduleEnabled)
        s.put("scheduleRows", st.scheduleRows)
        s.put("wifiOnly", st.wifiOnly)
        s.put("wifiSsidOnly", st.wifiSsidOnly)
        s.put("wifiSsids", st.wifiSsids)
        root.put("settings", s)

        val profiles = store.profiles()
        val arr = JSONArray()
        for (p in profiles) {
            val o = p.toJson()
            for (k in RUNTIME_KEYS) o.remove(k)
            if (includePasswords) {
                putSecret(o, "rsyncPassword", store.secret(p.id, BackupStore.Secret.RSYNC))
                putSecret(o, "ftpPassword", store.secret(p.id, BackupStore.Secret.FTP))
                putSecret(o, "sshPassword", store.secret(p.id, BackupStore.Secret.SSH))
                putSecret(o, "rsyncSshPassword", store.secret(p.id, BackupStore.Secret.RSYNC_SSH))
                if (p.encrypt) {
                    putSecret(o, "encPassword", store.secret(p.id, BackupStore.Secret.ENC))
                    val encKey = store.encKey(p.id)
                    if (encKey.isNotEmpty()) {
                        val keyChars = java.util.Base64.getEncoder().encodeToString(encKey).toCharArray()
                        putSecret(o, "encKey", keyChars)
                    }
                    org.rxsync.crypto.TransitCrypto.wipe(encKey)
                }
            }
            arr.put(o)
        }
        root.put("profiles", arr)

        val hosts = JSONArray()
        for (e in store.knownHosts()) {
            val o = JSONObject()
            o.put("host", e.host)
            o.put("port", e.port)
            o.put("type", e.type)
            o.put("fingerprint", e.fingerprint)
            o.put("addedAt", e.addedAt)
            hosts.put(o)
        }
        root.put("knownHosts", hosts)

        if (includeKeys) {
            val usedIds = HashSet<String>()
            for (p in profiles) {
                if (p.sshKeyId.isNotEmpty()) usedIds.add(p.sshKeyId)
                if (p.rsyncSshKeyId.isNotEmpty()) usedIds.add(p.rsyncSshKeyId)
                for (s in p.slots.values) {
                    if (s.sshKeyId.isNotEmpty()) usedIds.add(s.sshKeyId)
                    if (s.rsyncSshKeyId.isNotEmpty()) usedIds.add(s.rsyncSshKeyId)
                }
            }
            val keys = store.sshKeys().filter { allKeys || usedIds.contains(it.id) }
            val keysArr = JSONArray()
            for (k in keys) {
                val pem = store.privateKeyPem(k)
                if (pem == null) continue
                val o = JSONObject()
                o.put("id", k.id)
                o.put("name", k.name)
                o.put("type", k.type)
                o.put("publicKey", k.publicKey)
                o.put("fingerprint", k.fingerprint)
                o.put("createdAt", k.createdAt)
                o.put("privateKey", pem)
                if (includePasswords) {
                    putSecret(o, "passphrase", store.keyPassphrase(k.id))
                }
                keysArr.put(o)
            }
            root.put("sshKeys", keysArr)
        }
        return root.toString(2)
    }

    private fun putSecret(o: JSONObject, key: String, chars: CharArray) {
        try {
            if (chars.isNotEmpty()) o.put(key, String(chars))
        } finally {
            KeystoreSecret.wipe(chars)
        }
    }

    /** Разбирает и проверяет JSON резервной копии. Бросает BackupFormatException. */
    fun parse(text: String): Data {
        val root = try {
            JSONObject(text)
        } catch (e: Exception) {
            throw BackupFormatException(NOT_BACKUP)
        }
        if (root.optString("format") != FORMAT) throw BackupFormatException(NOT_BACKUP)
        val version = root.optInt("version", -1)
        if (version > VERSION) {
            throw BackupFormatException(
                org.rxsync.ui.Str.get(org.rxsync.app.R.string.backup_newer, version)
            )
        }
        if (version < 1) throw BackupFormatException(NOT_BACKUP)
        val arr = root.optJSONArray("profiles") ?: throw BackupFormatException(NOT_BACKUP)

        val s = root.optJSONObject("settings")
        val settings = Settings(
            notificationsEnabled = s?.optBoolean("notificationsEnabled", true) ?: true,
            notificationsSilent = s?.optBoolean("notificationsSilent", true) ?: true,
            showFiles = s?.optBoolean("showFiles", true) ?: true,
            hideHidden = s?.optBoolean("hideHidden", true) ?: true,
            scheduleEnabled = s?.optBoolean("scheduleEnabled", false) ?: false,
            scheduleRows = s?.optString("scheduleRows", "") ?: "",
            wifiOnly = s?.optBoolean("wifiOnly", false) ?: false,
            wifiSsidOnly = s?.optBoolean("wifiSsidOnly", false) ?: false,
            wifiSsids = s?.optString("wifiSsids", "") ?: ""
        )

        val list = ArrayList<Imported>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val p = Profile.fromJson(o)
            // Итоги прошлых запусков с другого устройства не переносим.
            p.lastStatus = ""
            p.lastRun = 0
            p.lastOk = false
            p.lastStopped = false
            p.lastOkRun = 0
            p.lastFiles = -1
            p.lastDeleted = 0
            p.lastBytes = -1
            p.lastOkDest = ""
            p.plainWarn = false
            p.plainDeleted = 0
            list.add(
                Imported(
                    profile = p,
                    rsyncPassword = optSecret(o, "rsyncPassword"),
                    ftpPassword = optSecret(o, "ftpPassword"),
                    sshPassword = optSecret(o, "sshPassword"),
                    rsyncSshPassword = optSecret(o, "rsyncSshPassword"),
                    encPassword = optSecret(o, "encPassword"),
                    encKey = optSecret(o, "encKey")
                )
            )
        }

        val hosts = ArrayList<SshKnownHosts.Entry>()
        val hostsArr = root.optJSONArray("knownHosts")
        if (hostsArr != null) {
            for (i in 0 until hostsArr.length()) {
                val o = hostsArr.optJSONObject(i) ?: continue
                val host = o.optString("host", "")
                if (host.isEmpty()) continue
                hosts.add(
                    SshKnownHosts.Entry(
                        host = host,
                        port = o.optInt("port", 22),
                        type = o.optString("type", ""),
                        fingerprint = o.optString("fingerprint", ""),
                        addedAt = o.optLong("addedAt", 0)
                    )
                )
            }
        }

        val keys = ArrayList<ImportedKey>()
        val keysArr = root.optJSONArray("sshKeys")
        if (keysArr != null) {
            for (i in 0 until keysArr.length()) {
                val o = keysArr.optJSONObject(i) ?: continue
                val pem = o.optString("privateKey", "")
                if (pem.isEmpty()) continue
                keys.add(
                    ImportedKey(
                        id = o.optString("id", ""),
                        name = o.optString("name", org.rxsync.ui.Str.get(org.rxsync.app.R.string.key_default_name)),
                        type = o.optString("type", ""),
                        publicKey = o.optString("publicKey", ""),
                        fingerprint = o.optString("fingerprint", ""),
                        createdAt = o.optLong("createdAt", 0),
                        privatePem = pem,
                        passphrase = optSecret(o, "passphrase")
                    )
                )
            }
        }

        return Data(settings, list, hosts, keys)
    }

    /**
     * Достаёт секрет из объекта JSON и удаляет его оттуда. org.json отдаёт только String,
     * поэтому строка живёт до сборки мусора; дальше секрет хранится в CharArray, который
     * можно затереть ([Data.wipeSecrets]).
     */
    private fun optSecret(o: JSONObject, key: String): CharArray {
        if (!o.has(key) || o.isNull(key)) return CharArray(0)
        val s = o.optString(key, "")
        o.remove(key)
        return s.toCharArray()
    }

    /** Итог импорта: сколько профилей импортировано и у каких не удалось сохранить пароль. */
    data class ApplyResult(val profiles: Int, val passwordFailed: List<String>)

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
            return applyInner(store, data, replaceProfiles, replaceSettings)
        } finally {
            data.wipeSecrets()
        }
    }

    private fun applyInner(store: BackupStore, data: Data, replaceProfiles: Boolean, replaceSettings: Boolean): ApplyResult {
        if (replaceSettings) store.saveSettings(data.settings)

        // Ключи SSH: добавляем в локальное хранилище (с перешифровкой под этот Android Keystore).
        // id с другим отпечатком заменяем на новый; профили переводим на новый id.
        val keyMap = HashMap<String, String>()
        for (k in data.sshKeys) {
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
            for ((i, p) in linked.withIndex()) {
                try {
                    applyPasswords(store, p.id, data.profiles[i])
                } catch (e: Exception) {
                    passFailed.add(p.name.ifBlank { org.rxsync.ui.Str.get(org.rxsync.app.R.string.main_profile_base) })
                }
            }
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
            return ApplyResult(linked.size, passFailed)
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
        for ((i, p) in linked.withIndex()) {
            try {
                applyPasswords(store, p.id, data.profiles[i])
            } catch (e: Exception) {
                passFailed.add(p.name.ifBlank { org.rxsync.ui.Str.get(org.rxsync.app.R.string.main_profile_base) })
            }
        }
        store.addProfiles(linked)
        store.sanitizeLinks()
        return ApplyResult(linked.size, passFailed)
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

    private fun applyPasswords(store: BackupStore, profileId: String, item: Imported) {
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
