package org.rxsync.ui

import android.widget.CheckBox
import android.widget.EditText
import org.rxsync.app.databinding.ActivitySettingsBinding

/** Секция «Экспорт настроек и профилей»: шифрование, пароль и ключи SSH в файле. */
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

    fun focusPassword() {
        passwordField.requestFocus()
    }

    fun focusPassword2() {
        password2Field.requestFocus()
    }

    fun disablePasswordSave() {
        passwordField.isSaveEnabled = false
        password2Field.isSaveEnabled = false
    }

    fun resetDefaults() {
        encryptCheck.isChecked = true
        withPasswordsCheck.isChecked = true
        sshKeysCheck.isChecked = false
        sshAllCheck.isChecked = false
    }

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
