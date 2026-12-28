package org.rxsync.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Проверки перед сохранением профиля: имя, пароль шифрования, предупреждение о пароле SSH. */
class ProfileValidatorTest {

    @Test
    fun errors_empty_name() {
        assertEquals(
            listOf(ProfileValidator.Error.NAME_EMPTY),
            ProfileValidator.errors("  ", false, "", false)
        )
    }

    @Test
    fun errors_enc_pass_only_when_encrypt_on() {
        // Шифрование включено, новый пароль короткий — ошибка.
        assertEquals(
            listOf(ProfileValidator.Error.ENC_PASS_SHORT),
            ProfileValidator.errors("NAS", true, "123", false)
        )
        // Шифрование выключено — пароль не проверяется.
        assertEquals(
            emptyList<ProfileValidator.Error>(),
            ProfileValidator.errors("NAS", false, "123", false)
        )
        // Маска сохранённого пароля не проверяется.
        assertEquals(
            emptyList<ProfileValidator.Error>(),
            ProfileValidator.errors("NAS", true, "*", true)
        )
    }

    @Test
    fun errors_both_at_once_and_order() {
        assertEquals(
            listOf(ProfileValidator.Error.NAME_EMPTY, ProfileValidator.Error.ENC_PASS_SHORT),
            ProfileValidator.errors("", true, "", false)
        )
        assertEquals(
            emptyList<ProfileValidator.Error>(),
            ProfileValidator.errors("NAS", true, "12345678", false)
        )
    }

    @Test
    fun sshPassWarn_rules() {
        assertTrue(ProfileValidator.sshPassWarn(internet = true, usesSshPassword = true, warned = false))
        assertFalse(ProfileValidator.sshPassWarn(internet = false, usesSshPassword = true, warned = false))
        assertFalse(ProfileValidator.sshPassWarn(internet = true, usesSshPassword = false, warned = false))
        assertFalse(ProfileValidator.sshPassWarn(internet = true, usesSshPassword = true, warned = true))
    }
}
