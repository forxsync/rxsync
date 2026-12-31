package org.rxsync.ui

import android.widget.CheckBox
import android.widget.EditText
import org.rxsync.app.databinding.ActivitySettingsBinding

/** Секция «Экспорт настроек и профилей»: шифрование, пароль и ключи SSH в файле. Без шифрования
 * пароль и ключи недоступны; «Добавлять ключи SSH» снимается вместе с «Добавлять пароли». */
class ExportSection(binding: ActivitySettingsBinding) {

    private val encryptCheck: CheckBox = binding.setEncrypt
    private val withPasswordsCheck: CheckBox = binding.setWithPasswords
    private val sshKeysCheck: CheckBox = binding.setSshKeys
    private val sshAllCheck: CheckBox = binding.setSshAll
    private val passwordField: EditText = binding.setPassword
    private val password2Field: EditText = binding.setPassword2

    init {
        encryptCheck.setOnCheckedChangeListener { _, checked ->
            if (!checked) {
                withPasswordsCheck.isChecked = false
                sshKeysCheck.isChecked = false
            } else {
                withPasswordsCheck.isChecked = true
            }
            update()
        }
        sshKeysCheck.setOnCheckedChangeListener { _, checked ->
            if (!checked) sshAllCheck.isChecked = false
            update()
        }
    }

    val encrypt: Boolean get() = encryptCheck.isChecked

    val withPasswords: Boolean get() = encrypt && withPasswordsCheck.isChecked

    val sshKeys: Boolean get() = encrypt && sshKeysCheck.isChecked

    val sshAll: Boolean get() = sshAllCheck.isChecked

    fun password(): String = passwordField.text.toString()

    fun password2(): String = password2Field.text.toString()

    /** Ставит фокус в поле пароля или повтора (подсказка при ошибке ввода). */
    fun focusPassword() {
        passwordField.requestFocus()
    }

    fun focusPassword2() {
        password2Field.requestFocus()
    }

    /** Поля пароля не восстанавливаются системой при пересоздании экрана. */
    fun disablePasswordSave() {
        passwordField.isSaveEnabled = false
        password2Field.isSaveEnabled = false
    }

    /** Начальные значения: шифрование и пароли в файле включены, ключи — нет. */
    fun resetDefaults() {
        encryptCheck.isChecked = true
        withPasswordsCheck.isChecked = true
        sshKeysCheck.isChecked = false
        sshAllCheck.isChecked = false
    }

    /** Очищает оба поля пароля (после экспорта, при уходе с экрана). */
    fun clearPassword() {
        if (passwordField.text.isNotEmpty()) passwordField.setText("")
        if (password2Field.text.isNotEmpty()) password2Field.setText("")
    }

    fun update() {
        val enc = encryptCheck.isChecked
        passwordField.isEnabled = enc
        password2Field.isEnabled = enc
        withPasswordsCheck.isEnabled = enc
        sshKeysCheck.isEnabled = enc
        sshAllCheck.isEnabled = enc && sshKeysCheck.isChecked
    }
}
