package org.rxsync.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Проверки формы профиля перед сохранением: имя и пароль шифрования. */
class ProfileRulesTest {

    @Test
    fun nameError_empty_or_blank() {
        assertEquals(ProfileRules.NameError.EMPTY, ProfileRules.nameError(""))
        assertEquals(ProfileRules.NameError.EMPTY, ProfileRules.nameError("   "))
        assertEquals(ProfileRules.NameError.EMPTY, ProfileRules.nameError("\t\n"))
    }

    @Test
    fun nameError_filled_ok() {
        assertNull(ProfileRules.nameError("NAS"))
        assertNull(ProfileRules.nameError("  NAS  "))
    }

    @Test
    fun encPassError_new_password_too_short() {
        assertEquals(ProfileRules.EncPassError.TOO_SHORT, ProfileRules.encPassError("1234567", false))
        assertEquals(ProfileRules.EncPassError.TOO_SHORT, ProfileRules.encPassError("", false))
        assertNull(ProfileRules.encPassError("12345678", false))
        assertNull(ProfileRules.encPassError("long-password", false))
    }

    @Test
    fun encPassError_saved_mask_not_checked() {
        // В поле звёздочки сохранённого пароля — маска не перепроверяется.
        assertNull(ProfileRules.encPassError("*", true))
        assertNull(ProfileRules.encPassError("", true))
        assertEquals(8, ProfileRules.ENC_PASS_MIN)
    }
}
