package org.rxsync.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Резервная копия настроек: сборка, разбор и применение на хранилище в памяти. */
class BackupTest {

    /** Хранилище в памяти вместо Android-файлов и SharedPreferences. */
    private class FakeStore : BackupStore {
        var settings = Backup.Settings(
            notificationsEnabled = true,
            notificationsSilent = false,
            showFiles = true,
            hideHidden = true,
            scheduleEnabled = false,
            scheduleRows = "[]",
            wifiOnly = false,
            wifiSsidOnly = false,
            wifiSsids = ""
        )
        val profiles = ArrayList<Profile>()
        val secrets = HashMap<String, String>()          // "id/RSYNC" → пароль
        val encKeys = HashMap<String, ByteArray>()       // id → ключ данных
        val keyPass = HashMap<String, String>()
        var hosts = ArrayList<SshKnownHosts.Entry>()
        val keys = ArrayList<SshKey>()
        val sealed = HashMap<String, String>()
        val removed = ArrayList<String>()
        private var counter = 1

        private fun k(id: String, kind: BackupStore.Secret) = "$id/$kind"

        override fun settings() = settings
        override fun saveSettings(s: Backup.Settings) { settings = s }

        override fun newProfileId(): String = "new-${counter++}"
        override fun profiles(): List<Profile> = ArrayList(profiles)
        override fun replaceProfiles(list: List<Profile>) { profiles.clear(); profiles.addAll(list) }
        override fun addProfiles(list: List<Profile>) { profiles.addAll(list) }
        override fun sanitizeLinks() {
            val ids = profiles.map { it.id }.toHashSet()
            for (p in profiles) if (p.linkLeaderId.isNotEmpty() && !ids.contains(p.linkLeaderId)) p.linkLeaderId = ""
        }

        override fun secret(profileId: String, kind: BackupStore.Secret): CharArray =
            secrets[k(profileId, kind)]?.toCharArray() ?: CharArray(0)
        override fun setSecret(profileId: String, kind: BackupStore.Secret, value: CharArray) {
            if (value.isNotEmpty()) secrets[k(profileId, kind)] = String(value)
        }
        override fun encKey(profileId: String): ByteArray = encKeys[profileId]?.copyOf() ?: ByteArray(0)
        override fun setEncKey(profileId: String, key: ByteArray) { encKeys[profileId] = key.copyOf() }
        override fun removeProfileData(profileId: String) {
            removed.add(profileId)
            secrets.keys.removeAll { it.startsWith("$profileId/") }
            encKeys.remove(profileId)
        }

        override fun keyPassphrase(keyId: String): CharArray = keyPass[keyId]?.toCharArray() ?: CharArray(0)
        override fun setKeyPassphrase(keyId: String, value: CharArray) {
            if (value.isNotEmpty()) keyPass[keyId] = String(value)
        }

        override fun knownHosts(): List<SshKnownHosts.Entry> = ArrayList(hosts)
        override fun replaceKnownHosts(list: List<SshKnownHosts.Entry>) { hosts = ArrayList(list) }
        override fun mergeKnownHosts(list: List<SshKnownHosts.Entry>) {
            val have = hosts.map { it.host + ":" + it.port }.toHashSet()
            for (e in list) if (!have.contains(e.host + ":" + e.port)) hosts.add(e)
        }

        override fun sshKeys(): List<SshKey> = ArrayList(keys)
        override fun sshKey(id: String): SshKey? = keys.firstOrNull { it.id == id }
        override fun findSshKey(fingerprint: String): SshKey? = keys.firstOrNull { it.fingerprint == fingerprint }
        override fun saveSshKey(key: SshKey) { keys.add(key) }
        override fun privateKeyPem(key: SshKey): String? = sealed[key.id]
        override fun sealPrivateKey(pem: String, keyId: String): String = "sealed:" + keyId
    }

    private fun profile(id: String, name: String, encrypt: Boolean = false) =
        Profile(id = id, name = name, host = "nas.local", rsyncUser = "u", encrypt = encrypt)

    private fun newKey(): ByteArray = ByteArray(32) { (it * 3 + 1).toByte() }

