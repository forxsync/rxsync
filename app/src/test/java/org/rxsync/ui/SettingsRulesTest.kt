package org.rxsync.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.rxsync.data.Direction

/** Правила экрана настроек: проверки экспорта, имя файла, предупреждения импорта. */
class SettingsRulesTest {

    @Test
    fun exportError_plain_never_checks_password() {
        assertNull(SettingsRules.exportError(encrypt = false, pw = "", pw2 = "другое"))
        assertNull(SettingsRules.exportError(encrypt = false, pw = "1", pw2 = ""))
    }

    @Test
    fun exportError_short_and_mismatch() {
        assertEquals(
            SettingsRules.ExportError.PASS_SHORT,
            SettingsRules.exportError(encrypt = true, pw = "1234567", pw2 = "1234567")
        )
        assertEquals(
            SettingsRules.ExportError.PASS_SHORT,
            SettingsRules.exportError(encrypt = true, pw = "", pw2 = "")
        )
        // Короткий и несовпадающий — сначала про длину.
        assertEquals(
            SettingsRules.ExportError.PASS_SHORT,
            SettingsRules.exportError(encrypt = true, pw = "123", pw2 = "456")
        )
        assertEquals(
            SettingsRules.ExportError.PASS_MISMATCH,
            SettingsRules.exportError(encrypt = true, pw = "12345678", pw2 = "12345679")
        )
        assertNull(SettingsRules.exportError(encrypt = true, pw = "12345678", pw2 = "12345678"))
    }

    @Test
    fun needsDir() {
        assertTrue(SettingsRules.needsDir(""))
        assertFalse(SettingsRules.needsDir("content://tree/primary%3ABackup"))
    }

    @Test
    fun exportStep_rules() {
        // Без шифрования — всегда предупреждение о незашифрованной копии.
        assertEquals(SettingsRules.ExportStep.PLAIN_WARN, SettingsRules.exportStep(encrypt = false, exportKeys = false))
        assertEquals(SettingsRules.ExportStep.PLAIN_WARN, SettingsRules.exportStep(encrypt = false, exportKeys = true))
        // С шифрованием и ключами SSH — предупреждение о ключах.
        assertEquals(SettingsRules.ExportStep.KEYS_WARN, SettingsRules.exportStep(encrypt = true, exportKeys = true))
        // С шифрованием без ключей — сразу имя файла.
        assertEquals(SettingsRules.ExportStep.NONE, SettingsRules.exportStep(encrypt = true, exportKeys = false))
    }

    @Test
    fun defaultExportName() {
        assertEquals("rxsync-backup-20261227-2317.rxsb", SettingsRules.defaultExportName(true, "20261227-2317"))
        assertEquals("rxsync-backup-20261227-2317.json", SettingsRules.defaultExportName(false, "20261227-2317"))
    }

    @Test
    fun exportFileName_trims_defaults_and_adds_ext() {
        val def = "rxsync-backup-20261227-2317.rxsb"
        // Пустое или из пробелов — имя по умолчанию.
        assertEquals(def, SettingsRules.exportFileName("", true, def))
        assertEquals(def, SettingsRules.exportFileName("   ", true, def))
        // Имя без расширения — расширение дописывается.
        assertEquals("моя-копия.rxsb", SettingsRules.exportFileName("  моя-копия  ", true, def))
        // С расширением — не дублируется; другое расширение — дописывается своё.
        assertEquals("backup.rxsb", SettingsRules.exportFileName("backup.rxsb", true, def))
        assertEquals("backup.json.rxsb", SettingsRules.exportFileName("backup.json", true, def))
        assertEquals("backup.json", SettingsRules.exportFileName("backup", false, "rxsync-backup-x.json"))
    }

    @Test
    fun importWarnings_plain() {
        // Копия без шифрования: предупреждение о незашифрованном файле и о доверии.
        assertEquals(
            listOf(SettingsRules.ImportWarn.PLAIN, SettingsRules.ImportWarn.TRUST),
            SettingsRules.importWarnings(
                encrypted = false, replace = false, hasPasswords = true, profileCount = 2, haveProfiles = true
            )
        )
        // С заменой — формулировка о замене и отдельное предупреждение, что профили уже есть.
        assertEquals(
            listOf(
                SettingsRules.ImportWarn.PLAIN_REPLACE,
                SettingsRules.ImportWarn.REPLACE,
                SettingsRules.ImportWarn.TRUST
            ),
            SettingsRules.importWarnings(
                encrypted = false, replace = true, hasPasswords = false, profileCount = 2, haveProfiles = true
            )
        )
    }

    @Test
    fun importWarnings_encrypted() {
        // Замена профилей, паролей в копии нет, профили есть в копии — предупреждение о паролях.
        assertEquals(
            listOf(SettingsRules.ImportWarn.NO_PASS, SettingsRules.ImportWarn.TRUST),
            SettingsRules.importWarnings(
                encrypted = true, replace = true, hasPasswords = false, profileCount = 2, haveProfiles = false
            )
        )
        // В копии нет профилей — предупреждения о паролях нет.
        assertEquals(
            listOf(SettingsRules.ImportWarn.TRUST),
            SettingsRules.importWarnings(
                encrypted = true, replace = true, hasPasswords = false, profileCount = 0, haveProfiles = false
            )
        )
        // Профили текущие есть, замены нет — только о доверии.
        assertEquals(
            listOf(SettingsRules.ImportWarn.TRUST),
            SettingsRules.importWarnings(
                encrypted = true, replace = false, hasPasswords = false, profileCount = 2, haveProfiles = true
            )
        )
        // Замена при существующих профилях и пароли в копии есть.
        assertEquals(
            listOf(SettingsRules.ImportWarn.REPLACE, SettingsRules.ImportWarn.TRUST),
            SettingsRules.importWarnings(
                encrypted = true, replace = true, hasPasswords = true, profileCount = 2, haveProfiles = true
            )
        )
    }

    @Test
    fun profileNames_quotes_and_blank() {
        assertEquals("«NAS», «Профиль 2»", SettingsRules.profileNames(listOf("NAS", "Профиль 2"), "Без имени"))
        assertEquals("«Без имени»", SettingsRules.profileNames(listOf(""), "Без имени"))
        assertEquals("", SettingsRules.profileNames(emptyList(), "Без имени"))
    }

    @Test
    fun destOnServer_only_to_server() {
        assertTrue(SettingsRules.destOnServer(Direction.TO_SERVER))
        assertFalse(SettingsRules.destOnServer(Direction.FROM_SERVER))
        assertFalse(SettingsRules.destOnServer(Direction.LOCAL))
    }

    @Test
    fun sourceOnServer_only_from_server_and_not_follower() {
        assertTrue(SettingsRules.sourceOnServer(Direction.FROM_SERVER, follower = false))
        assertFalse(SettingsRules.sourceOnServer(Direction.FROM_SERVER, follower = true))
        assertFalse(SettingsRules.sourceOnServer(Direction.TO_SERVER, follower = false))
        assertFalse(SettingsRules.sourceOnServer(Direction.LOCAL, follower = false))
    }
}
