package org.rxsync.ui

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import java.util.Locale
import androidx.core.content.edit

/**
 * Язык приложения: «Как в системе» (по умолчанию), русский, китайский, английский.
 * Если в системе язык, которого в приложении нет, — английский.
 * Хранится в SharedPreferences «rxsync_lang».
 */
object Lang {
    const val SYSTEM = "system"
    const val RU = "ru"
    const val EN = "en"
    const val ZH = "zh"

    /** Порядок пунктов в выпадающем окне: «Как в системе», «Русский», «Китайский», «Английский». */
    val ORDER = listOf(SYSTEM, RU, ZH, EN)

    private const val PREFS = "rxsync_lang"
    private const val KEY = "lang"

    /** Контекст приложения; во время attachBaseContext его ещё может не быть — берём сам контекст. */
    private fun app(ctx: Context): Context = ctx.applicationContext ?: ctx

    private fun prefs(ctx: Context) =
        app(ctx).getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Выбранный язык: system / ru / zh / en. */
    fun selected(ctx: Context): String {
        val v = prefs(ctx).getString(KEY, SYSTEM) ?: SYSTEM
        return if (ORDER.contains(v)) v else SYSTEM
    }

    fun set(ctx: Context, code: String) {
        val v = if (ORDER.contains(code)) code else SYSTEM
        prefs(ctx).edit { putString(KEY, v) }
        // Системные надписи (даты, «Отмена»/«ОК» в системных окнах) — на новом языке.
        Locale.setDefault(LangPick.localeOf(active(ctx)))
    }

    /** Язык телефона в виде кода приложения (ru / zh / en); неизвестный — английский. */
    fun systemLang(ctx: Context): String {
        val tag = app(ctx).resources.configuration.locales[0]?.language ?: "en"
        return LangPick.fromSystemTag(tag)
    }

    /** Действующий язык: выбранный или, при «Как в системе», язык телефона (неизвестный — английский). */
    fun active(ctx: Context): String = LangPick.active(selected(ctx), systemLang(ctx))

    /**
     * Контекст с локалью приложения — чтобы системные элементы (даты, «Отмена»/«ОК»
     * и т. п.) были на том же языке. Контекст строится и для русского языка: телефон
     * может быть на английском или китайском, а выбран русский — тогда без своей
     * локали строки брались бы из системного языка.
     */
    fun wrap(base: Context): Context {
        Str.remember(base)
        return withLocale(base, active(base))
    }

    /** Контекст с заданной локалью приложения; глобальную локаль процесса не трогает. */
    fun withLocale(base: Context, code: String): Context {
        val cfg = Configuration(base.resources.configuration)
        cfg.setLocales(LocaleList(LangPick.localeOf(code)))
        return base.createConfigurationContext(cfg)
    }

    /** Подпись строки «Язык/language»: слово «язык» — на действующем языке, «language» — всегда по-английски. */
    fun rowLabel(): String = Str.get(org.rxsync.app.R.string.lang_row_label)

    /** Название блока «Выбор языка». */
    fun blockTitle(): String = Str.get(org.rxsync.app.R.string.settings_lang_title)

    /** Подписи пунктов списка: «Как в системе» — на действующем языке, языки — на своём и по-английски. */
    fun itemLabel(code: String): String = when (code) {
        RU -> "Русский/Russian"
        ZH -> "中文/Chinese"
        EN -> "English"
        else -> Str.get(org.rxsync.app.R.string.lang_item_system)
    }
}