    @Test
    fun exportThenImportKeepsSettingsProfilesAndSecrets() {
        val a = FakeStore()
        a.settings = a.settings.copy(notificationsSilent = true, wifiOnly = true, wifiSsids = "Home")
        val leader = a.profiles.let { it.add(profile("p1", "Работа", encrypt = true)); it[0] }
        val follower = profile("p2", "Работа — архив").apply { linkLeaderId = "p1" }
        a.profiles.add(follower)
        a.secrets["p1/RSYNC"] = "rsync-pass"
        a.secrets["p1/FTP"] = "ftp-pass"
        a.secrets["p1/SMB"] = "smb-pass"
        a.secrets["p1/ENC"] = "enc-password-123"
        val key = newKey()
        a.encKeys["p1"] = key
        a.hosts.add(SshKnownHosts.Entry("nas.local", 22, "ssh-ed25519", "SHA256:abc", 1000L))

        val json = Backup.build(a, includePasswords = true, includeKeys = false, allKeys = false)
        val data = Backup.parse(json)
        assertTrue(data.hasPasswords)

        val b = FakeStore()
        val res = Backup.apply(b, data, replaceProfiles = true, replaceSettings = true)
        assertEquals(2, res.profiles)
        assertTrue(res.passwordFailed.isEmpty())

        assertTrue(b.settings.wifiOnly)
        assertTrue(b.settings.notificationsSilent)
        assertEquals("Home", b.settings.wifiSsids)

        assertEquals(listOf("p1", "p2"), b.profiles.map { it.id })
        assertEquals("p1", b.profiles[1].linkLeaderId)
        assertEquals("rsync-pass", b.secrets["p1/RSYNC"])
        assertEquals("ftp-pass", b.secrets["p1/FTP"])
        assertEquals("smb-pass", b.secrets["p1/SMB"])
        assertEquals("enc-password-123", b.secrets["p1/ENC"])
        assertTrue(key.contentEquals(b.encKeys["p1"]!!))
        assertEquals(1, b.hosts.size)
        assertEquals("SHA256:abc", b.hosts[0].fingerprint)
        assertTrue(leader.encrypt)
    }

    @Test
    fun oldBackupWithoutSmbPasswordIsRead() {
        val json = """{
            "format": "rxsync-backup", "version": 2,
            "profiles": [{"id": "p1", "name": "SMB", "access": "smb", "ftpPassword": "ftp-pass"}]
        }"""
        val data = Backup.parse(json)
        assertEquals(1, data.profiles.size)
        assertTrue(data.profiles[0].smbPassword.isEmpty())
        assertEquals("ftp-pass", String(data.profiles[0].ftpPassword))
    }

    @Test
    fun applyWipesImportedPasswords() {
        val a = FakeStore()
        a.profiles.add(profile("p1", "Работа", encrypt = true))
        a.secrets["p1/RSYNC"] = "rsync-pass"
        a.secrets["p1/ENC"] = "enc-password-123"
        a.encKeys["p1"] = newKey()
        val data = Backup.parse(Backup.build(a, includePasswords = true, includeKeys = false, allKeys = false))

        val b = FakeStore()
        Backup.apply(b, data, replaceProfiles = true, replaceSettings = false)
        assertEquals("rsync-pass", b.secrets["p1/RSYNC"])
        assertEquals("enc-password-123", b.secrets["p1/ENC"])
        assertTrue("ключ данных должен сохраниться", b.encKeys["p1"]?.size == 32)

        val item = data.profiles[0]
        assertTrue("пароль rsync должен быть затёрт", item.rsyncPassword.all { it == '\u0000' })
        assertTrue("пароль шифрования должен быть затёрт", item.encPassword.all { it == '\u0000' })
        assertTrue("ключ данных должен быть затёрт", item.encKey.all { it == '\u0000' })
    }

    @Test
    fun exportWithoutPasswordsHasNoSecrets() {
        val a = FakeStore()
        a.profiles.add(profile("p1", "Работа", encrypt = true))
        a.secrets["p1/RSYNC"] = "rsync-pass"
        a.secrets["p1/ENC"] = "enc-password-123"
        a.encKeys["p1"] = newKey()

        val json = Backup.build(a, includePasswords = false, includeKeys = false, allKeys = false)
        val data = Backup.parse(json)
        assertFalse(data.hasPasswords)

        val b = FakeStore()
        Backup.apply(b, data, replaceProfiles = true, replaceSettings = false)
        assertEquals(1, b.profiles.size)
        assertTrue(b.secrets.isEmpty())
        assertTrue(b.encKeys.isEmpty())
    }

