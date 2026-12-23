package org.rxsync.data

import android.content.Context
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
    const val NOT_BACKUP = "Файл не является резервной копией Rxsync или повреждён"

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

    /** Профиль из копии вместе с паролями (пустая строка — пароля нет). */
    data class Imported(
        val profile: Profile,
        val rsyncPassword: String,
        val ftpPassword: String,
        val sshPassword: String,
        val rsyncSshPassword: String,
        val encPassword: String = "",
        val encKey: String = ""
    )

    /** Ключ SSH из копии: приватный материал в открытом виде (только внутри зашифрованного файла). */
    data class ImportedKey(
        val id: String,
        val name: String,
        val type: String,
        val publicKey: String,
        val fingerprint: String,
        val createdAt: Long,
        val privatePem: String,
        val passphrase: String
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
    }

    /** Собирает JSON резервной копии текущих настроек и профилей. */
    fun build(context: Context, includePasswords: Boolean, includeKeys: Boolean, allKeys: Boolean): String {
        val root = JSONObject()
        root.put("format", FORMAT)
        root.put("version", VERSION)
        root.put("createdAt", System.currentTimeMillis())

        val s = JSONObject()
        s.put("notificationsEnabled", AppSettings.notificationsEnabled(context))
        s.put("notificationsSilent", AppSettings.notificationsSilent(context))
        s.put("showFiles", AppSettings.showFiles(context))
        s.put("hideHidden", AppSettings.hideHidden(context))
        s.put("scheduleEnabled", AppSettings.scheduleEnabled(context))
        s.put("scheduleRows", AppSettings.scheduleRows(context))
        s.put("wifiOnly", AppSettings.wifiOnly(context))
        s.put("wifiSsidOnly", AppSettings.wifiSsidOnly(context))
        s.put("wifiSsids", AppSettings.wifiSsids(context))
        root.put("settings", s)

        val profiles = ProfileStore.all()
        val arr = JSONArray()
        for (p in profiles) {
            val o = p.toJson()
            for (k in RUNTIME_KEYS) o.remove(k)
            if (includePasswords) {
                putSecret(context, o, "rsyncPassword", Secrets.rsyncPassword(context, p.id))
                putSecret(context, o, "ftpPassword", Secrets.ftpPassword(context, p.id))
                putSecret(context, o, "sshPassword", Secrets.sshPassword(context, p.id))
                putSecret(context, o, "rsyncSshPassword", Secrets.rsyncSshPassword(context, p.id))
                if (p.encrypt) {
                    putSecret(context, o, "encPassword", Secrets.encPassword(context, p.id))
                    val encKey = Secrets.encKey(context, p.id)
                    if (encKey.isNotEmpty()) {
                        val keyChars = android.util.Base64.encodeToString(encKey, android.util.Base64.NO_WRAP).toCharArray()
                        putSecret(context, o, "encKey", keyChars)
                    }
                    org.rxsync.crypto.TransitCrypto.wipe(encKey)
                }
            }
            arr.put(o)
        }
        root.put("profiles", arr)

        val hosts = JSONArray()
        for (e in SshKnownHosts.all(context)) {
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
            val keys = SshKeys.all(context).filter { allKeys || usedIds.contains(it.id) }
            val keysArr = JSONArray()
            for (k in keys) {
                val pem = SshKeys.privatePem(context, k)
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
                    putSecret(context, o, "passphrase", Secrets.keyPassphrase(context, k.id))
                }
                keysArr.put(o)
            }
            root.put("sshKeys", keysArr)
        }
        return root.toString(2)
    }

    private fun putSecret(context: Context, o: JSONObject, key: String, chars: CharArray) {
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
                "Файл создан более новой версией Rxsync (версия $version). Обновите приложение."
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
                    encKey = o.optString("encKey", "")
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
                        name = o.optString("name", "Ключ"),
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

    private fun optSecret(o: JSONObject, key: String): String =
        if (o.has(key) && !o.isNull(key)) o.optString(key, "") else ""

    /** Итог импорта: сколько профилей импортировано и у каких не удалось сохранить пароль. */
    data class ApplyResult(val profiles: Int, val passwordFailed: List<String>)

    /**
     * Применяет копию к приложению.
     * replaceProfiles — заменить все профили (иначе добавить к существующим);
     * replaceSettings — заменить настройки приложения (иначе оставить текущие).
     * При добавлении совпадающий по id или имени профиль становится копией:
     * новый id, имя с «Дубль» (или «Дубль 2», …), сразу деактивирован.
     * Связи «ведущий → связанный» из копии переводятся на новые id.
     */
    fun apply(context: Context, data: Data, replaceProfiles: Boolean, replaceSettings: Boolean): ApplyResult {
        if (replaceSettings) {
            AppSettings.setNotificationsEnabled(context, data.settings.notificationsEnabled)
            AppSettings.setNotificationsSilent(context, data.settings.notificationsSilent)
            AppSettings.setShowFiles(context, data.settings.showFiles)
            AppSettings.setHideHidden(context, data.settings.hideHidden)
            AppSettings.setScheduleEnabled(context, data.settings.scheduleEnabled)
            AppSettings.setScheduleRows(context, data.settings.scheduleRows)
            AppSettings.setWifiOnly(context, data.settings.wifiOnly)
            AppSettings.setWifiSsidOnly(context, data.settings.wifiSsidOnly)
            AppSettings.setWifiSsids(context, data.settings.wifiSsids)
        }

        // Ключи SSH: добавляем в локальное хранилище (с перешифровкой под этот Android Keystore).
        // id с другим отпечатком заменяем на новый; профили переводим на новый id.
        val keyMap = HashMap<String, String>()
        for (k in data.sshKeys) {
            try {
                val pass = if (k.passphrase.isEmpty()) null else k.passphrase.toCharArray()
                val kp = SshKeys.parse(k.privatePem, pass)
                if (pass != null) KeystoreSecret.wipe(pass)
                val fp = SshKeys.fingerprint(kp.public)
                val existing = SshKeys.findByFingerprint(context, fp)
                if (existing != null) {
                    if (k.id.isNotEmpty()) keyMap[k.id] = existing.id
                    if (k.passphrase.isNotEmpty()) {
                        val c = k.passphrase.toCharArray()
                        Secrets.setKeyPassphrase(context, existing.id, c)
                        KeystoreSecret.wipe(c)
                    }
                    continue
                }
                var newId = k.id
                if (newId.isEmpty() || SshKeys.get(context, newId) != null) {
                    newId = java.util.UUID.randomUUID().toString()
                }
                if (k.id.isNotEmpty()) keyMap[k.id] = newId
                val sealed = KeystoreSecret.seal(k.privatePem.toCharArray(), "sshkey:" + newId)
                if (k.passphrase.isNotEmpty()) {
                    val c = k.passphrase.toCharArray()
                    Secrets.setKeyPassphrase(context, newId, c)
                    KeystoreSecret.wipe(c)
                }
                SshKeys.save(
                    context,
                    SshKey(
                        id = newId,
                        name = k.name.ifBlank { "Ключ" },
                        type = k.type.ifEmpty { SshKeys.publicLine(kp.public).substringBefore(' ') },
                        publicKey = k.publicKey.ifEmpty { SshKeys.publicLine(kp.public) },
                        fingerprint = fp,
                        createdAt = if (k.createdAt > 0) k.createdAt else System.currentTimeMillis(),
                        sealedPrivate = sealed
                    )
                )
            } catch (e: Exception) {
                // Повреждённый ключ пропускаем: профиль покажет «ключ не найден».
            }
        }

        // Доверенные ключи серверов.
        if (replaceProfiles) {
            SshKnownHosts.replaceAll(context, data.knownHosts)
        } else {
            SshKnownHosts.mergeMissing(context, data.knownHosts)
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
                    val nid = ProfileStore.newId()
                    usedIds.add(nid)
                    p = p.copy(id = nid)
                }
                if (oldId.isNotEmpty() && oldId != p.id) idMap[oldId] = p.id
                result.add(p)
            }
            val linked = relink(result, idMap)
            for ((i, p) in linked.withIndex()) {
                try {
                    applyPasswords(context, p.id, data.profiles[i])
                } catch (e: Exception) {
                    passFailed.add(p.name.ifBlank { "Профиль" })
                }
            }
            // Старые пароли и рабочие файлы убираем только после того, как новые сохранены.
            // Профили с теми же id (обычный случай «Заменить все») не трогаем — иначе стёрли
            // бы только что записанные пароли.
            val newIds = linked.map { it.id }.toHashSet()
            for (old in ProfileStore.all()) {
                if (newIds.contains(old.id)) continue
                Secrets.remove(context, old.id)
                org.rxsync.sync.ProfileData.purge(context, old.id)
            }
            ProfileStore.replaceAll(linked)
            ProfileStore.sanitizeLinks()
            return ApplyResult(linked.size, passFailed)
        }

        val existing = ProfileStore.all()
        val usedIds = existing.map { it.id }.toHashSet()
        val usedNames = existing.map { it.name }.toHashSet()
        val result = ArrayList<Profile>(data.profiles.size)
        for (item in data.profiles) {
            var p = remapProfileKeys(item.profile, keyMap)
            val oldId = p.id
            val collision = p.id.isBlank() || usedIds.contains(p.id) || usedNames.contains(p.name)
            if (collision) {
                val nid = ProfileStore.newId()
                p = p.copy(
                    id = nid,
                    name = uniqueName(p.name.ifBlank { "Профиль" }, usedNames),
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
                applyPasswords(context, p.id, data.profiles[i])
            } catch (e: Exception) {
                passFailed.add(p.name.ifBlank { "Профиль" })
            }
        }
        ProfileStore.addAll(linked)
        ProfileStore.sanitizeLinks()
        return ApplyResult(linked.size, passFailed)
    }

    /** Имя для копии: «X Дубль», «X Дубль 2», … — первое свободное. */
    private fun uniqueName(base: String, used: Set<String>): String {
        val dup = org.rxsync.ui.Tr.t("Дубль")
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

    private fun applyPasswords(context: Context, profileId: String, item: Imported) {
        setSecret(context, profileId, item.rsyncPassword) { id, chars -> Secrets.setRsyncPassword(context, id, chars) }
        setSecret(context, profileId, item.ftpPassword) { id, chars -> Secrets.setFtpPassword(context, id, chars) }
        setSecret(context, profileId, item.sshPassword) { id, chars -> Secrets.setSshPassword(context, id, chars) }
        setSecret(context, profileId, item.rsyncSshPassword) { id, chars -> Secrets.setRsyncSshPassword(context, id, chars) }
        // Пароль шифрования архива короче 8 знаков не сохраняем; ключ данных без
        // действительного пароля тоже не сохраняем — иначе профиль «шифрует» без пароля
        // и каждый запуск падает с «Не задан пароль шифрования».
        val encPassOk = item.encPassword.length >= 8
        if (encPassOk) {
            setSecret(context, profileId, item.encPassword) { id, chars -> Secrets.setEncPassword(context, id, chars) }
        }
        if (encPassOk && item.encKey.isNotEmpty()) {
            try {
                val key = android.util.Base64.decode(item.encKey, android.util.Base64.NO_WRAP)
                if (key.size == 32) Secrets.setEncKey(context, profileId, key)
                org.rxsync.crypto.TransitCrypto.wipe(key)
            } catch (ignored: Exception) {
            }
        }
    }

    private fun setSecret(context: Context, profileId: String, value: String, setter: (String, CharArray) -> Unit) {
        if (value.isEmpty()) return
        val chars = value.toCharArray()
        try {
            setter(profileId, chars)
        } finally {
            KeystoreSecret.wipe(chars)
        }
    }
}
