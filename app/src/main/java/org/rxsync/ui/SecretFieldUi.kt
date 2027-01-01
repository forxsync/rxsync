package org.rxsync.ui

import android.widget.EditText
import org.rxsync.crypto.KeystoreSecret

/** Поле пароля или парольной фразы: показанная маска означает «пароль сохранён, не трогать». */
object SecretFieldUi {

    const val MASK = "********"

    enum class Action {
        KEEP,
        SAVE,
        ERASE
    }

    /** Что делать со значением поля: пустое удаляет секрет, маска — как есть, иначе сохранить. */
    fun action(shown: String, saved: Boolean): Action = when {
        shown.isEmpty() -> if (saved) Action.ERASE else Action.KEEP
        shown.isBlank() -> Action.KEEP
        shown == MASK && saved -> Action.KEEP
        else -> Action.SAVE
    }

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
