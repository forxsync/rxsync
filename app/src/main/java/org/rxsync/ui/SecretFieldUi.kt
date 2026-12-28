package org.rxsync.ui

import android.widget.EditText
import org.rxsync.crypto.KeystoreSecret

/**
 * Поле пароля или парольной фразы: показанная маска означает «пароль сохранён, не трогать».
 * Новое значение сразу сохраняется, открытый текст в памяти затирается, а в поле
 * возвращается маска, если пароль в хранилище есть.
 */
object SecretFieldUi {

    /** Звёздочки-метка в поле: пароль сохранён, поле не менять. */
    const val MASK = "********"

    /** Что сделать с секретом при сохранении профиля. */
    enum class Action {
        /** Оставить как есть: поле не меняли или в нём только пробелы. */
        KEEP,
        /** Записать введённое значение. */
        SAVE,
        /** Поле очищено пользователем — удалить сохранённый секрет. */
        ERASE
    }

    /**
     * Что делать с показанным в поле значением ([shown]): пустое поле при сохранённом
     * секрете — удалить секрет; маска сохранённого секрета и пробелы — оставить как есть;
     * любой другой непустой текст — сохранить.
     */
    fun action(shown: String, saved: Boolean): Action = when {
        shown.isEmpty() -> if (saved) Action.ERASE else Action.KEEP
        shown.isBlank() -> Action.KEEP
        shown == MASK && saved -> Action.KEEP
        else -> Action.SAVE
    }

    /**
     * Переносит введённое из [field] в хранилище через [set] (если это не маска и не
     * пробелы; пустое поле удаляет сохранённый секрет), затем выставляет поле по ответу
     * [has]: маска или пусто.
     */
    fun sync(field: EditText, has: () -> Boolean, set: (CharArray) -> Unit) {
        val saved = has()
        val shown = field.text.toString()
        val after: Boolean
        when (action(shown, saved)) {
            Action.SAVE -> {
                val chars = shown.toCharArray()
                try {
                    set(chars)
                } finally {
                    KeystoreSecret.wipe(chars)
                }
                after = has()
            }
            Action.ERASE -> {
                set(CharArray(0))
                after = has()
            }
            Action.KEEP -> after = saved
        }
        field.setText(if (after) MASK else "")
    }
}
