package org.rxsync.ui

/** Проверки перед сохранением профиля в [EditProfileActivity.save] — без Android, чтобы их можно
 * было проверить юнит-тестом на JVM. Экран показывает сообщение по коду ошибки. */
object ProfileValidator {

    enum class Error { NAME_EMPTY, ENC_PASS_SHORT }

    /** Ошибки формы: имя, шифрование и пароль (маска сохранённого пароля не перепроверяется). */
    fun errors(name: String, encryptOn: Boolean, encPassShown: String, encPassKept: Boolean): List<Error> {
        val out = ArrayList<Error>(2)
        if (ProfileRules.nameError(name) != null) out.add(Error.NAME_EMPTY)
        if (encryptOn && ProfileRules.encPassError(encPassShown, encPassKept) != null) {
            out.add(Error.ENC_PASS_SHORT)
        }
        return out
    }

    /** Номер строки списка правил (с 1) с ошибкой; null — все правила верные. */
    fun filterError(text: String): Int? {
        val lines = text.lines()
        for (i in lines.indices) {
            val t = lines[i].trim()
            if (t.isEmpty()) continue
            if (org.rxsync.sync.RsyncFilters.error(t) != null) return i + 1
        }
        return null
    }

    /** Нужно ли предупредить о входе по паролю SSH в интернете: профиль в интернете, вход по паролю
     * SSH используется, и о нём ещё не предупреждали. */
    fun sshPassWarn(internet: Boolean, usesSshPassword: Boolean, warned: Boolean): Boolean =
        internet && usesSshPassword && !warned
}
