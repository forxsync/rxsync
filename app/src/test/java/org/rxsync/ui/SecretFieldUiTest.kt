package org.rxsync.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Правило «что делать с полем пароля»: маска сохранённого пароля — оставить,
 * новый текст — сохранить, пустое поле — удалить сохранённый пароль, пробелы — не пароль.
 */
class SecretFieldUiTest {

    @Test
    fun maskOfSavedPasswordIsKept() {
        assertEquals(SecretFieldUi.Action.KEEP, SecretFieldUi.action(SecretFieldUi.MASK, saved = true))
    }

    @Test
    fun maskWithoutSavedPasswordIsValue() {
        assertEquals(SecretFieldUi.Action.SAVE, SecretFieldUi.action(SecretFieldUi.MASK, saved = false))
    }

    @Test
    fun newValueReplacesSavedPassword() {
        assertEquals(SecretFieldUi.Action.SAVE, SecretFieldUi.action("WrongPass123", saved = true))
    }

    @Test
    fun emptyFieldErasesSavedPassword() {
        assertEquals(SecretFieldUi.Action.ERASE, SecretFieldUi.action("", saved = true))
    }

    @Test
    fun emptyFieldWithoutSavedPasswordDoesNothing() {
        assertEquals(SecretFieldUi.Action.KEEP, SecretFieldUi.action("", saved = false))
    }

    @Test
    fun blanksAreNotAPassword() {
        assertEquals(SecretFieldUi.Action.KEEP, SecretFieldUi.action("   ", saved = true))
    }
}
