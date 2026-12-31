package org.rxsync.ui

/** Проверки формы профиля перед сохранением — без Android, чтобы их можно было проверить
 * юнит-тестом на JVM. Экран сам показывает сообщение по коду ошибки. */
object ProfileRules {

    /** Что не так с именем профиля. */
    enum class NameError { EMPTY }

    /** Что не так с паролем шифрования. */
    enum class EncPassError { TOO_SHORT }

    const val ENC_PASS_MIN = 8

    fun nameError(name: String): NameError? =
        if (name.trim().isEmpty()) NameError.EMPTY else null

    /** Пароль шифрования: [shown] — то, что видно в поле (может быть маской сохранённого пароля),
     * [kept] — true, если в поле маска уже сохранённого пароля. */
    fun encPassError(shown: String, kept: Boolean): EncPassError? =
        if (!kept && shown.length < ENC_PASS_MIN) EncPassError.TOO_SHORT else null
}