    @Test
    fun shortEncryptionPasswordDropsKeyToo() {
        val a = FakeStore()
        a.profiles.add(profile("p1", "Работа", encrypt = true))
        a.secrets["p1/ENC"] = "short"
        a.encKeys["p1"] = newKey()
        val data = Backup.parse(Backup.build(a, includePasswords = true, includeKeys = false, allKeys = false))

        val b = FakeStore()
        Backup.apply(b, data, replaceProfiles = true, replaceSettings = false)
        assertEquals(1, b.profiles.size)
        assertTrue("секреты не должны сохраняться", b.secrets.isEmpty())
        assertTrue("ключ данных без пароля не сохраняется", b.encKeys.isEmpty())
    }

    @Test
    fun applyAddMakesCopyOnNameCollision() {
        val b = FakeStore()
        b.profiles.add(profile("p1", "Работа"))
        val data = Backup.parse(
            Backup.build(FakeStore().apply { profiles.add(profile("p1", "Работа")) }, false, false, false)
        )
        val res = Backup.apply(b, data, replaceProfiles = false, replaceSettings = false)
        assertEquals(1, res.profiles)
        assertEquals(2, b.profiles.size)
        val copy = b.profiles.first { it.id != "p1" }
        assertTrue(copy.name.startsWith("Работа "))
        assertFalse(copy.active)
    }

    @Test
    fun replaceProfilesRemovesOldData() {
        val b = FakeStore()
        b.profiles.add(profile("old", "Старый"))
        b.secrets["old/RSYNC"] = "x"
        val data = Backup.parse(Backup.build(FakeStore().apply { profiles.add(profile("p1", "Новый")) }, false, false, false))

        Backup.apply(b, data, replaceProfiles = true, replaceSettings = false)
        assertEquals(listOf("old"), b.removed)
        assertEquals(listOf("p1"), b.profiles.map { it.id })
        assertTrue(b.secrets.keys.none { it.startsWith("old/") })
    }

    @Test
    fun versionOneFileWithoutSshSectionsIsRead() {
        val json = """{
            "format": "rxsync-backup", "version": 1,
            "settings": {"notificationsEnabled": false, "showFiles": false},
            "profiles": [{"id": "p1", "name": "Старый", "host": "h"}]
        }"""
        val data = Backup.parse(json)
        assertFalse(data.settings.notificationsEnabled)
        assertFalse(data.settings.showFiles)
        assertEquals(1, data.profiles.size)
        assertEquals("p1", data.profiles[0].profile.id)
        assertTrue(data.knownHosts.isEmpty())
        assertTrue(data.sshKeys.isEmpty())
    }

    @Test
    fun brokenAndForeignFilesAreRejected() {
        for (bad in listOf("", "не json", "{}", """{"format":"other","version":1,"profiles":[]}""")) {
            try {
                Backup.parse(bad)
                fail("Ожидалась BackupFormatException для: $bad")
            } catch (e: BackupFormatException) {
                // так и должно быть
            }
        }
        try {
            Backup.parse("""{"format":"rxsync-backup","version":99,"profiles":[]}""")
            fail("Версия из будущего должна отклоняться")
        } catch (e: BackupFormatException) {
            // Строка ресурсов берётся через контекст приложения: в юнит-тесте его нет,
            // поэтому текст пустой; на устройстве в нём есть номер версии.
            val m = e.message ?: ""
            assertTrue(m.isEmpty() || m.contains("99"))
        }
        try {
            Backup.parse("""{"format":"rxsync-backup","version":2}""")
            fail("Без списка профилей файл не копия")
        } catch (e: BackupFormatException) {
            // ok
        }
    }

    @Test
    fun runtimeFieldsAreNotExported() {
        val a = FakeStore()
        val p = profile("p1", "Работа")
        p.lastStatus = "ok"
        p.lastFiles = 5
        p.lastBytes = 100
        p.plainWarn = true
        a.profiles.add(p)
        val json = Backup.build(a, false, false, false)
        val o = JSONObject(json).getJSONArray("profiles").getJSONObject(0)
        assertFalse(o.has("lastStatus"))
        assertFalse(o.has("lastFiles"))
        assertFalse(o.has("lastBytes"))
        assertFalse(o.has("plainWarn"))
        assertNotNull(o.optString("host").takeIf { it.isNotEmpty() })
        assertNull(o.opt("lastStatus"))
    }
}
