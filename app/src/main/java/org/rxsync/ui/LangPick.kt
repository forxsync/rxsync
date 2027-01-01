package org.rxsync.ui

import java.util.Locale

object LangPick {

    /** Действующий язык: выбранный (ru / zh / en) или, при «Как в системе», язык телефона. */
    fun active(selected: String, systemTag: String): String = when (selected) {
        Lang.RU, Lang.ZH, Lang.EN -> selected
        else -> fromSystemTag(systemTag)
    }

    /** Язык телефона (тег локали, например «ru-RU», «zh-CN», «en-US»): неизвестный — английский. */
    fun fromSystemTag(tag: String): String = when {
        tag.startsWith("ru", ignoreCase = true) -> Lang.RU
        tag.startsWith("zh", ignoreCase = true) -> Lang.ZH
        else -> Lang.EN
    }

    fun localeOf(code: String): Locale = when (code) {
        Lang.RU -> Locale.forLanguageTag("ru")
        Lang.ZH -> Locale.SIMPLIFIED_CHINESE
        else -> Locale.ENGLISH
    }

    /** Позиция выбранного языка в списке «Выбор языка» (неизвестный — «Как в системе»). */
    fun posOf(selected: String): Int = Lang.ORDER.indexOf(selected).coerceAtLeast(0)

    /** Код языка по позиции списка «Выбор языка» (вне списка — null). */
    fun codeAt(pos: Int): String? = Lang.ORDER.getOrNull(pos)
}
