package org.rxsync.data

import org.json.JSONArray
import org.json.JSONObject
import org.rxsync.crypto.KeystoreSecret

/**
 * Сборка и разбор JSON резервной копии (формат описан в [Backup]).
 * Секреты (пароли, ключ данных, парольные фразы) в JSON попадают только по запросу
 * и только внутрь зашифрованного файла; при разборе они сразу переносятся в массивы
 * символов и удаляются из объектов JSON.
 */
internal object BackupFormat {

    private val RUNTIME_KEYS = arrayOf(
        "lastStatus", "lastRun", "lastOk", "lastStopped", "lastOkRun",
        "lastFiles", "lastDeleted", "lastBytes",
        "lastOkDest", "plainWarn", "plainDeleted"
    )

    /** Собирает JSON резервной копии текущих настроек и профилей. */
    fun build(store: BackupStore, includePasswords: Boolean, includeKeys: Boolean, allKeys: Boolean): String {
        val root = JSONObject()
        root.put("format", Backup.FORMAT)
        root.put("version", Backup.VERSION)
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
            if (includePasswords) putProfileSecrets(o, p, store)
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

        if (includeKeys) root.put("sshKeys", buildKeys(profiles, store, includePasswords, allKeys))
        return root.toString(2)
    }

    /** Пароли профиля в объект JSON: по запросу, с затиранием массивов после записи. */
    private fun putProfileSecrets(o: JSONObject, p: Profile, store: BackupStore) {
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

    /** Ключи SSH в объект JSON: все или только используемые профилями. */
    private fun buildKeys(
        profiles: List<Profile>,
        store: BackupStore,
        includePasswords: Boolean,
        allKeys: Boolean
    ): JSONArray {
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
            val pem = store.privateKeyPem(k) ?: continue
            val o = JSONObject()
            o.put("id", k.id)
            o.put("name", k.name)
            o.put("type", k.type)
            o.put("publicKey", k.publicKey)
            o.put("fingerprint", k.fingerprint)
            o.put("createdAt", k.createdAt)
            o.put("privateKey", pem)
            if (includePasswords) putSecret(o, "passphrase", store.keyPassphrase(k.id))
            keysArr.put(o)
        }
        return keysArr
    }

    private fun putSecret(o: JSONObject, key: String, chars: CharArray) {
        try {
            if (chars.isNotEmpty()) o.put(key, String(chars))
        } finally {
            KeystoreSecret.wipe(chars)
        }
    }

    /** Разбирает и проверяет JSON резервной копии. Бросает BackupFormatException. */
    fun parse(text: String): Backup.Data {
        val root = try {
            JSONObject(text)
        } catch (e: Exception) {
            throw BackupFormatException(Backup.NOT_BACKUP)
        }
        if (root.optString("format") != Backup.FORMAT) throw BackupFormatException(Backup.NOT_BACKUP)
        val version = root.optInt("version", -1)
        if (version > Backup.VERSION) {
            throw BackupFormatException(
                org.rxsync.ui.Str.get(org.rxsync.app.R.string.backup_newer, version)
            )
        }
        if (version < 1) throw BackupFormatException(Backup.NOT_BACKUP)
        val arr = root.optJSONArray("profiles") ?: throw BackupFormatException(Backup.NOT_BACKUP)

        return Backup.Data(
            settings = parseSettings(root.optJSONObject("settings")),
            profiles = parseProfiles(arr),
            knownHosts = parseHosts(root.optJSONArray("knownHosts")),
            sshKeys = parseKeys(root.optJSONArray("sshKeys"))
        )
    }

    private fun parseSettings(s: JSONObject?): Backup.Settings = Backup.Settings(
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

    private fun parseProfiles(arr: JSONArray): List<Backup.Imported> {
        val list = ArrayList<Backup.Imported>(arr.length())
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
                Backup.Imported(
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
        return list
    }

    private fun parseHosts(hostsArr: JSONArray?): List<SshKnownHosts.Entry> {
        val hosts = ArrayList<SshKnownHosts.Entry>()
        if (hostsArr == null) return hosts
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
        return hosts
    }

    private fun parseKeys(keysArr: JSONArray?): List<Backup.ImportedKey> {
        val keys = ArrayList<Backup.ImportedKey>()
        if (keysArr == null) return keys
        for (i in 0 until keysArr.length()) {
            val o = keysArr.optJSONObject(i) ?: continue
            val pem = o.optString("privateKey", "")
            if (pem.isEmpty()) continue
            keys.add(
                Backup.ImportedKey(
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
        return keys
    }

    /**
     * Достаёт секрет из объекта JSON и удаляет его оттуда. org.json отдаёт только String,
     * поэтому строка живёт до сборки мусора; дальше секрет хранится в CharArray, который
     * можно затереть ([Backup.Data.wipeSecrets]).
     */
    private fun optSecret(o: JSONObject, key: String): CharArray {
        if (!o.has(key) || o.isNull(key)) return CharArray(0)
        val s = o.optString(key, "")
        o.remove(key)
        return s.toCharArray()
    }
}
