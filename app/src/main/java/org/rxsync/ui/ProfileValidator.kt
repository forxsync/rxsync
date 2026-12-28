package org.rxsync.ui

/**
 * Проверки перед сохранением профиля в [EditProfileActivity.save] — без Android,
 * чтобы их можно было проверить юнит-тестом на JVM. Экран показывает сообщение
 * по коду ошибки.
 */
object ProfileValidator {

    /** Что мешает сохранить профиль. */
    enum class Error { NAME_EMPTY, ENC_PASS_SHORT }

    /**
     * Ошибки формы: [name] — имя профиля; [encryptOn] — включена ли галка шифрования;
     * [encPassShown] — то, что видно в поле пароля (может быть маской сохранённого пароля);
     * [encPassKept] — true, если в поле маска сохранённого пароля. Пароль проверяется
     * только при включённом шифровании; маска не перепроверяется.
     */
    fun errors(name: String, encryptOn: Boolean, encPassShown: String, encPassKept: Boolean): List<Error> {
        val out = ArrayList<Error>(2)
        if (ProfileRules.nameError(name) != null) out.add(Error.NAME_EMPTY)
        if (encryptOn && ProfileRules.encPassError(encPassShown, encPassKept) != null) {
            out.add(Error.ENC_PASS_SHORT)
        }
        return out
    }

    /**
     * Нужно ли предупредить о входе по паролю SSH в интернете: профиль в интернете,
     * вход по паролю SSH используется, и о нём ещё не предупреждали.
     */
    fun sshPassWarn(internet: Boolean, usesSshPassword: Boolean, warned: Boolean): Boolean =
        internet && usesSshPassword && !warned
}
