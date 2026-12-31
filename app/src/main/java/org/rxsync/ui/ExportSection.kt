package org.rxsync.ui

import android.widget.CheckBox
import android.widget.EditText
import org.rxsync.app.databinding.ActivitySettingsBinding

/**
 * Секция «Экспорт настроек и профилей» экрана настроек: шифрование файла, пароль,
 * пара паролей и ключи SSH в файле.
 *
 * Галочки связаны: без шифрования пароль и ключи недоступны, а галочка «Добавлять
 * ключи SSH» снимается вместе с «Добавлять пароли». Секция сама переключает связанные
 * галочки и заботится о том, чтобы поля пароля были доступны только при шифровании;
 * экран только читает значения и просит очистить поля.
 */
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

    /** Шифровать экспортируемый файл. */
    val encrypt: Boolean get() = encryptCheck.isChecked

    /** Добавлять в файл пароли (только при шифровании). */
    val withPasswords: Boolean get() = encrypt && withPasswordsCheck.isChecked

    /** Добавлять в файл ключи SSH (только при шифровании). */
    val sshKeys: Boolean get() = encrypt && sshKeysCheck.isChecked

    /** Добавлять все ключи SSH, а не только используемые (только при шифровании). */
    val sshAll: Boolean get() = sshAllCheck.isChecked

    /** Введённый пароль экспортируемого файла. */
    fun password(): String = passwordField.text.toString()

    /** Повтор пароля для проверки. */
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

    /** Поля и галочки доступны по текущему выбору шифрования. */
    fun update() {
        val enc = encryptCheck.isChecked
        passwordField.isEnabled = enc
        password2Field.isEnabled = enc
        withPasswordsCheck.isEnabled = enc
        sshKeysCheck.isEnabled = enc
        sshAllCheck.isEnabled = enc && sshKeysCheck.isChecked
    }
}
